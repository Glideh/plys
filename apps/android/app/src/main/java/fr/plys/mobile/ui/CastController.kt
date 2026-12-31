package fr.plys.mobile.ui

import android.app.Application
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.StringRes
import fr.plys.mobile.R
import fr.plys.mobile.cast.CastTransport
import fr.plys.mobile.data.ClientCaps
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.Failure
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.PlaybackSelection
import fr.plys.mobile.data.PlaybackSession
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.ServerRef
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.math.abs

/**
 * What the server is asked to send a renderer: nothing is known of its decoders, so the stream is the one every
 * HLS player handles, H.264 and AAC in 1080p SDR at most.
 */
val CAST_CAPS = ClientCaps(videoCodecs = listOf("h264"), audioCodecs = listOf("aac"), maxHeight = 1080)

/** The renderer is asked for its state this often. */
private const val POLL_MS = 1_000L
/** Progress is sent to the server every this many polls while the renderer plays. */
private const val REPORT_POLLS = 10
/** Unanswered polls in a row after which the renderer is taken as gone. */
private const val LOST_POLLS = 5
/** The server drops a session nobody reads for 5 minutes: a longer pause resumes with a new one. */
private const val PAUSE_RESUME_LIMIT_MS = 4 * 60_000L
/** A renderer that has not started playing this long after being told what to play could not play it. */
private const val START_TIMEOUT_MS = 60_000L
/** Seek presses closer than this add up to one seek, so that one session is opened rather than one per press. */
private const val SEEK_DEBOUNCE_MS = 700L
/** A renderer stopping this close to the end has played the video to its end. */
private const val END_MARGIN_SECONDS = 30.0

data class CastState(
    val item: ItemDetail,
    val position: Double,
    val duration: Double,
    val loading: Boolean = true,
    val paused: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val selection: PlaybackSelection = PlaybackSelection(),
)

/** How a renderer's transport state reads for the cast screen. */
enum class CastStatus { PLAYING, PAUSED, STOPPED, LOADING, ERROR }

fun castStatus(transportState: String): CastStatus = when (transportState.uppercase(java.util.Locale.ROOT)) {
    "PLAYING" -> CastStatus.PLAYING
    "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> CastStatus.PAUSED
    "STOPPED", "NO_MEDIA_PRESENT" -> CastStatus.STOPPED
    "ERROR" -> CastStatus.ERROR
    else -> CastStatus.LOADING
}

/** Whether a renderer that stopped at [position] reached the end of a video of [duration] seconds. */
fun castReachedEnd(position: Double, duration: Double): Boolean = duration > 0 && duration - position <= END_MARGIN_SECONDS

/** The title renderers show: the series and episode code before an episode's own title, [untitled] when it has none. */
fun castTitle(item: ItemDetail, untitled: String): String = listOfNotNull(
    item.ancestors.firstOrNull()?.title?.takeIf { it.isNotBlank() && item.kind == "episode" },
    episodeCode(item.seasonNumber.takeIf { item.kind == "episode" }, item.episodeNumber),
    item.title.ifBlank { untitled }.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** What the controller needs from Android: its texts, its notices and a clock that goes on while the phone sleeps. */
interface CastPlatform {
    fun text(@StringRes id: Int, vararg arguments: Any): String
    fun errorText(error: ClientException): String
    fun notify(message: String)
    fun elapsedMs(): Long
}

class AndroidCastPlatform(private val application: Application) : CastPlatform {
    override fun text(id: Int, vararg arguments: Any): String = application.getString(id, *arguments)
    override fun errorText(error: ClientException): String = application.errorMessage(error)
    override fun notify(message: String) = Toast.makeText(application, message, Toast.LENGTH_LONG).show()
    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}

/**
 * Plays a title on a remote renderer: the phone opens the server's playback session as its own player would, hands the
 * renderer the session's HLS URL and follows what the renderer reports, to show it and to save the progress. A seek
 * opens a new session at the requested position, as the phone's player does, since the stream only holds what
 * follows the session's start.
 */
class CastController(
    private val platform: CastPlatform,
    private val api: PlysApi,
    private val transport: CastTransport,
    item: ItemDetail,
    initialPosition: Double,
    private val source: ServerRef? = null,
    initialSelection: PlaybackSelection = PlaybackSelection(),
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private var selection = initialSelection.normalized(item)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow(CastState(item, initialPosition, selection.version(item)?.durationSeconds ?: 0.0, selection = selection))
    val state = mutableState.asStateFlow()
    val deviceName: String get() = transport.deviceName
    private val operations = Mutex()
    private var session: PlaybackSession? = null
    private var started = false
    private var closing = false
    /** The next episode is being loaded: the position and the end shown are still those of the previous one. */
    private var advancing = false
    /** The renderer being told what to play, which may wait for a connection. */
    private var starting: Deferred<Unit>? = null
    /** The renderer played the current session at least once: stopping afterwards ends it. */
    private var played = false
    private var loadedAt = 0L
    private var pausedAt = 0L
    private var failures = 0
    private var lastReported = -1.0
    private var lastReportedSelection: PlaybackSelection? = null
    private var pendingSeek = 0.0
    private var seekJob: Job? = null

    init {
        scope.launch {
            var polls = 0
            while (true) {
                delay(POLL_MS)
                if (poll() && ++polls % REPORT_POLLS == 0) operations.withLock { attempt { report() } }
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        open(mutableState.value.position)
    }

    fun togglePause() {
        val current = mutableState.value
        if (current.loading || current.ended || current.error != null || closing) return
        if (current.paused) {
            if (platform.elapsedMs() - pausedAt > PAUSE_RESUME_LIMIT_MS) {
                open(current.position)
                return
            }
            mutableState.value = current.copy(paused = false)
            scope.launch { operations.withLock { attempt { transport.play() } } }
        } else {
            pausedAt = platform.elapsedMs()
            mutableState.value = current.copy(paused = true)
            scope.launch { operations.withLock { attempt { transport.pause(); report() } } }
        }
    }

    /** Moves by [delta] seconds; presses in a row are applied together once they stop. */
    fun seek(delta: Double) {
        if (closing || advancing || mutableState.value.ended) return
        pendingSeek += delta
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(SEEK_DEBOUNCE_MS)
            val current = mutableState.value
            val target = seekPosition(current.position, pendingSeek, current.duration)
            pendingSeek = 0.0
            open(target)
        }
    }

    fun seekTo(position: Double) {
        if (closing || advancing || mutableState.value.ended) return
        open(seekPosition(position, 0.0, mutableState.value.duration))
    }

    fun retry() = open(mutableState.value.position)

    fun next() {
        val current = mutableState.value
        val next = current.item.next ?: return
        if (closing || advancing) return
        advancing = true
        // A seek still waiting was meant for the current video.
        seekJob?.cancel()
        pendingSeek = 0.0
        mutableState.value = current.copy(loading = true, error = null)
        scope.launch {
            try {
                operations.withLock {
                    attempt {
                        attempt(notify = true) { report(ended = current.ended) }
                        val nextItem = api.item(next.id, source)
                        selection = api.trackPreferences.defaultSelection(nextItem) { it.playsDirectly(CAST_CAPS) }
                        mutableState.value = CastState(nextItem, next.positionSeconds, selection.version(nextItem)?.durationSeconds ?: 0.0, selection = selection)
                        lastReported = -1.0
                        load(next.positionSeconds)
                    }
                }
            } finally {
                advancing = false
            }
        }
    }

    /** Stops the renderer and the server's session, saves the progress, then calls [onClosed]. */
    fun close(onClosed: () -> Unit = {}) {
        if (closing) return
        closing = true
        seekJob?.cancel()
        // Leaving does not wait for a device that is not connected yet.
        starting?.cancel()
        scope.launch {
            try {
                operations.withLock {
                    attempt(notify = true) { report(ended = mutableState.value.ended) }
                    try { transport.stop() } catch (_: IOException) {}
                    attempt(notify = true) { stopSession() }
                }
                onClosed()
            } finally {
                scope.cancel()
            }
        }
    }

    private fun open(position: Double) {
        if (closing) return
        mutableState.value = mutableState.value.copy(loading = true, paused = false, ended = false, error = null, position = position)
        scope.launch {
            operations.withLock {
                attempt {
                    attempt(notify = true) { report() }
                    load(position)
                }
            }
        }
    }

    private suspend fun load(position: Double) {
        // A renderer may refuse a new URL while it plays one.
        try { transport.stop() } catch (_: IOException) {}
        stopSession()
        if (closing) return
        val item = mutableState.value.item
        selection = selection.normalized(item)
        val version = selection.version(item) ?: throw ClientException(Failure.NOT_FOUND)
        val caps = CAST_CAPS.copy(maxAudioChannels = transport.maxAudioChannels, segmentFormat = transport.segmentFormat)
        suspend fun openSession(caps: ClientCaps) =
            api.start(version.id, position, caps, source, selection.audioIndex, selection.subtitleIndex, selection.externalSubtitleId)
        val opened = try {
            openSession(caps)
        } catch (error: ClientException) {
            // Servers that know neither the segment format nor the channel limit refuse them: some renderers still play
            // the default stream.
            if (error.status != 400 || caps.segmentFormat.isEmpty()) throw error
            openSession(CAST_CAPS)
        }
        session = opened
        played = false
        failures = 0
        loadedAt = platform.elapsedMs()
        mutableState.value = mutableState.value.copy(position = position, duration = opened.duration, selection = selection)
        if (closing) { stopSession(); return }
        val untitled = item.episodeNumber?.takeIf { item.kind == "episode" }?.let { platform.text(R.string.episode, it) }.orEmpty()
        // Only sent when the transport asked for MPEG-TS: DLNA renderers play a continuous stream more widely than HLS.
        val url = api.mediaUrl(opened.streamUrl ?: opened.playlistUrl, source)
        try {
            coroutineScope { async { transport.start(url, castTitle(item, untitled)) }.also { starting = it }.await() }
        } finally {
            starting = null
        }
    }

    /** Follows the renderer; true while it plays. */
    private suspend fun poll(): Boolean {
        val current = session ?: return false
        if (closing || mutableState.value.ended || mutableState.value.error != null || operations.isLocked) return false
        val status = try {
            transport.status()
        } catch (_: IOException) {
            if (++failures >= LOST_POLLS) {
                mutableState.value = mutableState.value.copy(loading = false, error = platform.text(R.string.cast_device_lost, deviceName))
            }
            return false
        }
        failures = 0
        // Answers to a poll sent before a seek or a stop describe the previous stream.
        if (session !== current || closing) return false
        val state = mutableState.value
        val position = status.position?.let { sourcePosition(current.start, (it * 1000).toLong(), state.duration) } ?: state.position
        when (castStatus(status.state)) {
            CastStatus.PLAYING -> {
                played = true
                mutableState.value = state.copy(loading = false, paused = false, position = position)
                return true
            }
            CastStatus.PAUSED -> {
                if (!state.paused) pausedAt = platform.elapsedMs()
                mutableState.value = state.copy(loading = false, paused = true, position = position)
            }
            CastStatus.STOPPED -> when {
                played && castReachedEnd(state.position, state.duration) -> finish()
                played -> mutableState.value = state.copy(loading = false, paused = true,
                    error = platform.text(R.string.cast_stopped_on_device, deviceName))
                platform.elapsedMs() - loadedAt > START_TIMEOUT_MS -> mutableState.value = state.copy(loading = false,
                    error = platform.text(R.string.cast_failed, deviceName))
            }
            CastStatus.LOADING -> if (!played && platform.elapsedMs() - loadedAt > START_TIMEOUT_MS) {
                mutableState.value = state.copy(loading = false, error = platform.text(R.string.cast_failed, deviceName))
            }
            CastStatus.ERROR -> mutableState.value = state.copy(loading = false,
                error = platform.text(R.string.cast_failed, deviceName))
        }
        return false
    }

    private suspend fun finish() {
        val state = mutableState.value
        mutableState.value = state.copy(loading = false, paused = true, ended = true, position = state.duration)
        operations.withLock {
            attempt { report(ended = true) }
            attempt { stopSession() }
        }
        if (mutableState.value.item.next != null && api.autoplayNext) next()
    }

    private suspend fun report(ended: Boolean = false) {
        val current = mutableState.value
        if (session == null || current.duration <= 0 || (!played && !ended)) return
        val position = if (ended) current.duration else current.position
        val reportedSelection = selection
        if (position < 1 || (abs(position - lastReported) < 1 && reportedSelection == lastReportedSelection)) return
        api.progress(current.item.id, position, current.duration, source, reportedSelection)
        lastReported = position
        lastReportedSelection = reportedSelection
    }

    private suspend fun stopSession() {
        val current = session ?: return
        session = null
        api.stop(current.id, source)
    }

    private suspend fun attempt(notify: Boolean = false, action: suspend () -> Unit) {
        try {
            action()
        } catch (error: ClientException) {
            val message = platform.errorText(error)
            mutableState.value = mutableState.value.copy(loading = false, error = message)
            if (notify) platform.notify(message)
        } catch (_: IOException) {
            mutableState.value = mutableState.value.copy(loading = false, error = platform.text(R.string.cast_failed, deviceName))
        }
    }
}

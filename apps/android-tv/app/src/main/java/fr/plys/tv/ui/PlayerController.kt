package fr.plys.tv.ui

import android.app.Application
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.text.Cue
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import fr.plys.tv.R
import fr.plys.tv.PlysApplication
import fr.plys.tv.data.ClientException
import fr.plys.tv.data.ExternalSubtitle
import fr.plys.tv.data.SubtitleResult
import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.PlaybackSession
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.ServerRef
import fr.plys.tv.data.PlaybackSelection
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference
import java.io.IOException
import kotlin.math.max

/** How often a subtitle still being written is fetched again, as on the web. */
private const val SUBTITLE_REFRESH_MS = 10_000L
/** How often the cue on screen is checked against the playback position. */
private const val SUBTITLE_TICK_MS = 100L
/** Auto mode lowers the quality at most this often, so that a bad patch does not restart the stream in a loop. */
private const val AUTO_SWITCH_INTERVAL_MS = 30_000L

fun isDecoderFailure(errorCode: Int): Boolean = errorCode in setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
)

data class PlayerState(
    val item: ItemDetail,
    val position: Double,
    val duration: Double,
    val loading: Boolean = true,
    val paused: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val audioInfo: String? = null,
    val selection: PlaybackSelection = PlaybackSelection(),
    /** The user's bandwidth choice: null adapts to the connection, 0 plays the original quality. */
    val bandwidth: BandwidthChoice = null,
    /** Limit of the current stream in bits per second, 0 when none. */
    val maxBitrate: Long = 0,
    /** Bandwidth measured from the downloads, 0 until measured. */
    val detectedBandwidth: Long = 0,
    /** Bitrate of the stream being played, measured from its segments or announced by the server; 0 when unknown. */
    val streamBitrate: Long = 0,
    val streamHeight: Int? = null,
)

/** The online subtitle search shown over the player; downloading holds the file being fetched. */
data class SubtitleSearchState(
    val language: String,
    val loading: Boolean = true,
    val results: List<SubtitleResult> = emptyList(),
    val error: String? = null,
    val downloading: Int? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerController(
    private val application: Application,
    private val api: PlysApi,
    item: ItemDetail,
    initialPosition: Double,
    private val source: ServerRef? = null,
    initialSelection: PlaybackSelection = PlaybackSelection(),
) {
    private var selection = initialSelection.normalized(item)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val toneMap = AtomicReference<ToneMapRequest?>(null)
    private val buffer = (application as PlysApplication).playbackBuffer
    private val bandwidthStore = BandwidthStore(application)
    private var autoBandwidth = bandwidthStore.auto()
    private val bandwidthMeter = BandwidthMeter()
    private val streamMeter = StreamBitrateMeter()
    private var lastAutoSwitch = 0L
    private val throughput = ThroughputListener { bytes, ms -> scope.launch { onDownload(bytes, ms) } }
    val player = ExoPlayer.Builder(application, ToneMappingRenderersFactory(application) { toneMap.get() })
        .setLoadControl(playbackLoadControl()).build().apply {
        setAudioAttributes(playbackAudioAttributes(), true)
        setHandleAudioBecomingNoisy(true)
    }
    private val mutableState = MutableStateFlow(PlayerState(
        item, initialPosition, selection.version(item)?.durationSeconds ?: 0.0, selection = selection,
        bandwidth = bandwidthStore.choice(), detectedBandwidth = autoBandwidth.estimate,
    ))
    val state = mutableState.asStateFlow()
    private val mutableSubtitleSearch = MutableStateFlow<SubtitleSearchState?>(null)
    val subtitleSearch = mutableSubtitleSearch.asStateFlow()
    private var searchJob: kotlinx.coroutines.Job? = null
    private var session: PlaybackSession? = null
    private val operations = Mutex()
    private var foreground = false
    private var closing = false
    private var disposing = false
    private var ready = false
    private var lastReported = -1.0
    private var lastReportedSelection: PlaybackSelection? = null
    private var localHdrActive = false
    private var localHdrFailed = false
    private var autoplay = api.autoplayNext
    private var preloadJob: Job? = null
    private var preloadAttempt: String? = null
    private var prefetched: PreparedPlayback? = null
    private var sessionExpired = false
    private data class PreparedPlayback(
        val item: ItemDetail,
        val selection: PlaybackSelection,
        val position: Double,
        val session: PlaybackSession,
        val localHdr: Boolean,
        val toneMap: ToneMapRequest?,
        val maxBitrate: Long,
    )
    private val recovery = PlaybackRecovery()
    private val mutableCues = MutableStateFlow<List<Cue>>(emptyList())
    /** The subtitle cues to show now; the player view draws them. */
    val cues = mutableCues.asStateFlow()
    private var subtitles = SubtitleCues.EMPTY
    private var subtitleJob: Job? = null
    private val period = Timeline.Period()
    private var metadataItem: ItemDetail? = null
    private var metadataDuration = 0.0
    private var metadata = MediaMetadata.EMPTY
    /** Publishes the title, its artwork and the progress to Android, which shows them to other apps and devices. */
    private val mediaSession = MediaSession.Builder(application, SessionPlayer(player, this))
        .setId(nextSessionId())
        .setSessionActivity(sessionActivity(application))
        .build()

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        ready = true
                        val format = player.audioFormat
                        val codec = when (format?.sampleMimeType) {
                            MimeTypes.AUDIO_AAC -> "AAC"
                            MimeTypes.AUDIO_AC3 -> "AC-3"
                            MimeTypes.AUDIO_E_AC3 -> "E-AC-3"
                            else -> format?.sampleMimeType?.removePrefix("audio/")?.uppercase()
                        }
                        val info = if (codec != null && format != null && format.channelCount > 0) application.getString(R.string.audio_stream_info, codec, format.channelCount) else null
                        mutableState.value = mutableState.value.copy(loading = false, audioInfo = info)
                        scope.launch { operations.withLock { attempt(notify = true) { report() } } }
                    }
                    // Seeks open a new session, so waiting for data once ready means the stream stalled.
                    Player.STATE_BUFFERING -> if (ready && foreground && !closing && !mutableState.value.loading) onStall()
                    Player.STATE_ENDED -> {
                        val duration = if (mutableState.value.duration > 0) mutableState.value.duration
                        else sourcePosition(session?.start ?: 0.0, player.currentPosition, 0.0)
                        mutableState.value = mutableState.value.copy(
                            ended = true, paused = true, position = duration, duration = duration, loading = false,
                        )
                        scope.launch { operations.withLock { attempt { report(ended = true) } } }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying && !mutableState.value.loading && !mutableState.value.ended && foreground) {
                    updatePosition()
                    scope.launch { operations.withLock { attempt { report() } } }
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!mutableState.value.loading && !closing) {
                    mutableState.value = mutableState.value.copy(paused = !playWhenReady)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (localHdrActive && !localHdrFailed && foreground && !closing && isDecoderFailure(error.errorCode)) {
                    localHdrFailed = true
                    updatePosition()
                    open(mutableState.value.position)
                    return
                }
                if (foreground && !closing && isStreamFailure(error.errorCode) && recovery.allow(android.os.SystemClock.elapsedRealtime())) {
                    open(mutableState.value.position)
                    return
                }
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    error = application.getString(R.string.error_playback, error.errorCodeName),
                )
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
                if (mediaLoadData.dataType != androidx.media3.common.C.DATA_TYPE_MEDIA ||
                    mediaLoadData.mediaStartTimeMs == androidx.media3.common.C.TIME_UNSET ||
                    mediaLoadData.mediaEndTimeMs == androidx.media3.common.C.TIME_UNSET) return
                streamMeter.add(loadEventInfo.bytesLoaded, mediaLoadData.mediaEndTimeMs - mediaLoadData.mediaStartTimeMs)
                val measured = streamMeter.bitrate
                if (measured > 0) mutableState.value = mutableState.value.copy(streamBitrate = measured)
            }
        })
        scope.launch {
            var ticks = 0
            while (true) {
                delay(1000)
                if (session != null && !mutableState.value.loading && !mutableState.value.ended) updatePosition()
                if (++ticks % 10 == 0 && player.isPlaying) {
                    operations.withLock { attempt { report() } }
                }
                maybePreload()
            }
        }
        scope.launch {
            while (true) {
                delay(SESSION_REFRESH_MS)
                if (!foreground || closing || disposing) continue
                operations.withLock {
                    session?.let { current ->
                        try {
                            buffer.playlist(api.mediaUrl(current.playlistUrl, source))
                        } catch (error: IOException) {
                            Log.w("PlysPlayback", "Could not refresh the current playback session (${error.javaClass.simpleName})")
                            if (error is HttpDataSource.InvalidResponseCodeException && error.responseCode == 404) {
                                sessionExpired = true
                                if (!mutableState.value.paused && !mutableState.value.ended) open(mutableState.value.position)
                            }
                        }
                    }
                    prefetched?.let { prepared ->
                        try {
                            buffer.playlist(api.mediaUrl(prepared.session.playlistUrl, source))
                        } catch (error: IOException) {
                            Log.w("PlysPlayback", "Could not refresh the prepared episode (${error.javaClass.simpleName})")
                            cancelPreload()
                        }
                    }
                }
            }
        }
    }

    fun start() {
        if (foreground || closing || disposing) return
        foreground = true
        if (!mutableState.value.ended) open(mutableState.value.position)
    }

    fun background() {
        if (!foreground || disposing) return
        foreground = false
        if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
        player.pause()
        stopSubtitles()
        scope.launch {
            operations.withLock {
                cancelPreload()
                attempt { report(ended = mutableState.value.ended) }
                player.stop()
                attempt { stopSession() }
            }
            refreshWatchNext()
        }
    }

    fun togglePause() {
        setPaused(!mutableState.value.paused)
    }

    fun setPaused(paused: Boolean) {
        if (mutableState.value.loading || mutableState.value.ended) return
        mutableState.value = mutableState.value.copy(paused = paused)
        if (!paused && sessionExpired) {
            open(mutableState.value.position)
            return
        }
        player.playWhenReady = !paused
    }

    fun setAutoplay(enabled: Boolean) {
        if (autoplay == enabled) return
        autoplay = enabled
        preloadAttempt = null
        if (!enabled) scope.launch { cancelPreload() }
    }

    private fun hasPreloadBuffer(): Boolean {
        val state = mutableState.value
        val buffered = player.totalBufferedDuration
        val bufferedEnd = sourcePosition(session?.start ?: 0.0, player.bufferedPosition, state.duration)
        return canPreloadNext(buffered, state.duration > 0 && bufferedEnd >= state.duration - 0.5)
    }

    private fun maybePreload() {
        val state = mutableState.value
        val next = state.item.next ?: return
        if (!autoplay || !foreground || closing || disposing || state.loading || state.ended || state.error != null ||
            preloadJob != null || preloadAttempt == next.id || !hasPreloadBuffer()) return
        preloadAttempt = next.id
        preloadJob = scope.launch {
            var prepared: PreparedPlayback? = null
            try {
                val item = api.item(next.id, source)
                prepared = withContext(NonCancellable) {
                    preparePlayback(item, api.trackPreferences.selection(item), next.positionSeconds)
                }
                prefetched = prepared
                currentCoroutineContext().ensureActive()
                buffer.preload(api.mediaUrl(prepared.session.playlistUrl, source),
                    ((prepared.position - prepared.session.start).coerceAtLeast(0.0) * 1000).toLong()) {
                    autoplay && foreground && !mutableState.value.loading && mutableState.value.error == null && hasPreloadBuffer()
                }
                // Keep ownership of the session until it is consumed or explicitly cancelled.
                kotlinx.coroutines.awaitCancellation()
            } catch (error: ClientException) {
                Log.w("PlysPlayback", "Could not prepare the next episode (${error.failure})")
            } catch (error: IOException) {
                Log.w("PlysPlayback", "Could not buffer the next episode (${error.javaClass.simpleName})")
            } finally {
                val unused = prepared
                if (unused != null && prefetched === unused) {
                    prefetched = null
                    withContext(NonCancellable) {
                        try { api.stop(unused.session.id, source) }
                        catch (error: ClientException) {
                            Log.w("PlysPlayback", "Could not stop the prepared episode (${error.failure})")
                        }
                    }
                }
            }
        }
    }

    private suspend fun cancelPreload() {
        val cancelling = preloadJob
        cancelling?.cancelAndJoin()
        if (preloadJob === cancelling) preloadJob = null
    }

    /** Seeks relative to the current position, or to the position already requested while a seek is loading. */
    fun seek(delta: Double) {
        if (closing || disposing) return
        if (!mutableState.value.loading) updatePosition()
        open(seekPosition(mutableState.value.position, delta, mutableState.value.duration))
    }

    /**
     * Switches the audio or subtitle track: the server session is reopened at the current position. The pick also
     * teaches the rules the next titles open with, and new audio brings the subtitles these rules want with it.
     */
    fun select(choice: PlaybackSelection) {
        if (closing || disposing) return
        val item = mutableState.value.item
        val picked = choice.normalized(item)
        if (picked == selection) return
        learnedRules(item, selection, picked)?.let(api::learnTrackRules)
        val next = api.trackPreferences.afterPick(item, selection, picked)
        selection = next
        mutableState.value = mutableState.value.copy(selection = next)
        if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
        open(mutableState.value.position)
    }

    /** Applies a bandwidth choice; the stream restarts when its limit changes. */
    fun setBandwidth(choice: BandwidthChoice) {
        if (closing || disposing || choice == mutableState.value.bandwidth) return
        bandwidthStore.saveChoice(choice)
        if (choice != null) {
            autoBandwidth = autoBandwidth.copy(limit = 0)
            bandwidthStore.saveAuto(autoBandwidth)
        }
        mutableState.value = mutableState.value.copy(bandwidth = choice)
        if (session != null && maxBitrateFor(choice, autoBandwidth) != mutableState.value.maxBitrate) {
            if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
            open(mutableState.value.position)
        }
    }

    private fun onDownload(bytes: Long, ms: Long) {
        bandwidthMeter.add(bytes, ms)
        val estimate = bandwidthMeter.estimate
        if (estimate <= 0) return
        autoBandwidth = autoBandwidth.copy(estimate = estimate)
        bandwidthStore.saveAuto(autoBandwidth)
        mutableState.value = mutableState.value.copy(detectedBandwidth = estimate)
    }

    /** In auto mode, a stall on a stream heavier than the detected bandwidth restarts it within that bandwidth. */
    private fun onStall() {
        val state = mutableState.value
        val now = android.os.SystemClock.elapsedRealtime()
        if (state.bandwidth != null || session == null || (lastAutoSwitch > 0 && now - lastAutoSwitch < AUTO_SWITCH_INTERVAL_MS)) return
        val limit = limitAfterStall(bandwidthMeter.estimate, state.streamBitrate, state.maxBitrate) ?: return
        lastAutoSwitch = now
        autoBandwidth = AutoBandwidth(bandwidthMeter.estimate, limit)
        bandwidthStore.saveAuto(autoBandwidth)
        Log.i("PlysPlayback", "Stream stalled above the detected bandwidth, limiting it to $limit b/s")
        updatePosition()
        open(mutableState.value.position)
    }

    /** Moves to a position of the title, as asked by another app or device through the media session. */
    fun seekTo(position: Double) {
        if (closing || disposing) return
        val duration = mutableState.value.duration
        open(if (duration > 0) position.coerceIn(0.0, max(0.0, duration - 1)) else max(0.0, position))
    }

    /** The position in the title now, between the once-a-second updates of the state. */
    internal fun titlePosition(): Double {
        val current = session
        val state = mutableState.value
        return if (current != null && ready && !state.loading && !state.ended) sourcePosition(current.start, player.currentPosition, current.duration)
        else state.position
    }

    internal fun metadata(): MediaMetadata {
        val state = mutableState.value
        if (state.item !== metadataItem || state.duration != metadataDuration) {
            metadata = playbackMetadata(application, api, state.item, source, state.duration)
            metadataItem = state.item
            metadataDuration = state.duration
        }
        return metadata
    }

    fun retry() {
        recovery.reset()
        open(mutableState.value.position)
    }

    /** Opens the search, or searches again in another language. */
    fun searchSubtitles(language: String) {
        val item = mutableState.value.item
        val version = selection.version(item) ?: return
        mutableSubtitleSearch.value = SubtitleSearchState(language)
        searchJob?.cancel()
        searchJob = scope.launch {
            mutableSubtitleSearch.value = try {
                SubtitleSearchState(language, loading = false, results = api.searchSubtitles(item.id, version.id, language, source))
            } catch (error: ClientException) {
                SubtitleSearchState(language, loading = false, error = application.errorMessage(error))
            }
        }
    }

    fun closeSubtitleSearch() {
        searchJob?.cancel()
        mutableSubtitleSearch.value = null
    }

    /** Downloads a found subtitle and shows it at once. */
    fun downloadSubtitle(result: SubtitleResult) {
        val search = mutableSubtitleSearch.value ?: return
        if (search.downloading != null) return
        val item = mutableState.value.item
        val version = selection.version(item) ?: return
        mutableSubtitleSearch.value = search.copy(downloading = result.fileId, error = null)
        searchJob = scope.launch {
            try {
                val subtitle = api.downloadSubtitle(item.id, version.id, result, source)
                addExternalSubtitle(version.id, subtitle)
                mutableSubtitleSearch.value = null
                select(selection.copy(subtitleIndex = null, externalSubtitleId = subtitle.id))
            } catch (error: ClientException) {
                mutableSubtitleSearch.value = mutableSubtitleSearch.value?.copy(downloading = null, error = application.errorMessage(error))
            }
        }
    }

    private fun addExternalSubtitle(versionId: String, subtitle: ExternalSubtitle) {
        val current = mutableState.value
        val versions = current.item.versions.map { v ->
            if (v.id != versionId || v.externalSubtitles.any { it.id == subtitle.id }) v else v.copy(externalSubtitles = v.externalSubtitles + subtitle)
        }
        mutableState.value = current.copy(item = current.item.copy(versions = versions))
    }

    fun next() {
        if (mutableState.value.loading || closing || disposing) return
        val next = mutableState.value.item.next ?: return
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        player.pause()
        stopSubtitles()
        scope.launch {
            operations.withLock {
                attempt {
                    attempt(notify = true) { report(ended = mutableState.value.ended) }
                    // Stopped before its items are cleared: clearing a prepared player ends it, which would mark the
                    // next episode as paused and keep it stopped once loaded (#111).
                    player.stop()
                    stopSession()
                    val prepared = prefetched?.takeIf {
                        it.item.id == next.id && it.selection == api.trackPreferences.selection(it.item)
                    }
                    if (prepared != null) {
                        prefetched = null
                        preloadJob?.cancel()
                        preloadJob = null
                    } else cancelPreload()
                    preloadAttempt = null
                    val nextItem = prepared?.item ?: api.item(next.id, source)
                    selection = api.trackPreferences.selection(nextItem)
                    mutableState.value = PlayerState(
                        nextItem, next.positionSeconds, nextItem.playableVersion?.durationSeconds ?: 0.0, selection = selection,
                        bandwidth = mutableState.value.bandwidth, detectedBandwidth = mutableState.value.detectedBandwidth,
                    )
                    lastReported = -1.0
                    if (prepared != null) attachPlayback(prepared) else openSession(next.positionSeconds)
                }
            }
        }
    }

    fun close(onClosed: () -> Unit) {
        if (closing) return
        closing = true
        foreground = false
        if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
        player.pause()
        stopSubtitles()
        scope.launch {
            operations.withLock {
                cancelPreload()
                attempt(notify = true) { report(ended = mutableState.value.ended) }
                player.stop()
                attempt(notify = true) { stopSession() }
            }
            onClosed()
        }
    }

    private fun open(position: Double) {
        if (closing || disposing) return
        if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
        // The requested position is shown at once and is the base of any further seek while loading.
        mutableState.value = mutableState.value.copy(loading = true, error = null, position = position, ended = false)
        player.pause()
        stopSubtitles()
        scope.launch {
            operations.withLock {
                attempt {
                    cancelPreload()
                    preloadAttempt = null
                    attempt(notify = true) { report(ended = mutableState.value.ended) }
                    player.stop()
                    stopSession()
                    if (foreground && !closing) openSession(position)
                }
            }
        }
    }

    private suspend fun openSession(position: Double) {
        stopSubtitles()
        selection = selection.normalized(mutableState.value.item)
        mutableState.value = mutableState.value.copy(selection = selection)
        attachPlayback(preparePlayback(mutableState.value.item, selection, position))
    }

    private suspend fun preparePlayback(item: ItemDetail, selection: PlaybackSelection, position: Double): PreparedPlayback {
        val version = selection.version(item)
            ?: throw ClientException(fr.plys.tv.data.Failure.NOT_FOUND)
        val localHdr = !localHdrFailed && !displaySupportsHdr10(application)
        val request = if (localHdr) toneMapRequest(version, Build.VERSION.SDK_INT) else null
        val shield = localHdr && supportsLocalHdrToSdr(Build.FINGERPRINT, version)
        val localCodec = if (request != null || shield) version.videoCodec.lowercase(java.util.Locale.ROOT) else null
        val limit = maxBitrateFor(mutableState.value.bandwidth, autoBandwidth)
        val caps = deviceCaps(application, localCodec).copy(maxBitrate = limit, ignoresRotation = version.rotation != 0)
        val opened = api.start(version.id, position, caps, source, selection.audioIndex, selection.subtitleIndex, selection.externalSubtitleId)
        val localHdrActive = shouldUseLocalHdr(localCodec, caps.hdr, opened.copyVideo)
        return PreparedPlayback(item, selection, position, opened, localHdrActive, if (localHdrActive) request else null, limit)
    }

    private suspend fun attachPlayback(prepared: PreparedPlayback) {
        stopSubtitles()
        val opened = prepared.session
        val position = prepared.position
        localHdrActive = prepared.localHdr
        toneMap.set(prepared.toneMap)
        player.clearMediaItems()
        session = opened
        sessionExpired = false
        ready = false
        if (!foreground || closing) {
            stopSession()
            return
        }
        streamMeter.reset()
        mutableState.value = mutableState.value.copy(
            position = position, duration = opened.duration, ended = false,
            maxBitrate = prepared.maxBitrate, streamBitrate = opened.bitrate ?: 0, streamHeight = opened.height,
        )
        val item = MediaItem.Builder()
            .setMediaId(mutableState.value.item.id)
            .setMediaMetadata(metadata())
            .setUri(api.mediaUrl(opened.playlistUrl, source))
            .setMimeType(MimeTypes.APPLICATION_M3U8)
        val subtitle = if (opened.subtitleUrl != null && !opened.burnedSubtitle) api.subtitleFile(opened.subtitleUrl, source) else null
        if (!foreground || closing || disposing) { stopSession(); return }
        val dataSource = withContext(IO) { buffer.playbackSource(throughput) }
        if (!foreground || closing || disposing) { stopSession(); return }
        val mediaSource = DefaultMediaSourceFactory(dataSource)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))
            .createMediaSource(item.build())
        // HLS is an EVENT playlist and only contains the portion starting at session.start.
        // Always seek by opening a server session, not by seeking into unproduced HLS segments.
        player.setMediaSource(mediaSource, streamStartMs(position, opened.start))
        player.prepare()
        player.playWhenReady = !mutableState.value.paused
        if (subtitle != null) showSubtitles(opened.subtitleUrl!!, subtitle)
    }

    /**
     * Shows the session's subtitle over the picture. The server sends the cues written so far while it extracts the
     * track; such a file is fetched again until it is complete, as the web player does, or the subtitle would stop
     * where the first download ended (#94).
     */
    private fun showSubtitles(path: String, first: fr.plys.tv.data.SubtitleFile) {
        subtitles = parseSubtitles(first.vtt) ?: SubtitleCues.EMPTY
        subtitleJob = scope.launch {
            launch {
                var complete = first.complete
                while (!complete) {
                    delay(SUBTITLE_REFRESH_MS)
                    val file = try { api.subtitleFile(path, source) } catch (_: ClientException) { continue }
                    // A file cut while it is written keeps the cues already shown.
                    parseSubtitles(file.vtt)?.takeIf { it.size >= subtitles.size || file.complete }?.let { subtitles = it }
                    complete = file.complete
                }
            }
            while (true) {
                val now = subtitles.at(streamPositionUs())
                if (now != mutableCues.value) mutableCues.value = now
                delay(SUBTITLE_TICK_MS)
            }
        }
    }

    private fun parseSubtitles(vtt: String): SubtitleCues? =
        try { SubtitleCues.parse(vtt) } catch (_: RuntimeException) { null } catch (_: androidx.media3.common.ParserException) { null }

    private fun stopSubtitles() {
        subtitleJob?.cancel()
        subtitleJob = null
        subtitles = SubtitleCues.EMPTY
        mutableCues.value = emptyList()
    }

    /** The playback position in the period's clock, the one of the stream's segments and of the subtitle cues. */
    private fun streamPositionUs(): Long {
        val timeline = player.currentTimeline
        val offsetMs = if (timeline.isEmpty) 0L else timeline.getPeriod(player.currentPeriodIndex, period).positionInWindowMs
        return (player.currentPosition - offsetMs) * 1000
    }

    private fun updatePosition() {
        val current = session ?: return
        mutableState.value = mutableState.value.copy(
            position = sourcePosition(current.start, player.currentPosition, current.duration),
        )
    }

    private suspend fun report(ended: Boolean = false) {
        val current = mutableState.value
        if (session == null || current.duration <= 0 || (!ready && !ended)) return
        val position = if (ended) current.duration else mutableState.value.position
        val reportedSelection = selection
        if (position < 1 || (kotlin.math.abs(position - lastReported) < 1 && reportedSelection == lastReportedSelection)) return
        api.progress(current.item.id, position, current.duration, source, reportedSelection.takeIf { current.item.supportsResumeSelection })
        lastReported = position
        lastReportedSelection = reportedSelection
    }

    private suspend fun stopSession() {
        val current = session ?: return
        api.stop(current.id, source)
        session = null
    }

    private suspend fun attempt(notify: Boolean = false, action: suspend () -> Unit) {
        try {
            action()
        } catch (error: ClientException) {
            val message = application.errorMessage(error)
            mutableState.value = mutableState.value.copy(loading = false, error = message)
            if (notify) Toast.makeText(application, message, Toast.LENGTH_LONG).show()
        }
    }

    fun dispose() {
        if (disposing) return
        disposing = true
        closing = true
        foreground = false
        if (!mutableState.value.loading && !mutableState.value.ended) updatePosition()
        player.pause()
        stopSubtitles()
        // Finish in-flight session creation before releasing it, even when Compose leaves this screen.
        scope.launch {
            try {
                operations.withLock {
                    cancelPreload()
                    attempt(notify = true) { report(ended = mutableState.value.ended) }
                    attempt(notify = true) { stopSession() }
                }
            } finally {
                mediaSession.release()
                player.release()
                refreshWatchNext()
                scope.cancel()
            }
        }
    }

    /** The launcher's Watch Next row follows the progress just saved. */
    private fun refreshWatchNext() {
        (application as? fr.plys.tv.PlysApplication)?.watchNext?.refresh()
    }
}

package fr.plys.mobile.cast

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "PlysCast"
/** How long the network is actively scanned after a search starts; discovery then goes on passively. */
private const val ACTIVE_SCAN_MS = 5_000L
private const val CONNECT_TIMEOUT_MS = 30_000L
private const val COMMAND_TIMEOUT_MS = 15_000L

/** A Google Cast device (Chromecast, Google TV, Android TV with Cast built in); [id] is its media route's. */
data class GoogleCastDevice(override val id: String, override val name: String) : Receiver

/** Launches Google's Default Media Receiver, which plays the HLS URL it is given. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider> = emptyList()
}

/**
 * Finds the Google Cast devices of the network and connects to the one picked. Selecting a device's media route makes
 * the Cast framework start a session on it; [ended] is called when the session of the device picked ends or cannot
 * start, [resumed] when a session left from a previous run is resumed. Without Google Play services, nothing is found.
 */
class GoogleCast(
    application: Application,
    private val scope: CoroutineScope,
    private val ended: () -> Unit,
    private val resumed: (GoogleCastDevice) -> Unit,
) {
    private val router = MediaRouter.getInstance(application)
    private var context: CastContext? = null
    private var selector: MediaRouteSelector? = null
    private val session = MutableStateFlow<CastSession?>(null)
    private val mutableDevices = MutableStateFlow<List<GoogleCastDevice>>(emptyList())
    val devices = mutableDevices.asStateFlow()
    private val mutableSearching = MutableStateFlow(false)
    val searching = mutableSearching.asStateFlow()
    private var scanJob: Job? = null
    /** The route of the device picked, until another receiver is picked. */
    private var wanted: String? = null
    /** The route of the connected session. */
    private var active: String? = null

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStarted(session: CastSession, sessionId: String) = connected(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) = failed("start failed, error $error")
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionEnded(session: CastSession, error: Int) {
            val was = active
            active = null
            this@GoogleCast.session.value = null
            // Switching devices ends the previous session: only the end of the one picked matters.
            if (wanted != null && wanted == was) failed("ended, error $error")
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connected(session)
        override fun onSessionResumeFailed(session: CastSession, error: Int) = failed("resume failed, error $error")
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    init {
        val executor = Executors.newSingleThreadExecutor()
        CastContext.getSharedInstance(application, executor).addOnCompleteListener(ContextCompat.getMainExecutor(application)) { task ->
            executor.shutdown()
            if (!task.isSuccessful) {
                Log.w(TAG, "Google Cast unavailable", task.exception)
                return@addOnCompleteListener
            }
            val cast = task.result
            context = cast
            selector = cast.mergedSelector?.also { router.addCallback(it, routes, 0) }
            cast.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
            cast.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::connected)
            refresh()
        }
    }

    /** Looks for devices actively for a few seconds, then passively until [stopSearch]. */
    fun search() {
        val selector = selector ?: return
        router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        mutableSearching.value = true
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(ACTIVE_SCAN_MS)
            router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            mutableSearching.value = false
        }
    }

    fun stopSearch() {
        val selector = selector ?: return
        scanJob?.cancel()
        mutableSearching.value = false
        router.addCallback(selector, routes, 0)
    }

    fun connect(device: GoogleCastDevice) {
        wanted = device.id
        val route = router.routes.firstOrNull { it.id == device.id }
        if (route == null) failed("${device.name} is gone") else router.selectRoute(route)
    }

    /** Stops the receiver and ends the session, for another receiver or the phone. */
    fun disconnect() {
        wanted = null
        context?.sessionManager?.endCurrentSession(true)
    }

    fun transport(device: GoogleCastDevice): CastTransport = GoogleCastTransport(device.name, session)

    private fun connected(session: CastSession) {
        val route = router.selectedRoute
        active = route.id
        this.session.value = session
        if (wanted == null) {
            wanted = route.id
            resumed(GoogleCastDevice(route.id, session.castDevice?.friendlyName ?: route.name))
        }
    }

    private fun failed(why: String) {
        Log.i(TAG, "Google Cast session $why")
        session.value = null
        if (wanted == null) return
        wanted = null
        ended()
    }

    private fun refresh() {
        val selector = selector ?: return
        mutableDevices.value = router.routes
            .filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }
            .map { GoogleCastDevice(it.id, it.name) }
    }
}

/** Plays through the Default Media Receiver of the connected Cast session; commands wait for it to connect. */
private class GoogleCastTransport(
    override val deviceName: String,
    private val session: MutableStateFlow<CastSession?>,
) : CastTransport {
    // The Default Media Receiver fails on 5.1 AAC (detailed error 100), so the server downmixes to stereo.
    override val maxAudioChannels = 2

    private var contentId: String? = null
    private var client: RemoteMediaClient? = null
    private val errors = object : RemoteMediaClient.Callback() {
        override fun onMediaError(error: MediaError) {
            Log.w(TAG, "Receiver error on $deviceName: detailed code ${error.detailedErrorCode}, reason ${error.reason}")
        }
    }

    override suspend fun start(url: String, title: String) {
        val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { session.first { it?.isConnected == true } }
            ?.remoteMediaClient ?: throw IOException("$deviceName did not connect")
        if (client !== connected) {
            client?.unregisterCallback(errors)
            connected.registerCallback(errors)
            client = connected
        }
        val id = UUID.randomUUID().toString()
        val media = MediaInfo.Builder(id)
            .setContentUrl(url)
            .setContentType("application/x-mpegURL")
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            // Plys segments are fragmented MP4; without these, the receiver expects MPEG-TS.
            .setHlsSegmentFormat(HlsSegmentFormat.FMP4)
            .setHlsVideoSegmentFormat(HlsVideoSegmentFormat.FMP4)
            .setMetadata(MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, title) })
            .build()
        contentId = id
        connected.load(MediaLoadRequestData.Builder().setMediaInfo(media).setAutoplay(true).build()).checked()
    }

    override suspend fun play() = ownedClient().play().checked()

    override suspend fun pause() = ownedClient().pause().checked()

    override suspend fun stop() {
        val client = connectedClient() ?: return
        if (ownsMedia(client) && client.playerState != MediaStatus.PLAYER_STATE_IDLE) client.stop().checked()
    }

    override suspend fun status(): TransportStatus {
        val client = connectedClient() ?: throw IOException("$deviceName disconnected")
        // Another sender may have replaced the video: for this one, the playback has stopped.
        if (!ownsMedia(client)) return TransportStatus("STOPPED", null, null)
        val state = when (client.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> "PLAYING"
            MediaStatus.PLAYER_STATE_PAUSED -> "PAUSED_PLAYBACK"
            MediaStatus.PLAYER_STATE_IDLE -> if (client.idleReason == MediaStatus.IDLE_REASON_ERROR) "ERROR" else "STOPPED"
            else -> "BUFFERING"
        }
        return TransportStatus(state, client.approximateStreamPosition / 1000.0, null)
    }

    private fun connectedClient(): RemoteMediaClient? = session.value?.takeIf { it.isConnected }?.remoteMediaClient

    private fun ownsMedia(client: RemoteMediaClient): Boolean = contentId != null && client.mediaInfo?.contentId == contentId

    private fun ownedClient(): RemoteMediaClient =
        connectedClient()?.takeIf(::ownsMedia) ?: throw IOException("$deviceName no longer plays this video")
}

private suspend fun PendingResult<RemoteMediaClient.MediaChannelResult>.checked() {
    val completed = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            setResultCallback { result ->
                if (result.status.isSuccess) continuation.resume(Unit)
                else continuation.resumeWithException(IOException("Google Cast status ${result.status.statusCode}"))
            }
        }
    }
    if (completed == null) throw IOException("Google Cast command timed out")
}

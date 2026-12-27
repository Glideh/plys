package fr.plys.mobile.cast

import android.app.Application
import android.net.wifi.WifiManager
import android.util.Log
import fr.plys.mobile.data.USER_AGENT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** How long renderers have to answer a search; they wait up to MX seconds before answering. */
private const val SEARCH_MS = 3_500L
private const val SEARCH_WAIT_SECONDS = 2

/** A device videos can be sent to: a DLNA [Renderer] or a [GoogleCastDevice]. */
sealed interface Receiver {
    val id: String
    val name: String
}

/**
 * The receivers to list: those found and the one picked, even when it no longer answers; Google Cast devices first,
 * then by name.
 */
fun receiverList(found: List<Receiver>, target: Receiver?): List<Receiver> =
    (listOfNotNull(target) + found).distinctBy { it.id }
        .sortedWith(compareBy<Receiver> { it !is GoogleCastDevice }.thenBy { it.name.lowercase() })

/**
 * The device playback goes to. [target] is null while videos play on the phone; once a receiver is picked, every
 * playback started in the app is sent to it until the phone is picked again. The choice lasts while the app runs.
 */
class CastManager(private val application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).writeTimeout(5, TimeUnit.SECONDS)
        .build()
    private val mutableTarget = MutableStateFlow<Receiver?>(null)
    val target = mutableTarget.asStateFlow()
    private val renderers = MutableStateFlow<List<Renderer>>(emptyList())
    private val google = GoogleCast(application, scope,
        // The Google Cast session ended on the device or could not start: videos play on the phone again.
        ended = { if (mutableTarget.value is GoogleCastDevice) mutableTarget.value = null },
        resumed = { device -> if (mutableTarget.value == null) mutableTarget.value = device })
    val devices: StateFlow<List<Receiver>> = combine(renderers, google.devices, mutableTarget) { dlna, cast, target ->
        receiverList(dlna + cast, target)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val dlnaSearching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = combine(dlnaSearching, google.searching) { dlna, cast -> dlna || cast }
        .stateIn(scope, SharingStarted.Eagerly, false)
    private var searchJob: Job? = null
    private var searches = 0

    fun select(receiver: Receiver?) {
        val previous = mutableTarget.value
        if (previous?.id == receiver?.id) return
        mutableTarget.value = receiver
        when {
            receiver is GoogleCastDevice -> google.connect(receiver)
            previous is GoogleCastDevice -> google.disconnect()
        }
    }

    /** Searches the local network again; the devices found are listed as they answer. */
    fun search() {
        google.search()
        searchJob?.cancel()
        renderers.value = emptyList()
        dlnaSearching.value = true
        val search = ++searches
        searchJob = scope.launch {
            try {
                discover { found ->
                    if (search != searches) return@discover
                    renderers.value = renderers.value.filterNot { it.id == found.id } + found
                }
            } finally {
                // A search cancelled by a newer one leaves the newer one's state alone.
                if (search == searches) dlnaSearching.value = false
            }
        }
    }

    /** Ends the continuous discovery of Google Cast devices once the list is closed. */
    fun stopSearch() = google.stopSearch()

    fun transport(receiver: Receiver): CastTransport = when (receiver) {
        is Renderer -> AvTransport(receiver, http)
        is GoogleCastDevice -> google.transport(receiver) {
            mutableTarget.value = receiver
            google.connect(receiver)
        }
    }

    private suspend fun discover(found: (Renderer) -> Unit) {
        val locations = withContext(Dispatchers.IO) { searchLocations() }
        coroutineScope {
            locations.map { location ->
                async(Dispatchers.IO) {
                    try {
                        http.newCall(Request.Builder().url(location).header("User-Agent", USER_AGENT).build()).execute().use { response ->
                            if (response.isSuccessful) parseRenderer(response.body?.string().orEmpty(), location) else null
                        }
                    } catch (error: IOException) {
                        Log.i("PlysCast", "No description at $location (${error.javaClass.simpleName})")
                        null
                    }?.takeIf { playsVideo(it) }?.let { renderer -> withContext(Dispatchers.Main) { found(renderer) } }
                }
            }.awaitAll()
        }
    }

    /** False only for a renderer that announces its formats without any video; one that does not tell is kept. */
    private suspend fun playsVideo(renderer: Renderer): Boolean {
        val service = renderer.connectionManager ?: return true
        return try {
            !audioOnly(http.soapCall(service.controlUrl, service.type, "GetProtocolInfo", emptyList())["Sink"])
        } catch (error: IOException) {
            Log.i("PlysCast", "No formats from ${renderer.name} (${error.javaClass.simpleName})")
            true
        }
    }

    /**
     * Sends the SSDP search twice, since UDP may lose it, and collects the description URLs of the answers. Wi-Fi
     * drivers may drop multicast traffic to save power: the lock keeps it while searching.
     */
    private fun searchLocations(): Set<String> {
        val wifi = application.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("plys-cast")?.apply { setReferenceCounted(false) }
        val locations = linkedSetOf<String>()
        try {
            lock?.acquire()
            MulticastSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(null)
                socket.timeToLive = 4
                val message = ssdpSearch(maxWaitSeconds = SEARCH_WAIT_SECONDS).toByteArray(Charsets.US_ASCII)
                val group = InetAddress.getByName(SSDP_ADDRESS)
                repeat(2) { socket.send(DatagramPacket(message, message.size, group, SSDP_PORT)) }
                val deadline = System.currentTimeMillis() + SEARCH_MS
                val buffer = ByteArray(4096)
                while (true) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    socket.soTimeout = left.toInt()
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    ssdpLocation(String(packet.data, 0, packet.length, Charsets.UTF_8))?.let(locations::add)
                }
            }
        } catch (error: IOException) {
            Log.w("PlysCast", "The network search failed (${error.javaClass.simpleName})")
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
        return locations
    }
}

/** What a renderer reports about its playback. */
data class TransportStatus(val state: String, val position: Double?, val duration: Double?)

interface CastTransport {
    val deviceName: String
    /** Most audio channels the device decodes, 0 when the server may send any. */
    val maxAudioChannels: Int get() = 0
    /** Container the device reads, empty for the server's default, HLS with fragmented MP4 segments. */
    val segmentFormat: String get() = ""
    suspend fun start(url: String, title: String)
    suspend fun play()
    suspend fun pause()
    suspend fun stop()
    suspend fun status(): TransportStatus
}

/** The AVTransport service of a renderer: what to play, play, pause, stop, and where it is. */
class AvTransport(private val renderer: Renderer, private val http: OkHttpClient) : CastTransport {
    override val deviceName get() = renderer.name
    // Renderers such as Samsung TVs do not play HLS: they get these segments as one continuous stream.
    override val segmentFormat get() = "mpegts"
    // Nothing tells whether a renderer decodes 5.1 AAC, and many TVs do not: stereo plays everywhere.
    override val maxAudioChannels get() = 2

    override suspend fun start(url: String, title: String) {
        call("SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to didlLite(title, url)))
        play()
    }

    override suspend fun play() { call("Play", listOf("InstanceID" to "0", "Speed" to "1")) }

    override suspend fun pause() { call("Pause", listOf("InstanceID" to "0")) }

    override suspend fun stop() { call("Stop", listOf("InstanceID" to "0")) }

    override suspend fun status(): TransportStatus {
        val transport = call("GetTransportInfo", listOf("InstanceID" to "0"))
        val position = call("GetPositionInfo", listOf("InstanceID" to "0"))
        return TransportStatus(
            transport["CurrentTransportState"].orEmpty(),
            upnpSeconds(position["RelTime"]), upnpSeconds(position["TrackDuration"])?.takeIf { it > 0 },
        )
    }

    private suspend fun call(action: String, arguments: List<Pair<String, String>>): Map<String, String> =
        http.soapCall(renderer.avTransportUrl, renderer.avTransportType, action, arguments)
}

/** Calls an action of a UPnP service; a fault or an unreadable answer throws. */
private suspend fun OkHttpClient.soapCall(
    url: String, serviceType: String, action: String, arguments: List<Pair<String, String>>,
): Map<String, String> = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(url)
        .header("User-Agent", USER_AGENT)
        .header("SOAPAction", "\"$serviceType#$action\"")
        .post(soapEnvelope(serviceType, action, arguments).toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
        .build()
    // A fault comes with a 500 status and its description in the body.
    newCall(request).execute().use { response -> soapResult(response.body?.string().orEmpty()) }
}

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
import kotlinx.coroutines.flow.asStateFlow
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

/**
 * The device playback goes to. [target] is null while videos play on the phone; once a renderer is picked, every
 * playback started in the app is sent to it until the phone is picked again. The choice lasts while the app runs.
 */
class CastManager(private val application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).writeTimeout(5, TimeUnit.SECONDS)
        .build()
    private val mutableTarget = MutableStateFlow<Renderer?>(null)
    val target = mutableTarget.asStateFlow()
    private val mutableDevices = MutableStateFlow<List<Renderer>>(emptyList())
    val devices = mutableDevices.asStateFlow()
    private val mutableSearching = MutableStateFlow(false)
    val searching = mutableSearching.asStateFlow()
    private var searchJob: Job? = null
    private var searches = 0

    fun select(renderer: Renderer?) {
        mutableTarget.value = renderer
    }

    /** Searches the local network again; the devices found are listed as they answer. */
    fun search() {
        searchJob?.cancel()
        mutableDevices.value = listOfNotNull(mutableTarget.value)
        mutableSearching.value = true
        val search = ++searches
        searchJob = scope.launch {
            try {
                discover { found ->
                    if (search != searches) return@discover
                    val others = mutableDevices.value.filterNot { it.id == found.id }
                    mutableDevices.value = (others + found).sortedBy { it.name.lowercase() }
                }
            } finally {
                // A search cancelled by a newer one leaves the newer one's state alone.
                if (search == searches) mutableSearching.value = false
            }
        }
    }

    fun transport(renderer: Renderer) = AvTransport(renderer, http)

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
                    }?.let { renderer -> withContext(Dispatchers.Main) { found(renderer) } }
                }
            }.awaitAll()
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

/** The AVTransport service of a renderer: what to play, play, pause, stop, and where it is. */
class AvTransport(val renderer: Renderer, private val http: OkHttpClient) {
    suspend fun load(url: String, title: String) {
        call("SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to didlLite(title, url)))
    }

    suspend fun play() { call("Play", listOf("InstanceID" to "0", "Speed" to "1")) }

    suspend fun pause() { call("Pause", listOf("InstanceID" to "0")) }

    suspend fun stop() { call("Stop", listOf("InstanceID" to "0")) }

    suspend fun status(): TransportStatus {
        val transport = call("GetTransportInfo", listOf("InstanceID" to "0"))
        val position = call("GetPositionInfo", listOf("InstanceID" to "0"))
        return TransportStatus(
            transport["CurrentTransportState"].orEmpty(),
            upnpSeconds(position["RelTime"]), upnpSeconds(position["TrackDuration"])?.takeIf { it > 0 },
        )
    }

    private suspend fun call(action: String, arguments: List<Pair<String, String>>): Map<String, String> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(renderer.avTransportUrl)
            .header("User-Agent", USER_AGENT)
            .header("SOAPAction", "\"${renderer.avTransportType}#$action\"")
            .post(soapEnvelope(renderer.avTransportType, action, arguments).toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        // A fault comes with a 500 status and its description in the body.
        http.newCall(request).execute().use { response -> soapResult(response.body?.string().orEmpty()) }
    }
}

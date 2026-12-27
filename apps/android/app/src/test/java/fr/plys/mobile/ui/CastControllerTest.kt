package fr.plys.mobile.ui

import fr.plys.mobile.cast.CastTransport
import fr.plys.mobile.cast.TransportStatus
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.PlayTarget
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.SessionStore
import fr.plys.mobile.data.StoredSession
import fr.plys.mobile.data.Version
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CastControllerTest {
    private val json = Json { encodeDefaults = true }
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val server = MockWebServer()
    private val calls = CopyOnWriteArrayList<String>()
    private val transport = FakeTransport()
    @Volatile private var knowsNewCaps = true
    private val api = PlysApi(object : SessionStore {
        override fun read(): StoredSession? = null
        override fun save(session: StoredSession) {}
        override fun clear() {}
        override fun server() = ""
    })
    private val second = episode("e2", next = PlayTarget("e3"))
    private val first = episode("e1", next = PlayTarget("e2"))

    private fun episode(id: String, next: PlayTarget?) = ItemDetail(id, "episode", id,
        versions = listOf(Version("v-$id", "1080p", durationSeconds = 600.0)), children = emptyList(), next = next)

    private class FakeTransport : CastTransport {
        override val deviceName = "TV"
        override var segmentFormat = ""
        override var maxAudioChannels = 0
        @Volatile var status = TransportStatus("PLAYING", 0.0, null)
        @Volatile var gate: CompletableDeferred<Unit>? = null
        val started = CopyOnWriteArrayList<String>()
        override suspend fun start(url: String, title: String) { started += url; gate?.await() }
        override suspend fun play() {}
        override suspend fun pause() {}
        override suspend fun stop() {}
        override suspend fun status() = status
    }

    private val platform = object : CastPlatform {
        override fun text(id: Int, vararg arguments: Any) = "text"
        override fun errorText(error: ClientException) = error.failure.name
        override fun notify(message: String) {}
        override fun elapsedMs() = System.nanoTime() / 1_000_000
    }

    @Before
    fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().removePrefix("/api/v1/")
                val body = request.body.readUtf8()
                calls += "${request.method} $path $body"
                fun reply(text: String, code: Int = 200) =
                    MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(text)
                return when {
                    path.startsWith("auth/login") -> reply("""{"accessToken":"a","refreshToken":"r","user":{"id":"u","username":"viewer","locale":"fr","autoplayNext":true},"expiresAt":"2030-01-01T00:00:00Z","tokenType":"Bearer"}""")
                    path == "items/e2" -> reply(json.encodeToString(second)).setHeadersDelay(400, TimeUnit.MILLISECONDS)
                    path == "playback/sessions" && !knowsNewCaps && ("segmentFormat" in body || "maxAudioChannels" in body) ->
                        reply("""{"error":{"code":"bad_request","message":"unknown field"}}""", 400)
                    path == "playback/sessions" && "segmentFormat" in body ->
                        reply("""{"id":"s","playlistUrl":"/api/v1/stream/s/index.m3u8","streamUrl":"/api/v1/stream/s/stream.ts","start":0,"duration":600}""", 201)
                    path == "playback/sessions" -> reply("""{"id":"s","playlistUrl":"/api/v1/stream/s/index.m3u8","start":0,"duration":600}""", 201)
                    request.method == "PUT" || request.method == "DELETE" -> MockResponse().setResponseCode(204)
                    else -> reply("""{"needsSetup":false}""")
                }
            }
        }
        server.start()
        runBlocking { api.login(server.url("/").toString(), "viewer", "password") }
    }

    @After
    fun teardown() {
        server.shutdown()
        main.close()
    }

    private fun controller() = CastController(platform, api, transport, first, 0.0, dispatcher = main)

    private fun sessions() = calls.filter { it.startsWith("POST playback/sessions") }

    private suspend fun until(condition: () -> Boolean) = withTimeout(8_000) { while (!condition()) delay(10) }

    @Test
    fun `next pressed while the next episode starts by itself does not mark it watched`() = runBlocking {
        val controller = controller()
        withContext(main) { controller.start() }
        transport.status = TransportStatus("PLAYING", 595.0, null)
        until { controller.state.value.position == 595.0 }
        transport.status = TransportStatus("STOPPED", null, null)
        until { calls.any { it.startsWith("GET items/e2") } }
        transport.status = TransportStatus("PLAYING", 0.0, null)
        withContext(main) { controller.next() }
        until { transport.started.size >= 2 }
        delay(800)
        assertEquals(1, sessions().count { "v-e2" in it })
        assertTrue(calls.any { it.startsWith("PUT items/e1/progress") })
        assertEquals(emptyList<String>(), calls.filter { it.startsWith("PUT items/e2/progress") })
        withContext(main) { controller.close() }
    }

    @Test
    fun `a seek still waiting is dropped when moving to the next episode`() = runBlocking {
        val controller = controller()
        withContext(main) { controller.start() }
        until { !controller.state.value.loading }
        withContext(main) { controller.seek(120.0); controller.next(); controller.seekTo(300.0) }
        until { transport.started.size >= 2 }
        delay(900)
        assertEquals(2, sessions().size)
        assertEquals("e2", controller.state.value.item.id)
        withContext(main) { controller.close() }
    }

    @Test
    fun `a renderer asking for MPEG-TS gets the continuous stream`() = runBlocking {
        transport.segmentFormat = "mpegts"
        val controller = controller()
        withContext(main) { controller.start() }
        until { transport.started.size == 1 }
        assertTrue(transport.started.single().endsWith("/api/v1/stream/s/stream.ts"))
        withContext(main) { controller.close() }
    }

    @Test
    fun `an older server refusing the segment format and channel limit is asked again without them`() = runBlocking {
        knowsNewCaps = false
        transport.segmentFormat = "mpegts"
        transport.maxAudioChannels = 2
        val controller = controller()
        withContext(main) { controller.start() }
        until { transport.started.size == 1 }
        assertTrue(transport.started.single().endsWith("/index.m3u8"))
        assertEquals(listOf(true, false), sessions().map { "\"segmentFormat\":\"mpegts\"" in it })
        withContext(main) { controller.close() }
    }

    @Test
    fun `leaving does not wait for a device that is still connecting`() = runBlocking {
        transport.gate = CompletableDeferred()
        val controller = controller()
        withContext(main) { controller.start() }
        until { transport.started.size == 1 }
        val closed = CompletableDeferred<Unit>()
        withContext(main) { controller.close { closed.complete(Unit) } }
        withTimeout(2_000) { closed.await() }
        assertTrue(calls.any { it.startsWith("DELETE playback/sessions/s") })
    }
}

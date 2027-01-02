package fr.plys.tv.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import androidx.paging.PagingSource
import fr.plys.tv.ui.choiceValue
import fr.plys.tv.ui.withChoice
import fr.plys.tv.ui.withFilterSelection
import fr.plys.tv.ui.audioClientCaps
import fr.plys.tv.ui.VideoDecoding
import fr.plys.tv.ui.videoClientCaps
import fr.plys.tv.ui.supportsLocalHdrToSdr
import fr.plys.tv.ui.isDecoderFailure
import fr.plys.tv.ui.toneMapRequest
import fr.plys.tv.ui.canRequestToneMap
import fr.plys.tv.ui.checkedToneMapAdapter
import fr.plys.tv.ui.shouldUseLocalHdr
import fr.plys.tv.ui.ToneMapRequest
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import android.media.MediaFormat
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int

class PlysApiTest {
    private lateinit var server: MockWebServer
    private val store = MemoryStore()
    private lateinit var api: PlysApi
    private val session = """{"accessToken":"access-1","refreshToken":"refresh-1","user":{"id":"u","username":"viewer","locale":"fr"},"expiresAt":"2030-01-01T00:00:00Z","tokenType":"Bearer"}"""

    @Before fun setup() {
        server = MockWebServer()
        server.start()
        api = PlysApi(store)
    }

    @After fun teardown() { server.shutdown() }

    private fun json(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))
    }

    private suspend fun login() {
        json("""{"needsSetup":false}""")
        json(session)
        api.login(server.url("/").toString(), "viewer", "password")
        server.takeRequest()
        val request = server.takeRequest()
        assertEquals("/api/v1/auth/login", request.path)
        assertTrue(request.body.readUtf8().contains("\"tokenDelivery\":\"body\""))
        assertNull(request.getHeader("Authorization"))
    }

    @Test fun `normalizes server roots and rejects unsafe addresses`() {
        assertEquals("https://example.test/", serverUrl(" https://example.test/api/v1/ ").toString())
        assertEquals("http://192.168.1.2:8096/", serverUrl("http://192.168.1.2:8096").toString())
        listOf("file:///tmp/video", "https://user:password@example.test", "https://example.test?q=1",
            "https://example.test/#fragment", "https://example.test/unsupported-prefix").forEach {
            assertEquals(Failure.URL, assertThrows(ClientException::class.java) { serverUrl(it) }.failure)
        }
    }

    @Test fun `login persists only server and refresh token`() = runBlocking {
        login()
        assertTrue(api.signedIn)
        assertEquals(StoredSession(server.url("/").toString(), "refresh-1"), store.value)
    }

    @Test fun `signing out succeeds on the device when the server cannot be told`() = runBlocking {
        for (response in listOf(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST), MockResponse().setResponseCode(500))) {
            login()
            server.enqueue(response)
            api.logout()
            assertEquals("/api/v1/auth/logout", server.takeRequest().path)
            assertFalse(api.signedIn)
            assertNull(store.value)
        }
    }

    @Test fun `signing out does not wait for a server that never answers`() = runBlocking {
        api = PlysApi(store, logoutTimeoutMillis = 300)
        login()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        withTimeout(5_000) { api.logout() }
        assertFalse(api.signedIn)
        assertNull(store.value)
        assertEquals("/api/v1/auth/logout", server.takeRequest().path)
    }

    private fun session(id: String, name: String, token: String, avatar: String? = null) =
        """{"accessToken":"access-$token","refreshToken":"refresh-$token","user":{"id":"$id","username":"$id","displayName":"$name","locale":"fr"${
            avatar?.let { ""","avatarUpdatedAt":"$it"""" }.orEmpty()}}}"""

    /** Ana then Bob signed in on the same server, Bob in use. */
    private suspend fun loginTwice() {
        json("""{"needsSetup":false}""")
        json(session("ana", "Ana", "a1", avatar = "2026-12-01T10:00:00Z"))
        api.login(server.url("/").toString(), "ana", "password")
        json("""{"needsSetup":false}""")
        json(session("bob", "Bob", "b1"))
        api.login(server.url("/").toString(), "bob", "password")
        repeat(4) { server.takeRequest() }
    }

    private fun tokens() = store.accounts.sessions.map { it.refreshToken }

    @Test fun `accounts are listed with their avatar and the one in use`() = runBlocking {
        loginTwice()
        assertEquals(listOf("Ana", "Bob"), api.accounts.map { it.name })
        assertEquals(listOf(false, true), api.accounts.map { it.current })
        val avatar = api.accounts[0].avatarUrl!!.toHttpUrl()
        assertEquals("/api/v1/images/avatars/ana", avatar.encodedPath)
        assertEquals("2026-12-01T10:00:00Z", avatar.queryParameter("v"))
        assertNull(api.accounts[1].avatarUrl)
    }

    @Test fun `switching account keeps both sessions, each with its last token`() = runBlocking {
        loginTwice()
        json(session("ana", "Ana", "a2"))
        api.switchAccount(api.accounts[0])
        assertEquals("""{"refreshToken":"refresh-a1"}""", server.takeRequest().body.readUtf8())
        assertEquals(listOf("refresh-a2", "refresh-b1"), tokens())
        assertEquals(0, store.accounts.current)
        json("""{"continueWatching":[],"nextUp":[]}""")
        api.home()
        assertEquals("Bearer access-a2", server.takeRequest().getHeader("Authorization"))
        // The other account is opened at the next start only if it is the one in use.
        json(session("ana", "Ana", "a3"))
        assertTrue(PlysApi(store).restore())
        assertEquals("""{"refreshToken":"refresh-a2"}""", server.takeRequest().body.readUtf8())
        assertEquals(listOf("refresh-a3", "refresh-b1"), tokens())
    }

    @Test fun `the account in use stays open when another one cannot be`() = runBlocking {
        loginTwice()
        json("{}", 502)
        assertEquals(Failure.SERVER, assertThrows(ClientException::class.java) { runBlocking { api.switchAccount(api.accounts[0]) } }.failure)
        assertEquals(listOf("refresh-a1", "refresh-b1"), tokens())
        json("{}", 401)
        assertEquals(Failure.SESSION, assertThrows(ClientException::class.java) { runBlocking { api.switchAccount(api.accounts[0]) } }.failure)
        // The session of the other account is over: only it leaves the list.
        assertEquals(listOf("refresh-b1"), tokens())
        assertTrue(api.accounts.single().current)
        assertTrue(api.signedIn)
    }

    @Test fun `a failed sign-in to another server never receives the token in use`() = runBlocking {
        login()
        MockWebServer().use { other ->
            other.start()
            other.enqueue(MockResponse().setBody("""{"needsSetup":false}"""))
            other.enqueue(MockResponse().setResponseCode(401))
            val failed = assertThrows(ClientException::class.java) { runBlocking { api.login(other.url("/").toString(), "bob", "wrong") } }
            assertEquals(Failure.CREDENTIALS, failed.failure)
            json("""{"continueWatching":[],"nextUp":[]}""")
            api.home()
            assertEquals("Bearer access-1", server.takeRequest().getHeader("Authorization"))
            assertEquals(2, other.requestCount)
            assertEquals(StoredSession(server.url("/").toString(), "refresh-1"), store.value)
        }
    }

    @Test fun `signing out leaves the other accounts, without opening one`() = runBlocking {
        loginTwice()
        json("{}")
        api.logout()
        assertEquals("""{"refreshToken":"refresh-b1"}""", server.takeRequest().body.readUtf8())
        assertFalse(api.signedIn)
        assertEquals(listOf("refresh-a1"), tokens())
        assertFalse(PlysApi(store).restore())
        assertFalse(api.accounts.single().current)
    }

    @Test fun `signing out of another account leaves the one in use open`() = runBlocking {
        loginTwice()
        json("{}")
        api.logout(api.accounts[0])
        assertEquals("""{"refreshToken":"refresh-a1"}""", server.takeRequest().body.readUtf8())
        assertTrue(api.signedIn)
        assertEquals(listOf("refresh-b1"), tokens())
        assertTrue(api.accounts.single().current)
    }

    @Test fun `signing in again to an account replaces its session`() = runBlocking {
        loginTwice()
        json("""{"needsSetup":false}""")
        json(session("ana", "Ana", "a2"))
        api.login(server.url("/").toString(), "ana", "password")
        assertEquals(listOf("refresh-a2", "refresh-b1"), tokens())
        assertEquals(listOf(true, false), api.accounts.map { it.current })
    }

    @Test fun `a session saved without its user becomes an account`() = runBlocking {
        store.value = StoredSession(server.url("/").toString(), "refresh-a1")
        json(session("ana", "Ana", "a2"))
        assertTrue(api.restore())
        assertEquals("Ana", api.accounts.single().name)
        assertEquals("ana", store.accounts.sessions.single().user?.id)
    }

    @Test fun `a TMDB saga is listed by release with the preferred metadata language and normalized sources`() = runBlocking {
        login()
        json("""{"id":"local","name":"Local"}""")
        json("""{"items":[
            {"id":"a","kind":"movie","title":"Local movie","sources":[{"serverId":"local","serverUrl":"https://advertised.test","itemId":"a"}]},
            {"id":"b","kind":"movie","title":"Remote movie","sources":[{"serverId":"peer","serverUrl":"https://peer.test","itemId":"b"}]}
        ],"total":2,"offset":0,"limit":100,"unavailableServers":1,"unavailableServerNames":["Offline"]}""")

        val cards = api.tmdbCollection(8091, "fr-FR")
        assertEquals("/api/v1/server", server.takeRequest().path)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/api/v1/kinds/movies/items", url.encodedPath)
        assertEquals("release", url.queryParameter("sort"))
        assertEquals("fr-FR", url.queryParameter("preferMetadataLanguage"))
        assertEquals("""{"tmdbCollections":[8091]}""", url.queryParameter("filters"))
        assertNull(cards[0].sources.first().serverUrl)
        assertEquals("https://peer.test", cards[1].sources.first().serverUrl)
    }

    @Test fun `a reversed sort is asked only when set`() = runBlocking<Unit> {
        login()
        json("""{"id":"local","name":"Local"}""")
        json("""{"items":[],"total":0,"offset":0,"limit":40}""")
        json("""{"items":[],"total":0,"offset":0,"limit":40}""")

        api.catalog(CatalogQuery(CatalogKind.MOVIES, sort = "duration", reverse = true))
        server.takeRequest()
        val reversed = server.takeRequest().requestUrl!!
        assertEquals("duration", reversed.queryParameter("sort"))
        assertEquals("true", reversed.queryParameter("reverse"))
        api.catalog(CatalogQuery(CatalogKind.MOVIES, sort = "duration"))
        assertNull(server.takeRequest().requestUrl!!.queryParameter("reverse"))
    }

    @Test fun `phone sign-in polls until approved, then keeps the session`() = runBlocking {
        json("""{"needsSetup":false}""")
        json("""{"deviceCode":"secret","userCode":"BCDF-GHJK","verificationUrl":"","expiresAt":"2030-01-01T00:00:00Z","interval":5}""", 201)
        val login = api.startDeviceLogin(server.url("/").toString())
        server.takeRequest()
        val start = server.takeRequest()
        assertEquals("/api/v1/auth/device", start.path)
        assertNull(start.getHeader("Authorization"))
        // Without a public URL the phone is sent to the address the TV uses.
        assertEquals(server.url("/link?code=BCDF-GHJK").toString(), login.verificationUrl)
        assertEquals(server.url("/link").toString(), login.manualUrl)
        assertEquals(5_000L, login.intervalMillis)

        json("""{"error":{"code":"authorization_pending","message":"waiting"}}""", 409)
        assertFalse(api.pollDeviceLogin(login))
        assertFalse(api.signedIn)
        json(session)
        assertTrue(api.pollDeviceLogin(login))
        val poll = List(2) { server.takeRequest() }.last()
        assertEquals("/api/v1/auth/device/token", poll.path)
        assertEquals("""{"deviceCode":"secret"}""", poll.body.readUtf8())
        assertTrue(api.signedIn)
        assertEquals(StoredSession(server.url("/").toString(), "refresh-1"), store.value)
    }

    @Test fun `phone sign-in uses the public URL and ends when the server forgets the request`() = runBlocking {
        json("""{"needsSetup":false}""")
        json("""{"deviceCode":"secret","userCode":"BCDF-GHJK","verificationUrl":"https://plys.example/link?code=BCDF-GHJK","expiresAt":"2030-01-01T00:00:00Z","interval":5}""", 201)
        val login = api.startDeviceLogin(server.url("/").toString())
        assertEquals("https://plys.example/link?code=BCDF-GHJK", login.verificationUrl)
        assertEquals("https://plys.example/link", login.manualUrl)
        json("""{"error":{"code":"device_login_invalid","message":"expired"}}""", 404)
        assertEquals(Failure.DEVICE_LOGIN, assertThrows(ClientException::class.java) { runBlocking { api.pollDeviceLogin(login) } }.failure)
        assertFalse(api.signedIn)
        assertNull(store.value)
    }

    @Test fun `auto next preference is read from the session and saved on the server`() = runBlocking {
        login()
        assertFalse(api.autoplayNext)
        json("""{"id":"u","username":"viewer","locale":"fr","autoplayNext":true}""")
        assertTrue(api.setAutoplayNext(true))
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/me", request.path)
        assertEquals("""{"autoplayNext":true}""", request.body.readUtf8())
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
        assertTrue(api.autoplayNext)
    }

    @Test fun `learnt track rules apply at once and are merged on the server`() = runBlocking {
        login()
        json("""{"id":"u","username":"viewer","locale":"fr","trackPreferences":{"audio":{"en":"original","ja":"fr"},"subtitles":{}}}""")
        api.learnTrackRules(TrackRulesPatch(audio = mapOf("en" to "original")))
        assertEquals(TrackPreferences(audio = mapOf("en" to "original")), api.trackPreferences)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/me", request.path)
        assertEquals("""{"trackPreferences":{"audio":{"en":"original"},"subtitles":{}}}""", request.body.readUtf8())
        // The server's answer holds the rules learnt on other devices too.
        withTimeout(5_000) { while (api.trackPreferences.audio.size < 2) delay(10) }
        assertEquals(mapOf("en" to "original", "ja" to "fr"), api.trackPreferences.audio)
    }

    @Test fun `first run requires setup in web client`() = runBlocking {
        json("""{"needsSetup":true}""")
        try {
            api.login(server.url("/").toString(), "viewer", "password")
            fail("Expected setup error")
        } catch (error: ClientException) {
            assertEquals(Failure.SETUP, error.failure)
        }
        assertEquals(1, server.requestCount)
        assertNull(store.value)
    }

    @Test fun `a server that never answers fails quickly instead of waiting for every timeout`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val silent = PlysApi(store, probeTimeoutMillis = 300)
        val started = System.nanoTime()
        val error = assertThrows(ClientException::class.java) {
            runBlocking { silent.login(server.url("/").toString(), "viewer", "password") }
        }
        assertEquals(Failure.NETWORK, error.failure)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
        assertNull(store.value)
    }

    @Test fun `an address that does not answer like Plys is reported as such`() = runBlocking {
        listOf(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>Welcome</html>"),
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("{}"),
            MockResponse().setResponseCode(404).setBody("Not found"),
            MockResponse().setResponseCode(301).setHeader("Location", "https://elsewhere.test/"),
        ).forEach { response ->
            server.enqueue(response)
            val error = assertThrows(ClientException::class.java) {
                runBlocking { api.startDeviceLogin(server.url("/").toString()) }
            }
            assertEquals(Failure.NOT_PLYS, error.failure)
        }
        server.enqueue(MockResponse().setResponseCode(502))
        val error = assertThrows(ClientException::class.java) {
            runBlocking { api.login(server.url("/").toString(), "viewer", "password") }
        }
        assertEquals(Failure.NETWORK, error.failure)
        assertNull(store.value)
    }

    @Test fun `concurrent requests rotate only once and retry with new access token`() = runBlocking {
        login()
        json("""{"code":"expired"}""", 401)
        json(session.replace("access-1", "access-2").replace("refresh-1", "refresh-2"))
        json("""{"items":[]}""")
        json("""{"items":[]}""")
        listOf(async { api.libraries() }, async { api.libraries() }).awaitAll()
        val requests = List(4) { server.takeRequest() }
        assertEquals(1, requests.count { it.path == "/api/v1/auth/refresh" })
        assertEquals("Bearer access-1", requests.first().getHeader("Authorization"))
        assertNull(requests[1].getHeader("Authorization"))
        assertEquals("""{"refreshToken":"refresh-1"}""", requests[1].body.readUtf8())
        requests.takeLast(2).forEach { assertEquals("Bearer access-2", it.getHeader("Authorization")) }
        assertEquals("refresh-2", store.value?.refreshToken)
    }

    @Test fun `rejected refresh clears session`() = runBlocking {
        store.value = StoredSession(server.url("/").toString(), "expired")
        json("""{"code":"invalid_refresh_token"}""", 401)
        try {
            api.restore()
            fail("Expected session error")
        } catch (error: ClientException) {
            assertEquals(Failure.SESSION, error.failure)
        }
        assertFalse(api.signedIn)
        assertNull(store.value)
    }

    @Test fun `network failure does not discard stored refresh token or retry rotation`() = runBlocking {
        store.value = StoredSession(server.url("/").toString(), "refresh-1")
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        try {
            api.restore()
            fail("Expected network error")
        } catch (error: ClientException) {
            assertEquals(Failure.NETWORK, error.failure)
        }
        assertEquals("refresh-1", store.value?.refreshToken)
        assertEquals(1, server.requestCount)
    }

    @Test fun `storage failure does not retain an already rotated refresh token`() = runBlocking {
        store.value = StoredSession(server.url("/").toString(), "refresh-1")
        store.failWrites = true
        json(session.replace("refresh-1", "refresh-2"))
        try {
            api.restore()
            fail("Expected storage error")
        } catch (error: ClientException) {
            assertEquals(Failure.STORAGE, error.failure)
        }
        assertFalse(api.signedIn)
        assertNull(store.value)
    }

    @Test fun `catalog pagination and playback use API contracts`() = runBlocking {
        login()
        json("""{"items":[],"total":85,"offset":40,"limit":40}""")
        assertEquals(85, api.items("library", 40).total)
        assertEquals("/api/v1/libraries/library/items?sort=title&offset=40&limit=40", server.takeRequest().path)
        json("""{"items":[{"id":"new","kind":"movie","title":"New"}],"total":85,"offset":0,"limit":2}""")
        assertEquals("new", api.latest("library", 2).items.single().id)
        assertEquals("/api/v1/libraries/library/items?sort=added&limit=2", server.takeRequest().path)
        json("""{"id":"session","playlistUrl":"/api/v1/stream/session/index.m3u8","start":112,"duration":600}""", 201)
        val playback = api.start("version", 120.0, ClientCaps(listOf("h264"), listOf("aac")))
        assertEquals(112.0, playback.start, 0.0)
        val start = server.takeRequest()
        assertEquals("/api/v1/playback/sessions", start.path)
        // The server records the platform of the playback history from it.
        assertTrue(start.getHeader("User-Agent")!!.startsWith("Plys-TV/"))
        val body = start.body.readUtf8()
        assertTrue(body.contains("\"versionId\":\"version\""))
        assertTrue(body.contains("\"start\":120.0"))
        assertTrue(body.contains("\"maxHeight\":1080"))
        assertTrue(body.contains("\"externalSubtitleId\":null"))
        assertTrue(api.mediaUrl(playback.playlistUrl).endsWith("/api/v1/stream/session/index.m3u8"))
        assertEquals(Failure.RESPONSE, assertThrows(ClientException::class.java) {
            api.mediaUrl("https://other.example/stream")
        }.failure)
        json("""{"watched":false}""")
        api.progress("item", 125.0, 600.0)
        assertEquals("""{"positionSeconds":125.0,"durationSeconds":600.0,"selection":null}""", server.takeRequest().body.readUtf8())
        json("", 204)
        api.stop("session")
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test fun `expired playback session can be stopped`() = runBlocking {
        login()
        json("""{"code":"not_found"}""", 404)
        api.stop("expired")
    }

    @Test fun `unfinished playback decodes and saves its exact selection`() = runBlocking<Unit> {
        login()
        json("""{"id":"item","kind":"movie","title":"Film","directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[],"positionSeconds":125,"resumeSelection":{"versionId":"v","audioIndex":7,"subtitleIndex":null,"externalSubtitleId":"x"}}""")
        val item = api.item("item")
        server.takeRequest()
        val saved = PlaybackSelection("v", audioIndex = 7, externalSubtitleId = "x")
        assertEquals(saved, item.resumeSelection)
        json("""{"watched":false}""")
        api.progress("item", 125.0, 600.0, selection = saved)
        assertEquals(
            """{"positionSeconds":125.0,"durationSeconds":600.0,"selection":{"versionId":"v","audioIndex":7,"subtitleIndex":null,"externalSubtitleId":"x"}}""",
            server.takeRequest().body.readUtf8(),
        )
    }

    @Test fun `malformed catalog data is reported explicitly`() = runBlocking {
        login()
        json("""{"items":"wrong"}""")
        try {
            api.libraries()
            fail("Expected response error")
        } catch (error: ClientException) {
            assertEquals(Failure.RESPONSE, error.failure)
        }
    }

    @Test fun `title watchlist is read and removed on the user's server`() = runBlocking {
        login()
        json("""{"sources":[{"serverId":"peer","serverUrl":"https://peer.example.org","itemId":"copy"}],"inWatchlist":true}""")
        assertTrue(api.titleInWatchlist("movie", 348))
        assertEquals("/api/v1/kinds/movie/titles/348/sources", server.takeRequest().requestUrl?.encodedPath)
        server.enqueue(MockResponse().setResponseCode(204))
        api.removeTitleFromWatchlist("movie", 348)
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/kinds/movie/titles/348/watchlist", request.requestUrl?.encodedPath)
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
    }

    @Test fun `the signed-in server is named and asked once`() = runBlocking {
        login()
        json("""{"id":"local","name":"Home","version":"1.1.0"}""")
        assertEquals(ServerRef("local", "Home"), api.localSource())
        assertEquals(ServerRef("local", "Home"), api.localSource())
        assertEquals("/api/v1/server", server.takeRequest().path)
        assertNull(server.takeRequest(50, java.util.concurrent.TimeUnit.MILLISECONDS))
    }

    @Test fun `title copies are listed by the user's server`() = runBlocking {
        login()
        json("""{"sources":[{"serverId":"origin","serverName":"Home","itemId":"film"},{"serverId":"peer","serverName":"Peer","serverUrl":"https://peer.example.org","itemId":"copy"}],"inWatchlist":false}""")
        val title = api.titleSources("movie", 348)
        assertEquals(listOf("film", "copy"), title.sources.map { it.itemId })
        assertNull(title.sources.first().serverUrl)
        assertEquals("/api/v1/kinds/movie/titles/348/sources", server.takeRequest().requestUrl?.encodedPath)
        json("""{"items":[{"id":"copy","kind":"movie","title":"Alien","tmdbId":348,"addedAt":"2026-11-18T10:00:00Z","source":{"serverId":"peer","serverName":"Peer","serverUrl":"https://peer.example.org","itemId":"copy"}}],"unavailableServers":0}""")
        assertEquals(348, api.watchlist().items.single().tmdbId)
        json("""{"id":"film","kind":"movie","title":"Alien","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[],"tmdbId":348,"sources":[{"serverId":"origin","itemId":"film"},{"serverId":"peer","serverUrl":"https://peer.example.org","itemId":"copy"}]}""")
        assertEquals(2, api.item("film").sources.size)
    }

    @Test fun `kind catalog encodes filters and normalizes local sources`() = runBlocking {
        login()
        json("""{"id":"origin"}""")
        json("""{"items":[{"id":"film","kind":"movie","title":"Alien","sources":[{"serverId":"origin","serverName":"Home","serverUrl":"${server.url("/")}","itemId":"film"}]}],"total":1,"offset":0,"limit":40,"unavailableServers":1}""")
        val page = api.catalog(CatalogQuery(CatalogKind.MOVIES, libraryId = "library", query = "Alien & space", sort = "rating", filters = CatalogFilters(genres = listOf(878), votesMin = 500)))
        assertNull(page.items.single().sources.single().serverUrl)
        assertEquals(1, page.unavailableServers)
        assertEquals("/api/v1/server", server.takeRequest().requestUrl?.encodedPath)
        val request = server.takeRequest()
        assertEquals("/api/v1/kinds/movies/items", request.requestUrl?.encodedPath)
        assertEquals("Alien & space", request.requestUrl?.queryParameter("query"))
        assertEquals("library", request.requestUrl?.queryParameter("library"))
        assertEquals("rating", request.requestUrl?.queryParameter("sort"))
        assertEquals("""{"genres":[878],"votesMin":500}""", request.requestUrl?.queryParameter("filters"))
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
    }

    @Test fun `a library of a paired server is listed and queried with its server`() = runBlocking {
        login()
        json("""{"items":[{"id":"films","name":"Films","serverId":"origin","serverName":"Home","local":true},{"id":"remote","name":"Films","serverId":"peer","serverName":"Friend","local":false}],"unavailableServers":0,"unavailableServerNames":[]}""")
        val (local, remote) = api.kindLibraries(CatalogKind.MOVIES)
        assertEquals("/api/v1/kinds/movies/libraries", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("Films" to null, local.label to local.remoteServerId)
        assertEquals("Films · Friend" to "peer", remote.label to remote.remoteServerId)
        json("""{"id":"origin"}""")
        json("""{"items":[],"total":0,"offset":0,"limit":40}""")
        api.catalog(CatalogQuery(CatalogKind.MOVIES, libraryId = remote.id, serverId = remote.remoteServerId))
        server.takeRequest()
        server.takeRequest().requestUrl.let { assertEquals("remote" to "peer", it?.queryParameter("library") to it?.queryParameter("server")) }
        json("""{"options":{}}""")
        api.filterOptions(CatalogKind.MOVIES, "genres", "", remote.id, emptyList(), "fr", remote.remoteServerId)
        server.takeRequest().requestUrl.let { assertEquals("remote" to "peer", it?.queryParameter("library") to it?.queryParameter("server")) }
    }

    @Test fun `global search trims the query, normalizes local sources and skips unknown kinds`() = runBlocking {
        login()
        json("""{"id":"origin"}""")
        json("""{"groups":[{"kind":"movies","items":[{"id":"film","kind":"movie","title":"Alien","sources":[{"serverId":"origin","serverName":"Home","serverUrl":"https://public.example","itemId":"film"},{"serverId":"peer","serverName":"Friend","serverUrl":"https://peer.example","itemId":"remote"}]}],"total":3},{"kind":"music","items":[],"total":0}],"unavailableServers":2}""")
        val result = api.search("  Alien & co ", limit = 10)
        assertEquals(listOf(CatalogKind.MOVIES), result.groups.map { it.catalogKind })
        assertEquals(3, result.groups.single().total)
        assertEquals(listOf(null, "https://peer.example"), result.groups.single().items.single().sources.map { it.serverUrl })
        assertEquals(2, result.unavailableServers)
        assertEquals("/api/v1/server", server.takeRequest().requestUrl?.encodedPath)
        val request = server.takeRequest()
        assertEquals("/api/v1/search", request.requestUrl?.encodedPath)
        assertEquals("Alien & co", request.requestUrl?.queryParameter("query"))
        assertEquals("10", request.requestUrl?.queryParameter("limit"))
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
    }

    @Test fun `filter suggestions preserve selection and locale`() = runBlocking {
        login()
        json("""{"options":{"actors":[{"id":"10205","label":"Sigourney Weaver"}]},"unavailableServers":0}""")
        assertEquals("Sigourney Weaver", api.filterOptions(CatalogKind.MOVIES, "actors", "Weaver & co", "library", listOf("10205"), "fr").options["actors"]?.single()?.label)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/api/v1/kinds/movies/filters", url.encodedPath)
        assertEquals("Weaver & co", url.queryParameter("query"))
        assertEquals("10205", url.queryParameter("selected"))
        assertEquals("fr", url.queryParameter("locale"))
    }

    @Test fun `filter suggestions keep their labels`() = runBlocking {
        login()
        json("""{"options":{"countries":[{"id":"SU","label":"Union soviétique"},{"id":"FR","label":"France"}]},"unavailableServers":0}""")
        val options = api.filterOptions(CatalogKind.MOVIES, "countries", "", null, emptyList(), "fr").options["countries"]
        assertEquals(listOf(FilterOption("SU", "Union soviétique"), FilterOption("FR", "France")), options)
        assertEquals("Union soviétique", api.filterOptionLabel("countries", "SU"))
    }

    @Test fun `short filter lists are read once and reused for a day`() = runBlocking {
        var now = 0L
        api = PlysApi(store, clock = { now })
        login()
        val genres = """{"options":{"genres":[{"id":"878","label":"Science-fiction"}]},"unavailableServers":0}"""
        var loads = 0
        val load = suspend { loads++; api.filterOptions(CatalogKind.MOVIES, "genres", "", null, emptyList(), "fr") }
        json(genres)
        assertEquals("878", api.cachedFilterOptions(CatalogKind.MOVIES, "genres", null, "fr", load).options["genres"]?.single()?.id)
        now = FILTER_CACHE_MILLIS - 1
        api.cachedFilterOptions(CatalogKind.MOVIES, "genres", null, "fr", load)
        assertEquals(1, loads)
        // Another locale, library or kind is another list.
        json(genres)
        api.cachedFilterOptions(CatalogKind.MOVIES, "genres", null, "en", load)
        assertEquals(2, loads)
        now = FILTER_CACHE_MILLIS
        json(genres)
        api.cachedFilterOptions(CatalogKind.MOVIES, "genres", null, "fr", load)
        assertEquals(3, loads)
        // A list missing a peer is asked again on the next opening.
        repeat(2) { json("""{"options":{"languages":[]},"unavailableServers":1}""") }
        repeat(2) { api.cachedFilterOptions(CatalogKind.MOVIES, "languages", null, "fr") { loads++; api.filterOptions(CatalogKind.MOVIES, "languages", "", null, emptyList(), "fr") } }
        assertEquals(5, loads)
    }

    @Test fun `cached filter lists are searched like the server, selection first`() {
        val options = listOf(FilterOption("35", "Comédie"), FilterOption("878", "Science-fiction"), FilterOption("27", "Horreur"))
        assertEquals(listOf("35"), searchFilterOptions(options, " COMEDIE ", emptyList()).map { it.id })
        assertEquals(listOf("27", "35"), searchFilterOptions(options, "com", listOf("27")).map { it.id })
        assertEquals(listOf("878", "35", "27"), searchFilterOptions(options, "", listOf("878")).map { it.id })
    }

    @Test fun `peer transport renews only federated token and never exposes origin credentials`() = runBlocking {
        login()
        MockWebServer().use { peer ->
            peer.start()
            val source = ServerRef("peer", "Other server", peer.url("/").toString(), "film")
            json("""{"token":"peer-1","expiresAt":"2099-01-01T00:00:00Z"}""")
            json("""{"token":"peer-2","expiresAt":"2099-01-01T00:00:00Z"}""")
            peer.enqueue(MockResponse().setResponseCode(401))
            peer.enqueue(MockResponse().setBody("""{"id":"film","kind":"movie","title":"Alien","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[]}"""))
            assertEquals("Alien", api.item("film", source).title)
            repeat(2) {
                val originRequest = server.takeRequest()
                assertEquals("/api/v1/me/federation-token", originRequest.path)
                assertEquals("Bearer access-1", originRequest.getHeader("Authorization"))
                assertEquals("""{"audience":"peer"}""", originRequest.body.readUtf8())
            }
            assertEquals("Bearer peer-1", peer.takeRequest().getHeader("Authorization"))
            assertEquals("Bearer peer-2", peer.takeRequest().getHeader("Authorization"))
            assertTrue(api.signedIn)
            assertTrue(api.mediaUrl("/api/v1/stream/session/index.m3u8", source).startsWith(peer.url("/").toString()))
            assertEquals(Failure.RESPONSE, assertThrows(ClientException::class.java) { api.mediaUrl("https://third.example/stream", source) }.failure)
            peer.enqueue(MockResponse().setResponseCode(403))
            try { api.item("film", source); fail("Expected peer rejection") } catch (failure: ClientException) { assertEquals(Failure.SERVER, failure.failure) }
            assertTrue(api.signedIn)
            assertEquals("refresh-1", store.value?.refreshToken)
        }
    }

    @Test fun `advanced filters reject contradictory and invalid bounds`() {
        assertTrue(CatalogFilters(genres = listOf(878), yearMin = 2000, votesMin = 500).valid)
        assertFalse(CatalogFilters(genres = listOf(27), excludeGenres = listOf(27)).valid)
        assertFalse(CatalogFilters(yearMin = 2020, yearMax = 2000).valid)
        assertFalse(CatalogFilters(runtimeMin = 120, runtimeMax = 90).valid)
        assertFalse(CatalogFilters(votesMin = -1).valid)
        assertFalse(CatalogFilters(languages = listOf("english")).valid)
        assertEquals(2, CatalogFilters(genres = listOf(27, 878), votesMin = 0).count)
        assertTrue(CatalogFilters(resolution = "2160p", audio = "atmos").valid)
        assertFalse(CatalogFilters(resolution = "4k").valid)
        assertFalse(CatalogFilters(audio = "dolby").valid)
        assertEquals(2, CatalogFilters(resolution = "1080p", audio = "dts").count)
    }

    @Test fun `paging reuses initial page and appends without losing filters`() = runBlocking {
        login()
        val query = CatalogQuery(CatalogKind.MOVIES, query = "space", filters = CatalogFilters(genres = listOf(878)))
        val seed = ItemPage(List(40) { ItemCard("item-$it", "movie", "Title $it") }, total = 41, offset = 0, limit = 40)
        val source = CatalogPagingSource(api, query, seed)
        val first = source.load(PagingSource.LoadParams.Refresh(key = 0, loadSize = 40, placeholdersEnabled = false)) as PagingSource.LoadResult.Page
        assertEquals(40, first.data.size)
        assertEquals(40, first.nextKey)
        assertNull(first.prevKey)
        assertEquals(2, server.requestCount)
        json("""{"id":"origin"}""")
        json("""{"items":[{"id":"item-40","kind":"movie","title":"Last title"}],"total":41,"offset":40,"limit":40}""")
        val appended = source.load(PagingSource.LoadParams.Append(key = 40, loadSize = 40, placeholdersEnabled = false)) as PagingSource.LoadResult.Page
        assertEquals("item-40", appended.data.single().id)
        assertNull(appended.nextKey)
        server.takeRequest()
        val request = server.takeRequest().requestUrl!!
        assertEquals("40", request.queryParameter("offset"))
        assertEquals("space", request.queryParameter("query"))
        assertEquals("""{"genres":[878]}""", request.queryParameter("filters"))
        json("""{"error":"unavailable"}""", 503)
        assertTrue(source.load(PagingSource.LoadParams.Append(key = 40, loadSize = 40, placeholdersEnabled = false)) is PagingSource.LoadResult.Error)
    }

    @Test fun `home counts use catalog totals with a single item request and indicate partial results`() = runBlocking {
        login()
        json("""{"id":"origin"}""")
        val cases = listOf(
            Triple(CatalogKind.MOVIES, 65, 0),
            Triple(CatalogKind.SERIES, 0, 0),
            Triple(CatalogKind.OTHER, 2, 1),
        )
        cases.forEachIndexed { index, (kind, total, unavailable) ->
            json("""{"items":[],"total":$total,"offset":0,"limit":1,"unavailableServers":$unavailable}""")
            assertEquals(CatalogCount(total, unavailable > 0), api.catalogCount(kind))
            if (index == 0) assertEquals("/api/v1/server", server.takeRequest().requestUrl?.encodedPath)
            val request = server.takeRequest().requestUrl!!
            assertEquals("/api/v1/kinds/${kind.value}/items", request.encodedPath)
            assertEquals("1", request.queryParameter("limit"))
            assertEquals("0", request.queryParameter("offset"))
            assertNull(request.queryParameter("library"))
            assertNull(request.queryParameter("filters"))
        }
    }

    @Test fun `missing home API is explicit and does not prevent title counts`() = runBlocking {
        login()
        json("""{"error":"not_found"}""", 404)
        try { api.home(); fail("Expected missing home API") }
        catch (error: ClientException) { assertEquals(Failure.HOME_UNAVAILABLE, error.failure) }
        assertTrue(api.signedIn)
        assertEquals("/api/v1/me/home", server.takeRequest().path)
        json("""{"id":"origin"}""")
        json("""{"items":[],"total":65,"offset":0,"limit":1}""")
        assertEquals(CatalogCount(65), api.catalogCount(CatalogKind.MOVIES))
        server.takeRequest()
        server.takeRequest()
        json("""{"error":"not_found"}""", 404)
        try { api.item("missing"); fail("Expected missing item") }
        catch (error: ClientException) { assertEquals(Failure.NOT_FOUND, error.failure) }
    }

    @Test fun `TV filter choices contain at most one value and replace previous choices`() {
        val first = withFilterSelection(CatalogFilters(), "genres", listOf("878", "18"))
        assertEquals(listOf(878), first.genres)
        assertEquals(listOf(18), withFilterSelection(first, "genres", listOf("18")).genres)
        assertTrue(withFilterSelection(first, "genres", emptyList()).genres.isEmpty())
        assertEquals(listOf("fr"), withFilterSelection(first, "languages", listOf("fr", "en")).languages)
        assertEquals(listOf(10205), withFilterSelection(first, "actors", listOf("10205", "578")).actors)
    }

    @Test fun `technical filters are encoded without the removed genre mode`() {
        val filters = withChoice(withChoice(withFilterSelection(CatalogFilters(), "genres", listOf("878")), "resolution", "1080p"), "audio", "dtsHdMa")
        assertEquals("""{"genres":[878],"resolution":"1080p","audio":"dtsHdMa"}""", Json.encodeToString(filters))
        assertNull(choiceValue(withChoice(filters, "audio", null), "audio"))
    }

    @Test fun `details preserve server sequence instead of sorting children by title`() = runBlocking {
        login()
        json("""{"id":"series","kind":"series","title":"Series","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[{"id":"s0","kind":"season","title":"Zulu","seasonNumber":0},{"id":"s1","kind":"season","title":"Zebra","seasonNumber":1},{"id":"s2","kind":"season","title":"Middle","seasonNumber":2},{"id":"s10","kind":"season","title":"Alpha","seasonNumber":10}]}""")
        assertEquals(listOf("s0", "s1", "s2", "s10"), api.item("series").children.map { it.id })
        json("""{"id":"s1","kind":"season","title":"Season","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[{"id":"e1","kind":"episode","title":"Zebra","episodeNumber":1},{"id":"e2","kind":"episode","title":"Middle","episodeNumber":2},{"id":"e10","kind":"episode","title":"Alpha","episodeNumber":10}]}""")
        assertEquals(listOf("e1", "e2", "e10"), api.item("s1").children.map { it.id })
    }

    @Test fun `details decode cast directors and media tracks`() = runBlocking {
        login()
        json("""{"id":"film","kind":"movie","title":"Alien","imdbRating":8.5,"cast":[{"name":"Sigourney Weaver","character":"Ripley","photoUrl":null}],"resumeSelection":null,"directorCredits":[{"id":578,"name":"Ridley Scott","photoUrl":null}],"originalLanguage":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[{"id":"version","label":"1080p","externalSubtitles":[],"audio":[{"index":1,"language":"en","default":true},{"index":7,"language":"fr"}],"subtitles":[{"index":9,"language":"fr","codec":"subrip"}]}],"children":[]}""")
        val item = api.item("film")
        assertEquals("Sigourney Weaver", item.cast.single().name)
        assertEquals(listOf("Ridley Scott"), item.directorCredits.map { it.name })
        assertEquals(8.5, item.imdbRating!!, 0.0)
        assertEquals(7, item.versions.single().audio[1].index)
        assertEquals(9, item.versions.single().subtitles.single().index)
    }

    @Test fun `version changes discard invalid tracks`() {
        val item = ItemDetail("film", "movie", "Film", versions = listOf(
            Version("first", "1080p", audio = listOf(MediaTrack(1, "en", default = true), MediaTrack(7, "fr")), subtitles = listOf(MediaTrack(9, "fr"))),
            Version("second", "720p", audio = listOf(MediaTrack(3, "en", default = true)), subtitles = listOf(MediaTrack(5, "en"))),
        ), children = emptyList())
        val french = PlaybackSelection("first", 7, 9).normalized(item)
        assertEquals(PlaybackSelection("first", 7, 9), french)
        assertEquals(PlaybackSelection("second", 3, null), PlaybackSelection("second", 7, 9).normalized(item))
    }

    @Test fun `downloaded subtitles are kept only when valid for the selected version`() {
        val item = ItemDetail("film", "movie", "Film", versions = listOf(
            Version("first", "1080p", subtitles = listOf(MediaTrack(9, "fre")), externalSubtitles = listOf(ExternalSubtitle("ext-fr", "fr"))),
            Version("second", "720p"),
        ), children = emptyList())
        val external = PlaybackSelection("first", null, null, "ext-fr").normalized(item)
        assertEquals("ext-fr", external.externalSubtitleId)
        assertNull(PlaybackSelection("first", null, 9, "ext-fr").normalized(item).externalSubtitleId)
        assertNull(PlaybackSelection("second", null, null, "ext-fr").normalized(item).externalSubtitleId)
    }

    @Test fun `online subtitle search and download use API contracts`() = runBlocking {
        login()
        json("""{"results":[{"fileId":42,"language":"fr","release":"Film.2020.1080p","downloadCount":3,"hashMatch":true,"trusted":false}]}""")
        val results = api.searchSubtitles("item", "version", "pt-BR")
        assertEquals(42, results.single().fileId)
        assertTrue(results.single().hashMatch)
        assertEquals("/api/v1/items/item/subtitles/search?versionId=version&language=pt-BR", server.takeRequest().path)
        json("""{"id":"sub","language":"fr","release":"Film.2020.1080p","hearingImpaired":false,"source":"opensubtitles"}""", 201)
        assertEquals("sub", api.downloadSubtitle("item", "version", results.single()).id)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(42, body["fileId"]!!.jsonPrimitive.int)
        assertEquals("version", body["versionId"]!!.jsonPrimitive.content)
        json("""{"error":{"code":"subtitles_quota","message":"quota"}}""", 429)
        assertEquals(Failure.SUBTITLES_QUOTA, assertThrows(ClientException::class.java) { runBlocking { api.downloadSubtitle("item", "version", results.single()) } }.failure)
        json("""{"error":{"code":"subtitles_not_configured","message":"off"}}""", 409)
        assertEquals(Failure.SUBTITLES_ONLINE, assertThrows(ClientException::class.java) { runBlocking { api.searchSubtitles("item", "version", "fr") } }.failure)
        json("""{"id":"session","playlistUrl":"/api/v1/stream/session/index.m3u8","start":0,"duration":120,"subtitleUrl":"/api/v1/stream/session/subtitles/external.vtt"}""", 201)
        api.start("version", 0.0, ClientCaps(listOf("h264"), listOf("aac")), externalSubtitleId = "sub")
        server.takeRequest(); server.takeRequest()
        val start = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("sub", start["externalSubtitleId"]!!.jsonPrimitive.content)
    }

    @Test fun `playback sends the selected version audio and subtitle indices`() = runBlocking {
        login()
        json("""{"id":"session","playlistUrl":"/api/v1/stream/session/index.m3u8","start":60,"duration":120,"subtitleUrl":"/api/v1/stream/session/subtitles/9.vtt","burnedSubtitle":false}""", 201)
        val session = api.start("selected-version", 60.0, audioClientCaps(listOf("h264"), listOf("aac"), listOf("ac3")), audioIndex = 7, subtitleIndex = 9)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("selected-version", body["versionId"]!!.jsonPrimitive.content)
        assertEquals(7, body["audioIndex"]!!.jsonPrimitive.int)
        assertEquals(9, body["subtitleIndex"]!!.jsonPrimitive.int)
        assertEquals("ac3", body["caps"]!!.jsonObject["preferredAudioCodec"]!!.jsonPrimitive.content)
        assertEquals("/api/v1/stream/session/subtitles/9.vtt", session.subtitleUrl)
        assertFalse(session.burnedSubtitle)
    }

    @Test fun `rotation flag is sent for every version`() = runBlocking {
        login()
        val started = """{"id":"session","playlistUrl":"/api/v1/stream/session/index.m3u8","start":0,"duration":120}"""
        json(started, 201)
        api.start("upright", 0.0, ClientCaps(listOf("h264"), listOf("aac")))
        val upright = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertFalse(upright["caps"]!!.jsonObject["ignoresRotation"]!!.jsonPrimitive.boolean)
        json(started, 201)
        api.start("portrait", 0.0, ClientCaps(listOf("h264"), listOf("aac"), ignoresRotation = true))
        val portrait = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertTrue(portrait["caps"]!!.jsonObject["ignoresRotation"]!!.jsonPrimitive.boolean)
    }

    @Test fun `text subtitles wait for WebVTT and reject unrelated hosts`() = runBlocking {
        login()
        json("", 202)
        json("WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nSubtitle fixture\n")
        val file = api.subtitleFile("/api/v1/stream/session/subtitles/9.vtt")
        assertTrue(file.vtt.contains("Subtitle fixture"))
        assertTrue(file.complete)
        repeat(2) {
            val request = server.takeRequest()
            assertEquals("/api/v1/stream/session/subtitles/9.vtt", request.path)
            assertNull(request.getHeader("Authorization"))
        }
        try { api.subtitleFile("https://unrelated.example/subtitles.vtt"); fail("Expected origin rejection") }
        catch (error: ClientException) { assertEquals(Failure.RESPONSE, error.failure) }
    }

    @Test fun `a subtitle still being written is reported incomplete`() = runBlocking {
        login()
        server.enqueue(MockResponse().setHeader("X-Subtitles-Complete", "false").setBody("WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nFirst\n"))
        assertFalse(api.subtitleFile("/api/v1/stream/session/subtitles/9.vtt").complete)
        server.enqueue(MockResponse().setHeader("X-Subtitles-Complete", "true").setBody("WEBVTT\n"))
        assertTrue(api.subtitleFile("/api/v1/stream/session/subtitles/9.vtt").complete)
    }

    @Test fun `audio capabilities include HDMI passthrough without requiring a Dolby decoder`() {
        val hdmi = audioClientCaps(listOf("h264"), listOf("aac"), listOf("ac3", "eac3"))
        assertEquals(listOf("aac", "ac3", "eac3"), hdmi.audioCodecs)
        assertEquals("ac3", hdmi.preferredAudioCodec)
        val stereo = audioClientCaps(listOf("h264"), listOf("aac", "ac3"), emptyList())
        assertEquals("", stereo.preferredAudioCodec)
        val plusOnly = audioClientCaps(listOf("h264"), listOf("aac"), listOf("eac3"))
        assertEquals("eac3", plusOnly.preferredAudioCodec)
        val ac3Only = audioClientCaps(listOf("h264"), listOf("aac", "ac3", "eac3"), listOf("ac3"))
        assertEquals(listOf("aac", "ac3"), ac3Only.audioCodecs)
    }

    @Test fun `local HDR conversion requires the tested Shield software and HEVC PQ`() {
        val fingerprint = "NVIDIA/mdarcy/mdarcy:11/RQ1A.210105.003/7825230_4387.0822:user/release-keys"
        val version = Version("id", "label", hdr = true, videoCodec = "HEVC", colorTransfer = "smpte2084")
        assertEquals("smpte2084", Json.decodeFromString<Version>("""{"id":"id","label":"label","externalSubtitles":[],"colorTransfer":"smpte2084"}""").colorTransfer)
        assertEquals("", Json.decodeFromString<Version>("""{"id":"id","label":"label","externalSubtitles":[]}""").colorTransfer)
        assertTrue(supportsLocalHdrToSdr(fingerprint, version))
        assertFalse(supportsLocalHdrToSdr("other", version))
        assertFalse(supportsLocalHdrToSdr(fingerprint, version.copy(videoCodec = "av1")))
        assertFalse(supportsLocalHdrToSdr(fingerprint, version.copy(colorTransfer = "arib-std-b67")))
        assertFalse(supportsLocalHdrToSdr(fingerprint, version.copy(colorTransfer = "")))
        assertFalse(supportsLocalHdrToSdr(fingerprint, version.copy(hdr = false)))
        assertTrue(isDecoderFailure(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(isDecoderFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
    }

    @Test fun `Android 12 tone mapping requires the actual HDR hardware decoder to accept SDR`() {
        val version = Version("id", "label", hdr = true, videoCodec = "HEVC", colorTransfer = "smpte2084")
        val pq = ToneMapRequest(MimeTypes.VIDEO_H265, MediaFormat.COLOR_TRANSFER_ST2084)
        assertNull(toneMapRequest(version, 30))
        assertEquals(pq, toneMapRequest(version, 31))
        assertEquals(ToneMapRequest(MimeTypes.VIDEO_AV1, MediaFormat.COLOR_TRANSFER_HLG),
            toneMapRequest(version.copy(videoCodec = "av1", colorTransfer = "arib-std-b67"), 31))
        assertNull(toneMapRequest(version.copy(colorTransfer = ""), 31))
        assertNull(toneMapRequest(version.copy(videoCodec = "h264"), 31))
        assertNull(toneMapRequest(version.copy(hdr = false), 31))
        assertTrue(canRequestToneMap(pq, pq.mime, pq.transfer, true, true))
        assertFalse(canRequestToneMap(pq, MimeTypes.VIDEO_AV1, pq.transfer, true, true))
        assertFalse(canRequestToneMap(pq, pq.mime, MediaFormat.COLOR_TRANSFER_HLG, true, true))
        assertFalse(canRequestToneMap(pq, pq.mime, -1, true, true))
        assertFalse(canRequestToneMap(pq, pq.mime, pq.transfer, false, true))
        assertFalse(canRequestToneMap(pq, pq.mime, pq.transfer, true, false))
        assertTrue(shouldUseLocalHdr("hevc", true, true))
        assertTrue(shouldUseLocalHdr("hevc", true, null))
        assertFalse(shouldUseLocalHdr("hevc", true, false))
        assertFalse(shouldUseLocalHdr("hevc", false, true))
        assertFalse(shouldUseLocalHdr(null, true, true))

        var releases = 0
        val adapter = Any()
        assertSame(adapter, checkedToneMapAdapter({ adapter }, { true }, { releases++ }))
        assertEquals(0, releases)
        assertThrows(IOException::class.java) { checkedToneMapAdapter({ adapter }, { false }, { releases++ }) }
        assertThrows(IOException::class.java) { checkedToneMapAdapter({ adapter }, { throw IllegalStateException() }, { releases++ }) }
        assertEquals(2, releases)
        assertNull(Json.decodeFromString<PlaybackSession>("""{"id":"id","playlistUrl":"url","start":0,"duration":1}""").copyVideo)
        assertFalse(Json.decodeFromString<PlaybackSession>("""{"id":"id","playlistUrl":"url","start":0,"duration":1,"copyVideo":false}""").copyVideo!!)
    }

    @Test fun `video capabilities announce 4K and HDR only when every codec and the display handle them`() {
        val base = audioClientCaps(listOf("h264", "hevc"), listOf("aac"), emptyList())
        val uhd = listOf(VideoDecoding("h264", 2160, false), VideoDecoding("hevc", 2160, true))
        val hdrTv = videoClientCaps(base, uhd, displayHdr10 = true)
        assertEquals(2160, hdrTv.maxHeight)
        assertTrue(hdrTv.hdr)
        assertEquals(base.videoCodecs, hdrTv.videoCodecs)
        assertEquals(base.audioCodecs, hdrTv.audioCodecs)

        assertFalse(videoClientCaps(base, uhd, displayHdr10 = false).hdr)
        assertFalse(videoClientCaps(base, listOf(VideoDecoding("h264", 2160, false), VideoDecoding("hevc", 2160, false)), true).hdr)

        val localHdr = videoClientCaps(base, listOf(VideoDecoding("h264", 1080, false), VideoDecoding("hevc", 2160, false)), false, localHdrCodec = "hevc")
        assertTrue(localHdr.hdr)
        assertEquals(listOf("hevc"), localHdr.videoCodecs)
        assertEquals(2160, localHdr.maxHeight)
        assertFalse(videoClientCaps(base, listOf(VideoDecoding("h264", 2160, false)), false, localHdrCodec = "hevc").hdr)
        assertFalse(videoClientCaps(base, uhd, displayHdr10 = false, localHdrCodec = null).hdr)
        val av1 = audioClientCaps(listOf("h264", "av1"), listOf("aac"), emptyList())
        val localAv1 = videoClientCaps(av1, listOf(VideoDecoding("h264", 1080, false), VideoDecoding("av1", 2160, false)), false, localHdrCodec = "av1")
        assertTrue(localAv1.hdr)
        assertEquals(listOf("av1"), localAv1.videoCodecs)

        val fullHdH264 = videoClientCaps(base, listOf(VideoDecoding("h264", 1080, false), VideoDecoding("hevc", 2160, true)), true)
        assertEquals(1080, fullHdH264.maxHeight)
        assertEquals(1080, videoClientCaps(base, listOf(VideoDecoding("h264", 720, false), VideoDecoding("hevc", 720, false)), false).maxHeight)
        // A codec the device does not announce (AV1 in software only) does not lower the limit.
        assertEquals(2160, videoClientCaps(base, uhd + VideoDecoding("av1", 1080, false), true).maxHeight)
    }

    private class MemoryStore : SessionStore {
        var accounts = SavedAccounts()
        var failWrites = false
        /** The session in use, without its user, as a version that only kept one saved it. */
        var value: StoredSession?
            get() = accounts.currentSession?.copy(user = null)
            set(session) { accounts = if (session == null) SavedAccounts() else SavedAccounts(listOf(session), 0) }
        override fun read() = accounts
        override fun server() = value?.server ?: ""
        override fun save(accounts: SavedAccounts) {
            if (failWrites) throw ClientException(Failure.STORAGE)
            this.accounts = accounts
        }
        override fun clear() { accounts = SavedAccounts() }
    }
}

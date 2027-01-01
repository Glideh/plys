package fr.plys.tv

import android.graphics.Bitmap
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import android.view.View
import android.view.ViewGroup
import androidx.media3.ui.PlayerView
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.json.JSONObject
import org.json.JSONArray
import androidx.compose.ui.text.TextLayoutResult
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import fr.plys.tv.data.HomeItem
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.CatalogKind
import fr.plys.tv.data.CatalogQuery
import fr.plys.tv.data.ItemCard
import fr.plys.tv.data.ItemPage
import fr.plys.tv.data.Library
import fr.plys.tv.data.ServerRef
import fr.plys.tv.ui.CatalogApp
import fr.plys.tv.ui.CatalogList
import fr.plys.tv.ui.CatalogViewModel
import fr.plys.tv.ui.CatalogState
import fr.plys.tv.ui.HomeScreen
import fr.plys.tv.ui.Screen
import fr.plys.tv.ui.SubtitleCueView
import fr.plys.tv.ui.PlysTheme
import fr.plys.tv.ui.Plys
import java.io.ByteArrayOutputStream
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class CatalogJourneyTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun text(resource: Int) = rule.activity.getString(resource)

    private fun SemanticsNodeInteraction.activate() = performSemanticsAction(SemanticsActions.OnClick) { it() }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        val image = if (name == "filters" || name == "filter-options" || name == "playback-subtitles") {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        } else rule.onRoot().captureToImage().asAndroidBitmap()
        val output = File(rule.activity.getExternalFilesDir(null), "$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun showHomeRails(resumed: Int, next: Int) {
        val data = HomeResponse(
            continueWatching = List(resumed) { HomeItem("resume-$it", "movie", "Resume fixture $it", ServerRef("local")) },
            nextUp = List(next) { HomeItem("next-$it", "episode", "Next fixture $it", ServerRef("local")) },
        )
        rule.runOnUiThread {
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.activity.setContent { PlysTheme { HomeScreen(data, model, emptyMap()) } }
        }
    }

    @Test fun shortHomeRailsShareARow() {
        showHomeRails(resumed = 1, next = 2)
        val continued = rule.onNodeWithText(text(R.string.continue_watching)).getUnclippedBoundsInRoot()
        val next = rule.onNodeWithText(text(R.string.next_up)).getUnclippedBoundsInRoot()
        assertEquals(continued.top, next.top)
        assertTrue(next.left > continued.right)
        rule.onNodeWithText("Next fixture 1").assertIsDisplayed()
        screenshot("home-rails-side-by-side")
    }

    @Test fun longHomeRailsStackVertically() {
        showHomeRails(resumed = 3, next = 1)
        val continued = rule.onNodeWithText(text(R.string.continue_watching)).getUnclippedBoundsInRoot()
        val next = rule.onNodeWithText(text(R.string.next_up)).getUnclippedBoundsInRoot()
        // One under the other: up and down change row, left and right browse it.
        assertTrue(next.top > continued.bottom)
        assertEquals(continued.left, next.left)
        screenshot("home-rails-stacked")
    }

    @Test fun homeBackRestoresBothScrollAxesAndFocusAfterRefresh() {
        val homeRequests = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"home-back","refreshToken":"home-back-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> {
                            val revision = homeRequests.incrementAndGet()
                            """{"continueWatching":[{"id":"resume","kind":"movie","title":"Resume $revision","source":{"serverId":"local"}}],"nextUp":[{"id":"next","kind":"episode","title":"Next episode","source":{"serverId":"local"}}]}"""
                        }
                        path == "/api/v1/kinds/movies/items" -> {
                            val items = JSONArray()
                            repeat(20) { index ->
                                items.put(JSONObject().put("id", "recent-$index").put("kind", "movie").put("title", "Recent movie $index"))
                            }
                            JSONObject().put("items", items).put("total", 20).put("offset", 0).put("limit", 20).toString()
                        }
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":20}"""
                        path.startsWith("/api/v1/items/recent-") -> {
                            val index = path.substringAfterLast("-").toInt()
                            """{"id":"recent-$index","kind":"movie","title":"Recent movie $index","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[{"id":"version","label":"1080p","externalSubtitles":[]}],"children":[]}"""
                        }
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { !model.state.value.loading && model.state.value.recent[CatalogKind.MOVIES]?.size == 20 }
            // Both rails share a row: left and right go from one to the other.
            rule.onNodeWithText("Resume 1").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            rule.onNodeWithText("Next episode").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
            rule.onNodeWithText("Resume 1").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText(text(R.string.movies)).assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText("Recent movie 0").assertIsFocused()
            repeat(19) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) } }

            for (index in listOf(19, 18)) {
                val card = rule.onNodeWithText("Recent movie $index")
                card.assertIsFocused().assertIsDisplayed()
                val bounds = card.getUnclippedBoundsInRoot()
                val navigation = (model.state.value.screen as Screen.Home).navigation
                val columnIndex = navigation.column.firstVisibleItemIndex
                val columnOffset = navigation.column.firstVisibleItemScrollOffset
                val row = navigation.row("recent-movies")
                val rowIndex = row.firstVisibleItemIndex
                val rowOffset = row.firstVisibleItemScrollOffset
                assertTrue(columnIndex > 0 || columnOffset > 0)
                assertTrue(rowIndex > 0)
                card.performKeyInput { pressKey(Key.DirectionCenter) }
                rule.waitUntil(10000) { model.state.value.screen is Screen.Detail && !model.state.value.loading }
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }

                card.assertIsFocused().assertIsDisplayed()
                val restoredBounds = card.getUnclippedBoundsInRoot()
                assertEquals(bounds.left.value, restoredBounds.left.value, 1f)
                assertEquals(bounds.top.value, restoredBounds.top.value, 1f)
                assertEquals(columnIndex, navigation.column.firstVisibleItemIndex)
                assertEquals(columnOffset, navigation.column.firstVisibleItemScrollOffset)
                assertEquals(rowIndex, row.firstVisibleItemIndex)
                assertEquals(rowOffset, row.firstVisibleItemScrollOffset)
                val home = model.state.value.screen as Screen.Home
                assertTrue(home.navigation === navigation)
                assertEquals("Resume ${homeRequests.get()}", home.data.continueWatching.single().title)
                card.performKeyInput { pressKey(Key.DirectionLeft) }
            }
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { !model.state.value.loading }
        }
    }

    @Test fun localLibraryMenuAndPinnedShortcutWorkWithTheRemote() {
        val pinned = AtomicBoolean(false)
        val openedLibrary = AtomicReference<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val body = when (url.encodedPath) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/login" -> """{"accessToken":"library-fixture","refreshToken":"library-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        "/api/v1/auth/logout", "/api/v1/me/home" -> "{}"
                        "/api/v1/server" -> """{"id":"local"}"""
                        "/api/v1/libraries" -> """{"items":[{"id":"local-library","name":"Local cinema","kind":"movies","pinned":${pinned.get()}}]}"""
                        "/api/v1/libraries/local-library/pin" -> {
                            when (request.method) {
                                "PUT" -> pinned.set(true)
                                "DELETE" -> pinned.set(false)
                                else -> return MockResponse().setResponseCode(405)
                            }
                            return MockResponse().setResponseCode(204)
                        }
                        "/api/v1/kinds/movies/items", "/api/v1/kinds/series/items", "/api/v1/kinds/other/items" -> {
                            url.queryParameter("library")?.let { openedLibrary.set(it) }
                            """{"items":[],"total":0,"offset":0,"limit":40}"""
                        }
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            fun awaitScreen(matches: (Screen) -> Boolean) = rule.waitUntil(10000) {
                val state = model.state.value
                !state.loading && matches(state.screen)
            }
            fun back() {
                // The state changes before the screen: the key must not reach the previous one.
                rule.waitForIdle()
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            }

            awaitScreen { it is Screen.Home }
            val all = rule.onNodeWithText(text(R.string.all_libraries))
            val library = rule.onNodeWithText("Local cinema")
            library.assertDoesNotExist()
            val movies = rule.onNodeWithText(text(R.string.movies))
            val other = rule.onNodeWithText(text(R.string.other))
            val count = rule.activity.resources.getQuantityString(R.plurals.library_count, 1, 1)
            rule.onNodeWithText(count).assertIsDisplayed()
            val otherBounds = other.getUnclippedBoundsInRoot()
            val allBounds = all.getUnclippedBoundsInRoot()
            assertEquals(otherBounds.top.value, allBounds.top.value, 1f)
            assertEquals(otherBounds.height.value, allBounds.height.value, 1f)
            assertTrue(allBounds.left > otherBounds.right)
            movies.assertIsFocused()
            repeat(3) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) } }
            all.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            awaitScreen { it == Screen.Libraries }
            library.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText(text(R.string.pin_library)).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(10000) { !model.state.value.loading && model.state.value.libraries.single().pinned == true }
            rule.onNodeWithText(text(R.string.unpin_library)).assertIsFocused()
            back()
            awaitScreen { it is Screen.Home }
            all.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            library.assertIsFocused()
            screenshot("accueil-android-tv-bibliotheques")
            library.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            awaitScreen { it is Screen.Catalog }
            assertEquals("local-library", openedLibrary.get())

            back()
            awaitScreen { it is Screen.Home }
            library.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
            movies.assertIsFocused()
            repeat(3) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) } }
            all.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            awaitScreen { it == Screen.Libraries }
            library.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText(text(R.string.unpin_library)).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(10000) { !model.state.value.loading && model.state.value.libraries.single().pinned == false }
            back()
            awaitScreen { it is Screen.Home }
            library.assertDoesNotExist()

            rule.runOnIdle { model.logout() }
            awaitScreen { it == Screen.Login }
        }
    }

    @Test fun missingHomeStillShowsCatalogCounts() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"home-fixture","refreshToken":"home-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[{"id":"library","name":"Living room","kind":"movies"}]}"""
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":12,"offset":0,"limit":1}"""
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            val count = rule.activity.resources.getQuantityString(R.plurals.title_count, 12, 12)
            rule.waitUntil(10000) { rule.onAllNodesWithText(count).fetchSemanticsNodes().size == 3 }
            rule.onNodeWithText(text(R.string.error_home_unavailable)).assertIsDisplayed()
            rule.onAllNodesWithText(text(R.string.error_not_found)).assertCountEquals(0)
            screenshot("home-api-unavailable")
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun signedInLaunchShowsSplashThenHome() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"splash-fixture","refreshToken":"splash-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":1}"""
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            // A new launch with the session already held starts on the splash and goes straight home, never through the sign-in form.
            val screens = java.util.Collections.synchronizedList(mutableListOf<Screen>())
            val relaunched = AtomicReference<CatalogViewModel>()
            rule.runOnUiThread {
                val next = CatalogViewModel(rule.activity.application, androidx.lifecycle.SavedStateHandle())
                screens.add(next.state.value.screen)
                relaunched.set(next)
                rule.activity.setContent {
                    val state by next.state.collectAsState()
                    androidx.compose.runtime.SideEffect { screens.add(state.screen) }
                    PlysTheme { fr.plys.tv.ui.CatalogApp(next, state) }
                }
            }
            assertEquals(Screen.Splash, screens.first())
            rule.waitUntil(10000) { relaunched.get().state.value.screen is Screen.Home && !relaunched.get().state.value.loading }
            assertTrue(screens.none { it == Screen.Login })
            rule.onAllNodesWithText(text(R.string.sign_in)).assertCountEquals(0)
            rule.runOnIdle { model.logout() }
            // Signing out calls the server: closing it earlier would leave the session to the next test.
            rule.waitUntil(10000) { model.state.value.screen == Screen.Login && !model.state.value.loading }
        }
    }

    @Test fun splashShowsTheBrandOnly() {
        rule.runOnUiThread { rule.activity.setContent { PlysTheme { fr.plys.tv.ui.SplashScreen() } } }
        val screenCenter = rule.onRoot().fetchSemanticsNode().boundsInRoot.center.y
        val logoBounds = rule.onNodeWithTag("splashLogo").fetchSemanticsNode().boundsInRoot
        val logoCenter = logoBounds.center.y
        assertEquals(screenCenter, logoCenter, 1f)
        val glowBounds = rule.onNodeWithTag("splashGlow").fetchSemanticsNode().boundsInRoot
        val expectedGlowY = logoCenter + logoBounds.height * (82f / 184f)
        assertEquals(expectedGlowY, glowBounds.center.y, 1f)
        val titleTop = rule.onNodeWithText(text(R.string.brand)).fetchSemanticsNode().boundsInRoot.top
        assertTrue(titleTop > logoBounds.bottom)
        rule.onNodeWithText(text(R.string.brand)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.splash_tagline)).assertIsDisplayed()
        rule.onAllNodesWithText(text(R.string.sign_in)).assertCountEquals(0)
        screenshot("splash")
    }

    @Test fun backFromPhoneSignInKeepsTheTypedServer() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val body = when (request.requestUrl!!.encodedPath) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/device" -> """{"deviceCode":"device-fixture","userCode":"BCDFGHJK","interval":5}"""
                        else -> return MockResponse().setResponseCode(409)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val typed = "${server.hostName}:${server.port}"
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnUiThread {
                rule.activity.setContent {
                    val state by model.state.collectAsState()
                    PlysTheme { CatalogApp(model, state) }
                }
            }
            rule.runOnIdle { model.loginWithPhone("http://$typed") }
            rule.waitUntil(10000) { model.state.value.phoneLogin != null }
            rule.runOnIdle { model.cancelPhoneLogin() }
            val serverInput = hasTestTag("login-input-${text(R.string.server)}")
            rule.waitUntil(10000) { rule.onAllNodes(serverInput, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            // The form comes back with the address typed, not with that of the last server signed in to.
            rule.onNode(serverInput, useUnmergedTree = true).assert(hasText(typed))
        }
    }

    @Test fun loginScreenShowsTheBrand() {
        val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
        rule.runOnUiThread {
            rule.activity.setContent {
                PlysTheme { fr.plys.tv.ui.CatalogApp(model, CatalogState(screen = Screen.Login)) }
            }
        }
        rule.onNodeWithText(text(R.string.brand)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.sign_in_title)).assertIsDisplayed()
        screenshot("login")
    }

    @Test fun loginRemoteNavigationAndActions() {
        val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
        rule.runOnUiThread {
            rule.activity.setContent {
                PlysTheme { fr.plys.tv.ui.CatalogApp(model, CatalogState(screen = Screen.Login)) }
            }
        }
        fun field(resource: Int) = rule.onNodeWithTag("login-field-${text(resource)}")
        fun input(resource: Int) = rule.onNodeWithTag("login-input-${text(resource)}", useUnmergedTree = true)
        val signInButton = rule.onNodeWithText(text(R.string.sign_in))
        fun signInTextColor(): Color {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(text(R.string.sign_in), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single().layoutInput.style.color
        }

        signInButton.assertIsNotEnabled()
        assertEquals(Plys.Subtle.copy(alpha = 0.75f), signInTextColor())
        field(R.string.server).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        input(R.string.server).assertIsFocused().performTextReplacement("http://example.test")
        input(R.string.server).performImeAction()
        field(R.string.server).assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        field(R.string.username).assertIsFocused()
        input(R.string.username).assertIsNotFocused()
        field(R.string.username).performKeyInput { pressKey(Key.DirectionDown) }
        field(R.string.password).assertIsFocused()
        input(R.string.password).assertIsNotFocused()
        field(R.string.password).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithText(text(R.string.sign_in_with_phone)).assertIsFocused()

        val signIn = rule.onNodeWithText(text(R.string.sign_in)).getUnclippedBoundsInRoot()
        val phone = rule.onNodeWithText(text(R.string.sign_in_with_phone)).getUnclippedBoundsInRoot()
        assertEquals(signIn.top, phone.top)
        assertTrue(signIn.left > phone.right)
        assertEquals(field(R.string.password).getUnclippedBoundsInRoot().right, signIn.right)

        field(R.string.username).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field(R.string.username).performKeyInput { pressKey(Key.DirectionCenter) }
        input(R.string.username).assertIsFocused().performTextReplacement("viewer")
        input(R.string.username).performImeAction()
        field(R.string.username).performKeyInput { pressKey(Key.DirectionDown) }
        field(R.string.password).performKeyInput { pressKey(Key.DirectionCenter) }
        input(R.string.password).assertIsFocused().performTextReplacement("secret")
        input(R.string.password).performImeAction()
        signInButton.assertIsEnabled().assertIsNotFocused()
        assertEquals(Plys.Surface950, signInTextColor())
        field(R.string.password).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithText(text(R.string.sign_in_with_phone)).assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        signInButton.assertIsFocused()
        assertEquals(Plys.Surface950, signInTextColor())
    }

    @Test fun loginButtonsShareAWidthAndLabelsFitOnOneLine() {
        val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
        for (locale in listOf(Locale.ENGLISH, Locale.FRENCH, Locale.forLanguageTag("pt-BR"))) {
            val configuration = Configuration(rule.activity.resources.configuration).apply { setLocale(locale) }
            val context = rule.activity.createConfigurationContext(configuration)
            rule.runOnUiThread {
                rule.activity.setContent {
                    CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration) {
                        PlysTheme { fr.plys.tv.ui.CatalogApp(model, CatalogState(screen = Screen.Login)) }
                    }
                }
            }
            val signIn = rule.onNodeWithText(context.getString(R.string.sign_in)).getUnclippedBoundsInRoot()
            val phone = rule.onNodeWithText(context.getString(R.string.sign_in_with_phone)).getUnclippedBoundsInRoot()
            assertEquals("Login button widths differ for $locale", signIn.width, phone.width)
            for (resource in listOf(R.string.sign_in, R.string.sign_in_with_phone, R.string.http_warning)) {
                val label = context.getString(resource)
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertEquals("Label wraps for $locale: $label", 1, layout.lineCount)
                assertTrue("Label overflows for $locale: $label", !layout.hasVisualOverflow)
            }
        }
    }

    @Test fun watchlistFromSideRailAndDetail() {
        val listed = AtomicBoolean(true)
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"watchlist-fixture","refreshToken":"watchlist-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":1}"""
                        path == "/api/v1/me/watchlist" -> if (listed.get()) {
                            """{"items":[{"id":"film","kind":"movie","title":"Alien","year":1979,"posterUrl":null,"tmdbId":null,"addedAt":"2026-01-01T00:00:00Z","source":{"serverId":"local","serverName":"Home","itemId":"film"}}],"unavailableServers":0}"""
                        } else """{"items":[],"unavailableServers":0}"""
                        path == "/api/v1/items/film" -> """{"id":"film","kind":"movie","title":"Alien","year":1979,"inWatchlist":${listed.get()},"resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[]}"""
                        path == "/api/v1/items/film/watchlist" -> {
                            listed.set(request.method == "POST")
                            return MockResponse().setResponseCode(204)
                        }
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            // Navigation is ignored while the home screen loads.
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            rule.onNodeWithContentDescription(text(R.string.watchlist)).activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Alien").fetchSemanticsNodes().isNotEmpty() }
            screenshot("watchlist")
            rule.onNodeWithText("Alien").activate()
            rule.waitUntil(10000) { rule.onAllNodesWithContentDescription(text(R.string.remove_from_watchlist)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription(text(R.string.remove_from_watchlist)).activate()
            rule.waitUntil(10000) { rule.onAllNodesWithContentDescription(text(R.string.add_to_watchlist)).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(!listed.get())
            // Going back reloads the watchlist, now without the removed title.
            rule.runOnIdle { model.back() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.watchlist_empty)).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Alien").assertCountEquals(0)
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun watchlistKeepsScrollAndFocusOnReturn() {
        val removed = AtomicReference<String?>(null)
        val watchlistCalls = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"scroll-fixture","refreshToken":"scroll-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":1}"""
                        path == "/api/v1/me/watchlist" -> {
                            watchlistCalls.incrementAndGet()
                            (0 until 40).map { "film-$it" }.filter { it != removed.get() }.joinToString(",", """{"items":[""", """],"unavailableServers":0}""") {
                                """{"id":"$it","kind":"movie","title":"Title $it","year":1979,"posterUrl":null,"tmdbId":null,"addedAt":"2026-01-01T00:00:00Z","source":{"serverId":"local","serverName":"Home","itemId":"$it"}}"""
                            }
                        }
                        path.endsWith("/watchlist") -> {
                            removed.set(path.split("/")[4])
                            return MockResponse().setResponseCode(204)
                        }
                        path.startsWith("/api/v1/items/film-") -> path.substringAfterLast("/").let {
                            """{"id":"$it","kind":"movie","title":"Title $it","year":1979,"inWatchlist":${it != removed.get()},"resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"tmdbCollectionId":null,"collection":[],"versions":[],"children":[]}"""
                        }
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            rule.runOnIdle { model.openWatchlist() }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Watchlist && !model.state.value.loading }
            fun grid() = (model.state.value.screen as Screen.Watchlist).navigation.grid
            fun back() {
                val calls = watchlistCalls.get()
                rule.runOnIdle { model.back() }
                rule.waitUntil(10000) { watchlistCalls.get() > calls && !model.state.value.loading }
            }

            rule.onNodeWithText("Title film-0").assertIsFocused()
            repeat(3) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) } }
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            rule.waitForIdle()
            val index = (0 until 40).single { rule.onAllNodes(isFocused() and hasText("Title film-$it")).fetchSemanticsNodes().isNotEmpty() }
            val row = grid().firstVisibleItemIndex
            val offset = grid().firstVisibleItemScrollOffset
            assertTrue(row > 0)

            rule.onNodeWithText("Title film-$index").activate()
            rule.waitUntil(10000) { model.state.value.screen is Screen.Detail && !model.state.value.loading }
            back()
            rule.onNodeWithText("Title film-$index").assertIsFocused().assertIsDisplayed()
            assertEquals(row, grid().firstVisibleItemIndex)
            assertEquals(offset, grid().firstVisibleItemScrollOffset)

            // Removed from its page, the title leaves its place, and the focus, to the next one.
            rule.onNodeWithText("Title film-$index").activate()
            rule.waitUntil(10000) { model.state.value.screen is Screen.Detail && !model.state.value.loading }
            rule.onNodeWithContentDescription(text(R.string.remove_from_watchlist)).activate()
            rule.waitUntil(10000) { removed.get() == "film-$index" && !model.state.value.loading }
            back()
            rule.onNodeWithText("Title film-$index").assertDoesNotExist()
            rule.onNodeWithText("Title film-${index + 1}").assertIsFocused().assertIsDisplayed()
            assertEquals(row, grid().firstVisibleItemIndex)

            // Opened again from the menu, the list starts at the top.
            rule.runOnIdle { model.openWatchlist() }
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.onNodeWithText("Title film-0").assertIsFocused()
            assertEquals(0, grid().firstVisibleItemIndex)
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun tmdbSagaScrollsHorizontallyAndOnlyLoadsForMoviesInASaga() {
        MockWebServer().use { server ->
            val sagaCalls = AtomicInteger()
            val opened = AtomicReference<String>()
            val failSaga = AtomicBoolean(true)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val path = url.encodedPath
                    val saga = url.queryParameter("filters").orEmpty().let { Regex(""""tmdbCollections":\[(\d+)]""").find(it)?.groupValues?.get(1) }
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"saga-fixture","refreshToken":"saga-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        path == "/api/v1/kinds/movies/items" && saga != null -> {
                            sagaCalls.incrementAndGet()
                            if (saga == "8091" && url.queryParameter("preferMetadataLanguage") != "fr-FR") {
                                return MockResponse().setResponseCode(400)
                            }
                            if (failSaga.get()) return MockResponse().setResponseCode(500)
                            // The movie of the page comes back first in its saga and stays in the row, set apart.
                            val ids = if (saga == "9999") listOf("alone") else listOf("seed") + (1..16).map { "saga-$it" }
                            val cards = ids.joinToString(",") { id ->
                                """{"id":"$id","kind":"movie","title":"Saga ${id.removePrefix("saga-")}","sources":[{"serverId":"local","itemId":"$id"}]}"""
                            }
                            """{"items":[$cards],"total":${ids.size},"offset":0,"limit":100,"unavailableServers":1,"unavailableServerNames":["Offline peer"]}"""
                        }
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"sources":[],"total":0,"offset":0,"limit":1}"""
                        path.startsWith("/api/v1/items/") -> {
                            val id = path.substringAfterLast("/")
                            opened.set(id)
                            val kind = id.takeIf { it in listOf("series", "season", "episode", "video") } ?: "movie"
                            val collection = when {
                                id == "alone" -> "9999"
                                id.startsWith("saga-") -> "null"
                                else -> "8091"
                            }
                            val children = if (id == "series") (1..16).joinToString(",", "[", "]") { season ->
                                """{"id":"season-$season","kind":"season","title":"Season $season","seasonNumber":$season}"""
                            } else "[]"
                            """{"id":"$id","kind":"$kind","tmdbId":1,"tmdbCollectionId":$collection,"metadataLanguage":"fr-FR","title":"Detail $id","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"collection":[],"versions":[{"id":"version","label":"1080p","externalSubtitles":[]}],"children":$children}"""
                        }
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            rule.runOnIdle { model.openItem("seed") }
            rule.waitUntil(10000) { sagaCalls.get() == 1 }
            rule.onNodeWithText("Detail seed").assertIsDisplayed()
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.retry)).fetchSemanticsNodes().isNotEmpty() }
            failSaga.set(false)
            rule.onNodeWithText(text(R.string.retry)).activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Saga 1").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText("Saga seed") and hasClickAction()).assertDoesNotExist()
            rule.onAllNodesWithText("Offline peer", substring = true).assertCountEquals(0)
            rule.onNodeWithText(text(R.string.play)).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            rule.onNodeWithText(text(R.string.play)).performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNode(isFocused() and hasText("Saga ", substring = true)).assertExists()
            rule.onNode(isFocused() and hasText("Saga seed")).assertDoesNotExist()
            rule.onNodeWithText("Saga seed").assertIsDisplayed()
            rule.onNodeWithText(text(R.string.this_movie)).assertIsDisplayed()
            screenshot("detail-tmdb-saga-current")
            rule.onNodeWithText("Saga 1").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            // The remote skips the open movie: left of Saga 1 is the side rail, and coming back lands on Saga 1.
            rule.onNodeWithText("Saga 1").performKeyInput { pressKey(Key.DirectionLeft) }
            rule.waitForIdle()
            rule.onNode(isFocused() and hasText("Saga ", substring = true)).assertDoesNotExist()
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            rule.onNodeWithText("Saga 1").assertIsFocused()
            // The focused card, which grows, stays whole: right of the text's edge, left of the page margin, above the bottom.
            val screen = rule.onRoot().getBoundsInRoot()
            val titleStart = rule.onNodeWithText(text(R.string.tmdb_collection)).getBoundsInRoot().left
            fun assertFocusedCardWhole() {
                val card = rule.onNode(isFocused()).getBoundsInRoot()
                assertTrue("card starts at ${card.left}, text at $titleStart", card.left >= titleStart - 1.dp)
                assertTrue("card ends at ${card.right} of ${screen.right}", card.right <= screen.right - 24.dp)
                assertTrue("card bottom at ${card.bottom} of ${screen.bottom}", card.bottom <= screen.bottom - 32.dp)
            }
            assertFocusedCardWhole()
            repeat(15) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) } }
            rule.onNodeWithText("Saga 16").assertIsFocused()
            assertFocusedCardWhole()
            screenshot("detail-tmdb-saga-last")
            repeat(15) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) } }
            rule.onNodeWithText("Saga 1").assertIsFocused()
            assertFocusedCardWhole()
            screenshot("detail-tmdb-saga-back-to-first")
            repeat(9) {
                rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            }
            rule.onNodeWithText("Saga 10").assertIsFocused().assertIsDisplayed()
            screenshot("detail-tmdb-saga")
            rule.onNodeWithText("Saga 10").performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(10000) { opened.get() == "saga-10" && !model.state.value.loading }
            rule.onNodeWithText("Detail saga-10").assertIsDisplayed()
            rule.onAllNodesWithText(text(R.string.tmdb_collection)).assertCountEquals(0)
            val beforeAlone = sagaCalls.get()
            rule.runOnIdle { model.openItem("alone") }
            rule.waitUntil(10000) { sagaCalls.get() > beforeAlone }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.tmdb_collection)).fetchSemanticsNodes().isEmpty() }
            rule.onNodeWithText("Detail alone").assertIsDisplayed()
            val calls = sagaCalls.get()
            for (kind in listOf("series", "season", "episode", "video")) {
                rule.runOnIdle { model.openItem(kind) }
                rule.waitUntil(10000) { (model.state.value.screen as? Screen.Detail)?.item?.id == kind && !model.state.value.loading }
                rule.onAllNodesWithText(text(R.string.tmdb_collection)).assertCountEquals(0)
                assertEquals(calls, sagaCalls.get())
                if (kind == "series") {
                    rule.onNodeWithText(text(R.string.seasons)).assertIsDisplayed()
                    val screen = rule.onRoot().getBoundsInRoot()
                    val titleStart = rule.onNodeWithText(text(R.string.seasons)).getBoundsInRoot().left
                    fun assertFocusedSeasonWhole() {
                        val card = rule.onNode(isFocused()).getBoundsInRoot()
                        assertTrue("season starts at ${card.left}, title at $titleStart", card.left >= titleStart - 1.dp)
                        assertTrue("season ends at ${card.right} of ${screen.right}", card.right <= screen.right - 24.dp)
                        assertTrue("season bottom at ${card.bottom} of ${screen.bottom}", card.bottom <= screen.bottom - 32.dp)
                    }
                    rule.onNodeWithText("Season 1").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                    assertFocusedSeasonWhole()
                    screenshot("detail-seasons-first")
                    repeat(15) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) } }
                    rule.onNodeWithText("Season 16").assertIsFocused()
                    assertFocusedSeasonWhole()
                    screenshot("detail-seasons-last")
                    repeat(15) { rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) } }
                    rule.onNodeWithText("Season 1").assertIsFocused()
                    assertFocusedSeasonWhole()
                    screenshot("detail-seasons-back-to-first")
                }
            }
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Login }
        }
    }

    @Test fun startedTitleKeepsTheDetailLayout() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val versions = """[{"id":"version","label":"1080p","externalSubtitles":[],"audio":[{"index":1,"language":"en","codec":"aac","channels":2,"default":true},{"index":2,"language":"fr","codec":"aac","channels":2}],"subtitles":[{"index":5,"language":"fr","codec":"subrip"}]}]"""
                    fun film(id: String, position: Int) = """{"id":"$id","kind":"movie","title":"Alien","overview":"A crew encounters an unknown life form.","year":1979,"runtimeMinutes":117,"rating":7.53,"positionSeconds":$position,"resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":$versions,"children":[]}"""
                    val body = when {
                        path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        path == "/api/v1/auth/login" -> """{"accessToken":"started-fixture","refreshToken":"started-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        path == "/api/v1/auth/logout" -> "{}"
                        path == "/api/v1/server" -> """{"id":"local"}"""
                        path == "/api/v1/libraries" -> """{"items":[]}"""
                        path == "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":1}"""
                        path == "/api/v1/items/fresh" -> film("fresh", 0)
                        path == "/api/v1/items/started" -> film("started", 3725)
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            fun open(id: String, play: String) {
                // Navigation is ignored while the previous screen reloads.
                rule.waitUntil(10000) { !model.state.value.loading }
                rule.runOnIdle { model.openItem(id) }
                rule.waitUntil(10000) { rule.onAllNodesWithText(play).fetchSemanticsNodes().isNotEmpty() }
            }
            open("fresh", text(R.string.play))
            val freshPlay = rule.onNodeWithText(text(R.string.play)).getUnclippedBoundsInRoot()
            val freshAudio = rule.onNodeWithContentDescription(text(R.string.audio)).getUnclippedBoundsInRoot()
            rule.onAllNodesWithContentDescription(text(R.string.restart)).assertCountEquals(0)
            rule.runOnIdle { model.back() }
            // Resuming adds a restart button: the actions stay on one line and the pickers below do not move.
            val resume = rule.activity.getString(R.string.resume, "1:02:05")
            open("started", resume)
            rule.onNodeWithText(String.format(Locale.getDefault(), "%.1f", 7.5)).assertIsDisplayed()
            screenshot("detail-started")
            val play = rule.onNodeWithText(resume).getUnclippedBoundsInRoot()
            assertEquals(freshPlay.top, play.top)
            assertEquals(freshPlay.height, play.height)
            for (action in listOf(rule.onNodeWithContentDescription(text(R.string.restart)), rule.onNodeWithContentDescription(text(R.string.mark_watched)),
                rule.onNodeWithContentDescription(text(R.string.add_to_watchlist)))) {
                val bounds = action.assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue(bounds.top >= play.top && bounds.bottom <= play.bottom)
            }
            assertEquals(freshAudio.top, rule.onNodeWithContentDescription(text(R.string.audio)).getUnclippedBoundsInRoot().top)
            // Left from the first action unfolds the rail; right goes back to that action, though the rail covers the page.
            val resumeButton = rule.onNodeWithText(resume)
            resumeButton.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            resumeButton.performKeyInput { pressKey(Key.DirectionLeft) }
            rule.waitUntil(5000) { rule.onAllNodesWithText(text(R.string.sign_out)).fetchSemanticsNodes().isNotEmpty() }
            resumeButton.assertIsNotFocused()
            screenshot("rail-transparent")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rule.waitUntil(5000) { rule.onAllNodesWithText(text(R.string.sign_out)).fetchSemanticsNodes().isEmpty() }
            resumeButton.assertIsDisplayed()
            assertTrue(model.state.value.screen is Screen.Detail)
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun catalogShowsSixCardsPerRow() {
        val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
        val query = CatalogQuery(CatalogKind.MOVIES)
        val items = (1..7).map { ItemCard("feature-$it", "movie", "Feature $it") }
        val page = ItemPage(items, items.size, 0, items.size)
        val list = CatalogList(model.viewModelScope, model.api, query, page)
        val screen = Screen.Catalog(Library("fixture", "Movies", "movies"), page, query, list)
        try {
            rule.runOnUiThread {
                rule.activity.setContent { PlysTheme { CatalogApp(model, CatalogState(screen = screen)) } }
            }
            rule.waitUntil(10000) { rule.onAllNodesWithText("Feature 7").fetchSemanticsNodes().isNotEmpty() }
            val first = rule.onNodeWithText("Feature 1").assertIsDisplayed().getUnclippedBoundsInRoot()
            val sixth = rule.onNodeWithText("Feature 6").assertIsDisplayed().getUnclippedBoundsInRoot()
            val seventh = rule.onNodeWithText("Feature 7").getUnclippedBoundsInRoot()
            assertEquals(first.top, sixth.top)
            assertTrue("The seventh card starts a new row", seventh.top > first.bottom)
            assertEquals(first.left, seventh.left)
        } finally {
            list.close()
        }
    }

    @Test fun globalSearchFromHomeAndSideRail() {
        val queries = java.util.concurrent.ConcurrentLinkedQueue<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val body = when (url.encodedPath) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/login" -> """{"accessToken":"global-search","refreshToken":"global-search-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        "/api/v1/auth/logout" -> "{}"
                        "/api/v1/server" -> """{"id":"local"}"""
                        "/api/v1/libraries" -> """{"items":[]}"""
                        "/api/v1/me/home" -> "{}"
                        "/api/v1/search" -> {
                            val query = checkNotNull(url.queryParameter("query"))
                            queries.add(query)
                            """{"groups":[{"kind":"movies","items":[{"id":"first","kind":"movie","title":"$query movie 1"},{"id":"second","kind":"movie","title":"$query movie 2"}],"total":2},{"kind":"series","items":[{"id":"series","kind":"series","title":"$query series"}],"total":1}]}"""
                        }
                        "/api/v1/items/second" -> """{"id":"second","kind":"movie","title":"Home movie 2","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[{"id":"version","label":"1080p","externalSubtitles":[]}],"children":[]}"""
                        else -> if (url.encodedPath.startsWith("/api/v1/kinds/")) """{"items":[],"total":0,"offset":0,"limit":20}"""
                            else return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val address = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(address, "viewer", "fixture-password") }
            try {
                rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
                val globalSearch = hasContentDescription(text(R.string.search_everything))
                val field = rule.onNode(globalSearch)
                val input = rule.onNode(hasSetTextAction() and hasAnyAncestor(globalSearch), useUnmergedTree = true)
                rule.onNodeWithText(text(R.string.movies)).assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
                field.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
                for (query in listOf("Home", "Rail")) {
                    input.assertIsFocused().performTextReplacement(query)
                    rule.waitUntil(5000) { model.state.value.search.result?.groups?.firstOrNull()?.items?.firstOrNull()?.title == "$query movie 1" }
                    input.assertIsFocused()
                    rule.onNodeWithText("$query movie 1").assertIsDisplayed()
                    rule.onNodeWithText("$query series").assertExists()
                    input.performImeAction()
                    // Validating the search focuses its first match, once the results are laid out.
                    val first = hasText("$query movie 1") and isFocused()
                    rule.waitUntil(5000) { rule.onAllNodes(first).fetchSemanticsNodes().isNotEmpty() }
                    rule.onNode(first).performKeyInput { pressKey(Key.DirectionUp) }
                    field.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
                    rule.onNode(hasText("$query movie 1").or(hasText("$query movie 2")) and isFocused()).assertExists()
                    if (rule.onAllNodes(hasText("$query movie 1") and isFocused()).fetchSemanticsNodes().isNotEmpty()) {
                        rule.onNodeWithText("$query movie 1").performKeyInput { pressKey(Key.DirectionRight) }
                    }
                    val second = rule.onNodeWithText("$query movie 2").assertIsFocused()
                    if (query == "Home") {
                        second.performKeyInput { pressKey(Key.DirectionCenter) }
                        rule.waitUntil(10000) { model.state.value.screen is Screen.Detail && !model.state.value.loading }
                        rule.waitForIdle()
                        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
                        second.assertIsFocused()
                        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        rule.waitUntil(5000) { model.state.value.search.query.isEmpty() }
                        val railSearch = text(R.string.search)
                        rule.onNode((hasContentDescription(railSearch) or hasText(railSearch)) and hasClickAction()).activate()
                        rule.waitUntil(5000) { model.state.value.screen == Screen.Search }
                    }
                }
                assertEquals(listOf("Home", "Rail"), queries.toList())
                rule.waitForIdle()
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
                assertEquals("", model.state.value.search.query)
            } finally {
                rule.runOnIdle { model.logout() }
                rule.waitUntil(10000) { model.state.value.screen == Screen.Login && !model.state.value.loading }
            }
        }
    }

    @Test fun catalogSearchKeepsFocusAndDebouncesRequests() {
        val searchRequests = AtomicInteger()
        val lastSearch = AtomicReference("")
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    if (url.encodedPath == "/api/v1/kinds/movies/items") {
                        url.queryParameter("query")?.takeIf(String::isNotBlank)?.let { query ->
                            lastSearch.set(query)
                            searchRequests.incrementAndGet()
                        }
                        return MockResponse().setHeader("Content-Type", "application/json")
                            .setBody("""{"items":[],"total":0,"offset":0,"limit":40}""")
                    }
                    val body = when (url.encodedPath) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/login" -> """{"accessToken":"search-fixture","refreshToken":"search-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        "/api/v1/auth/logout" -> "{}"
                        "/api/v1/server" -> """{"id":"local"}"""
                        "/api/v1/libraries" -> """{"items":[]}"""
                        "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            rule.runOnIdle { model.openKind(CatalogKind.MOVIES) }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Catalog && !model.state.value.loading }

            val searchLabel = text(R.string.search)
            val searchInput = rule.onNode(hasSetTextAction() and hasAnyAncestor(hasContentDescription(searchLabel)), useUnmergedTree = true)
            rule.onAllNodesWithContentDescription(searchLabel).onLast().activate()
            rule.waitUntil(5000) { searchInput.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false } }
            searchInput.performTextReplacement("Ali")
            searchInput.performTextReplacement("Alien")
            rule.waitUntil(5000) { searchRequests.get() > 0 }
            assertEquals(1, searchRequests.get())
            assertEquals("Alien", lastSearch.get())
            searchInput.assertIsFocused()

            searchInput.performTextInput("!")
            rule.waitUntil(5000) { searchRequests.get() == 2 }
            assertEquals("Alien!", lastSearch.get())
            searchInput.assertIsFocused()
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun seriesNamesItsServerAndSwitchesToAnother() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    fun item(id: String, kind: String, rest: String) = """{"id":"$id","kind":"$kind","title":"Title $id","resumeSelection":null,"directorCredits":[],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],$rest}"""
                    fun series(id: String, episode: String) = item(id, "series", """"versions":[],"children":[{"id":"season-$id","kind":"season","title":"Season 1","seasonNumber":1}],"playTarget":{"id":"$episode","kind":"episode","title":"Pilot","positionSeconds":0,"resume":false,"rewatch":false}""")
                    fun episode(id: String, label: String) = item(id, "episode", """"versions":[{"id":"v-$id","label":"$label","externalSubtitles":[]}],"children":[]""")
                    val body = when (path) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/login" -> """{"accessToken":"series-fixture","refreshToken":"series-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        "/api/v1/auth/logout" -> "{}"
                        "/api/v1/server" -> """{"id":"local","name":"Home"}"""
                        "/api/v1/libraries" -> """{"items":[]}"""
                        "/api/v1/me/home" -> """{"continueWatching":[],"nextUp":[]}"""
                        "/api/v1/items/here" -> series("here", "e-here")
                        "/api/v1/items/there" -> series("there", "e-there")
                        "/api/v1/items/e-here" -> episode("e-here", "1080p")
                        "/api/v1/items/e-there" -> episode("e-there", "720p")
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            val serverAddress = server.url("/").toString()
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.login(serverAddress, "viewer", "fixture-password") }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Home && !model.state.value.loading }
            // Both copies are read from the same fixture: only the names tell the servers apart.
            val home = ServerRef("local", "Home", itemId = "here")
            val friend = ServerRef("peer", "Friend", itemId = "there")
            rule.runOnIdle { model.openItem("here", home, listOf(home, friend)) }
            rule.waitUntil(10000) { rule.onAllNodesWithText("Home · 1080p", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            screenshot("detail-series-version")
            rule.onNodeWithContentDescription(text(R.string.version)).activate()
            rule.onNodeWithText("Friend").activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Friend · 720p", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Title there").assertIsDisplayed()
            rule.onNodeWithContentDescription(text(R.string.version)).activate()
            rule.onNodeWithText("Home").assertIsDisplayed()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { model.state.value.screen is Screen.Login }
        }
    }

    @Test fun homeKindsFiltersAndFocus() {
        val filtered = AtomicBoolean(false)
        val appended = AtomicBoolean(false)
        val playbackRequest = AtomicReference<JSONObject?>(null)
        val longTitle = "A title that is deliberately longer than the width of one television poster"
        val artwork = Bitmap.createBitmap(180, 270, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(54, 91, 112)) }
        val imageBytes = ByteArrayOutputStream().also { artwork.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    if (url.encodedPath == "/poster.png") return MockResponse().setHeader("Content-Type", "image/png").setBody(okio.Buffer().write(imageBytes))
                    if (url.encodedPath == "/api/v1/stream/session/subtitles/9.vtt") return MockResponse().setBody("WEBVTT\n\n00:00:00.000 --> 00:00:07.900\nSubtitle fixture\n")
                    if (url.encodedPath.startsWith("/api/v1/stream/session/")) {
                        val file = url.encodedPath.substringAfter("/api/v1/stream/session/")
                        if (!file.matches(Regex("(index\\.m3u8|init\\.mp4|seg_[0-9]{2}\\.m4s)"))) return MockResponse().setResponseCode(404)
                        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("hls/$file").use { it.readBytes() }
                        return MockResponse().setHeader("Content-Type", if (file.endsWith("m3u8")) "application/vnd.apple.mpegurl" else "video/mp4").setBody(okio.Buffer().write(bytes))
                    }
                    val body = when (url.encodedPath) {
                        "/api/v1/setup/status" -> """{"needsSetup":false}"""
                        "/api/v1/auth/login", "/api/v1/auth/refresh" -> """{"accessToken":"fixture","refreshToken":"fixture-refresh","user":{"id":"viewer","username":"Viewer","locale":"en"}}"""
                        "/api/v1/auth/logout" -> "{}"
                        "/api/v1/server" -> """{"id":"local","name":"Home"}"""
                        "/api/v1/libraries" -> """{"items":[{"id":"library","name":"Living room","kind":"movies"}]}"""
                        "/api/v1/me/home" -> """{"continueWatching":[{"id":"film","kind":"movie","title":"Resume movie","positionSeconds":120,"durationSeconds":7200,"source":{"serverId":"local","serverName":"Home","itemId":"film"}}],"nextUp":[{"id":"episode","kind":"episode","title":"Episode two","showTitle":"A series","source":{"serverId":"local","itemId":"episode"}}]}"""
                        "/api/v1/kinds/movies/items" -> {
                            if (url.queryParameter("filters")?.contains("878") == true) filtered.set(true)
                            val offset = url.queryParameter("offset")?.toIntOrNull() ?: 0
                            val limit = url.queryParameter("limit")?.toIntOrNull() ?: 40
                            if (offset >= 40) appended.set(true)
                            val items = JSONArray()
                            for (index in offset until minOf(offset + limit, 65)) {
                                items.put(JSONObject().put("id", if (index == 0) "film" else "film-$index").put("kind", "movie")
                                    .put("title", when (index) { 0 -> "Alien"; 1 -> longTitle; else -> "Feature $index" })
                                    .put("year", 1979 + index).put("posterUrl", server.url("/poster.png").toString()))
                            }
                            JSONObject().put("items", items).put("total", 65).put("offset", offset).put("limit", limit).toString()
                        }
                        "/api/v1/kinds/series/items" -> """{"items":[],"total":0,"offset":0,"limit":1}"""
                        "/api/v1/kinds/other/items" -> """{"items":[],"total":2,"offset":0,"limit":1,"unavailableServers":1}"""
                        "/api/v1/kinds/movies/filters" -> """{"options":{"genres":[{"id":"878","label":"Science-fiction"},{"id":"18","label":"Drama"}]}}"""
                        "/api/v1/items/film" -> """{"id":"film","kind":"movie","title":"Alien","posterUrl":"/poster.png","overview":"A crew encounters an unknown life form.","year":1979,"cast":[{"name":"Sigourney Weaver","character":"Ripley"},{"name":"Tom Skerritt","character":"Dallas"}],"directors":["Ridley Scott"],"resumeSelection":null,"directorCredits":[{"name":"Ridley Scott","photoUrl":null}],"originalLanguage":null,"imdbRating":null,"logoUrl":null,"inWatchlist":false,"tmdbCollectionId":null,"collection":[],"versions":[{"id":"version","label":"1080p","externalSubtitles":[],"audio":[{"index":1,"language":"en","codec":"aac","channels":2,"default":true},{"index":2,"language":"fr","codec":"aac","channels":2}],"subtitles":[{"index":5,"language":"fr","codec":"subrip"}]},{"id":"alt","label":"720p","externalSubtitles":[],"audio":[{"index":4,"language":"en","codec":"aac","channels":2,"default":true},{"index":7,"language":"fr","codec":"aac","channels":2}],"subtitles":[{"index":9,"language":"fr","codec":"subrip"},{"index":10,"language":"fr","codec":"hdmv_pgs_subtitle","imageBased":true}]}],"children":[]}"""
                        "/api/v1/playback/sessions" -> {
                            playbackRequest.set(JSONObject(request.body.readUtf8()))
                            """{"id":"session","playlistUrl":"/api/v1/stream/session/index.m3u8","start":0,"duration":8,"subtitleUrl":"/api/v1/stream/session/subtitles/9.vtt","burnedSubtitle":false}"""
                        }
                        "/api/v1/playback/sessions/session", "/api/v1/items/film/progress" -> "{}"
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                }
            }
            server.start()
            rule.waitUntil(10000) { rule.onAllNodes(hasText(text(R.string.sign_in))).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(text(R.string.brand)).assertIsDisplayed()
            screenshot("login")
            for ((resource, value) in listOf(
                R.string.server to server.url("/").toString(),
                R.string.username to "viewer",
                R.string.password to "fixture-password",
            )) {
                rule.onNodeWithTag("login-field-${text(resource)}").performClick()
                rule.onNodeWithTag("login-input-${text(resource)}", useUnmergedTree = true).performTextReplacement(value)
                rule.onNodeWithTag("login-input-${text(resource)}", useUnmergedTree = true).performImeAction()
            }
            rule.onNodeWithText(text(R.string.sign_in)).activate()
            try {
                rule.waitUntil(10000) { rule.onAllNodesWithText("Resume movie").fetchSemanticsNodes().isNotEmpty() }
            } catch (failure: Throwable) {
                rule.onRoot().printToLog("PlysJourney")
                screenshot("failure")
                throw failure
            }
            val titleCount = { count: Int -> rule.activity.resources.getQuantityString(R.plurals.title_count, count, count) }
            val homeList = rule.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            homeList.performScrollToNode(hasText(text(R.string.movies)))
            rule.waitUntil(10000) { rule.onAllNodesWithText(titleCount(65)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(titleCount(0)).assertIsDisplayed()
            rule.waitUntil(10000) { rule.onAllNodesWithText("≥ ${titleCount(2)}").fetchSemanticsNodes().isNotEmpty() }
            screenshot("home")
            // The latest additions follow the libraries.
            homeList.performScrollToNode(hasText(text(R.string.recent_movies)))
            rule.onNodeWithText(text(R.string.recent_movies)).assertIsDisplayed()
            homeList.performScrollToNode(hasText(text(R.string.movies)))
            rule.onNodeWithText(text(R.string.other)).assertIsDisplayed()
            rule.onNodeWithText(text(R.string.movies)).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            rule.onNodeWithText(text(R.string.movies)).performKeyInput { pressKey(Key.DirectionRight) }
            rule.onNodeWithText(text(R.string.series)).assertIsFocused()
            rule.onNodeWithText(text(R.string.movies)).activate()
            rule.waitUntil(10000) { rule.onAllNodesWithContentDescription(text(R.string.search)).fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(10000) { rule.onAllNodesWithText("Alien").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Plys TV").assertCountEquals(0)
            rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
            rule.onAllNodesWithText(text(R.string.back)).assertCountEquals(0)
            val sortBounds = rule.onNodeWithText("${text(R.string.sort)} : ${text(R.string.sort_title)}").getUnclippedBoundsInRoot()
            val searchHeight = sortBounds.bottom - sortBounds.top
            val searchHeightPx = searchHeight.value * rule.activity.resources.displayMetrics.density
            val searchNodes = rule.onAllNodesWithContentDescription(text(R.string.search)).fetchSemanticsNodes()
            assertTrue(searchNodes.any { node ->
                kotlin.math.abs((node.boundsInRoot.bottom - node.boundsInRoot.top) - searchHeightPx) < 1f
            })
            screenshot("catalog")
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(longTitle).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            val grid = rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            grid.performScrollToIndex(35)
            rule.waitUntil(10000) { appended.get() }
            rule.waitUntil(10000) {
                grid.performScrollToIndex(55)
                rule.onAllNodesWithText("Feature 55").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot("catalog-scrolled")
            // Down from the last row stays on the grid instead of reaching the rail's sign out button.
            grid.performScrollToIndex(64)
            rule.onNodeWithText("Feature 64").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            rule.onNodeWithText("Feature 64").performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText("Feature 64").assertIsFocused()
            rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
            val toolbarSearch = hasContentDescription(text(R.string.search)) and hasAnyDescendant(hasSetTextAction())
            val searchBox = rule.onNode(toolbarSearch)
            val searchInput = rule.onNode(hasSetTextAction() and hasAnyAncestor(hasContentDescription(text(R.string.search))), useUnmergedTree = true)
            // Back from the scrolled grid returns to the top on the search, without editing it, and stays on the catalog.
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rule.waitUntil(5000) { rule.onAllNodes(toolbarSearch and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            searchInput.assertIsNotFocused()
            rule.onNodeWithText("Alien").assertIsDisplayed()
            // Up from the grid focuses the search without editing it; up again stays there; OK starts editing.
            rule.onNodeWithText("Alien").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            rule.onNodeWithText("Alien").performKeyInput { pressKey(Key.DirectionUp) }
            searchBox.assertIsFocused()
            searchInput.assertIsNotFocused()
            searchBox.performKeyInput { pressKey(Key.DirectionUp) }
            searchBox.assertIsFocused()
            rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
            // Down from the wide search field reaches the first card, not the one level with its centre.
            searchBox.performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithText("Alien").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
            searchBox.assertIsFocused()
            searchBox.performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(5000) { searchInput.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false } }
            searchInput.performImeAction()
            searchInput.assertIsNotFocused()
            searchBox.assertIsFocused()
            rule.onNodeWithText(rule.activity.getString(R.string.filters_count, 0)).activate()
            val dialogInput = hasSetTextAction() and hasAnyAncestor(isDialog())
            rule.onAllNodes(dialogInput).assertCountEquals(0)
            val filterList = rule.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
            val numericLabel = text(R.string.filter_from)
            filterList.performScrollToNode(hasText(numericLabel))
            rule.onNodeWithText(numericLabel).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            rule.onAllNodes(dialogInput).assertCountEquals(0)
            rule.onNodeWithText(numericLabel).activate()
            rule.onNode(dialogInput).performTextReplacement("2000")
            rule.onNode(dialogInput).performImeAction()
            rule.onAllNodes(dialogInput).assertCountEquals(0)
            val genreLabel = text(R.string.filter_genres)
            filterList.performScrollToNode(hasText(genreLabel))
            val genreBounds = rule.onNodeWithText(genreLabel).fetchSemanticsNode().boundsInRoot
            val excludedGenreBounds = rule.onNodeWithText(text(R.string.filter_excluded_genres)).fetchSemanticsNode().boundsInRoot
            assertEquals(genreBounds.top, excludedGenreBounds.top, 1f)
            assertTrue(excludedGenreBounds.left > genreBounds.right)
            screenshot("filters")
            rule.onNodeWithText(genreLabel).activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Science-fiction").fetchSemanticsNodes().isNotEmpty() }
            // The picker's search field is passed over without opening the keyboard.
            rule.onAllNodes(dialogInput and isFocused()).assertCountEquals(0)
            rule.onNodeWithText("Science-fiction").activate()
            rule.onNodeWithText("${text(R.string.filter_genres)} : Science-fiction").activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Drama").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Science-fiction").assertCountEquals(1)
            screenshot("filter-options")
            rule.onNodeWithText("Drama").activate()
            rule.onNodeWithText("${text(R.string.filter_genres)} : Drama").activate()
            rule.waitUntil(10000) { rule.onAllNodesWithText("Science-fiction").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Science-fiction").activate()
            rule.onAllNodesWithText(text(R.string.apply)).onLast().activate()
            rule.waitUntil(10000) { filtered.get() }
            rule.onNodeWithText(rule.activity.getString(R.string.filters_count, 2)).assertIsDisplayed()
            val firstFilterChip = rule.onNodeWithText(rule.activity.getString(
                R.string.remove_filter, "${text(R.string.filter_genres)}: Science-fiction",
            ))
            firstFilterChip.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            firstFilterChip.assertIsFocused()
            val filterChipRow = rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            val chipBounds = firstFilterChip.getUnclippedBoundsInRoot()
            val rowBounds = filterChipRow.getUnclippedBoundsInRoot()
            assertTrue(chipBounds.left >= rowBounds.left && chipBounds.right <= rowBounds.right)
            rule.onNodeWithText("Alien").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            assertTrue(rule.onNodeWithText("Alien").getUnclippedBoundsInRoot().bottom <= grid.getUnclippedBoundsInRoot().bottom)
            screenshot("catalog-focused")
            rule.onNodeWithText("Alien").performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.play)).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Plys TV").assertCountEquals(0)
            rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
            rule.onAllNodesWithText(text(R.string.back)).assertCountEquals(0)
            // The overview, the play button and the tracks fit above the fold; the cast follows when scrolling down.
            val detailList = rule.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            rule.onNodeWithText("A crew encounters an unknown life form.").assertIsDisplayed()
            detailList.performScrollToNode(hasText("Sigourney Weaver"))
            rule.onNodeWithText("Sigourney Weaver").assertIsDisplayed()
            rule.onNodeWithText("Tom Skerritt").assertIsDisplayed()
            // Directors follow the cast, each in a disc; the page scrolls down to them.
            detailList.performScrollToNode(hasText("Ridley Scott"))
            rule.onNodeWithText(text(R.string.directors_title)).assertIsDisplayed()
            val director = rule.onNodeWithText("Ridley Scott")
            director.assertIsDisplayed()
            assertTrue(director.getUnclippedBoundsInRoot().top > rule.onNodeWithText("Sigourney Weaver").getUnclippedBoundsInRoot().bottom)
            detailList.performScrollToIndex(0)
            rule.onNodeWithContentDescription(text(R.string.version)).activate()
            // Opened from a card that names no server: the signed-in one is named all the same.
            rule.onNodeWithText("Home · 720p").activate()
            rule.onNodeWithContentDescription(text(R.string.audio)).activate()
            rule.onNodeWithText("${fr.plys.tv.ui.languageName("fr")} · AAC · 2.0").activate()
            rule.onNodeWithContentDescription(text(R.string.subtitles)).activate()
            rule.onNodeWithText("${fr.plys.tv.ui.languageName("fr")} · SUBRIP").activate()
            screenshot("detail")
            rule.onNodeWithText(text(R.string.play)).activate()
            rule.waitUntil(10000) { playbackRequest.get() != null }
            assertEquals("alt", playbackRequest.get()!!.getString("versionId"))
            assertEquals(7, playbackRequest.get()!!.getInt("audioIndex"))
            assertEquals(9, playbackRequest.get()!!.getInt("subtitleIndex"))
            // The fixture really plays: assets/hls is an 8 s test pattern with a stereo tone, made with FFmpeg.
            fun player() = findView<PlayerView>(rule.activity.window.decorView)?.player as? androidx.media3.exoplayer.ExoPlayer
            rule.waitUntil(20000) { rule.runOnIdle { player()?.playbackState == androidx.media3.common.Player.STATE_READY } }
            rule.runOnIdle { player()!!.pause() }
            rule.runOnIdle { assertEquals(2, player()!!.audioFormat?.channelCount) }
            // The subtitle is drawn, and stays above the controls.
            rule.waitUntil(5000) { rule.onAllNodesWithTag("player-timeline").fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(5000) { rule.runOnIdle { subtitleBottom() != null } }
            val subtitleBottom = rule.runOnIdle { subtitleBottom()!! }
            val controlsTop = rule.onNodeWithTag("player-timeline").fetchSemanticsNode().boundsInWindow.top
            assertTrue("Subtitle ends at $subtitleBottom, controls start at $controlsTop", subtitleBottom <= controlsTop)
            screenshot("player-states/controls")
            rule.onNodeWithContentDescription(text(R.string.forward)).activate()
            rule.waitUntil(1000) { rule.onAllNodesWithText(rule.activity.getString(R.string.seek_by, "+10"), substring = true).fetchSemanticsNodes().isNotEmpty() }
            screenshot("player-states/controls-seeking")
            // There is no stop button any more: back closes the paused player.
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.play)).fetchSemanticsNodes().isNotEmpty() }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            rule.waitUntil(10000) { rule.onAllNodesWithText(rule.activity.getString(R.string.filters_count, 2)).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(filtered.get())
            val model = ViewModelProvider(rule.activity)[CatalogViewModel::class.java]
            rule.waitUntil(10000) { !model.state.value.loading }
            rule.runOnIdle { model.logout() }
            rule.waitUntil(10000) { rule.onAllNodesWithText(text(R.string.sign_in)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    private inline fun <reified T : View> findView(root: View): T? {
        val views = ArrayDeque(listOf(root))
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view is T) return view
            if (view is ViewGroup) for (index in 0 until view.childCount) views.add(view.getChildAt(index))
        }
        return null
    }

    /** Bottom, in the window, of the subtitle text actually drawn; null while there is none. */
    private fun subtitleBottom(): Int? {
        val view = findView<SubtitleCueView>(rule.activity.window.decorView)?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val drawn = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(drawn))
        val pixels = IntArray(view.width * view.height)
        drawn.getPixels(pixels, 0, view.width, 0, 0, view.width, view.height)
        val last = pixels.indexOfLast { it != 0 }
        if (last < 0) return null
        val position = IntArray(2)
        view.getLocationInWindow(position)
        return position[1] + last / view.width + 1
    }
}

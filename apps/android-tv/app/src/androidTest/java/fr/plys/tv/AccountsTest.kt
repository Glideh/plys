package fr.plys.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.ui.CatalogViewModel
import fr.plys.tv.ui.Screen
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Two accounts on one server, driven with the remote. */
@OptIn(ExperimentalTestApi::class)
class AccountsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val model by lazy { ViewModelProvider(rule.activity)[CatalogViewModel::class.java] }
    private val refreshed = Collections.synchronizedList(mutableListOf<String>())

    private fun text(resource: Int, vararg values: Any) = rule.activity.getString(resource, *values)

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun back() {
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    }

    private fun await(matches: (Screen) -> Boolean) {
        rule.waitUntil(10_000) { model.state.value.let { !it.loading && matches(it.screen) } }
        rule.waitForIdle()
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        val output = File(rule.activity.getExternalFilesDir(null), "$name.png")
        output.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val avatar: ByteArray = ByteArrayOutputStream().also {
        val image = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(image).drawColor(android.graphics.Color.rgb(200, 90, 40))
        image.compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    private fun session(id: String, name: String): String {
        val picture = if (id == "ana") ""","avatarUpdatedAt":"2026-12-01T10:00:00Z"""" else ""
        return """{"accessToken":"$id","refreshToken":"$id-token","user":{"id":"$id","username":"$id","displayName":"$name","locale":"en"$picture}}"""
    }

    private val answers = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl!!.encodedPath
            val sent = request.body.readUtf8()
            val body = when {
                path == "/api/v1/setup/status" -> """{"needsSetup":false}"""
                path == "/api/v1/auth/login" -> when {
                    "wrong" in sent -> return MockResponse().setResponseCode(401)
                    "ana" in sent -> session("ana", "Ana")
                    else -> session("bob", "Bob")
                }
                path == "/api/v1/auth/refresh" -> {
                    refreshed += sent
                    if ("ana" in sent) session("ana", "Ana") else session("bob", "Bob")
                }
                path == "/api/v1/auth/logout" -> "{}"
                path == "/api/v1/server" -> """{"id":"local","version":"1.0.0"}"""
                path == "/api/v1/libraries" -> """{"items":[]}"""
                path == "/api/v1/me/home" -> {
                    val user = request.getHeader("Authorization")!!.removePrefix("Bearer ")
                    """{"continueWatching":[{"id":"r","kind":"movie","title":"Movie of $user","source":{"serverId":"local"}}],"nextUp":[]}"""
                }
                path.startsWith("/api/v1/kinds/") -> """{"items":[],"total":0,"offset":0,"limit":20}"""
                path == "/api/v1/images/avatars/ana" -> return MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(avatar))
                else -> return MockResponse().setResponseCode(404)
            }
            return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        }
    }

    @Test fun accountsAreAddedSwitchedAndSignedOutWithTheRemote() {
        MockWebServer().use { server ->
            server.dispatcher = answers
            server.start()
            val address = server.url("/").toString()
            try {
                rule.waitUntil(10_000) { !model.state.value.loading }
                rule.runOnIdle { model.login(address, "ana", "password") }
                await { it is Screen.Home }
                rule.onNodeWithText("Movie of ana").assertIsFocused()
                rule.onNodeWithTag("rail-avatar", useUnmergedTree = true).assertIsDisplayed()

                // Left enters the rail on the current section; the account sits just above the sign-out.
                press(Key.DirectionLeft)
                repeat(6) { press(Key.DirectionDown) }
                rule.onNodeWithText("Ana").assertIsFocused()
                screenshot("accounts-rail")
                val account = rule.onNodeWithText("Ana").fetchSemanticsNode().boundsInRoot
                assertTrue(account.bottom <= rule.onNodeWithText(text(R.string.sign_out)).fetchSemanticsNode().boundsInRoot.top)
                press(Key.DirectionCenter)
                await { it == Screen.Accounts }
                rule.onNodeWithTag("account-0").assertIsFocused()

                // A refused sign-in stays on the form, and back returns to the accounts with the first one still open.
                press(Key.DirectionRight)
                rule.onNodeWithTag("account-add").assertIsFocused()
                press(Key.DirectionCenter)
                await { it == Screen.Login }
                rule.runOnIdle { model.login(address, "bob", "wrong") }
                rule.waitUntil(10_000) { !model.state.value.loading }
                assertEquals(Screen.Login, model.state.value.screen)
                rule.onNodeWithText(text(R.string.error_credentials)).assertIsDisplayed()
                back()
                await { it == Screen.Accounts }
                assertEquals("Ana", model.state.value.account?.name)

                rule.runOnIdle { model.addAccount() }
                rule.runOnIdle { model.login(address, "bob", "password") }
                await { it is Screen.Home }
                rule.onNodeWithText("Movie of bob").assertIsFocused()
                rule.onAllNodesWithText("Movie of ana").assertCountEquals(0)

                rule.runOnIdle { model.openAccounts() }
                await { it == Screen.Accounts }
                rule.onNodeWithTag("account-1").assertIsFocused()
                screenshot("accounts")
                // Pressed twice, the token is sent once: the server ends a session whose token is used again.
                press(Key.DirectionLeft)
                rule.onNodeWithTag("account-0").assertIsFocused()
                rule.runOnIdle { model.state.value.accounts[0].let { model.switchAccount(it); model.switchAccount(it) } }
                await { it is Screen.Home }
                assertEquals(1, refreshed.size)
                rule.onNodeWithText("Movie of ana").assertIsFocused()

                // Signed out, the other account is proposed rather than opened.
                rule.runOnIdle { model.logout() }
                await { it == Screen.Accounts }
                assertNull(model.state.value.account)
                rule.onNodeWithText(text(R.string.choose_account)).assertIsDisplayed()
                rule.onNodeWithTag("account-0").assertIsFocused()
                screenshot("accounts-signed-out")
                press(Key.DirectionDown)
                rule.onNodeWithTag("account-sign-out-0").assertIsFocused()
                press(Key.DirectionCenter)
                await { it == Screen.Login }
            } finally {
                while (model.state.value.accounts.isNotEmpty()) {
                    rule.runOnIdle { model.logout(model.state.value.accounts.first()) }
                    rule.waitUntil(10_000) { !model.state.value.loading }
                }
            }
        }
    }

    @Test fun eachAccountOnlySeesItsOwnSearches() {
        MockWebServer().use { server ->
            server.dispatcher = answers
            server.start()
            val address = server.url("/").toString()
            fun history() = model.state.value.searchHistory
            fun signIn(name: String) {
                rule.runOnIdle { model.login(address, name, "password") }
                await { it is Screen.Home }
            }
            try {
                rule.waitUntil(10_000) { !model.state.value.loading }
                signIn("ana")
                rule.runOnIdle { model.openSearch(); model.searchAgain("alien") }
                rule.waitForIdle()
                assertEquals(listOf("alien"), history())

                signIn("bob")
                assertEquals(emptyList<String>(), history())
                rule.runOnIdle { model.openSearch() }
                rule.waitForIdle()
                rule.onAllNodesWithText("alien").assertCountEquals(0)
                rule.runOnIdle { model.searchAgain("dune") }

                rule.runOnIdle { model.switchAccount(model.state.value.accounts.first { it.name == "Ana" }) }
                await { it is Screen.Home }
                assertEquals(listOf("alien"), history())

                // Signed out, no history is left in sight; signing in again finds it back.
                rule.runOnIdle { model.logout() }
                await { it == Screen.Accounts }
                assertEquals(emptyList<String>(), history())
                signIn("ana")
                assertEquals(listOf("alien"), history())
            } finally {
                while (model.state.value.accounts.isNotEmpty()) {
                    rule.runOnIdle { model.logout(model.state.value.accounts.first()) }
                    rule.waitUntil(10_000) { !model.state.value.loading }
                }
            }
        }
    }

    @Test fun theFocusStaysInTheListWhenAnAccountLeavesIt() {
        MockWebServer().use { server ->
            server.dispatcher = answers
            server.start()
            val address = server.url("/").toString()
            try {
                rule.waitUntil(10_000) { !model.state.value.loading }
                for (name in listOf("ana", "bob")) {
                    rule.runOnIdle { model.login(address, name, "password") }
                    await { it is Screen.Home }
                }
                rule.runOnIdle { model.openAccounts() }
                await { it == Screen.Accounts }
                rule.onNodeWithTag("account-sign-out-0").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                press(Key.DirectionCenter)
                rule.waitUntil(10_000) { !model.state.value.loading && model.state.value.accounts.size == 1 }
                rule.waitForIdle()
                assertEquals("Bob", model.state.value.account?.name)
                rule.onNodeWithTag("account-0").assertIsFocused()
            } finally {
                while (model.state.value.accounts.isNotEmpty()) {
                    rule.runOnIdle { model.logout(model.state.value.accounts.first()) }
                    rule.waitUntil(10_000) { !model.state.value.loading }
                }
            }
        }
    }
}

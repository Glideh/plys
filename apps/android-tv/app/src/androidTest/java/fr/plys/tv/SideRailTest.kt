package fr.plys.tv

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import fr.plys.tv.ui.FocusMemory
import fr.plys.tv.ui.LocalFocusMemory
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.ui.PlysTheme
import fr.plys.tv.ui.PlysButton
import fr.plys.tv.ui.Section
import fr.plys.tv.ui.SideRail
import fr.plys.tv.update.AvailableUpdate
import fr.plys.tv.update.UpdateState
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File

@OptIn(ExperimentalTestApi::class)
class SideRailTest {
    @get:Rule val rule = createComposeRule()

    private val release = AvailableUpdate("99.0.0", "https://example.invalid/app.apk", 1)
    private fun text(resource: Int) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(resource)

    private fun screenshot(name: String) {
        rule.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val output = File(context.getExternalFilesDir(null), "$name.png")
        output.outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Opens the rail the way the remote does: left from the screen. */
    private fun openRail() {
        rule.onNodeWithTag("rail-test-content").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithTag("rail-test-content").performKeyInput { pressKey(Key.DirectionLeft) }
    }

    @Composable
    private fun Rail(height: Dp, update: UpdateState) {
        val content = remember { FocusRequester() }
        PlysTheme {
            Box(Modifier.size(width = 960.dp, height = height)) {
                PlysButton({}, Modifier.align(Alignment.CenterEnd).focusRequester(content).testTag("rail-test-content")) {
                    androidx.tv.material3.Text("Content")
                }
                SideRail(Section.HOME, "1.0.0", { content.requestFocus() }, home = {}, search = {}, watchlist = {},
                    openKind = {}, signOut = {}, update = update)
            }
        }
    }

    /** A screen whose cards sit in a list inside nested focus groups, like the catalog and the home rows. */
    @Composable
    private fun RailBesideNestedContent(cards: Boolean = true) {
        val content = remember { FocusRequester() }
        val view = LocalView.current
        val memory = remember { FocusMemory(view, content) }
        PlysTheme {
            Box(Modifier.size(width = 960.dp, height = 540.dp)) {
                CompositionLocalProvider(LocalFocusMemory provides memory) {
                    Column(Modifier.padding(start = 80.dp).focusRequester(content).focusGroup()) {
                        PlysButton({}, Modifier.testTag("top")) { androidx.tv.material3.Text("Top") }
                        if (cards) LazyRow(Modifier.focusGroup()) {
                            items(3) { index ->
                                PlysButton({}, Modifier.testTag("card-$index")) { androidx.tv.material3.Text("Card $index") }
                            }
                        }
                    }
                }
                SideRail(Section.MOVIES, "1.0.0", memory::restore, content = content, home = {}, search = {}, watchlist = {},
                    openKind = {}, signOut = {})
            }
        }
    }

    @Test fun sectionsFollowTheOrderOfTheOtherClients() {
        rule.setContent { Rail(540.dp, UpdateState.None) }
        val sections = listOf(R.string.home, R.string.search, R.string.movies, R.string.series, R.string.other, R.string.watchlist).map(::text)
        val shown = sections.sortedBy { rule.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(sections, shown)
    }

    @Test fun versionsSitBetweenTheUpdateAndSignOut() {
        rule.setContent { Rail(540.dp, UpdateState.Available(release)) }
        openRail()
        rule.waitForIdle()
        fun bounds(matcher: SemanticsMatcher) = rule.onNode(matcher).fetchSemanticsNode().boundsInRoot
        val update = bounds(hasText(release.version, substring = true))
        val versions = bounds(hasText("1.0.0 ·", substring = true))
        val signOut = bounds(hasText(text(R.string.sign_out)))
        assertTrue(update.bottom <= versions.top && versions.bottom <= signOut.top)
    }

    @Test fun leavingTheRailReturnsToTheElementLeft() {
        rule.setContent { RailBesideNestedContent() }
        rule.onNodeWithTag("card-0").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithTag("card-0").performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.movies)).assertIsFocused()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithTag("card-0").assertIsFocused()
    }

    @Test fun backFoldsTheRailBeforeReachingTheScreen() {
        var backs = 0
        val handled = mutableStateOf(false)
        rule.setContent {
            RailBesideNestedContent()
            // Registered after the rail, like the handler of a screen opened later.
            if (handled.value) BackHandler { backs++ }
        }
        rule.runOnIdle { handled.value = true }
        rule.onNodeWithTag("card-1").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithTag("card-1").performKeyInput { pressKey(Key.DirectionLeft) }
        rule.onNodeWithTag("card-0").performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.movies)).assertIsFocused()
        back()
        rule.onNodeWithTag("card-0").assertIsFocused()
        rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
        rule.runOnIdle { assertEquals(0, backs) }
        back()
        rule.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun backReachesAScreenWithNothingToFocus() {
        var backs = 0
        val content = mutableStateOf(true)
        rule.setContent {
            val requester = remember { FocusRequester() }
            PlysTheme {
                BackHandler { backs++ }
                Box(Modifier.size(width = 960.dp, height = 540.dp)) {
                    Box(Modifier.align(Alignment.CenterEnd).focusRequester(requester).focusGroup()) {
                        if (content.value) PlysButton({}, Modifier.testTag("rail-test-content")) { androidx.tv.material3.Text("Content") }
                    }
                    SideRail(Section.HOME, "1.0.0", { requester.requestFocus() }, home = {}, search = {}, watchlist = {},
                        openKind = {}, signOut = {})
                }
            }
        }
        openRail()
        rule.onNodeWithText(text(R.string.home)).assertIsFocused()
        rule.runOnIdle { content.value = false }
        back()
        rule.runOnIdle { assertEquals(1, backs) }
    }

    private fun back() {
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
    }

    @Test fun onlyLeftOpensTheRail() {
        rule.setContent { RailBesideNestedContent() }
        // A focus that enters the rail without the remote's left, like the one given back while a screen loads,
        // goes to the screen and leaves the rail folded.
        rule.onNodeWithContentDescription(text(R.string.movies)).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.waitForIdle()
        rule.onNodeWithTag("top").assertIsFocused()
        rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
    }

    @Test fun focusedElementLeavingTheScreenDoesNotOpenTheRail() {
        val cards = mutableStateOf(true)
        rule.setContent { RailBesideNestedContent(cards.value) }
        rule.onNodeWithTag("card-1").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.runOnIdle { cards.value = false }
        rule.waitForIdle()
        rule.onAllNodesWithText(text(R.string.sign_out)).assertCountEquals(0)
    }

    @Test fun iconsStayAnchoredThroughoutExpansionAndCollapse() {
        rule.setContent { Rail(540.dp, UpdateState.Available(release)) }
        val icons = SemanticsMatcher("rail icons") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("rail-icon-") == true
        }
        fun positions() = rule.onAllNodes(icons, useUnmergedTree = true).fetchSemanticsNodes()
            .associate { it.config[SemanticsProperties.TestTag] to it.boundsInRoot }
        val folded = positions()
        assertEquals(8, folded.size)
        rule.mainClock.autoAdvance = false
        openRail()
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals("Opening frame $it", folded, positions())
        }
        rule.onNodeWithText(text(R.string.home)).assertWidthIsEqualTo(216.dp)
        rule.onNodeWithTag("rail-test-content")
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals("Closing frame $it", folded, positions())
        }
        rule.onNodeWithContentDescription(text(R.string.home)).assertWidthIsEqualTo(40.dp)
        rule.mainClock.autoAdvance = true
    }

    @Test fun updateDoesNotShrinkSignOutOnStandardTv() {
        val update = mutableStateOf<UpdateState>(UpdateState.None)
        rule.setContent { Rail(540.dp, update.value) }
        val signOut = text(R.string.sign_out)
        rule.onNodeWithContentDescription(signOut).assertIsDisplayed().assertHeightIsEqualTo(40.dp)
            .assertWidthIsEqualTo(40.dp)
        rule.runOnIdle { update.value = UpdateState.Available(release) }
        rule.onNodeWithContentDescription(signOut).assertIsDisplayed().assertHeightIsEqualTo(40.dp)
        screenshot("menu-update-closed")
        openRail()
        rule.waitForIdle()
        rule.onNodeWithText(signOut).assertIsDisplayed().assertHeightIsEqualTo(40.dp)
            .assertWidthIsEqualTo(216.dp)
        screenshot("menu-update-open")
        rule.onNodeWithText(signOut).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithText(signOut).assertIsFocused()
    }

    @Test fun remoteCanReachFullSizeSignOutBelowUpdateInstructionsOnShortTv() {
        rule.setContent { Rail(360.dp, UpdateState.NeedsPermission(release)) }
        openRail()
        rule.waitForIdle()
        repeat(7) {
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        }
        rule.onNodeWithText(text(R.string.sign_out)).assertIsFocused().assertIsDisplayed()
            .assertHeightIsEqualTo(40.dp)
    }
}

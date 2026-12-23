package fr.plys.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.plys.mobile.R

/** Duration of the slide between two pages of a [MenuDialog], and of the panel's change of height. */
private const val MENU_SLIDE_MS = 220

/** Whether going from [from] to [to] goes deeper into the menu (or replaces its root), rather than back up. */
internal fun menuGoesForward(from: List<*>, to: List<*>): Boolean = to.size >= from.size

/**
 * A dialog of nested menus. [path] is the open pages, the last one shown; it closes when [path] is empty.
 * [back], called by the Back buttons and the system back, should drop the last page, so going back always moves up
 * one level and only closes the dialog from the first page. Opening a page slides it in from the right, going back
 * slides the previous one in from the left.
 *
 * One dialog stays open from page to page, and its window covers the screen and never changes size: the panel is
 * centred in it and only the panel's height is animated, at the slide's pace. A dialog per page, or a window that
 * wraps its content, is resized and centred again by the window manager, which makes the panel jump. A tap outside
 * the panel closes the menu, as it closes a platform dialog.
 */
@Composable
fun <T> MenuDialog(path: List<T>, back: () -> Unit, close: () -> Unit, page: @Composable (T) -> Unit) {
    if (path.isEmpty()) return
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }.safeDrawingPadding().padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                // Taps on the panel itself, between its entries, must not reach the backdrop.
                Modifier.widthIn(max = 700.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } },
                color = Plys.Surface900, shape = Plys.Large, border = BorderStroke(1.dp, Plys.Hairline),
            ) {
                AnimatedContent(
                    targetState = path,
                    transitionSpec = {
                        val direction = if (menuGoesForward(initialState, targetState)) 1 else -1
                        (slideInHorizontally(tween(MENU_SLIDE_MS)) { width -> direction * width / 3 } + fadeIn(tween(MENU_SLIDE_MS))) togetherWith
                            (slideOutHorizontally(tween(MENU_SLIDE_MS)) { width -> -direction * width / 3 } + fadeOut(tween(MENU_SLIDE_MS))) using
                            // A back pressed during the change resumes from the current height.
                            SizeTransform(clip = true) { _, _ -> tween(MENU_SLIDE_MS) }
                    },
                    label = "menu",
                ) { shown -> page(shown.last()) }
            }
        }
    }
}

/** One page of a [MenuDialog]: a title, a list that scrolls when it is longer than the screen, and Back. */
@Composable
fun MenuPage(title: String, back: () -> Unit, entries: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Plys.TextStrong)
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp), content = entries)
        Action(R.string.back, onClick = back)
    }
}

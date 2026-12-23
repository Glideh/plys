package fr.plys.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.plys.tv.R

/** Duration of the slide between two pages of a [MenuDialog]. */
private const val MENU_SLIDE_MS = 220

/** Whether going from [from] to [to] goes deeper into the menu (or replaces its root), rather than back up. */
internal fun menuGoesForward(from: List<*>, to: List<*>): Boolean = to.size >= from.size

/**
 * A dialog of nested menus. [path] is the open pages, the last one shown; it closes when [path] is empty.
 * [back], called by the Back buttons and the remote's back key, should drop the last page, so going back always moves
 * up one level and only closes the dialog from the first page. Opening a page slides it in from the right, going back
 * slides the previous one in from the left.
 *
 * The dialog's window covers the screen and never changes size: the panel is centred in it and only the panel's
 * height is animated from one page to the next. A window that wraps its content would be resized and centred again
 * by the window manager on every frame of the animation, a frame late, which makes the panel jump.
 */
@Composable
fun <T> MenuDialog(path: List<T>, back: () -> Unit, page: @Composable (T) -> Unit) {
    if (path.isEmpty()) return
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            MenuSurface {
                AnimatedContent(
                    targetState = path,
                    transitionSpec = {
                        val direction = if (menuGoesForward(initialState, targetState)) 1 else -1
                        (slideInHorizontally(tween(MENU_SLIDE_MS)) { width -> direction * width / 3 } + fadeIn(tween(MENU_SLIDE_MS))) togetherWith
                            (slideOutHorizontally(tween(MENU_SLIDE_MS)) { width -> -direction * width / 3 } + fadeOut(tween(MENU_SLIDE_MS))) using
                            // The height follows the pages at the slide's pace; a Back pressed meanwhile resumes from the current height.
                            SizeTransform(clip = true) { _, _ -> tween(MENU_SLIDE_MS) }
                    },
                    label = "menu",
                ) { shown -> page(shown.last()) }
            }
        }
    }
}

/** A single page of choices in its own dialog: Back and the remote's back key close it. [action] sits beside Back. */
@Composable
fun ChoiceDialog(title: String, dismiss: () -> Unit, action: (@Composable () -> Unit)? = null, entries: LazyListScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        MenuSurface { MenuPage(title, dismiss, action, entries) }
    }
}

@Composable
private fun MenuSurface(content: @Composable () -> Unit) {
    Surface(color = Plys.Surface900, shape = Plys.Large, border = BorderStroke(1.dp, Plys.Hairline)) {
        androidx.compose.foundation.layout.Box(Modifier.widthIn(max = 700.dp).fillMaxWidth().heightIn(max = 460.dp)) { content() }
    }
}

/**
 * One page of a menu: a title, a list and a bottom row with Back on the left and at most one [action] on the right,
 * such as a button opening a sub-menu, so the row never needs a second line.
 * The current choice takes the focus (see [Choice]); without one, the first entry does.
 */
@Composable
fun MenuPage(
    title: String,
    back: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    entries: LazyListScope.() -> Unit,
) {
    val list = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Leaves a frame for a current choice to take the focus first.
        withFrameNanos { }
        withFrameNanos { }
        if (!focused) runCatching { list.requestFocus() }
    }
    Column(
        Modifier.fillMaxWidth().padding(24.dp).onFocusChanged { focused = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Plys.TextStrong)
        LazyColumn(
            Modifier.weight(1f, fill = false).focusRequester(list),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(8.dp),
            content = entries,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(R.string.back, onClick = back)
            if (action != null) {
                Spacer(Modifier.weight(1f))
                action()
            }
        }
    }
}

/** An entry of a menu that opens a sub-menu: its label, its current [value] if any, and an arrow. */
@Composable
fun MenuLink(icon: ImageVector, label: String, value: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    PlysButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        val content = LocalContentColor.current
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(value, maxLines = 1, color = content.copy(alpha = 0.7f))
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
    }
}

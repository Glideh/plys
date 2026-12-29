package fr.plys.tv.ui

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalView

/**
 * The element of the screen that last held the focus, for the side rail to give it back. `focusRestorer` cannot:
 * it only remembers its direct child, and the screens nest focus groups (columns, lists, grids) down to the cards.
 */
class FocusMemory(private val view: View, private val fallback: FocusRequester) {
    private var last: FocusRequester? = null

    internal fun remember(view: View, requester: FocusRequester) {
        // Dialogs have their own window: their buttons are gone once closed.
        if (view === this.view) last = requester
    }

    internal fun forget(requester: FocusRequester) {
        if (last === requester) last = null
    }

    /** False when the screen has nothing to focus. */
    fun restore(): Boolean = last?.requestFocus() == true || fallback.requestFocus()
}

val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

/** Records this element in [LocalFocusMemory] whenever it takes the focus. */
@Composable
fun Modifier.rememberedFocus(): Modifier {
    val memory = LocalFocusMemory.current ?: return this
    val view = LocalView.current
    val requester = remember { FocusRequester() }
    // A FocusRequester no longer attached throws when asked for the focus.
    DisposableEffect(memory, requester) { onDispose { memory.forget(requester) } }
    return focusRequester(requester).onFocusChanged { if (it.hasFocus) memory.remember(view, requester) }
}

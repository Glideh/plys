package fr.plys.tv.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DpadSeekTest {
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT

    @Test fun `the focused timeline seeks like the hidden controls`() {
        for (key in listOf(left, right)) assertEquals(
            dpadSeek(key, controlsVisible = false, timelineFocused = false, ended = false),
            dpadSeek(key, controlsVisible = true, timelineFocused = true, ended = false),
        )
        assertEquals(-10.0, dpadSeek(left, controlsVisible = true, timelineFocused = true, ended = false))
        assertEquals(10.0, dpadSeek(right, controlsVisible = true, timelineFocused = true, ended = false))
    }

    @Test fun `on the buttons the keys move the focus`() {
        assertNull(dpadSeek(left, controlsVisible = true, timelineFocused = false, ended = false))
        assertNull(dpadSeek(right, controlsVisible = true, timelineFocused = false, ended = false))
    }

    @Test fun `an ended video only seeks back`() {
        assertEquals(-10.0, dpadSeek(left, controlsVisible = true, timelineFocused = true, ended = true))
        assertEquals(0.0, dpadSeek(right, controlsVisible = true, timelineFocused = true, ended = true))
    }
}

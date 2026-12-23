package fr.plys.mobile.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuDialogTest {
    @Test fun `opening a sub-menu goes forward`() {
        assertTrue(menuGoesForward(listOf("subtitles"), listOf("subtitles", "options")))
    }

    @Test fun `going back up a level goes backward`() {
        assertFalse(menuGoesForward(listOf("subtitles", "options", "size"), listOf("subtitles", "options")))
    }

    @Test fun `replacing the first page goes forward`() {
        assertTrue(menuGoesForward(listOf("audio"), listOf("quality")))
    }
}

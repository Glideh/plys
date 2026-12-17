package fr.plys.mobile.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterRowTextTest {
    @Test fun `an unset filter shows its label alone`() {
        val text = filterRowText("Genres", null, Color.Blue)
        assertEquals("Genres", text.text)
        assertTrue(text.spanStyles.isEmpty())
    }

    @Test fun `a set filter shows its value in the given colour`() {
        val text = filterRowText("Genres", "Drama", Color.Blue)
        assertEquals("Genres : Drama", text.text)
        val span = text.spanStyles.single()
        assertEquals(Color.Blue, span.item.color)
        assertEquals("Drama", text.text.substring(span.start, span.end))
    }
}

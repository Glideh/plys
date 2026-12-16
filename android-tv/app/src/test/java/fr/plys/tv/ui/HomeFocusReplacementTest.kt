package fr.plys.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeFocusReplacementTest {
    private val previous: HomeRows = listOf(
        "search" to listOf("field"),
        "continue" to listOf("a", "b", "c"),
        "next" to listOf("n1", "n2"),
        "libraries" to listOf("movies", "series", "other", "all"),
    )

    @Test
    fun noReplacementWhileTheFocusedElementIsShown() {
        assertNull(homeFocusReplacement("continue" to "b", previous, previous))
        assertNull(homeFocusReplacement(null, previous, previous))
    }

    @Test
    fun theTitleNowAtItsPlaceInTheRowTakesTheFocus() {
        val current = previous.map { if (it.first == "continue") it.first to listOf("a", "c") else it }
        assertEquals("continue" to "c", homeFocusReplacement("continue" to "b", previous, current))
    }

    @Test
    fun theNewLastTitleWhenTheLastOneLeft() {
        val current = previous.map { if (it.first == "continue") it.first to listOf("a", "b") else it }
        assertEquals("continue" to "b", homeFocusReplacement("continue" to "c", previous, current))
    }

    @Test
    fun theNextRowWhenTheRowIsGone() {
        val current = previous.map { if (it.first == "continue") it.first to emptyList() else it }
        assertEquals("next" to "n1", homeFocusReplacement("continue" to "a", previous, current))
    }

    @Test
    fun theVisibleTitleOfTheNextRow() {
        val current = previous.map { if (it.first == "continue") it.first to emptyList() else it }
        assertEquals("next" to "n2", homeFocusReplacement("continue" to "a", previous, current) { if (it == "next") 1 else 0 })
    }

    @Test
    fun theRowBeforeWhenNoneFollows() {
        val rows: HomeRows = listOf("search" to listOf("field"), "recent-movies" to listOf("m1"))
        val current: HomeRows = listOf("search" to listOf("field"), "recent-movies" to emptyList())
        assertEquals("search" to "field", homeFocusReplacement("recent-movies" to "m1", rows, current))
    }
}

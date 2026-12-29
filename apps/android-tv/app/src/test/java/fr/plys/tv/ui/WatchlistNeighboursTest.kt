package fr.plys.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchlistNeighboursTest {
    private val previous = listOf("a", "b", "c", "d")

    @Test
    fun noneWhileTheFocusedTitleIsShown() {
        assertEquals(emptyList<String>(), watchlistNeighbours("b", previous, listOf("new", "a", "b", "c")))
        assertEquals(emptyList<String>(), watchlistNeighbours(null, previous, listOf("a")))
    }

    @Test
    fun theNextTitlesThenTheOnesBefore() {
        assertEquals(listOf("d", "b", "a"), watchlistNeighbours("c", previous, listOf("a", "b", "d")))
    }

    @Test
    fun theTitleBeforeWhenTheLastOneLeft() {
        assertEquals("c", watchlistNeighbours("d", previous, listOf("a", "b", "c")).first())
    }

    @Test
    fun onlyTitlesStillListed() {
        assertEquals(listOf("d"), watchlistNeighbours("b", previous, listOf("d", "new")))
        assertEquals(emptyList<String>(), watchlistNeighbours("a", previous, emptyList()))
    }
}

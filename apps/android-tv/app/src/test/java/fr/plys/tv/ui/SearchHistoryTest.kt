package fr.plys.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun newSearchComesFirst() {
        assertEquals(listOf("dune", "alien"), withSearch(listOf("alien"), "dune"))
    }

    @Test
    fun repeatedSearchMovesUpInsteadOfRepeating() {
        assertEquals(listOf("Alien", "dune"), withSearch(listOf("dune", "alien"), " Alien "))
    }

    @Test
    fun blankSearchIsIgnored() {
        assertEquals(listOf("dune"), withSearch(listOf("dune"), "  "))
    }

    @Test
    fun oldestSearchesAreDropped() {
        val history = (1..SEARCH_HISTORY_SIZE).map { "search $it" }
        val updated = withSearch(history, "new")
        assertEquals(SEARCH_HISTORY_SIZE, updated.size)
        assertEquals("new", updated.first())
        assertEquals("search ${SEARCH_HISTORY_SIZE - 1}", updated.last())
    }

    @Test
    fun removedSearchLeavesTheOthersInOrder() {
        assertEquals(listOf("dune", "matrix"), withoutSearch(listOf("dune", "Alien", "matrix"), "alien"))
    }

    @Test
    fun removingAnUnknownSearchChangesNothing() {
        assertEquals(listOf("dune"), withoutSearch(listOf("dune"), "alien"))
    }

    @Test
    fun storedHistoryRoundTrips() {
        val history = listOf("dune", "le dîner de cons", "alien")
        assertEquals(history, decodeSearchHistory(encodeSearchHistory(history)))
    }

    @Test
    fun missingOrMalformedStoredHistory() {
        assertEquals(emptyList<String>(), decodeSearchHistory(null))
        assertEquals(emptyList<String>(), decodeSearchHistory(""))
        assertEquals(listOf("dune"), decodeSearchHistory("dune\n\n DUNE \n"))
    }
}

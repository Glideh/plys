package fr.plys.tv.launcher

import fr.plys.tv.data.HomeItem
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.ServerRef
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchNextPlanTest {
    private fun item(id: String, server: String = "own", position: Double = 0.0) =
        HomeItem(id = id, kind = "movie", title = id, source = ServerRef(server), positionSeconds = position, durationSeconds = 100.0)

    @Test fun `a title in both rails is a single card, resumed`() {
        val home = HomeResponse(continueWatching = listOf(item("a", position = 10.0)), nextUp = listOf(item("a"), item("b")))
        val entries = watchNextEntries(home, now = 10_000)
        assertEquals(listOf("own/a" to false, "own/b" to true), entries.map { it.key to it.next })
    }

    @Test fun `published programs follow the rails`() {
        val entries = watchNextEntries(HomeResponse(continueWatching = listOf(item("a", position = 5.0), item("b", position = 5.0))), 0)
        val plan = watchNextPlan(entries, listOf(
            PublishedProgram(1, "own/a", browsable = true),
            PublishedProgram(2, "own/gone", browsable = true),
            PublishedProgram(3, "own/a", browsable = true),
            PublishedProgram(4, null, browsable = true),
        ), unavailable = emptySet())
        assertEquals(listOf("own/b"), plan.insert.map { it.key })
        assertEquals(listOf(1L to "own/a"), plan.update.map { it.first to it.second.key })
        assertEquals(listOf(2L, 3L, 4L), plan.delete)
    }

    @Test fun `a card the user removed is not published again while it is suggested`() {
        val entries = watchNextEntries(HomeResponse(continueWatching = listOf(item("a", position = 5.0))), 0)
        val removed = listOf(PublishedProgram(1, "own/a", browsable = false))
        assertEquals(WatchNextPlan(emptyList(), emptyList(), emptyList()), watchNextPlan(entries, removed, unavailable = emptySet()))
        assertEquals(listOf(1L), watchNextPlan(emptyList(), removed, unavailable = emptySet()).delete)
    }

    @Test fun `cards of a server that did not answer are kept`() {
        val entries = watchNextEntries(HomeResponse(continueWatching = listOf(item("a", position = 5.0))), 0)
        val published = listOf(PublishedProgram(1, "peer/x", browsable = true), PublishedProgram(2, "own/old", browsable = true))
        assertEquals(listOf(2L), watchNextPlan(entries, published, unavailable = setOf("peer")).delete)
        assertEquals(listOf(1L, 2L), watchNextPlan(entries, published, unavailable = emptySet()).delete)
    }

    @Test fun `a server that answered without suggestions loses its cards while another is unavailable`() {
        val published = listOf(
            PublishedProgram(1, "own/old", browsable = true),
            PublishedProgram(2, "peer/x", browsable = true),
            PublishedProgram(3, "down/y", browsable = true),
        )
        assertEquals(listOf(1L, 2L), watchNextPlan(emptyList(), published, unavailable = setOf("down")).delete)
    }

    @Test fun `unavailable servers are identified, or matched by name on older servers`() {
        val known = listOf(ServerRef("peer", "Peer"), ServerRef("down", "Down"))
        val identified = HomeResponse(unavailableServers = 1, unavailableServerNames = listOf("Peer"), unavailableServerIds = listOf("down"))
        assertEquals(setOf("down"), unavailableServers(identified, known))
        val older = HomeResponse(unavailableServers = 1, unavailableServerNames = listOf("Down"))
        assertEquals(setOf("down"), unavailableServers(older, known))
        assertEquals(emptySet<String>(), unavailableServers(HomeResponse(), known))
    }
}

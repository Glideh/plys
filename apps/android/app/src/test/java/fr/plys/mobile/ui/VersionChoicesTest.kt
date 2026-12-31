package fr.plys.mobile.ui

import fr.plys.mobile.data.ChildItem
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.ServerRef
import fr.plys.mobile.data.TitleCopy
import fr.plys.mobile.data.Version
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionChoicesTest {
    private val home = ServerRef("home", "Home", itemId = "a")
    private val peer = ServerRef("peer", "Peer", "https://peer.example", itemId = "b")

    private fun movie(id: String, vararg versions: String, watched: Boolean = false) =
        ItemDetail(id, "movie", "Film", versions = versions.map { Version(it, it) }, children = emptyList(), watched = watched)

    @Test fun `versions of every server holding the title are offered together`() {
        val local = movie("a", "a-1080", "a-2160")
        val remote = movie("b", "b-720")
        val screen = Screen.Detail(local, home, listOf(home, peer), copies = listOf(TitleCopy(home, local), TitleCopy(peer, remote)))

        assertEquals(listOf("home/a-1080", "home/a-2160", "peer/b-720"),
            screen.versionChoices.map { "${it.copy.source?.serverId}/${it.version.id}" })
        assertEquals(emptyList<ServerRef>(), screen.serverChoices)
    }

    @Test fun `the versions are offered from the heaviest to the lightest, whichever server holds them`() {
        fun sized(id: String, vararg sizes: Long) = ItemDetail(id, "movie", "Film", versions = sizes.map { Version("$id-$it", "", size = it) }, children = emptyList())
        val local = sized("a", 8, 2)
        val screen = Screen.Detail(local, home, listOf(home, peer), copies = listOf(TitleCopy(home, local), TitleCopy(peer, sized("b", 20, 4))))

        assertEquals(listOf("b-20", "a-8", "b-4", "a-2"), screen.versionChoices.map { it.version.id })
    }

    @Test fun `the shown copy is offered as last loaded`() {
        val stale = movie("a", "a-1080")
        val refreshed = movie("a", "a-1080", watched = true)
        val screen = Screen.Detail(refreshed, home, listOf(home, peer), copies = listOf(TitleCopy(home, stale), TitleCopy(peer, movie("b", "b-720"))))

        assertEquals(true, screen.versionChoices.first().copy.item.watched)
    }

    @Test fun `a series offers its other servers next to the versions of its next episode`() {
        val series = ItemDetail("a", "series", "Show", versions = emptyList(), children = listOf(ChildItem("s1", "season", "Season 1")))
        val episode = movie("e", "e-1080").copy(kind = "episode")
        val screen = Screen.Detail(series, home, listOf(home, peer), target = episode)

        assertEquals(listOf("e-1080"), screen.versionChoices.map { it.version.id })
        assertEquals(listOf(peer), screen.serverChoices)
        assertEquals(listOf(home), screen.copy(item = series.copy(id = "b"), source = peer).serverChoices)
    }
}

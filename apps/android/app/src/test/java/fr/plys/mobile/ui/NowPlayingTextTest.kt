package fr.plys.mobile.ui

import fr.plys.mobile.data.Ancestor
import fr.plys.mobile.data.ItemDetail
import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingTextTest {
    private val season = { n: Int -> "Season $n" }
    private val episode = { n: Int -> "Episode $n" }

    @Test fun `a movie is announced with its year`() {
        val movie = ItemDetail(id = "m", kind = "movie", title = "Alien", year = 1979, versions = emptyList(), children = emptyList())
        assertEquals(NowPlayingText("Alien", null, "1979"), nowPlayingText(movie, season, episode))
    }

    @Test fun `an episode carries its series, season and number`() {
        val item = ItemDetail(
            id = "e", kind = "episode", title = "Pilot", episodeNumber = 1, versions = emptyList(), children = emptyList(),
            ancestors = listOf(Ancestor("s", "series", "Lost"), Ancestor("ss", "season", "", seasonNumber = 1)),
        )
        assertEquals(NowPlayingText("Pilot", "Lost", "Lost · Season 1 · Episode 1"), nowPlayingText(item, season, episode))
    }

    @Test fun `an untitled episode is named by its number once`() {
        val item = ItemDetail(
            id = "e", kind = "episode", title = "", seasonNumber = 2, episodeNumber = 3, versions = emptyList(), children = emptyList(),
            ancestors = listOf(Ancestor("s", "series", "Lost")),
        )
        assertEquals(NowPlayingText("Episode 3", "Lost", "Lost · Season 2"), nowPlayingText(item, season, episode))
    }
}

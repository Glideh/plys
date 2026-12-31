package fr.plys.tv.ui

import fr.plys.tv.data.ClientCaps
import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.PlaybackSelection
import fr.plys.tv.data.ServerRef
import fr.plys.tv.data.TitleCopy
import fr.plys.tv.data.TrackPreferences
import fr.plys.tv.data.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultVersionTest {
    private val caps = ClientCaps(videoCodecs = listOf("h264"), audioCodecs = emptyList(), maxHeight = 1080)
    private val directly = { version: Version -> version.playsDirectly(caps) }
    private val uhd = Version("uhd", "", videoCodec = "HEVC", resolution = "2160p", hdr = true, size = 20)
    private val hd = Version("hd", "", videoCodec = "H.264", resolution = "1080p", size = 8)
    private val sd = Version("sd", "", videoCodec = "H.264", resolution = "SD", size = 1)
    private val broken = hd.copy(error = "broken")

    private fun movie(vararg versions: Version, position: Double = 0.0, saved: String? = null) = ItemDetail(
        "i", "movie", "Film", versions = versions.toList(), children = emptyList(), positionSeconds = position,
        resumeSelection = saved?.let { PlaybackSelection(it) },
    )
    private fun copy(server: String, item: ItemDetail) = TitleCopy(ServerRef(server), item)
    private fun opened(vararg copies: TitleCopy) = defaultCopy(copies.toList(), "home", directly)?.source?.serverId

    @Test fun `a version plays directly when the player announces its codec, its height and HDR`() {
        assertTrue(hd.playsDirectly(caps))
        assertTrue(sd.playsDirectly(caps))
        assertFalse(uhd.playsDirectly(caps))
        val large = caps.copy(videoCodecs = listOf("h264", "hevc"), maxHeight = 2160)
        assertFalse(uhd.playsDirectly(large))
        assertTrue(uhd.playsDirectly(large.copy(hdr = true)))
        assertFalse(hd.copy(resolution = "2160p").playsDirectly(caps))
        assertFalse(broken.playsDirectly(caps))
        assertFalse(Version("unknown", "").playsDirectly(caps))
        assertFalse(hd.copy(rotation = 90).playsDirectly(caps))
    }

    @Test fun `a title opens with the version being watched, then the heaviest without conversion, then the heaviest`() {
        assertEquals("hd", movie(uhd, hd, sd).defaultVersion(directly)?.id)
        assertEquals("uhd", movie(uhd, hd, sd, position = 9.0, saved = "uhd").defaultVersion(directly)?.id)
        assertEquals("hd", movie(uhd, hd, sd, position = 9.0, saved = "uhd").copy(watched = true).defaultVersion(directly)?.id)
        assertEquals("hd", movie(uhd, hd, position = 9.0, saved = "gone").defaultVersion(directly)?.id)
        assertEquals("uhd", movie(uhd, broken).defaultVersion(directly)?.id)
        assertNull(movie(broken).defaultVersion(directly))
        assertEquals("hd", TrackPreferences().defaultSelection(movie(uhd, hd), directly).versionId)
    }

    @Test fun `the own server comes first, unless only another one avoids a conversion`() {
        assertEquals("home", opened(copy("peer", movie(hd)), copy("home", movie(sd))))
        assertEquals("friend", opened(copy("home", movie(uhd)), copy("peer", movie(sd)), copy("friend", movie(hd))))
        assertEquals("home", opened(copy("peer", movie(uhd)), copy("home", movie(uhd.copy(size = 2)))))
        assertEquals("peer", opened(copy("home", movie(broken)), copy("peer", movie(uhd))))
        assertNull(opened(copy("home", movie(broken))))
        // A copy without its server is on the one the user is signed in to.
        val unnamed = TitleCopy(null, movie(sd))
        assertEquals(unnamed, defaultCopy(listOf(unnamed, copy("peer", movie(hd))), "home", directly))
    }

    @Test fun `the copy being watched comes first, the opened one before the others`() {
        assertEquals("peer", opened(copy("home", movie(hd)), copy("peer", movie(uhd, position = 9.0))))
        assertEquals("peer", opened(copy("peer", movie(uhd, position = 9.0)), copy("home", movie(hd, position = 9.0))))
    }
}

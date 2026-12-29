package fr.plys.tv.ui

import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.MediaTrack
import fr.plys.tv.data.PlaybackSession
import fr.plys.tv.data.Version
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamInfoTest {
    private val version = Version("v", "v", audio = listOf(MediaTrack(1, codec = "dts", channels = 6)), resolution = "1080p", videoCodec = "hevc")
    private val item = ItemDetail("a", "movie", "Title", versions = listOf(version), children = emptyList())
    private val state = PlayerState(item, 0.0, 100.0, streamHeight = 1080, streamBitrate = 24_000_000)

    private fun info(state: PlayerState) = streamInfo(state, "video", "audio")
    private fun session(fields: String) =
        Json.decodeFromString<PlaybackSession>("""{"id":"id","playlistUrl":"url","start":0,"duration":1$fields}""")

    @Test fun `a direct stream shows neither its height nor a transcode`() {
        assertEquals("1080p · HEVC · DTS 5.1 · 24 Mb/s", info(state).text)
    }

    @Test fun `transcodes follow the stream, each in its color`() {
        val info = info(state.copy(videoTranscoded = true, audioTranscoded = true))
        assertEquals("1080p · HEVC · DTS 5.1 · 24 Mb/s · video · audio", info.text)
        fun colorOf(text: String) = info.spanStyles.single { info.text.substring(it.start, it.end) == text }.item.color
        assertEquals(Plys.VideoTranscode, colorOf("video"))
        assertEquals(Plys.Accent400, colorOf("audio"))
    }

    @Test fun `only the transcoded track is named`() {
        assertEquals("1080p · HEVC · DTS 5.1 · 24 Mb/s · audio", info(state.copy(audioTranscoded = true)).text)
        assertEquals("1080p · HEVC · DTS 5.1 · 24 Mb/s · video", info(state.copy(videoTranscoded = true)).text)
    }

    @Test fun `audio is transcoded only when the server says so and the file has some`() {
        assertTrue(audioTranscoded(session(""","copyAudio":false"""), version))
        assertFalse(audioTranscoded(session(""","copyAudio":true"""), version))
        assertFalse(audioTranscoded(session(""), version))
        assertFalse(audioTranscoded(session(""","copyAudio":false"""), version.copy(audio = emptyList())))
    }
}

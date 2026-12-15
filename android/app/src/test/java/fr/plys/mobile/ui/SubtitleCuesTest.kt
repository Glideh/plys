package fr.plys.mobile.ui

import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SubtitleCuesTest {
    private fun event(text: String, startMs: Long, endMs: Long) =
        CuesWithTiming(listOf(Cue.Builder().setText(text).build()), startMs * 1000, (endMs - startMs) * 1000)

    private fun SubtitleCues.textAt(ms: Long) = at(ms * 1000).joinToString { it.text.toString() }

    @Test fun `the cue running at the position is shown, nothing between cues`() {
        val cues = SubtitleCues(listOf(event("second", 5_000, 7_000), event("first", 1_000, 3_000)))
        assertEquals("", cues.textAt(0))
        assertEquals("first", cues.textAt(1_000))
        assertEquals("first", cues.textAt(2_999))
        assertEquals("", cues.textAt(3_000))
        assertEquals("second", cues.textAt(6_000))
        assertEquals("", cues.textAt(60_000))
    }

    @Test fun `a later cue that overlaps an earlier one wins while both run`() {
        val cues = SubtitleCues(listOf(event("long", 0, 10_000), event("short", 2_000, 3_000)))
        assertEquals("long", cues.textAt(1_000))
        assertEquals("short", cues.textAt(2_500))
        assertEquals("long", cues.textAt(5_000))
    }

    @Test fun `no subtitle shows nothing`() {
        assertTrue(SubtitleCues.EMPTY.at(1_000_000).isEmpty())
    }
}

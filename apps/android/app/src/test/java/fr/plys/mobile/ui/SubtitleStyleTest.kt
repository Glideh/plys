package fr.plys.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleStyleTest {
    @Test fun `stored keys are read back`() {
        assertEquals(SubtitleStyle(SubtitleSize.EXTRA_LARGE, SubtitleWeight.BOLD, SubtitleBackground.BOX), subtitleStyleOf("xlarge", "bold", "box"))
        assertEquals(SubtitleStyle(SubtitleSize.SMALL, SubtitleWeight.REGULAR, SubtitleBackground.OUTLINE_THICK),
            subtitleStyleOf("small", "regular", "outline-thick"))
        assertEquals(SubtitleStyle(background = SubtitleBackground.OUTLINE_MEDIUM), subtitleStyleOf("medium", "extrabold", "outline-medium"))
    }

    @Test fun `styles of older versions keep extra bold and their background`() {
        // Before the weights and the outline thicknesses: the outline becomes the thin one, the box stays.
        assertEquals(SubtitleStyle(SubtitleSize.LARGE, SubtitleWeight.EXTRA_BOLD, SubtitleBackground.OUTLINE_THIN), subtitleStyleOf("large", null, "outline"))
        assertEquals(SubtitleStyle(SubtitleSize.SMALL, SubtitleWeight.EXTRA_BOLD, SubtitleBackground.BOX), subtitleStyleOf("small", null, "box"))
    }

    @Test fun `missing or unknown keys fall back to the default`() {
        assertEquals(SubtitleStyle(SubtitleSize.MEDIUM, SubtitleWeight.EXTRA_BOLD, SubtitleBackground.OUTLINE_THIN), SubtitleStyle())
        assertEquals(SubtitleStyle(), subtitleStyleOf(null, null, null))
        assertEquals(SubtitleStyle(), subtitleStyleOf("huge", "black", "blur"))
    }

    @Test fun `keys and weights match the other clients`() {
        assertEquals(listOf("box", "outline-thin", "outline-medium", "outline-thick"), SubtitleBackground.entries.map { it.key })
        assertEquals(listOf("regular", "semibold", "bold", "extrabold"), SubtitleWeight.entries.map { it.key })
        assertEquals(listOf(400, 600, 700, 800), SubtitleWeight.entries.map { it.value })
        assertEquals("'wght' 800", weightVariation(SubtitleWeight.EXTRA_BOLD))
    }

    @Test fun `outlines follow the text size`() {
        assertEquals(0f, outlineStrokeWidth(30f, SubtitleBackground.BOX), 0f)
        // The thin outline at the medium size is about the 2dp stroke Media3 drew.
        assertEquals(2.1f, outlineStrokeWidth(30f, SubtitleBackground.OUTLINE_THIN), 0.001f)
        assertEquals(2 * outlineStrokeWidth(30f, SubtitleBackground.OUTLINE_THIN), outlineStrokeWidth(60f, SubtitleBackground.OUTLINE_THIN), 0.001f)
        val widths = SubtitleBackground.entries.drop(1).map { outlineStrokeWidth(30f, it) }
        assertEquals(widths.sorted(), widths)
    }

    @Test fun `hidden controls keep the usual margin`() {
        assertEquals(60, subtitleBottomPadding(screenHeight = 1000, gapBelow = 0, controlsHeight = null))
        assertEquals(60, subtitleBottomPadding(screenHeight = 1000, gapBelow = 130, controlsHeight = null))
    }

    @Test fun `shown controls lift subtitles just above them`() {
        // A full screen picture: the whole controls' height.
        assertEquals(400, subtitleBottomPadding(screenHeight = 1000, gapBelow = 0, controlsHeight = 400))
        // A letterboxed picture: the black bar under it already covers part of the controls.
        assertEquals(270, subtitleBottomPadding(screenHeight = 1000, gapBelow = 130, controlsHeight = 400))
        // Controls shorter than the bar: subtitles keep their margin.
        assertEquals(60, subtitleBottomPadding(screenHeight = 1000, gapBelow = 380, controlsHeight = 400))
    }
}

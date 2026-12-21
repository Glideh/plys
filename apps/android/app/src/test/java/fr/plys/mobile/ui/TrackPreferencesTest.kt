package fr.plys.mobile.ui

import fr.plys.mobile.data.ExternalSubtitle
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.MediaTrack
import fr.plys.mobile.data.PlaybackSelection
import fr.plys.mobile.data.TrackPreferences
import fr.plys.mobile.data.TrackRulesPatch
import fr.plys.mobile.data.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackPreferencesTest {
    private val version = Version(
        "v", "1080p",
        audio = listOf(MediaTrack(1, "eng", default = true), MediaTrack(2, "fre"), MediaTrack(3, "")),
        subtitles = listOf(MediaTrack(4, "fre", forced = true), MediaTrack(5, "fra"), MediaTrack(6, "eng")),
        externalSubtitles = listOf(ExternalSubtitle("x", "pt-BR")),
    )
    private val english = ItemDetail("a", "movie", "Film", versions = listOf(version), children = emptyList(), originalLanguage = "en")
    private val none = TrackPreferences()

    @Test fun `every spelling of a language gives the same key`() {
        assertEquals("fr", languageKey("fre"))
        assertEquals("fr", languageKey("fra"))
        assertEquals("fr", languageKey("fr-CA"))
        assertEquals("pt", languageKey("pt-BR"))
        assertNull(languageKey("und"))
        assertNull(languageKey(""))
        assertEquals("zh", originalLanguageKey("cn"))
        assertNull(originalLanguageKey("xx"))
    }

    @Test fun `without rules the interface language plays, with subtitles only for another audio language`() {
        assertEquals(PlaybackSelection("v", audioIndex = 2), none.selection(english, ui = "fr"))
        val englishOnly = english.copy(versions = listOf(version.copy(audio = version.audio.take(1))))
        assertEquals(PlaybackSelection("v", audioIndex = 1, subtitleIndex = 5), none.selection(englishOnly, ui = "fr"))
        assertEquals(PlaybackSelection("v", audioIndex = 1), none.selection(englishOnly, ui = "en"))
        // Neither the interface language nor subtitles in it: the original version, with subtitles in that language.
        assertEquals(PlaybackSelection("v", audioIndex = 1, externalSubtitleId = "x"), none.selection(english, ui = "pt"))
    }

    @Test fun `rules pick the audio by original language and the subtitles by audio language`() {
        val vo = TrackPreferences(audio = mapOf("en" to ORIGINAL), subtitles = mapOf("en" to "en"))
        assertEquals(PlaybackSelection("v", audioIndex = 1, subtitleIndex = 6), vo.selection(english, ui = "fr"))
        val dubbed = TrackPreferences(audio = mapOf("en" to "fr"), subtitles = mapOf("fr" to "fr"))
        assertEquals(PlaybackSelection("v", audioIndex = 2, subtitleIndex = 5), dubbed.selection(english, ui = "fr"))
        val quiet = TrackPreferences(audio = mapOf("en" to ORIGINAL), subtitles = mapOf("en" to OFF))
        assertEquals(PlaybackSelection("v", audioIndex = 1), quiet.selection(english, ui = "fr"))
    }

    @Test fun `next title selection follows its rules instead of the previous track language`() {
        val next = ItemDetail(
            "next", "episode", "Episode",
            versions = listOf(Version(
                "next-version", "1080p",
                audio = listOf(MediaTrack(10, "ja", default = true), MediaTrack(11, "fr")),
                subtitles = listOf(MediaTrack(12, "en"), MediaTrack(13, "fr")),
            )),
            children = emptyList(),
            originalLanguage = "ja",
        )
        val rules = TrackPreferences(audio = mapOf("ja" to ORIGINAL), subtitles = mapOf("ja" to "en"))
        assertEquals(
            PlaybackSelection("next-version", audioIndex = 10, subtitleIndex = 12),
            rules.selection(next, ui = "fr"),
        )
    }

    @Test fun `without an original language the interface language still applies`() {
        assertEquals(PlaybackSelection("v", audioIndex = 2), none.selection(english.copy(originalLanguage = null), ui = "fr"))
        assertEquals(PlaybackSelection("v", audioIndex = 1), none.selection(english.copy(originalLanguage = null), ui = "de"))
    }

    @Test fun `resume keeps the exact version and tracks despite different rules`() {
        val savedVersion = version.copy(id = "saved", audio = version.audio + MediaTrack(7, "eng"))
        val saved = PlaybackSelection("saved", audioIndex = 7, subtitleIndex = 4)
        val item = english.copy(positionSeconds = 120.0, versions = listOf(version, savedVersion), resumeSelection = saved)
        assertEquals(saved, none.selection(item, ui = "fr"))
        assertEquals(saved.copy(subtitleIndex = null), none.selection(item.copy(resumeSelection = saved.copy(subtitleIndex = null)), ui = "fr"))
        val external = saved.copy(subtitleIndex = null, externalSubtitleId = "x")
        assertEquals(external, none.selection(item.copy(resumeSelection = external), ui = "fr"))
    }

    @Test fun `unavailable saved tracks or versions fall back to the rules`() {
        val saved = PlaybackSelection("v", audioIndex = 99, externalSubtitleId = "removed")
        val item = english.copy(positionSeconds = 120.0, resumeSelection = saved)
        val rules = TrackPreferences(subtitles = mapOf("en" to "fr"))
        assertEquals(PlaybackSelection("v", audioIndex = 1, subtitleIndex = 5), rules.selection(item, ui = "de"))
        val fallback = PlaybackSelection("v", audioIndex = 2)
        assertEquals(fallback, none.selection(item.copy(resumeSelection = saved.copy(versionId = "removed")), ui = "fr"))
        assertEquals(fallback, none.selection(item.copy(positionSeconds = 0.0), ui = "fr"))
        assertEquals(fallback, none.selection(item.copy(watched = true), ui = "fr"))
        val other = version.copy(id = "other")
        assertEquals(PlaybackSelection("other", audioIndex = 2), none.selection(item.copy(versions = listOf(version, other)), versionId = "other", ui = "fr"))
    }

    @Test fun `picked tracks teach rules when their languages are known`() {
        val base = PlaybackSelection("v", audioIndex = 1)
        assertEquals(TrackRulesPatch(audio = mapOf("en" to "fr")), learnedRules(english, base, base.copy(audioIndex = 2)))
        assertEquals(TrackRulesPatch(subtitles = mapOf("en" to "pt")), learnedRules(english, base, base.copy(externalSubtitleId = "x")))
        val subtitled = base.copy(subtitleIndex = 6)
        assertEquals(TrackRulesPatch(subtitles = mapOf("en" to OFF)), learnedRules(english, subtitled, base))
        assertNull(learnedRules(english, base, base.copy(audioIndex = 3)))
        assertNull(learnedRules(english.copy(originalLanguage = null), base, base.copy(audioIndex = 2)))
        assertNull(learnedRules(english, base, base))
    }

    @Test fun `new audio brings the subtitles its rules want`() {
        val prefs = TrackPreferences(subtitles = mapOf("fr" to OFF, "en" to "fr"))
        val subtitled = PlaybackSelection("v", audioIndex = 1, subtitleIndex = 5)
        assertEquals(PlaybackSelection("v", audioIndex = 2), prefs.afterPick(english, subtitled, subtitled.copy(audioIndex = 2), ui = "fr"))
        // Subtitles picked with the audio stay.
        val both = PlaybackSelection("v", audioIndex = 2, subtitleIndex = 6)
        assertEquals(both, prefs.afterPick(english, subtitled, both, ui = "fr"))
    }

    @Test fun `a patch adds rules and forgets those set to null`() {
        val prefs = TrackPreferences(audio = mapOf("en" to ORIGINAL, "ja" to "fr"))
        assertEquals(
            TrackPreferences(audio = mapOf("en" to ORIGINAL, "ko" to "fr"), subtitles = mapOf("ko" to OFF)),
            prefs.merge(TrackRulesPatch(audio = mapOf("ja" to null, "ko" to "fr"), subtitles = mapOf("ko" to OFF))),
        )
    }
}

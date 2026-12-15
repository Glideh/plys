package fr.plys.mobile.ui

import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.MediaTrack
import fr.plys.mobile.data.PlaybackSelection
import fr.plys.mobile.data.TrackPreferences
import fr.plys.mobile.data.TrackRulesPatch
import java.util.Locale

/** Audio rule value: the original version of the title. */
const val ORIGINAL = "original"

/** Subtitle rule value: no subtitles. */
const val OFF = "off"

/**
 * A language code reduced to what two tracks in the same language share: the ISO 639-1 code when known, without the
 * region ("fre", "fra", "fr" and "fr-CA" all give "fr"). Null when the language is blank or undetermined.
 */
fun languageKey(code: String?): String? = code?.let(::shortLanguage)?.substringBefore('-')?.lowercase(Locale.ROOT)

/**
 * The key of a TMDB original language: TMDB writes Cantonese "cn" where files tag Chinese tracks, and "xx" for titles
 * without speech.
 */
fun originalLanguageKey(code: String?): String? = when (val key = languageKey(code)) {
    "cn" -> "zh"
    "xx" -> null
    else -> key
}

/** The language of the device, which the texts of the app follow. */
fun interfaceLanguage(): String? = languageKey(Locale.getDefault().language)

/**
 * The first track in [language], or null. A subtitle that is not forced comes first: forced ones only cover the lines
 * spoken in another language.
 */
fun preferredTrack(tracks: List<MediaTrack>, language: String?): MediaTrack? {
    if (language == null) return null
    val matching = tracks.filter { languageKey(it.language) == language }
    return matching.firstOrNull { !it.forced } ?: matching.firstOrNull()
}

/**
 * The audio track to open: the one the rule of the [original] language asks for, without a rule the interface
 * language, then the original version; null leaves the default track.
 */
fun TrackPreferences.preferredAudio(tracks: List<MediaTrack>, original: String?, ui: String?): MediaTrack? {
    val rule = original?.let { audio[it] }
    val wanted = if (rule == ORIGINAL) original else rule ?: ui
    return preferredTrack(tracks, wanted) ?: preferredTrack(tracks, original)
}

/**
 * The language of the subtitles to show with audio in [audioLanguage]: the rule of that language, otherwise the
 * interface language when the audio is in another one. Null for none.
 */
fun TrackPreferences.wantedSubtitleLanguage(audioLanguage: String?, ui: String?): String? {
    if (audioLanguage == null) return null
    val rule = subtitles[audioLanguage] ?: return ui.takeIf { it != audioLanguage }
    return rule.takeIf { it != OFF }
}

/** Saved tracks take precedence on resume; unavailable tracks fall back to these rules. */
fun TrackPreferences.selection(item: ItemDetail, versionId: String? = null, ui: String? = interfaceLanguage()): PlaybackSelection {
    val saved = item.resumeSelection?.takeIf { item.positionSeconds > 0 && !item.watched }
    val base = PlaybackSelection(versionId ?: saved?.versionId).normalized(item)
    val version = base.version(item) ?: return base
    val resume = saved?.takeIf { it.versionId == version.id }
    val audio = version.audio.firstOrNull { it.index == resume?.audioIndex }?.index
        ?: preferredAudio(version.audio, originalLanguageKey(item.originalLanguage), ui)?.index ?: base.audioIndex
    val fallback = withSubtitles(PlaybackSelection(version.id, audio), item, ui)
    val subtitlesAvailable = resume != null && (
        (resume.subtitleIndex == null && resume.externalSubtitleId == null) ||
            version.subtitles.any { it.index == resume.subtitleIndex } ||
            version.externalSubtitles.any { it.id == resume.externalSubtitleId }
        )
    return if (resume != null && subtitlesAvailable) {
        fallback.copy(subtitleIndex = resume.subtitleIndex, externalSubtitleId = resume.externalSubtitleId)
    } else fallback
}

/** [selection] with the subtitles these rules want with its audio: a track of the file first, then a downloaded one. */
fun TrackPreferences.withSubtitles(selection: PlaybackSelection, item: ItemDetail, ui: String? = interfaceLanguage()): PlaybackSelection {
    val version = selection.version(item) ?: return selection
    val audioLanguage = languageKey(version.audio.firstOrNull { it.index == selection.audioIndex }?.language)
    val wanted = wantedSubtitleLanguage(audioLanguage, ui)
    val track = preferredTrack(version.subtitles, wanted)
    val downloaded = if (track == null && wanted != null) version.externalSubtitles.firstOrNull { languageKey(it.language) == wanted }?.id else null
    return selection.copy(subtitleIndex = track?.index, externalSubtitleId = downloaded).normalized(item)
}

/** The selection once the user picked [next] instead of [previous]: new audio brings the subtitles wanted with it. */
fun TrackPreferences.afterPick(item: ItemDetail, previous: PlaybackSelection, next: PlaybackSelection, ui: String? = interfaceLanguage()): PlaybackSelection {
    val sameSubtitles = next.subtitleIndex == previous.subtitleIndex && next.externalSubtitleId == previous.externalSubtitleId
    return if (next.audioIndex != previous.audioIndex && sameSubtitles) withSubtitles(next, item, ui) else next
}

/**
 * The rules the user taught by switching from [previous] to [next]: the audio picked for the original language of the
 * title, the subtitles picked for the language of the audio. Only the tracks that changed teach one, and only when the
 * languages involved are known. Null when nothing is learnt.
 */
fun learnedRules(item: ItemDetail, previous: PlaybackSelection, next: PlaybackSelection): TrackRulesPatch? {
    val version = next.version(item) ?: return null
    val audioLanguage = languageKey(version.audio.firstOrNull { it.index == next.audioIndex }?.language)
    val audio = mutableMapOf<String, String?>()
    val subtitles = mutableMapOf<String, String?>()
    val original = originalLanguageKey(item.originalLanguage)
    if (next.audioIndex != previous.audioIndex && original != null && audioLanguage != null) {
        audio[original] = if (audioLanguage == original) ORIGINAL else audioLanguage
    }
    if ((next.subtitleIndex != previous.subtitleIndex || next.externalSubtitleId != previous.externalSubtitleId) && audioLanguage != null) {
        val language = when {
            next.subtitleIndex != null -> languageKey(version.subtitles.firstOrNull { it.index == next.subtitleIndex }?.language)
            next.externalSubtitleId != null -> languageKey(version.externalSubtitles.firstOrNull { it.id == next.externalSubtitleId }?.language)
            else -> OFF
        }
        if (language != null) subtitles[audioLanguage] = language
    }
    return if (audio.isEmpty() && subtitles.isEmpty()) null else TrackRulesPatch(audio, subtitles)
}

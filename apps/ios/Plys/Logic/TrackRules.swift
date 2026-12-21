import Foundation

/// Audio rule value: the original version of the title.
let originalRule = "original"

/// Subtitle rule value: no subtitles.
let offRule = "off"

/// The first track in [language], or nil. A subtitle that is not forced comes first: forced ones only cover the lines
/// spoken in another language.
func preferredTrack(_ tracks: [MediaTrack], language: String?) -> MediaTrack? {
    guard let language else { return nil }
    let matching = tracks.filter { languageKey($0.language) == language }
    return matching.first { !$0.forced } ?? matching.first
}

extension TrackPreferences {
    /// The audio track to open: the one the rule of the [original] language asks for, without a rule the interface
    /// language, then the original version; nil leaves the default track.
    func preferredAudio(_ tracks: [MediaTrack], original: String?, ui: String?) -> MediaTrack? {
        let rule = original.flatMap { audio[$0] }
        let wanted = rule == originalRule ? original : (rule ?? ui)
        return preferredTrack(tracks, language: wanted) ?? preferredTrack(tracks, language: original)
    }

    /// The language of the subtitles to show with audio in [audioLanguage]: the rule of that language, otherwise the
    /// interface language when the audio is in another one. Nil for none.
    func wantedSubtitleLanguage(_ audioLanguage: String?, ui: String?) -> String? {
        guard let audioLanguage else { return nil }
        guard let rule = subtitles[audioLanguage] else { return ui != audioLanguage ? ui : nil }
        return rule == offRule ? nil : rule
    }

    /// Saved tracks take precedence on resume; unavailable tracks fall back to these rules.
    func selection(_ item: ItemDetail, versionId: String? = nil, ui: String? = interfaceLanguage()) -> PlaybackSelection {
        let saved = item.positionSeconds > 0 && !item.watched ? item.resumeSelection : nil
        let base = PlaybackSelection(versionId: versionId ?? saved?.versionId).normalized(item)
        guard let version = base.version(item) else { return base }
        let resume = saved?.versionId == version.id ? saved : nil
        let audioIndex = version.audio.first { $0.index == resume?.audioIndex }?.index
            ?? preferredAudio(version.audio, original: originalLanguageKey(item.originalLanguage), ui: ui)?.index ?? base.audioIndex
        let fallback = withSubtitles(PlaybackSelection(versionId: version.id, audioIndex: audioIndex), item: item, ui: ui)
        guard let resume else { return fallback }
        let subtitlesAvailable = (resume.subtitleIndex == nil && resume.externalSubtitleId == nil) ||
            version.subtitles.contains { $0.index == resume.subtitleIndex } ||
            version.externalSubtitles.contains { $0.id == resume.externalSubtitleId }
        guard subtitlesAvailable else { return fallback }
        var result = fallback
        result.subtitleIndex = resume.subtitleIndex
        result.externalSubtitleId = resume.externalSubtitleId
        return result
    }

    /// [selection] with the subtitles these rules want with its audio: a track of the file first, then a downloaded one.
    func withSubtitles(_ selection: PlaybackSelection, item: ItemDetail, ui: String? = interfaceLanguage()) -> PlaybackSelection {
        guard let version = selection.version(item) else { return selection }
        let audioLanguage = languageKey(version.audio.first { $0.index == selection.audioIndex }?.language)
        let wanted = wantedSubtitleLanguage(audioLanguage, ui: ui)
        let track = preferredTrack(version.subtitles, language: wanted)
        let downloaded = track == nil && wanted != nil ? version.externalSubtitles.first { languageKey($0.language) == wanted }?.id : nil
        var result = selection
        result.subtitleIndex = track?.index
        result.externalSubtitleId = downloaded
        return result.normalized(item)
    }

    /// The selection once the user picked [next] instead of [previous]: new audio brings the subtitles wanted with it.
    func afterPick(_ item: ItemDetail, previous: PlaybackSelection, next: PlaybackSelection, ui: String? = interfaceLanguage()) -> PlaybackSelection {
        let sameSubtitles = next.subtitleIndex == previous.subtitleIndex && next.externalSubtitleId == previous.externalSubtitleId
        return next.audioIndex != previous.audioIndex && sameSubtitles ? withSubtitles(next, item: item, ui: ui) : next
    }
}

/// The rules the user taught by switching from [previous] to [next]: the audio picked for the original language of the
/// title, the subtitles picked for the language of the audio. Only the tracks that changed teach one, and only when
/// the languages involved are known. Nil when nothing is learnt.
func learnedRules(_ item: ItemDetail, previous: PlaybackSelection, next: PlaybackSelection) -> TrackRulesPatch? {
    guard let version = next.version(item) else { return nil }
    let audioLanguage = languageKey(version.audio.first { $0.index == next.audioIndex }?.language)
    var patch = TrackRulesPatch()
    let original = originalLanguageKey(item.originalLanguage)
    if next.audioIndex != previous.audioIndex, let original, let audioLanguage {
        patch.audio[original] = audioLanguage == original ? originalRule : audioLanguage
    }
    if next.subtitleIndex != previous.subtitleIndex || next.externalSubtitleId != previous.externalSubtitleId, let audioLanguage {
        let language: String?
        if let index = next.subtitleIndex {
            language = languageKey(version.subtitles.first { $0.index == index }?.language)
        } else if let id = next.externalSubtitleId {
            language = languageKey(version.externalSubtitles.first { $0.id == id }?.language)
        } else {
            language = offRule
        }
        if let language { patch.subtitles[audioLanguage] = .some(language) }
    }
    return patch.audio.isEmpty && patch.subtitles.isEmpty ? nil : patch
}

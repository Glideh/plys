import SwiftUI

extension MediaTrack {
    /// A subtitle track's label, marked when it is forced (it only covers the lines spoken in another language).
    var subtitleLabel: String { forced ? "\(trackLabel()) (\(L("forced")))" : trackLabel() }

    /// Image subtitles (PGS, VobSub) are burned into the picture, so the server has to transcode the video.
    var transcodeWarning: String? { imageBased ? L("subtitle_transcode") : nil }

    /// An audio track's label, marked when it is in the original language of [item].
    func audioLabel(_ item: ItemDetail) -> String {
        let original = languageKey(language).flatMap { $0 == originalLanguageKey(item.originalLanguage) ? $0 : nil }
        return original != nil ? "\(trackLabel()) (\(L("original_version")))" : trackLabel()
    }
}

extension ExternalSubtitle {
    var label: String {
        [subtitleLanguageName(language), hearingImpaired ? L("subtitles_hearing_impaired_short") : nil, release.isEmpty ? nil : release]
            .compactMap { $0 }.joined(separator: " · ")
    }
}

/// "Home · 2160p · HDR · HEVC · 18.4 GB": the server is named only when the title is on several.
func versionChoiceLabel(_ choice: VersionChoice, withServer: Bool) -> String {
    [
        withServer ? choice.copy.source.flatMap { $0.serverName.isEmpty ? nil : $0.serverName } : nil,
        choice.version.label.isEmpty ? nil : choice.version.label,
        choice.version.size > 0 ? formatFileSize(choice.version.size) : nil,
    ].compactMap { $0 }.joined(separator: " · ")
}

/// The version, audio and subtitle of the detail page, one per line like on the web's item page: each line is always
/// shown, as a button opening its choices when there are several, as plain text otherwise. Versions gather every
/// server holding the title; a series or season, which has no version of its own, picks its server instead.
struct SelectionControls: View {
    let state: TitleState
    let detail: DetailModel
    @Environment(AppModel.self) private var model
    @State private var menu: Choices?

    enum Choices: String, Identifiable { case server, version, audio, subtitles; var id: String { rawValue } }

    var body: some View {
        let item = state.playable
        let chosen = state.selection.normalized(item)
        let version = chosen.version(item)
        let choices = state.versionChoices
        let servers = state.serverChoices
        if version != nil || !servers.isEmpty {
            let audio = version?.audio ?? []
            let subtitles = version?.subtitles ?? []
            let downloaded = version?.externalSubtitles ?? []
            let withServer = Set(choices.map { $0.copy.source?.serverId ?? "" }).count > 1
            let current = choices.first { $0.copy.source?.serverId == state.source?.serverId && $0.copy.item.id == item.id && $0.version.id == version?.id }
            VStack(alignment: .leading, spacing: 8) {
                if !servers.isEmpty { line(L("server_name"), state.source?.serverName ?? "") { menu = .server } }
                if let version {
                    let versionLabel = current.map { versionChoiceLabel($0, withServer: withServer) }
                        ?? [version.label.isEmpty ? nil : version.label, version.size > 0 ? formatFileSize(version.size) : nil].compactMap { $0 }.joined(separator: " · ")
                    line(L("version"), versionLabel, action: choices.count > 1 ? { menu = .version } : nil)
                    line(L("audio"), (audio.first { $0.index == chosen.audioIndex } ?? audio.first)?.audioLabel(item) ?? L("none"),
                         action: audio.count > 1 ? { menu = .audio } : nil)
                    line(L("subtitles"), subtitles.first { $0.index == chosen.subtitleIndex }?.subtitleLabel
                            ?? downloaded.first { $0.id == chosen.externalSubtitleId }?.label ?? L("none"),
                         action: subtitles.isEmpty && downloaded.isEmpty ? nil : { menu = .subtitles })
                }
            }
            .padding(Plys.gutter)
            .sheet(item: $menu) { menu in
                switch menu {
                case .server:
                    ChoiceSheet(title: L("server_name")) {
                        ForEach(servers, id: \.self) { server in
                            ChoiceRow(label: server.serverName, selected: server.serverId == state.source?.serverId) {
                                self.menu = nil
                                Task { await detail.selectSource(server, model) }
                            }
                        }
                    }
                case .version:
                    ChoiceSheet(title: L("version")) {
                        ForEach(Array(choices.enumerated()), id: \.offset) { _, candidate in
                            ChoiceRow(label: versionChoiceLabel(candidate, withServer: withServer), selected: candidate == current,
                                      enabled: candidate.version.error == nil) {
                                detail.selectVersion(candidate, model)
                                self.menu = nil
                            }
                        }
                    }
                case .audio:
                    ChoiceSheet(title: L("audio")) {
                        ForEach(audio, id: \.index) { track in
                            ChoiceRow(label: track.audioLabel(item), selected: track.index == chosen.audioIndex) {
                                var next = chosen
                                next.audioIndex = track.index
                                detail.selectPlayback(next, model)
                                self.menu = nil
                            }
                        }
                    }
                case .subtitles:
                    ChoiceSheet(title: L("subtitles")) {
                        ChoiceRow(label: L("none"), selected: chosen.subtitleIndex == nil && chosen.externalSubtitleId == nil) {
                            pickSubtitle(chosen, index: nil, external: nil)
                        }
                        ForEach(subtitles, id: \.index) { track in
                            ChoiceRow(label: track.subtitleLabel, selected: track.index == chosen.subtitleIndex, warning: track.transcodeWarning) {
                                pickSubtitle(chosen, index: track.index, external: nil)
                            }
                        }
                        ForEach(downloaded) { subtitle in
                            ChoiceRow(label: subtitle.label, selected: subtitle.id == chosen.externalSubtitleId) {
                                pickSubtitle(chosen, index: nil, external: subtitle.id)
                            }
                        }
                    }
                }
            }
        }
    }

    private func pickSubtitle(_ chosen: PlaybackSelection, index: Int?, external: String?) {
        var next = chosen
        next.subtitleIndex = index
        next.externalSubtitleId = external
        detail.selectPlayback(next, model)
        menu = nil
    }

    /// One line: its name, then the value, a button when it has choices.
    private func line(_ name: String, _ value: String, action: (() -> Void)? = nil) -> some View {
        HStack(spacing: 0) {
            Text(name).font(.plysBodyMedium).foregroundStyle(Plys.muted).lineLimit(1).frame(width: 110, alignment: .leading)
            if let action {
                Button(action: action) {
                    HStack(spacing: 6) {
                        Text(value).lineLimit(1)
                        Image(systemName: "chevron.up.chevron.down").font(.caption2).foregroundStyle(Plys.muted)
                    }
                }
                .buttonStyle(PlysButtonStyle(padding: EdgeInsets(top: 8, leading: 14, bottom: 8, trailing: 14)))
                .accessibilityLabel(name)
                .accessibilityValue(value)
            } else {
                Text(value).font(.plysBodyMedium).foregroundStyle(Plys.text).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
    }
}

import AVFoundation
import SwiftUI
import UIKit

/// Subtitle text sizes; the keys are the ones the web player and the Android apps store.
enum SubtitleSize: String, CaseIterable, Identifiable {
    case small, medium, large, xlarge
    var id: String { rawValue }

    var points: CGFloat {
        switch self {
        case .small: return 18
        case .medium: return 22
        case .large: return 28
        case .xlarge: return 34
        }
    }

    var label: String {
        switch self {
        case .small: return L("subtitle_size_small")
        case .medium: return L("subtitle_size_medium")
        case .large: return L("subtitle_size_large")
        case .xlarge: return L("subtitle_size_extra_large")
        }
    }
}

/// Weights of Nunito's variable weight axis, each one of the font's named instances; the keys are the ones the web
/// player and the Android apps store.
enum SubtitleWeight: String, CaseIterable, Identifiable {
    case regular, semibold, bold, extrabold
    var id: String { rawValue }

    var weight: UIFont.Weight {
        switch self {
        case .regular: return .regular
        case .semibold: return .semibold
        case .bold: return .bold
        case .extrabold: return .heavy
        }
    }

    var label: String {
        switch self {
        case .regular: return L("subtitle_weight_regular")
        case .semibold: return L("subtitle_weight_semi_bold")
        case .bold: return L("subtitle_weight_bold")
        case .extrabold: return L("subtitle_weight_extra_bold")
        }
    }
}

/// What keeps subtitles readable over the picture: a dark box behind the text, or a black outline around the letters.
enum SubtitleBackground: String, CaseIterable, Identifiable {
    case box
    case outlineThin = "outline-thin"
    case outlineMedium = "outline-medium"
    case outlineThick = "outline-thick"
    var id: String { rawValue }

    /// The outline's width outside the letters, as a fraction of the text size, the same on every client.
    var outline: CGFloat {
        switch self {
        case .box: return 0
        case .outlineThin: return 0.035
        case .outlineMedium: return 0.06
        case .outlineThick: return 0.09
        }
    }

    var label: String {
        switch self {
        case .box: return L("subtitle_background_box")
        case .outlineThin: return L("subtitle_background_outline_thin")
        case .outlineMedium: return L("subtitle_background_outline_medium")
        case .outlineThick: return L("subtitle_background_outline_thick")
        }
    }

    /// A stored value; the single outline of older versions is the thin one.
    init?(stored: String?) {
        if stored == "outline" { self = .outlineThin } else if let stored, let value = SubtitleBackground(rawValue: stored) { self = value } else { return nil }
    }
}

/// The subtitle style chosen on this device; an unknown or missing value falls back to the default.
struct SubtitleStyle: Equatable {
    var size: SubtitleSize = .medium
    var weight: SubtitleWeight = .extrabold
    var background: SubtitleBackground = .outlineThin

    static func read(_ defaults: UserDefaults = .standard) -> SubtitleStyle {
        SubtitleStyle(size: SubtitleSize(rawValue: defaults.string(forKey: "subtitle_size") ?? "") ?? .medium,
                      weight: SubtitleWeight(rawValue: defaults.string(forKey: "subtitle_weight") ?? "") ?? .extrabold,
                      background: SubtitleBackground(stored: defaults.string(forKey: "subtitle_background")) ?? .outlineThin)
    }

    func save(_ defaults: UserDefaults = .standard) {
        defaults.set(size.rawValue, forKey: "subtitle_size")
        defaults.set(weight.rawValue, forKey: "subtitle_weight")
        defaults.set(background.rawValue, forKey: "subtitle_background")
    }
}

/// The video over the whole screen, with its controls: a tap shows or hides them, a double tap on either half of the
/// picture moves 10 seconds back or forward. The player follows the device's orientation, landscape included.
struct PlayerScreen: View {
    let start: PlaybackStart
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @State private var player: PlayerController?
    @State private var showControls = true
    @State private var interaction = 0
    @State private var sheet: PlayerSheet?
    @State private var subtitleStyle = SubtitleStyle.read()
    @State private var pendingSeek = 0.0
    @State private var seekPresses = 0
    @State private var seekPreview: Double?
    @State private var dragged: Double?

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let player {
                content(player)
            }
        }
        .statusBarHidden(!(showControls))
        .persistentSystemOverlays(.hidden)
        .onAppear {
            Orientation.allowLandscape(true)
            UIApplication.shared.isIdleTimerDisabled = true
            if player == nil {
                let controller = PlayerController(api: model.api, start: start)
                player = controller
                controller.start()
            }
        }
        .onDisappear {
            Orientation.allowLandscape(false)
            UIApplication.shared.isIdleTimerDisabled = false
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { player?.background() }
        }
    }

    private func close() {
        guard let player else { return model.closePlayer() }
        Task {
            await player.close()
            model.closePlayer()
        }
    }

    @ViewBuilder private func content(_ player: PlayerController) -> some View {
        let visible = showControls || sheet != nil || player.paused || player.error != nil || player.ended || (player.loading && seekPresses == 0)
        ZStack {
            VideoSurface(player: player.player)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .gesture(SpatialTapGesture(count: 2).onEnded { value in
                    interaction += 1
                    queueSeek(value.location.x < UIScreen.main.bounds.width / 2 ? -seekStepSeconds : seekStepSeconds, player)
                }.exclusively(before: TapGesture().onEnded {
                    interaction += 1
                    let canHide = !player.paused && !player.loading && player.error == nil && !player.ended
                    showControls = !(visible && canHide)
                }))
            SubtitleOverlay(cues: player.cues, style: subtitleStyle)
                .padding(.bottom, visible ? 150 : 24)
                .animation(.easeOut(duration: 0.2), value: visible)
                .allowsHitTesting(false)
            if !visible, let preview = seekPreview {
                VStack {
                    Spacer()
                    Text(seekOffset(pendingSeek)).font(.plysSection).foregroundStyle(.white)
                    Text("\(clock(preview)) / \(clock(player.duration))").font(.plysBodyMedium).foregroundStyle(.white)
                }
                .padding(24)
                .allowsHitTesting(false)
            }
            if visible { controls(player).transition(.opacity) }
        }
        .animation(.easeInOut(duration: 0.2), value: visible)
        .task(id: "\(interaction)/\(player.paused)/\(player.loading)/\(sheet == nil)") {
            guard !player.paused, !player.loading, player.error == nil, !player.ended, sheet == nil, player.subtitleSearch == nil else { return }
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            if !Task.isCancelled { showControls = false }
        }
        // Presses add up, applied once they stop: one server session is opened, not one per press.
        .task(id: seekPresses) {
            guard seekPresses > 0 else {
                try? await Task.sleep(nanoseconds: 250_000_000)
                if seekPresses == 0 { seekPreview = nil }
                return
            }
            try? await Task.sleep(nanoseconds: 700_000_000)
            guard !Task.isCancelled else { return }
            player.seek(by: pendingSeek)
            pendingSeek = 0
            seekPresses = 0
        }
        .sheet(item: $sheet) { sheet in sheetContent(sheet, player) }
        .sheet(isPresented: Binding(get: { player.subtitleSearch != nil }, set: { if !$0 { player.closeSubtitleSearch() } })) {
            SubtitleSearchSheet(player: player)
        }
        .preferredColorScheme(.dark)
    }

    private func queueSeek(_ delta: Double, _ player: PlayerController) {
        pendingSeek += delta
        seekPreview = min(max(0, player.position + pendingSeek), player.duration > 0 ? player.duration : .greatestFiniteMagnitude)
        seekPresses += 1
    }

    private func seekOffset(_ offset: Double) -> String {
        L("seek_by", (offset < 0 ? "−" : "+") + String(Int(abs(offset))))
    }

    @ViewBuilder private func controls(_ player: PlayerController) -> some View {
        VStack(spacing: 0) {
            // Scrims keep the text readable over bright pictures without hiding the video behind a solid bar.
            HStack(alignment: .top, spacing: 4) {
                Button(action: close) { Image(systemName: "chevron.backward").font(.title3.weight(.semibold)).foregroundStyle(.white).frame(width: 44, height: 44) }
                    .accessibilityLabel(L("back"))
                VStack(alignment: .leading, spacing: 2) {
                    let context = [player.item.ancestors.first?.title, episodeCode(season: player.item.kind == "episode" ? player.item.seasonNumber : nil, episode: player.item.episodeNumber)]
                        .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
                    if !context.isEmpty { Text(context).font(.plysTitleSmall).foregroundStyle(Plys.accent300) }
                    (Text(detailTitle(player.item)).foregroundStyle(.white) +
                     Text(playerYear(player.item).map { "  \($0)" } ?? "").foregroundStyle(Plys.muted))
                        .font(.plysTitle).lineLimit(2)
                    // Under the title rather than over the middle of the picture, which stays visible while paused.
                    if let logo = player.item.logoUrl, !logo.isEmpty, player.paused, !player.loading, !player.ended, player.error == nil {
                        Poster(path: logo, source: start.source, contentMode: .fit)
                            .background(Color.clear)
                            .frame(maxWidth: 220, maxHeight: 80, alignment: .leading)
                            .padding(.top, 12)
                    }
                }
                .padding(.top, 8)
                Spacer(minLength: 0)
                AirPlayButton().frame(width: 44, height: 44).accessibilityLabel(L("cast"))
            }
            .padding(.horizontal, 8).padding(.top, 8)
            .background(LinearGradient(colors: [.black.opacity(0.75), .clear], startPoint: .top, endPoint: .bottom).ignoresSafeArea().allowsHitTesting(false))
            Spacer()
            VStack(alignment: .leading, spacing: 10) {
                let info = [versionSummary(player.item, selection: player.selection), streamQuality(player)].filter { !$0.isEmpty }.joined(separator: " · ")
                Text(info).font(.plysCaption).foregroundStyle(Plys.muted).lineLimit(1)
                timeline(player)
                if let error = player.error { Text(error).foregroundStyle(Plys.error).font(.plysBodyMedium) }
                if player.ended && !(player.autoplay && player.item.next != nil) { Text(L("ended")).foregroundStyle(Plys.muted) }
                // Every action on one line, which scrolls sideways when a phone held upright runs out of room.
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) { actions(player) }
                }
            }
            .padding(.horizontal, 16).padding(.bottom, 12)
            .background(LinearGradient(colors: [.clear, .black.opacity(0.9)], startPoint: .top, endPoint: .bottom).ignoresSafeArea().allowsHitTesting(false))
        }
    }

    @ViewBuilder private func actions(_ player: PlayerController) -> some View {
        if player.error != nil {
            icon("arrow.clockwise", L("retry"), primary: true) { player.retry() }
        } else if player.ended {
            icon("chevron.backward", L("back"), primary: true) { close() }
        } else {
            icon(player.paused ? "play.fill" : "pause.fill", L(player.paused ? "play" : "pause"), primary: true) { player.togglePause() }
        }
        icon("gobackward.10", L("rewind")) { interaction += 1; queueSeek(-seekStepSeconds, player) }
        icon("goforward.10", L("forward")) { interaction += 1; queueSeek(seekStepSeconds, player) }.disabled(player.ended)
        let version = player.selection.version(player.item)
        if let version, version.audio.count > 1 { icon("waveform", L("audio")) { sheet = .audio } }
        if let version, !version.subtitles.isEmpty || !version.externalSubtitles.isEmpty || player.item.subtitleSearch {
            icon("captions.bubble", L("subtitles")) { sheet = .subtitles }
        }
        icon("speedometer", L("quality")) { sheet = .quality }
        if player.item.next != nil {
            icon("forward.end.fill", L("next_episode")) { player.next() }
            Button { player.toggleAutoplay() } label: { Text(L("autoplay")).font(.plysLabel) }
                .buttonStyle(PlysButtonStyle(primary: player.autoplay, circle: true))
                .accessibilityValue(L(player.autoplay ? "autoplay_on" : "autoplay_off"))
        }
        if player.loading { ProgressView().tint(Plys.accent400).frame(width: 28, height: 28) }
    }

    private func icon(_ symbol: String, _ label: String, primary: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.system(size: 18, weight: .semibold)).frame(width: 24, height: 24) }
            .buttonStyle(PlysButtonStyle(primary: primary, circle: true, padding: EdgeInsets(top: 10, leading: 10, bottom: 10, trailing: 10)))
            .accessibilityLabel(label)
    }

    /// Position, duration and, while playing, the time left and the time the video will end. While the thumb is
    /// dragged the times follow it; the seek happens once it is released.
    @ViewBuilder private func timeline(_ player: PlayerController) -> some View {
        let shown = dragged ?? seekPreview ?? player.position
        let duration = player.duration
        if duration > 0 {
            Slider(value: Binding(get: { min(max(dragged ?? seekPreview ?? player.position, 0), duration) }, set: { dragged = $0; interaction += 1 }),
                   in: 0...duration) { editing in
                if !editing, let target = dragged {
                    player.seek(to: target)
                    dragged = nil
                }
            }
            .tint(Plys.accent400)
            .disabled(player.ended)
        }
        HStack {
            Text("\(clock(shown)) / \(clock(duration))").font(.plysBodyMedium).foregroundStyle(.white).monospacedDigit()
            Spacer()
            if !player.ended && seekPreview == nil && duration > 0 {
                let remaining = max(0, duration - shown)
                Text("−\(clock(remaining)) · \(L("ends_at", Date().addingTimeInterval(remaining).formatted(date: .omitted, time: .shortened)))")
                    .font(.plysBodyMedium).foregroundStyle(Plys.muted).monospacedDigit()
            }
        }
    }

    @ViewBuilder private func sheetContent(_ sheet: PlayerSheet, _ player: PlayerController) -> some View {
        let version = player.selection.version(player.item)
        switch sheet {
        case .audio:
            ChoiceSheet(title: L("audio")) {
                ForEach(version?.audio ?? [], id: \.index) { track in
                    ChoiceRow(label: track.audioLabel(player.item), selected: track.index == player.selection.audioIndex) {
                        var choice = player.selection
                        choice.audioIndex = track.index
                        player.select(choice)
                        self.sheet = nil
                    }
                }
            }
        case .subtitles:
            ChoiceSheet(title: L("subtitles")) {
                ChoiceRow(label: L("no_subtitles"), selected: player.selection.subtitleIndex == nil && player.selection.externalSubtitleId == nil) {
                    pickSubtitle(player, index: nil, external: nil)
                }
                ForEach(version?.subtitles ?? [], id: \.index) { track in
                    ChoiceRow(label: track.subtitleLabel, selected: track.index == player.selection.subtitleIndex, warning: track.transcodeWarning) {
                        pickSubtitle(player, index: track.index, external: nil)
                    }
                }
                ForEach(version?.externalSubtitles ?? []) { subtitle in
                    ChoiceRow(label: subtitle.label, selected: subtitle.id == player.selection.externalSubtitleId) {
                        pickSubtitle(player, index: nil, external: subtitle.id)
                    }
                }
                if player.item.subtitleSearch {
                    ChoiceRow(label: L("subtitles_search"), selected: false) {
                        self.sheet = nil
                        player.searchSubtitles(defaultSubtitleLanguage())
                    }
                }
                Section {
                    Picker(L("subtitle_size"), selection: Binding(get: { subtitleStyle.size }, set: { subtitleStyle.size = $0; subtitleStyle.save() })) {
                        ForEach(SubtitleSize.allCases) { Text($0.label).tag($0) }
                    }
                    Picker(L("subtitle_weight"), selection: Binding(get: { subtitleStyle.weight }, set: { subtitleStyle.weight = $0; subtitleStyle.save() })) {
                        ForEach(SubtitleWeight.allCases) { Text($0.label).tag($0) }
                    }
                    Picker(L("subtitle_background"), selection: Binding(get: { subtitleStyle.background }, set: { subtitleStyle.background = $0; subtitleStyle.save() })) {
                        ForEach(SubtitleBackground.allCases) { Text($0.label).tag($0) }
                    }
                }
                .listRowBackground(Plys.surface800)
            }
        case .quality:
            ChoiceSheet(title: L("quality")) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(L("detected_bandwidth", player.detectedBandwidth > 0 ? formatBitrate(player.detectedBandwidth) : L("bandwidth_measuring")))
                    let current = streamQuality(player)
                    Text(L("stream_bitrate", current.isEmpty ? L("bandwidth_unknown") : current) +
                         (player.maxBitrate > 0 ? " · " + L("bandwidth_limited", formatBitrate(player.maxBitrate)) : ""))
                }
                .font(.plysBodyMedium).foregroundStyle(Plys.muted)
                .listRowBackground(Color.clear)
                ChoiceRow(label: L("bandwidth_auto"), selected: player.bandwidth == nil) { player.setBandwidth(nil); self.sheet = nil }
                ForEach(bandwidthLimits, id: \.self) { limit in
                    ChoiceRow(label: limit == 0 ? L("bandwidth_original") : L("bandwidth_limit", formatBitrate(limit)), selected: player.bandwidth == limit) {
                        player.setBandwidth(limit)
                        self.sheet = nil
                    }
                }
            }
        }
    }

    private func pickSubtitle(_ player: PlayerController, index: Int?, external: String?) {
        var choice = player.selection
        choice.subtitleIndex = index
        choice.externalSubtitleId = external
        player.select(choice)
        sheet = nil
    }
}

enum PlayerSheet: String, Identifiable {
    case audio, subtitles, quality
    var id: String { rawValue }
}

/// Height and bitrate of the stream being played.
@MainActor
func streamQuality(_ player: PlayerController) -> String {
    [player.streamHeight.flatMap { $0 > 0 ? "\($0)p" : nil }, player.streamBitrate > 0 ? formatBitrate(player.streamBitrate) : nil]
        .compactMap { $0 }.joined(separator: " · ")
}

/// Films and videos show their year next to the title; episodes and parts already carry their context.
func playerYear(_ item: ItemDetail) -> Int? {
    guard item.kind != "episode", let year = item.year, year > 0 else { return nil }
    return year
}

/// Directions of the black copies that draw an outline: twelve, on a circle around the letters, like the web player's
/// shadows. Stacked `shadow` modifiers would each shadow the ones before them, which thickens the outline.
private let outlineDirections: [CGSize] = (0..<12).map { step in
    let angle = Double(step) * .pi / 6
    return CGSize(width: cos(angle), height: sin(angle))
}

/// The subtitle texts at the bottom of the picture, in Nunito at the chosen weight, outlined or on a dark box.
private struct SubtitleOverlay: View {
    let cues: [String]
    let style: SubtitleStyle

    var body: some View {
        // The font follows the user's text size setting: the outline follows the size actually drawn.
        let size = UIFontMetrics(forTextStyle: .title3).scaledValue(for: style.size.points)
        let outline = style.background.outline * size
        VStack(spacing: 4) {
            Spacer()
            ForEach(Array(cues.enumerated()), id: \.offset) { _, text in
                let label = Text(text).font(.nunito(style.size.points, weight: style.weight.weight, relativeTo: .title3))
                    .multilineTextAlignment(.center)
                if style.background == .box {
                    label.foregroundStyle(.white)
                        .padding(.horizontal, 8).padding(.vertical, 2).background(.black.opacity(0.8), in: RoundedRectangle(cornerRadius: 4))
                } else {
                    label.foregroundStyle(.white).background {
                        ZStack {
                            ForEach(outlineDirections.indices, id: \.self) { index in
                                label.foregroundStyle(.black)
                                    .offset(x: outlineDirections[index].width * outline, y: outlineDirections[index].height * outline)
                            }
                        }
                    }
                }
            }
        }
        .padding(.horizontal, 24)
        .frame(maxWidth: .infinity)
    }
}

/// The picture of an AVPlayer, letterboxed to its shape.
private struct VideoSurface: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerLayerView {
        let view = PlayerLayerView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        view.backgroundColor = .black
        return view
    }

    func updateUIView(_ uiView: PlayerLayerView, context: Context) {
        uiView.playerLayer.player = player
    }

    final class PlayerLayerView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }
}

/// Results of the online subtitle search; the first entry changes the language.
private struct SubtitleSearchSheet: View {
    let player: PlayerController
    @State private var pickLanguage = false

    var body: some View {
        if let search = player.subtitleSearch {
            NavigationStack {
                List {
                    ChoiceRow(label: L("subtitles_language_value", subtitleLanguageName(search.language)), selected: false, enabled: search.downloading == nil) {
                        pickLanguage = true
                    }
                    if let error = search.error { Text(error).foregroundStyle(Plys.error).listRowBackground(Color.clear) }
                    if search.loading {
                        Text(L("loading")).foregroundStyle(Plys.muted).listRowBackground(Color.clear)
                    } else if search.results.isEmpty && search.error == nil {
                        Text(L("subtitles_search_empty")).foregroundStyle(Plys.muted).listRowBackground(Color.clear)
                    }
                    ForEach(search.results) { result in
                        let details = [result.hashMatch ? L("subtitles_hash_match") : nil, result.hearingImpaired ? L("subtitles_hearing_impaired_short") : nil,
                                       result.machineTranslated ? L("subtitles_machine_translated") : nil, L("subtitles_downloads", result.downloadCount)]
                            .compactMap { $0 }.joined(separator: " · ")
                        let label = search.downloading == result.fileId ? L("subtitles_downloading")
                            : "\(result.release.isEmpty ? "#\(result.fileId)" : result.release) — \(details)"
                        ChoiceRow(label: label, selected: false, enabled: search.downloading == nil) { player.downloadSubtitle(result) }
                    }
                }
                .scrollContentBackground(.hidden)
                .background(Plys.surface900)
                .navigationTitle(L("subtitles_search_title"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("back")) { player.closeSubtitleSearch() } } }
                .navigationDestination(isPresented: $pickLanguage) {
                    List(subtitleLanguages.sorted { subtitleLanguageName($0) < subtitleLanguageName($1) }, id: \.self) { code in
                        ChoiceRow(label: subtitleLanguageName(code), selected: code == search.language) {
                            pickLanguage = false
                            player.searchSubtitles(code)
                        }
                    }
                    .scrollContentBackground(.hidden)
                    .background(Plys.surface900)
                    .navigationTitle(L("subtitles_language"))
                }
            }
            .presentationBackground(Plys.surface900)
        }
    }
}

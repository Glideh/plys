import AVFoundation
import MediaPlayer
import Observation
import UIKit

/// How often a subtitle still being written is fetched again, as on the web.
private let subtitleRefreshSeconds: UInt64 = 10
/// Auto mode lowers the quality at most this often, so that a bad patch does not restart the stream in a loop.
private let autoSwitchInterval: TimeInterval = 30
/// How often the playlist is read while paused or prepared, which keeps the server session alive.
private let sessionRefreshSeconds: UInt64 = 30
/// The next episode's session is opened this long before the end, so that it is ready when this one ends.
private let preloadBeforeEnd: Double = 45

/// Seconds moved by a double tap or by the rewind and forward buttons.
let seekStepSeconds = 10.0

func sourcePosition(start: Double, streamPosition: Double, duration: Double) -> Double {
    let position = max(0, start + max(0, streamPosition.isFinite ? streamPosition : 0))
    return duration > 0 ? min(position, duration) : position
}

func seekPosition(_ position: Double, delta: Double, duration: Double) -> Double {
    let target = max(0, position + delta)
    return duration > 0 ? min(target, max(0, duration - 1)) : target
}

/// Stream failures are recovered by reopening a server session at the current position, as the web player does,
/// a few times per minute at most, so that a stream that keeps failing shows its error.
struct PlaybackRecovery {
    var maxFailures = 3
    var window: TimeInterval = 60
    private var failures: [Date] = []

    mutating func allow(_ now: Date = Date()) -> Bool {
        failures.removeAll { now.timeIntervalSince($0) >= window }
        failures.append(now)
        return failures.count <= maxFailures
    }

    mutating func reset() { failures.removeAll() }
}

/// The online subtitle search shown over the player; downloading holds the file being fetched.
struct SubtitleSearchState: Equatable {
    var language: String
    var loading = true
    var results: [SubtitleResult] = []
    var error: String?
    var downloading: Int?
}

/// One video playing: the server session producing its HLS stream, AVPlayer reading it, the progress saved on the
/// server, the subtitles drawn over the picture and the next episode.
@MainActor
@Observable
final class PlayerController {
    private(set) var item: ItemDetail
    private(set) var position: Double
    private(set) var duration: Double
    private(set) var loading = true
    private(set) var paused = false
    private(set) var ended = false
    private(set) var error: String?
    private(set) var selection: PlaybackSelection
    /// The user's bandwidth choice: nil adapts to the connection, 0 plays the original quality.
    private(set) var bandwidth: Int64?
    /// Limit of the current stream in bits per second, 0 when none.
    private(set) var maxBitrate: Int64 = 0
    /// Bandwidth measured from the downloads, 0 until measured.
    private(set) var detectedBandwidth: Int64 = 0
    /// Bitrate of the stream being played, announced by the server or measured; 0 when unknown.
    private(set) var streamBitrate: Int64 = 0
    private(set) var streamHeight: Int?
    /// The subtitle texts to show now.
    private(set) var cues: [String] = []
    private(set) var subtitleSearch: SubtitleSearchState?
    private(set) var autoplay: Bool

    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private let api: PlysApi
    @ObservationIgnored private let source: ServerRef?
    @ObservationIgnored private let operations = AsyncMutex()
    @ObservationIgnored private let bandwidthStore = BandwidthStore()
    @ObservationIgnored private var autoBandwidth: AutoBandwidth
    @ObservationIgnored private var meter = BandwidthMeter()
    @ObservationIgnored private var lastAutoSwitch: Date?
    @ObservationIgnored private var session: PlaybackSession?
    @ObservationIgnored private var foreground = false
    @ObservationIgnored private var closing = false
    @ObservationIgnored private var ready = false
    @ObservationIgnored private var sessionExpired = false
    @ObservationIgnored private var lastReported = -1.0
    @ObservationIgnored private var lastReportedSelection: PlaybackSelection?
    @ObservationIgnored private var recovery = PlaybackRecovery()
    @ObservationIgnored private var subtitles = SubtitleCues.empty
    @ObservationIgnored private var subtitleTask: Task<Void, Never>?
    @ObservationIgnored private var observers: [NSObjectProtocol] = []
    @ObservationIgnored private var itemObservations: [NSKeyValueObservation] = []
    @ObservationIgnored private var statusObservation: NSKeyValueObservation?
    @ObservationIgnored private var timeObserver: Any?
    @ObservationIgnored private var loops: [Task<Void, Never>] = []
    @ObservationIgnored private var searchTask: Task<Void, Never>?
    @ObservationIgnored private var prepared: PreparedPlayback?
    @ObservationIgnored private var preloadTask: Task<Void, Never>?
    @ObservationIgnored private var preloadAttempt: String?
    @ObservationIgnored private var artwork: MPMediaItemArtwork?
    @ObservationIgnored private var lastAccessEvents = 0

    private struct PreparedPlayback {
        var item: ItemDetail
        var selection: PlaybackSelection
        var position: Double
        var session: PlaybackSession
        var maxBitrate: Int64
    }

    init(api: PlysApi, start: PlaybackStart) {
        self.api = api
        source = start.source
        item = start.item
        position = start.position
        let selection = start.selection.normalized(start.item)
        self.selection = selection
        duration = selection.version(start.item)?.durationSeconds ?? 0
        let store = BandwidthStore()
        bandwidth = store.choice()
        let auto = store.auto()
        autoBandwidth = auto
        detectedBandwidth = auto.estimate
        autoplay = api.autoplayNext
        player.allowsExternalPlayback = true
        player.preventsDisplaySleepDuringVideoPlayback = true
        observePlayer()
        setUpRemoteCommands()
    }

    // MARK: Lifecycle

    func start() {
        guard !foreground, !closing else { return }
        foreground = true
        if !ended { open(position) }
    }

    /// The app left the screen: playback pauses, except on an AirPlay device, which goes on with the phone locked.
    func background() {
        guard foreground, !closing, !player.isExternalPlaybackActive else { return }
        if !loading && !ended { updatePosition() }
        setPaused(true)
        Task { await operations.lock { await self.attempt { try await self.report() } } }
    }

    func close() async {
        guard !closing else { return }
        closing = true
        foreground = false
        if !loading && !ended { updatePosition() }
        player.pause()
        stopSubtitles()
        loops.forEach { $0.cancel() }
        searchTask?.cancel()
        await operations.lock {
            await self.cancelPreload()
            await self.attempt { try await self.report(ended: self.ended) }
            self.player.replaceCurrentItem(with: nil)
            await self.attempt { try await self.stopSession() }
        }
        if let timeObserver { player.removeTimeObserver(timeObserver) }
        observers.forEach(NotificationCenter.default.removeObserver)
        itemObservations.removeAll()
        statusObservation = nil
        clearRemoteCommands()
    }

    // MARK: Controls

    func togglePause() { setPaused(!paused) }

    func setPaused(_ value: Bool) {
        guard !loading, !ended else { return }
        paused = value
        if !value && sessionExpired {
            open(position)
            return
        }
        if value {
            player.pause()
            updatePosition()
            Task { await operations.lock { await self.attempt { try await self.report() } } }
        } else {
            player.play()
        }
        updateNowPlaying()
    }

    /// Seeks relative to the current position, or to the position already requested while a seek is loading.
    func seek(by delta: Double) {
        guard !closing else { return }
        if !loading { updatePosition() }
        open(seekPosition(position, delta: delta, duration: duration))
    }

    /// Moves to a position of the title.
    func seek(to target: Double) {
        guard !closing else { return }
        open(duration > 0 ? min(max(0, target), max(0, duration - 1)) : max(0, target))
    }

    /// Switches the audio or subtitle track: the server session is reopened at the current position. The pick also
    /// teaches the rules the next titles open with, and new audio brings the subtitles these rules want with it.
    func select(_ choice: PlaybackSelection) {
        guard !closing else { return }
        let picked = choice.normalized(item)
        guard picked != selection else { return }
        if let patch = learnedRules(item, previous: selection, next: picked) { api.learnTrackRules(patch) }
        selection = api.trackPreferences.afterPick(item, previous: selection, next: picked)
        if !loading && !ended { updatePosition() }
        open(position)
    }

    /// Applies a bandwidth choice; the stream restarts when its limit changes.
    func setBandwidth(_ choice: Int64?) {
        guard !closing, choice != bandwidth else { return }
        bandwidthStore.saveChoice(choice)
        if choice != nil {
            autoBandwidth.limit = 0
            bandwidthStore.saveAuto(autoBandwidth)
        }
        bandwidth = choice
        if session != nil && maxBitrateFor(choice, state: autoBandwidth) != maxBitrate {
            if !loading && !ended { updatePosition() }
            open(position)
        }
    }

    /// Saves the auto next preference on the server, where the web player reads it too.
    func toggleAutoplay() {
        let wanted = !autoplay
        autoplay = wanted
        if !wanted { Task { await cancelPreload() } }
        preloadAttempt = nil
        Task {
            do { autoplay = try await api.setAutoplayNext(wanted) } catch { autoplay = !wanted }
        }
    }

    func retry() {
        recovery.reset()
        open(position)
    }

    func next() {
        guard !loading, !closing, let next = item.next else { return }
        loading = true
        error = nil
        stopSubtitles()
        player.pause()
        Task {
            await operations.lock {
                await self.attempt {
                    await self.attempt { try await self.report(ended: self.ended) }
                    try await self.stopSession()
                    let ready = self.prepared.flatMap { $0.item.id == next.id && $0.selection == self.defaultSelection($0.item) ? $0 : nil }
                    if ready != nil {
                        self.prepared = nil
                        self.preloadTask?.cancel()
                        self.preloadTask = nil
                    } else {
                        await self.cancelPreload()
                    }
                    self.preloadAttempt = nil
                    let nextItem: ItemDetail
                    if let ready { nextItem = ready.item } else { nextItem = try await self.api.item(next.id, source: self.source) }
                    self.item = nextItem
                    self.selection = self.defaultSelection(nextItem)
                    self.position = next.positionSeconds
                    self.duration = self.selection.version(nextItem)?.durationSeconds ?? 0
                    self.ended = false
                    // The end of the previous episode, or a pause, left the player paused; the next one plays (#111).
                    self.paused = false
                    self.lastReported = -1
                    self.artwork = nil
                    if let ready { try await self.attach(ready) } else { try await self.openSession(next.positionSeconds) }
                }
            }
        }
    }

    // MARK: Subtitle search

    /// Opens the search, or searches again in another language.
    func searchSubtitles(_ language: String) {
        guard let version = selection.version(item) else { return }
        subtitleSearch = SubtitleSearchState(language: language)
        searchTask?.cancel()
        let itemId = item.id
        searchTask = Task {
            do {
                let results = try await api.searchSubtitles(itemId: itemId, versionId: version.id, language: language, source: source)
                guard !Task.isCancelled else { return }
                subtitleSearch = SubtitleSearchState(language: language, loading: false, results: results)
            } catch {
                guard !Task.isCancelled else { return }
                subtitleSearch = SubtitleSearchState(language: language, loading: false, error: errorMessage(error))
            }
        }
    }

    func closeSubtitleSearch() {
        searchTask?.cancel()
        subtitleSearch = nil
    }

    /// Downloads a found subtitle and shows it at once.
    func downloadSubtitle(_ result: SubtitleResult) {
        guard var search = subtitleSearch, search.downloading == nil, let version = selection.version(item) else { return }
        search.downloading = result.fileId
        search.error = nil
        subtitleSearch = search
        let itemId = item.id
        searchTask = Task {
            do {
                let subtitle = try await api.downloadSubtitle(itemId: itemId, versionId: version.id, result: result, source: source)
                item.versions = item.versions.map { candidate in
                    guard candidate.id == version.id, !candidate.externalSubtitles.contains(where: { $0.id == subtitle.id }) else { return candidate }
                    var updated = candidate
                    updated.externalSubtitles.append(subtitle)
                    return updated
                }
                subtitleSearch = nil
                var choice = selection
                choice.subtitleIndex = nil
                choice.externalSubtitleId = subtitle.id
                select(choice)
            } catch {
                subtitleSearch?.downloading = nil
                subtitleSearch?.error = errorMessage(error)
            }
        }
    }

    // MARK: Sessions

    private func open(_ target: Double) {
        guard !closing else { return }
        if !loading && !ended { updatePosition() }
        // The requested position is shown at once and is the base of any further seek while loading.
        loading = true
        error = nil
        position = target
        ended = false
        player.pause()
        stopSubtitles()
        Task {
            await operations.lock {
                await self.attempt {
                    await self.cancelPreload()
                    self.preloadAttempt = nil
                    await self.attempt { try await self.report(ended: self.ended) }
                    self.player.replaceCurrentItem(with: nil)
                    try await self.stopSession()
                    if self.foreground && !self.closing { try await self.openSession(target) }
                }
            }
        }
    }

    private func openSession(_ target: Double) async throws {
        selection = selection.normalized(item)
        try await attach(try await prepare(item, selection: selection, position: target))
    }

    private func prepare(_ item: ItemDetail, selection: PlaybackSelection, position: Double) async throws -> PreparedPlayback {
        guard let version = selection.version(item) else { throw ClientError(failure: .notFound) }
        let limit = maxBitrateFor(bandwidth, state: autoBandwidth)
        let opened = try await api.start(versionId: version.id, position: position, caps: deviceCaps(maxBitrate: limit), source: source,
                                         audioIndex: selection.audioIndex, subtitleIndex: selection.subtitleIndex,
                                         externalSubtitleId: selection.externalSubtitleId)
        return PreparedPlayback(item: item, selection: selection, position: position, session: opened, maxBitrate: limit)
    }

    private func attach(_ prepared: PreparedPlayback) async throws {
        let opened = prepared.session
        session = opened
        sessionExpired = false
        ready = false
        guard foreground, !closing else {
            try await stopSession()
            return
        }
        position = prepared.position
        duration = opened.duration
        ended = false
        maxBitrate = prepared.maxBitrate
        streamBitrate = opened.bitrate ?? 0
        streamHeight = opened.height
        lastAccessEvents = 0
        let subtitle = opened.subtitleUrl != nil && !opened.burnedSubtitle ? try await api.subtitleFile(opened.subtitleUrl!, source: source) : nil
        guard foreground, !closing else {
            try await stopSession()
            return
        }
        let asset = AVURLAsset(url: try api.mediaUrl(opened.playlistUrl, source: source), options: [AVURLAssetHTTPUserAgentKey: userAgent])
        let playerItem = AVPlayerItem(asset: asset)
        playerItem.preferredForwardBufferDuration = 50
        observe(playerItem, offset: max(0, prepared.position - opened.start))
        player.replaceCurrentItem(with: playerItem)
        if let subtitle, let path = opened.subtitleUrl { showSubtitles(path, first: subtitle) }
        updateNowPlaying()
    }

    /// HLS is an EVENT playlist that only contains the part starting at session.start: the stream is opened at the
    /// requested offset once its first segments are known, never by seeking into segments not produced yet.
    private func observe(_ playerItem: AVPlayerItem, offset: Double) {
        statusObservation = playerItem.observe(\.status, options: [.new]) { [weak self] observed, _ in
            Task { @MainActor in self?.statusChanged(observed, offset: offset) }
        }
    }

    private func statusChanged(_ playerItem: AVPlayerItem, offset: Double) {
        guard playerItem === player.currentItem else { return }
        switch playerItem.status {
        case .readyToPlay where !ready:
            ready = true
            let start = CMTime(seconds: offset, preferredTimescale: 1000)
            player.seek(to: start, toleranceBefore: .zero, toleranceAfter: .positiveInfinity) { [weak self] _ in
                Task { @MainActor in
                    guard let self, playerItem === self.player.currentItem else { return }
                    self.loading = false
                    if !self.paused { self.player.play() }
                    self.updateNowPlaying()
                    await self.operations.lock { await self.attempt(notify: true) { try await self.report() } }
                }
            }
        case .failed:
            failed(playerItem.error)
        default:
            break
        }
    }

    private func failed(_ failure: Error?) {
        guard foreground, !closing else { return }
        if recovery.allow() {
            updatePosition()
            open(position)
            return
        }
        loading = false
        error = L("error_playback", (failure as NSError?)?.localizedDescription ?? "?")
    }

    private func stopSession() async throws {
        guard let current = session else { return }
        session = nil
        try await api.stop(current.id, source: source)
    }

    // MARK: Observation

    private func observePlayer() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated { self?.didEnd(item) }
        })
        observers.append(center.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            let failure = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            MainActor.assumeIsolated {
                guard let self, item === self.player.currentItem else { return }
                self.failed(failure)
            }
        })
        observers.append(center.addObserver(forName: AVPlayerItem.playbackStalledNotification, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated {
                guard let self, item === self.player.currentItem else { return }
                self.onStall()
            }
        })
        observers.append(center.addObserver(forName: AVPlayerItem.newAccessLogEntryNotification, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated {
                guard let self, item === self.player.currentItem else { return }
                self.measure(item)
            }
        })
        // Pauses from outside (the lock screen, AirPlay, a call) show on the controls.
        itemObservations.append(player.observe(\.timeControlStatus, options: [.new]) { [weak self] observed, _ in
            let status = observed.timeControlStatus
            Task { @MainActor in
                guard let self, !self.loading, !self.ended, !self.closing, self.ready else { return }
                if status == .paused && !self.paused { self.paused = true; self.updatePosition(); self.updateNowPlaying() }
            }
        })
        timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 10), queue: .main) { [weak self] time in
            MainActor.assumeIsolated { self?.tick(time.seconds) }
        }
        var ticks = 0
        loops.append(Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard let self else { return }
                ticks += 1
                if self.session != nil && !self.loading && !self.ended { self.updatePosition() }
                if ticks % 10 == 0 && self.player.timeControlStatus == .playing {
                    await self.operations.lock { await self.attempt { try await self.report() } }
                }
                self.maybePreload()
            }
        })
        loops.append(Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: sessionRefreshSeconds * 1_000_000_000)
                guard let self else { return }
                await self.refreshSessions()
            }
        })
    }

    /// Reading the playlists keeps a paused session and the prepared next episode alive on the server.
    private func refreshSessions() async {
        guard foreground, !closing else { return }
        if let current = session, let url = try? api.mediaUrl(current.playlistUrl, source: source), await api.touch(url) == 404 {
            sessionExpired = true
            if !paused && !ended && !loading { open(position) }
        }
        if let next = prepared, let url = try? api.mediaUrl(next.session.playlistUrl, source: source), await api.touch(url) == 404 {
            prepared = nil
            preloadAttempt = nil
        }
    }

    private func tick(_ streamTime: Double) {
        guard ready, !loading, session != nil else { return }
        let now = subtitles.at(streamTime)
        if now != cues { cues = now }
    }

    private func didEnd(_ playerItem: AVPlayerItem?) {
        guard let playerItem, playerItem === player.currentItem, !closing else { return }
        let end = duration > 0 ? duration : position
        ended = true
        paused = true
        position = end
        duration = end
        loading = false
        updateNowPlaying()
        Task { await operations.lock { await self.attempt { try await self.report(ended: true) } } }
        if autoplay && item.next != nil && error == nil { next() }
    }

    /// Throughput of the segments downloaded since the last entry of the access log.
    private func measure(_ playerItem: AVPlayerItem?) {
        guard let events = playerItem?.accessLog()?.events, let event = events.last else { return }
        if event.observedBitrate > 0 {
            meter.add(bitsPerSecond: event.observedBitrate)
            let estimate = meter.estimate
            if estimate > 0 {
                autoBandwidth.estimate = estimate
                bandwidthStore.saveAuto(autoBandwidth)
                detectedBandwidth = estimate
            }
        }
        let measured = event.averageVideoBitrate + event.averageAudioBitrate
        if session?.bitrate == nil && measured > 0 { streamBitrate = Int64(measured) }
        lastAccessEvents = events.count
    }

    /// In auto mode, a stall on a stream heavier than the detected bandwidth restarts it within that bandwidth.
    private func onStall() {
        guard ready, foreground, !closing, !loading, bandwidth == nil, session != nil else { return }
        if let last = lastAutoSwitch, Date().timeIntervalSince(last) < autoSwitchInterval { return }
        guard let limit = limitAfterStall(estimate: meter.estimate, streamBitrate: streamBitrate, currentLimit: maxBitrate) else { return }
        lastAutoSwitch = Date()
        autoBandwidth = AutoBandwidth(estimate: meter.estimate, limit: limit)
        bandwidthStore.saveAuto(autoBandwidth)
        updatePosition()
        open(position)
    }

    private func updatePosition() {
        guard let current = session, ready else { return }
        position = sourcePosition(start: current.start, streamPosition: player.currentTime().seconds, duration: current.duration)
        updateNowPlaying(elapsedOnly: true)
    }

    private func report(ended: Bool = false) async throws {
        guard session != nil, duration > 0, ready || ended else { return }
        let reported = ended ? duration : position
        let reportedSelection = selection
        if reported < 1 || (abs(reported - lastReported) < 1 && reportedSelection == lastReportedSelection) { return }
        try await api.progress(item.id, position: reported, duration: duration, source: source,
                               selection: reportedSelection)
        lastReported = reported
        lastReportedSelection = reportedSelection
    }

    private func attempt(notify: Bool = false, _ action: () async throws -> Void) async {
        do {
            try await action()
        } catch is CancellationError {
        } catch {
            loading = false
            self.error = errorMessage(error)
        }
    }

    // MARK: Next episode

    private func defaultSelection(_ item: ItemDetail) -> PlaybackSelection {
        let caps = deviceCaps(maxBitrate: 0)
        return api.trackPreferences.defaultSelection(item) { $0.playsDirectly(caps) }
    }

    private func maybePreload() {
        guard let next = item.next, autoplay, foreground, !closing, !loading, !ended, error == nil, preloadTask == nil,
              preloadAttempt != next.id, duration > 0, duration - position < preloadBeforeEnd else { return }
        preloadAttempt = next.id
        preloadTask = Task {
            do {
                let nextItem = try await api.item(next.id, source: source)
                let ready = try await prepare(nextItem, selection: defaultSelection(nextItem), position: next.positionSeconds)
                if Task.isCancelled {
                    try? await api.stop(ready.session.id, source: source)
                } else {
                    prepared = ready
                }
            } catch {}
            preloadTask = nil
        }
    }

    private func cancelPreload() async {
        preloadTask?.cancel()
        preloadTask = nil
        if let unused = prepared {
            prepared = nil
            try? await api.stop(unused.session.id, source: source)
        }
    }

    // MARK: Subtitles

    /// Shows the session's subtitle over the picture. The server sends the cues written so far while it extracts the
    /// track; such a file is fetched again until it is complete, as the web player does.
    private func showSubtitles(_ path: String, first: SubtitleFile) {
        subtitles = SubtitleCues.parse(first.vtt)
        guard !first.complete else { return }
        subtitleTask = Task {
            var complete = false
            while !complete && !Task.isCancelled {
                try? await Task.sleep(nanoseconds: subtitleRefreshSeconds * 1_000_000_000)
                guard !Task.isCancelled, let file = try? await api.subtitleFile(path, source: source) else { continue }
                // A file cut while it is written keeps the cues already shown.
                let parsed = SubtitleCues.parse(file.vtt)
                if parsed.count >= subtitles.count || file.complete { subtitles = parsed }
                complete = file.complete
            }
        }
    }

    private func stopSubtitles() {
        subtitleTask?.cancel()
        subtitleTask = nil
        subtitles = .empty
        cues = []
    }

    // MARK: Lock screen and Control Center

    private func setUpRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.setPaused(false) }; return .success }
        center.pauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.setPaused(true) }; return .success }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.togglePause() }; return .success }
        center.skipForwardCommand.preferredIntervals = [NSNumber(value: seekStepSeconds)]
        center.skipBackwardCommand.preferredIntervals = [NSNumber(value: seekStepSeconds)]
        center.skipForwardCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.seek(by: seekStepSeconds) }; return .success }
        center.skipBackwardCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.seek(by: -seekStepSeconds) }; return .success }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let target = event.positionTime
            MainActor.assumeIsolated { self?.seek(to: target) }
            return .success
        }
    }

    private func clearRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        for command in [center.playCommand, center.pauseCommand, center.togglePlayPauseCommand, center.skipForwardCommand,
                        center.skipBackwardCommand, center.changePlaybackPositionCommand] {
            command.removeTarget(nil)
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    /// Publishes the title, its artwork and the progress to the lock screen, Control Center and AirPlay devices.
    private func updateNowPlaying(elapsedOnly: Bool = false) {
        let center = MPNowPlayingInfoCenter.default()
        if elapsedOnly, var info = center.nowPlayingInfo {
            info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = position
            center.nowPlayingInfo = info
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: detailTitle(item),
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
            MPNowPlayingInfoPropertyPlaybackRate: paused || loading || ended ? 0.0 : 1.0,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.video.rawValue,
        ]
        let context = [item.ancestors.first?.title, episodeCode(season: item.kind == "episode" ? item.seasonNumber : nil, episode: item.episodeNumber)]
            .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
        if !context.isEmpty { info[MPMediaItemPropertyArtist] = context }
        if let artwork { info[MPMediaItemPropertyArtwork] = artwork } else { loadArtwork() }
        center.nowPlayingInfo = info
    }

    private func loadArtwork() {
        guard let path = item.thumbUrl ?? item.posterUrl ?? item.backdropUrl, let url = api.posterUrl(path, source: source) else { return }
        let itemId = item.id
        Task {
            guard let (data, _) = try? await URLSession.shared.data(from: url), let image = UIImage(data: data), itemId == item.id else { return }
            artwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
            updateNowPlaying()
        }
    }
}

extension AsyncMutex {
    /// Runs [action] alone; failures are handled inside it.
    func lock(_ action: () async -> Void) async {
        _ = try? await withLock { await action() }
    }
}

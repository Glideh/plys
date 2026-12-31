import Foundation

/// A title's page: [target] is the episode a series or season plays next, whose versions drive the audio and subtitle
/// choices. [copies] are the items every server holds for a playable title, the shown one included: their versions
/// are offered together, and picking one held by another server shows that server's copy.
struct TitleState: Equatable {
    var item: ItemDetail
    var source: ServerRef?
    var sources: [ServerRef] = []
    var selection = PlaybackSelection()
    var target: ItemDetail?
    var copies: [TitleCopy] = []

    var playable: ItemDetail { target ?? item }

    /// Versions of the playable item across every server holding it, the heaviest first, the shown copy's always up to
    /// date.
    var versionChoices: [VersionChoice] {
        let shown = TitleCopy(source: source, item: playable)
        let all = target != nil || copies.isEmpty ? [shown] : copies.map { isShown($0) ? shown : $0 }
        let choices = all.flatMap { copy in copy.item.versions.map { VersionChoice(copy: copy, version: $0) } }
        // The sort of the standard library does not promise to keep the order of equal sizes.
        return choices.enumerated().sorted { a, b in
            let (left, right) = (a.element.version.size, b.element.version.size)
            return left == right ? a.offset < b.offset : left > right
        }.map(\.element)
    }

    /// The other servers holding a series, which has no version to merge: it switches server as a whole.
    var serverChoices: [ServerRef] { item.children.isEmpty ? [] : sources.filter { !$0.itemId.isEmpty && $0.itemId != item.id } }

    func isShown(_ copy: TitleCopy) -> Bool { copy.source?.serverId == source?.serverId && copy.item.id == item.id }
}

/// What the player opens: the item, where to start, the server holding it and the tracks.
struct PlaybackStart: Equatable, Identifiable {
    var item: ItemDetail
    var position: Double
    var source: ServerRef?
    var selection: PlaybackSelection
    let id = UUID()
}

/// How the apps find, group and play a title across the user's server and its paired servers.
@MainActor
struct Titles {
    let api: PlysApi
    /// Whether this device plays a version without a video conversion.
    let playsDirectly: (Version) -> Bool

    /// Opens a title as its page shows it: the copy that can play first, its watchlist state across servers, and the
    /// episode a series or season would play.
    func load(_ id: String, source from: ServerRef?, sources: [ServerRef]) async throws -> TitleState {
        let item = try await api.item(id, source: from)
        // The page names the server of its version, the user's own one included.
        let local = try? await api.localSource()
        let source = from ?? local
        let grouped = await titleSources(item, known: sources)
        let copies = await self.copies(item, source: source, sources: grouped)
        let shown = shownCopy(item, source: source, copies: copies, local: local)
        let shownItem = await withTitleWatchlist(shown.item, source: shown.source)
        let target = await playTarget(shownItem, source: shown.source)
        return TitleState(item: shownItem, source: shown.source, sources: grouped,
                          selection: defaultSelection(target ?? shownItem), target: target, copies: copies)
    }

    /// What playing a title straight away opens, as its page's play button would with the preferred tracks: a film or
    /// an episode from where it was left, a series or a season from its next episode.
    func playback(_ id: String, source: ServerRef?, sources: [ServerRef]) async throws -> PlaybackStart {
        let item = try await api.item(id, source: source)
        let copies = await self.copies(item, source: source, sources: await titleSources(item, known: sources))
        let shown = shownCopy(item, source: source, copies: copies, local: try? await api.localSource())
        let playable = await playTarget(shown.item, source: shown.source) ?? shown.item
        guard playable.playableVersion != nil else { throw ClientError(failure: .notFound) }
        return PlaybackStart(item: playable, position: shown.item.playTarget?.positionSeconds ?? playable.positionSeconds,
                             source: shown.source, selection: defaultSelection(playable))
    }

    /// The page again after a change, keeping the tracks while the same episode stays next.
    func refreshed(_ state: TitleState, keepSelection: Bool = true) async throws -> TitleState {
        let item = await withTitleWatchlist(try await api.item(state.item.id, source: state.source), source: state.source)
        let target = await playTarget(item, source: state.source)
        var next = state
        next.item = item
        next.target = target
        if !keepSelection {
            next.selection = defaultSelection(target ?? item)
        } else if let target {
            next.selection = state.target?.id == target.id ? state.selection.normalized(target) : defaultSelection(target)
        } else {
            next.selection = state.selection.normalized(item)
        }
        return next
    }

    /// Shows a series or season as another server holds it.
    func selectSource(_ state: TitleState, source: ServerRef) async throws -> TitleState {
        let item = await withTitleWatchlist(try await api.item(source.itemId, source: source), source: source)
        let target = await playTarget(item, source: source)
        var next = state
        next.item = item
        next.source = source
        next.target = target
        next.selection = defaultSelection(target ?? item)
        return next
    }

    /// Picks a version; one held by another server shows that server's copy, with its own progress and watched state.
    func selectVersion(_ state: TitleState, choice: VersionChoice) -> TitleState {
        var next = state
        if state.target == nil && !state.isShown(choice.copy) {
            var item = choice.copy.item
            // The watchlist holds the title, not one copy of it.
            item.inWatchlist = state.item.inWatchlist
            next.item = item
            next.source = choice.copy.source
            // Keeps what was loaded for the copy left, so coming back to it shows its latest state.
            next.copies = state.copies.map { state.isShown($0) ? TitleCopy(source: state.source, item: state.item) : $0 }
        }
        next.selection = api.trackPreferences.selection(next.playable, versionId: choice.version.id)
        return next
    }

    /// A paired server only knows the copies it holds: the user's own server tells whether the title is in the
    /// watchlist through any copy, on any server.
    func withTitleWatchlist(_ item: ItemDetail, source: ServerRef?) async -> ItemDetail {
        guard !item.inWatchlist, item.canWatchlist, let tmdbId = item.tmdbId, source?.remoteUrl != nil else { return item }
        var result = item
        if let sources = try? await api.titleSources(kind: item.kind, tmdbId: tmdbId) { result.inWatchlist = sources.inWatchlist }
        return result
    }

    /// The copy a title opens on, holding the version selected first.
    func shownCopy(_ item: ItemDetail, source: ServerRef?, copies: [TitleCopy], local: ServerRef?) -> TitleCopy {
        defaultCopy(copies, localServerId: local?.serverId, directly: playsDirectly) ?? TitleCopy(source: source, item: item)
    }

    private func defaultSelection(_ item: ItemDetail) -> PlaybackSelection {
        api.trackPreferences.defaultSelection(item, directly: playsDirectly)
    }

    /// Every server's copies of a top-level title, as a catalog card lists them: opened from anywhere else (watchlist,
    /// home, breadcrumb), the title is grouped the same way. Empty for seasons, episodes and unmatched titles.
    func titleSources(_ item: ItemDetail, known: [ServerRef]) async -> [ServerRef] {
        guard known.isEmpty, item.canWatchlist, let tmdbId = item.tmdbId else { return known }
        // The user's server lists them on its own items; a paired server only knows its own copies.
        if !item.sources.isEmpty { return item.sources }
        return (try? await api.titleSources(kind: item.kind, tmdbId: tmdbId).sources) ?? []
    }

    /// The items each server holds for a playable title, the given one first; servers that fail to answer are left out.
    func copies(_ item: ItemDetail, source: ServerRef?, sources: [ServerRef]) async -> [TitleCopy] {
        guard item.children.isEmpty, sources.count >= 2 else { return [] }
        var seen = Set<String>()
        var others: [TitleCopy] = []
        for other in sources {
            // Item IDs are unique across servers: the given item is left out even when its source is unknown.
            if other.itemId == item.id || (other.serverId == source?.serverId && other.itemId.isEmpty) || other.itemId.isEmpty { continue }
            guard seen.insert("\(other.serverId)/\(other.itemId)").inserted else { continue }
            if let copy = try? await api.item(other.itemId, source: other) { others.append(TitleCopy(source: other, item: copy)) }
        }
        return others.isEmpty ? [] : [TitleCopy(source: source, item: item)] + others
    }

    /// The episode a series or season would play; nil for playable items or when it cannot be loaded.
    func playTarget(_ item: ItemDetail, source: ServerRef?) async -> ItemDetail? {
        guard item.playableVersion == nil, let target = item.playTarget, target.id != item.id else { return nil }
        return try? await api.item(target.id, source: source)
    }

    /// What the page's play button opens, with the tracks picked on the page.
    func play(_ state: TitleState, restart: Bool) async throws -> PlaybackStart {
        let item = state.item
        let target = item.playTarget
        let chosenFor = state.playable
        let playable: ItemDetail
        if let target {
            if let loaded = state.target, loaded.id == target.id { playable = loaded } else { playable = try await api.item(target.id, source: state.source) }
        } else {
            playable = item
        }
        guard playable.playableVersion != nil else { throw ClientError(failure: .notFound) }
        let position = restart ? 0 : (target?.positionSeconds ?? playable.positionSeconds)
        let selection = playable.id == chosenFor.id ? state.selection.normalized(playable) : defaultSelection(playable)
        return PlaybackStart(item: playable, position: position, source: state.source, selection: selection)
    }
}

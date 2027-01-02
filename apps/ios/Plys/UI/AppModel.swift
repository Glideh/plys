import Observation
import SwiftUI

/// A screen pushed in a tab's navigation stack.
enum Route: Hashable {
    case detail(id: String, source: ServerRef?, sources: [ServerRef])
    case catalog(CatalogQuery)
    case libraries
}

enum Tab: Hashable, CaseIterable {
    case home, search, movies, series, watchlist
}

/// The state shared by every screen: the session, the libraries and the counts of the home, the tabs' navigation,
/// and the video playing.
@MainActor
@Observable
final class AppModel {
    enum Phase { case splash, login, main }

    let api: PlysApi
    var titles: Titles { Titles(api: api) { $0.playsDirectly(deviceCaps(maxBitrate: 0)) } }

    var phase: Phase = .splash
    /// Shown on the sign-in form, or over the screens for a failed action.
    var error: ClientError?
    var busy = false
    var serverVersion = ""
    /// The signed-in user, whose avatar opens the menu.
    var user: User?
    var libraries: [Library] = []
    /// Libraries offered by the catalog of each kind, those of the paired servers included.
    private(set) var kindLibraries: [CatalogKind: [KindLibrary]] = [:]
    var catalogCounts: [CatalogKind: CatalogCount] = [:]
    /// Latest additions of each kind, shown on the home screen.
    var recent: [CatalogKind: [ItemCard]] = [:]
    /// Latest additions of the libraries, by library id: their tiles show them.
    var libraryLatest: [String: ItemPage] = [:]
    var tab: Tab = .home
    var paths: [Tab: NavigationPath] = [:]
    /// The video playing, over every screen.
    var playback: PlaybackStart?
    /// Counts the closed players, so that the screens showing progress load it again.
    var playbackGeneration = 0
    private var countsTask: Task<Void, Never>?

    init(api: PlysApi) {
        self.api = api
    }

    func path(_ tab: Tab) -> Binding<NavigationPath> {
        Binding(get: { self.paths[tab] ?? NavigationPath() }, set: { self.paths[tab] = $0 })
    }

    func push(_ route: Route) {
        var path = paths[tab] ?? NavigationPath()
        path.append(route)
        paths[tab] = path
    }

    /// A stored session is restored behind the splash, so a signed-in user never sees the sign-in form.
    func restore() async {
        do {
            if try await api.restore() {
                phase = .main
                await refreshShared()
            } else {
                phase = .login
            }
        } catch {
            // Like the Android apps, the sign-in form says why; a token kept after a network failure is tried again
            // at the next launch.
            self.error = error as? ClientError ?? ClientError(failure: .network)
            phase = .login
        }
    }

    func login(server: String, username: String, password: String) async {
        busy = true
        error = nil
        defer { busy = false }
        do {
            resetForSignIn()
            try await api.login(server: server, username: username, password: password)
            phase = .main
            await refreshShared()
        } catch {
            self.error = error as? ClientError ?? ClientError(failure: .network)
        }
    }

    func logout() async {
        countsTask?.cancel()
        try? await api.logout()
        resetForSignIn()
        phase = .login
    }

    private func resetForSignIn() {
        libraries = []
        kindLibraries = [:]
        catalogCounts = [:]
        recent = [:]
        libraryLatest = [:]
        serverVersion = ""
        user = nil
        paths = [:]
        tab = .home
        playback = nil
    }

    /// The libraries, the counts and latest additions of each kind, and the server version.
    func refreshShared() async {
        user = api.user
        do { libraries = try await api.libraries() } catch { handle(error, quiet: true) }
        refreshCatalogCounts()
        if let info = try? await api.serverInfo() { serverVersion = info.version }
    }

    /// One request per kind gives both its title count and its latest additions.
    func refreshCatalogCounts() {
        countsTask?.cancel()
        countsTask = Task {
            for kind in CatalogKind.allCases {
                guard !Task.isCancelled else { return }
                if let page = try? await api.catalog(CatalogQuery(kind: kind, sort: "added"), limit: 20) {
                    catalogCounts[kind] = CatalogCount(total: page.total, partial: page.unavailableServers > 0)
                    recent[kind] = page.items
                }
            }
            for library in libraries where library.pinned == true {
                guard !Task.isCancelled else { return }
                await loadLibraryLatest(library)
            }
        }
    }

    /// Without an answer (older server, network), the catalog offers the libraries of the user's own server.
    func loadKindLibraries(_ kind: CatalogKind) async {
        if let loaded = try? await api.kindLibraries(kind), !Task.isCancelled { kindLibraries[kind] = loaded }
    }

    func catalogLibraries(_ kind: CatalogKind) -> [KindLibrary] {
        kindLibraries[kind] ?? libraries.filter { $0.kind == kind.rawValue }.map { KindLibrary(id: $0.id, name: $0.name) }
    }

    /// The pictures of the libraries page, which shows them all.
    func loadLibrariesLatest() async {
        for library in libraries {
            guard !Task.isCancelled else { return }
            await loadLibraryLatest(library)
        }
    }

    private func loadLibraryLatest(_ library: Library) async {
        if let page = try? await api.latest(libraryId: library.id, limit: 2) { libraryLatest[library.id] = page }
    }

    func setLibraryPinned(_ library: Library, pinned: Bool) async {
        do {
            try await api.setLibraryPinned(library.id, pinned: pinned)
            libraries = libraries.map { $0.id == library.id ? Library(id: $0.id, name: $0.name, kind: $0.kind, pinned: pinned) : $0 }
        } catch {
            handle(error)
        }
    }

    /// A failed call: back to the sign-in form once the session is gone, otherwise shown over the screens.
    func handle(_ error: Error, quiet: Bool = false) {
        if error is CancellationError { return }
        let failure = error as? ClientError ?? ClientError(failure: .network)
        if !api.signedIn {
            resetForSignIn()
            self.error = failure
            phase = .login
            return
        }
        if !quiet { self.error = failure }
    }

    // MARK: Navigation

    func open(card: ItemCard) {
        let source = card.sources.first
        open(id: source.flatMap { $0.itemId.isEmpty ? nil : $0.itemId } ?? card.id, source: source, sources: card.sources)
    }

    func open(id: String, source: ServerRef? = nil, sources: [ServerRef] = []) {
        push(.detail(id: id, source: source, sources: sources))
    }

    func open(kind: CatalogKind) {
        switch kind {
        case .movies: tab = .movies
        case .series: tab = .series
        case .other: push(.catalog(CatalogQuery(kind: .other)))
        }
    }

    func open(query: CatalogQuery) { push(.catalog(query)) }

    func open(library: Library) {
        guard let kind = CatalogKind(rawValue: library.kind) else { return }
        push(.catalog(CatalogQuery(kind: kind, libraryId: library.id)))
    }

    /// The catalog filtered on a person of the detail page; back returns to the title.
    func openPerson(_ item: ItemDetail, category: String, person: CastMember) {
        guard let id = person.id else { return }
        api.rememberFilterLabel(category: category, id: String(id), label: person.name)
        push(.catalog(personCatalogQuery(itemKind: item.kind, category: category, personId: id)))
    }

    // MARK: Playback

    func play(card: ItemCard) {
        let source = card.sources.first
        play(id: source.flatMap { $0.itemId.isEmpty ? nil : $0.itemId } ?? card.id, source: source, sources: card.sources)
    }

    /// Plays a title straight away, as its page's play button would with the preferred tracks.
    func play(id: String, source: ServerRef? = nil, sources: [ServerRef] = []) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do { playback = try await titles.playback(id, source: source, sources: sources) } catch { handle(error) }
        }
    }

    func play(_ start: PlaybackStart) {
        playback = start
    }

    func closePlayer() {
        playback = nil
        playbackGeneration += 1
    }
}

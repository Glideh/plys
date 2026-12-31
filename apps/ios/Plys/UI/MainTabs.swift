import SwiftUI

/// The TV's side rail as a phone's tab bar: home, search, movies, series and watchlist. "Other" videos, the least
/// used kind, stay on the home's library tiles. Each tab keeps its own navigation history.
struct MainTabs: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.tab) {
            stack(.home) { HomeView() }
                .tabItem { Label(L("home"), systemImage: "house") }.tag(Tab.home)
            stack(.search) { SearchView() }
                .tabItem { Label(L("search"), systemImage: "magnifyingglass") }.tag(Tab.search)
            stack(.movies) { CatalogView(query: CatalogQuery(kind: .movies)) }
                .tabItem { Label(L("movies"), systemImage: kindSymbol(.movies)) }.tag(Tab.movies)
            stack(.series) { CatalogView(query: CatalogQuery(kind: .series)) }
                .tabItem { Label(L("series"), systemImage: kindSymbol(.series)) }.tag(Tab.series)
            stack(.watchlist) { WatchlistView() }
                .tabItem { Label(L("watchlist"), systemImage: "heart") }.tag(Tab.watchlist)
        }
        .overlay(alignment: .top) {
            if let error = model.error {
                ErrorBanner(message: errorMessage(error), retry: { model.error = nil })
                    .padding(.horizontal, Plys.gutter)
                    .onTapGesture { model.error = nil }
                    .task(id: error) {
                        try? await Task.sleep(nanoseconds: 6_000_000_000)
                        if model.error == error { model.error = nil }
                    }
            }
        }
        .overlay(alignment: .topTrailing) {
            if model.busy { BusyIndicator() }
        }
    }

    private func stack<Root: View>(_ tab: Tab, @ViewBuilder root: () -> Root) -> some View {
        NavigationStack(path: model.path(tab)) {
            root()
                .toolbar { TopBar() }
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case let .detail(id, source, sources): DetailView(id: id, source: source, sources: sources)
                    case let .catalog(query): CatalogView(query: query)
                    case .libraries: LibrariesView()
                    }
                }
        }
        .toolbarBackground(Plys.surface950, for: .navigationBar, .tabBar)
        .toolbarBackground(.visible, for: .tabBar)
    }
}

/// The web header: the brand, the AirPlay button, and the avatar of the user, which opens a menu holding sign out and the
/// server and client versions.
struct TopBar: ToolbarContent {
    @Environment(AppModel.self) private var model

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) { Brand(size: 30) }
        ToolbarItem(placement: .topBarTrailing) { AirPlayButton().frame(width: 36, height: 36).accessibilityLabel(L("cast")) }
        ToolbarItem(placement: .topBarTrailing) {
            Menu {
                Section {
                    // The web's footer: the server and client versions.
                    Text(model.serverVersion.isEmpty ? L("client_version", appVersion)
                         : "\(L("server_version", model.serverVersion)) · \(L("client_version", appVersion))")
                }
                Button(L("sign_out"), systemImage: "rectangle.portrait.and.arrow.right") { Task { await model.logout() } }
            } label: {
                if let user = model.user { Avatar(user: user, size: 30) }
                else { Image(systemName: "ellipsis.circle").foregroundStyle(Plys.text) }
            }
            .accessibilityLabel(L("menu"))
        }
    }
}

/// Every library the account can open: the tiles of the home screen, each with its home shortcut below.
struct LibrariesView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        ScrollView {
            if model.libraries.isEmpty { EmptyState(message: L("empty")) }
            // As many tiles a line as on the home screen.
            let columns = Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: sizeClass == .regular ? 4 : 2)
            LazyVGrid(columns: columns, spacing: 16) {
                ForEach(model.libraries) { library in
                    VStack(spacing: 0) {
                        LibraryTile(library: library)
                        if let pinned = library.pinned {
                            Button { Task { await model.setLibraryPinned(library, pinned: !pinned) } } label: {
                                Label(L(pinned ? "unpin_library" : "pin_library"), systemImage: pinned ? "pin.fill" : "pin")
                                    .font(.plysCaption).lineLimit(1)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .foregroundStyle(Plys.text)
                        }
                    }
                }
            }
            .padding(.horizontal, Plys.gutter).padding(.vertical, 8)
        }
        .background(Plys.surface950)
        .navigationTitle(L("libraries"))
        .task { await model.loadLibrariesLatest() }
        .refreshable {
            await model.refreshShared()
            await model.loadLibrariesLatest()
        }
    }
}

/// The titles the user plans to watch, from every server, most recently added first.
struct WatchlistView: View {
    @Environment(AppModel.self) private var model
    @State private var data: WatchlistResponse?
    @State private var error: ClientError?

    var body: some View {
        GeometryReader { proxy in
            let columns = Array(repeating: GridItem(.flexible(), spacing: 10, alignment: .top), count: catalogColumns(width: proxy.size.width))
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .lastTextBaseline, spacing: 16) {
                        Text(L("watchlist")).font(.plysHeadline).foregroundStyle(Plys.textStrong)
                        if let data { Text(L("title_count", data.items.count)).font(.plysBody).foregroundStyle(Plys.muted) }
                    }
                    if let data, data.unavailableServers > 0 {
                        Text(partialResults(data.unavailableServers, names: data.unavailableServerNames)).font(.plysCaption).foregroundStyle(Plys.warning)
                    }
                    if let error { ErrorBanner(message: errorMessage(error)) { Task { await load() } } }
                    if let data, data.items.isEmpty { EmptyState(message: L("watchlist_empty")) }
                    LazyVGrid(columns: columns, spacing: 14) {
                        ForEach(data?.items ?? [], id: \.gridId) { item in
                            // Videos are cropped like posters: the list mixes them with movies and series.
                            PosterTile(title: item.title, image: item.posterUrl,
                                       subtitle: [item.year.map(String.init), item.source.remoteUrl != nil && !item.source.serverName.isEmpty ? item.source.serverName : nil]
                                           .compactMap { $0 }.joined(separator: " · "),
                                       source: item.source,
                                       onPlay: { model.play(id: item.itemId, source: item.source) }) {
                                model.open(id: item.itemId, source: item.source)
                            }
                        }
                    }
                }
                .padding(Plys.gutter)
            }
            .refreshable { await load() }
        }
        .background(Plys.surface950)
        .navigationBarTitleDisplayMode(.inline)
        // Runs again each time the tab is shown and once the player closes.
        .task(id: model.playbackGeneration) { await load() }
    }

    private func load() async {
        do {
            data = try await model.api.watchlist()
            error = nil
        } catch {
            model.handle(error, quiet: true)
            self.error = error as? ClientError
        }
    }
}

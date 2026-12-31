import SwiftUI

/// The global search, of the home screen and of the search tab; [result] keeps the previous matches while a new search
/// runs. Only the last query is answered.
@MainActor
@Observable
final class SearchModel {
    var query = ""
    private(set) var result: SearchResult?
    private(set) var loading = false
    private(set) var error: ClientError?
    private var task: Task<Void, Never>?
    private var searched = ""

    var term: String { query.trimmingCharacters(in: .whitespaces) }
    var active: Bool { term.count >= minSearchLength }

    /// Searches every kind while the viewer types, once the query is long enough. [force] runs it again even when the
    /// query did not change, to retry after an error.
    func update(_ model: AppModel, force: Bool = false) {
        guard active else {
            task?.cancel()
            result = nil
            loading = false
            error = nil
            searched = ""
            return
        }
        if !force && term == searched { return }
        task?.cancel()
        searched = term
        loading = true
        error = nil
        let term = self.term
        task = Task {
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard !Task.isCancelled else { return }
            do {
                let found = try await model.api.search(term)
                guard !Task.isCancelled else { return }
                result = found
            } catch {
                guard !Task.isCancelled else { return }
                model.handle(error, quiet: true)
                self.error = error as? ClientError ?? ClientError(failure: .network)
            }
            loading = false
        }
    }
}

/// Full-width rows stacked vertically, as on the TV: scroll down to change row, swipe a row to browse it. The search
/// field comes first; from three characters one row per kind of matches replaces the other rows. Otherwise what the
/// viewer was watching comes first, then the libraries and what was added lately.
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @State private var data = HomeResponse()
    @State private var error: ClientError?
    @State private var search = SearchModel()

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                GlobalSearchField(search: search)
                if search.active {
                    SearchResults(search: search)
                } else {
                    content
                }
            }
            .padding(.top, 8).padding(.bottom, 48)
        }
        .background(Plys.surface950)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable {
            await load()
            await model.refreshShared()
        }
        .task(id: model.playbackGeneration) { await load() }
        .onChange(of: search.query) { search.update(model) }
    }

    @ViewBuilder private var content: some View {
        if let error {
            ErrorBanner(message: errorMessage(error)) { Task { await load() } }.padding(.horizontal, Plys.gutter)
        }
        if data.unavailableServers > 0 {
            Text(partialResults(data.unavailableServers, names: data.unavailableServerNames))
                .font(.plysCaption).foregroundStyle(Plys.warning).padding(.horizontal, Plys.gutter)
        }
        if !data.continueWatching.isEmpty { HomeRail(title: L("continue_watching"), entries: data.continueWatching) }
        if !data.nextUp.isEmpty { HomeRail(title: L("next_up"), entries: data.nextUp) }
        LibraryTiles()
        let pinned = model.libraries.filter { $0.pinned == true }
        if !pinned.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(pinned) { library in
                        LibraryTile(library: library, slim: true)
                            .frame(width: Plys.thumbCardWidth)
                    }
                }
                .padding(.horizontal, Plys.gutter).padding(.vertical, 8)
            }
        }
        ForEach(CatalogKind.allCases) { kind in
            if let cards = model.recent[kind], !cards.isEmpty {
                Rail(title: recentLabel(kind)) {
                    ForEach(cards) { card in
                        MediaCard(card: card).frame(width: card.kind == "video" ? Plys.thumbCardWidth : Plys.posterCardWidth)
                    }
                }
            }
        }
    }

    private func load() async {
        do {
            data = try await model.api.home()
            error = nil
        } catch {
            model.handle(error, quiet: true)
            self.error = error as? ClientError
        }
    }
}

/// The search tab: the home screen's search field and result rows, alone, with the field being edited.
struct SearchView: View {
    @Environment(AppModel.self) private var model
    @State private var search = SearchModel()
    @FocusState private var focused: Bool

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                GlobalSearchField(search: search, focused: $focused)
                if search.active { SearchResults(search: search) }
            }
            .padding(.top, 8).padding(.bottom, 48)
        }
        .scrollDismissesKeyboard(.immediately)
        .background(Plys.surface950)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: search.query) { search.update(model) }
        .onAppear { if search.query.isEmpty { focused = true } }
    }
}

private struct GlobalSearchField: View {
    @Bindable var search: SearchModel
    var focused: FocusState<Bool>.Binding? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            SearchField(text: $search.query, prompt: L("search_everything"), focused: focused)
            if !search.term.isEmpty && !search.active {
                Text(L("search_hint", minSearchLength)).font(.plysCaption).foregroundStyle(Plys.muted)
            }
        }
        .padding(.horizontal, Plys.gutter).padding(.vertical, 8)
    }
}

/// One row per kind with matches.
private struct SearchResults: View {
    let search: SearchModel
    @Environment(AppModel.self) private var model

    var body: some View {
        let groups = search.result?.groups ?? []
        if let result = search.result, result.unavailableServers > 0 {
            Text(partialResults(result.unavailableServers, names: result.unavailableServerNames))
                .font(.plysCaption).foregroundStyle(Plys.warning).padding(.horizontal, Plys.gutter)
        }
        if let error = search.error {
            ErrorBanner(message: errorMessage(error)) { search.update(model, force: true) }.padding(.horizontal, Plys.gutter)
        }
        if search.loading && groups.isEmpty {
            ProgressView().tint(Plys.accent400).frame(maxWidth: .infinity).padding(24)
        }
        if search.result != nil && groups.isEmpty && !search.loading && search.error == nil {
            EmptyState(message: L("no_results")).padding(.horizontal, Plys.gutter)
        }
        ForEach(groups, id: \.kind) { group in
            if let kind = group.catalogKind {
                Rail(title: "\(kindLabel(kind)) · \(L("title_count", group.total))") {
                    ForEach(group.items) { card in
                        MediaCard(card: card).frame(width: card.kind == "video" ? Plys.thumbCardWidth : Plys.posterCardWidth)
                    }
                    if group.total > group.items.count {
                        Button(L("see_all")) { model.open(query: CatalogQuery(kind: kind, query: search.term)) }
                            .buttonStyle(.plys)
                            .frame(maxHeight: .infinity)
                    }
                }
            }
        }
    }
}

/// Each library kind in the colours of the web home, then every library.
private struct LibraryTiles: View {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            RailTitle(title: L("libraries"))
            // Two tiles a line on a phone held upright, the four on one line once there is room for them.
            let columns = Array(repeating: GridItem(.flexible(), spacing: 12), count: sizeClass == .regular ? 4 : 2)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(CatalogKind.allCases) { kind in
                    let count = model.catalogCounts[kind]
                    let titles = titleCount(count?.total)
                    HomeTile(title: kindLabel(kind), subtitle: count?.partial == true ? "≥ \(titles)" : titles,
                             symbol: kindSymbol(kind), kind: kind, latest: model.recent[kind] ?? []) { model.open(kind: kind) }
                }
                HomeTile(title: L("all_libraries"), subtitle: L("library_count", model.libraries.count),
                         symbol: "square.stack") { model.push(.libraries) }
            }
            .padding(.horizontal, Plys.gutter).padding(.vertical, 8)
        }
    }
}

private func titleCount(_ total: Int?) -> String { total.map { L("title_count", $0) } ?? L("title_count_pending") }

/// A library in the colours of its kind, with its latest titles; `slim` is the lower tile of a shortcut.
struct LibraryTile: View {
    let library: Library
    var slim = false
    @Environment(AppModel.self) private var model

    var body: some View {
        let latest = model.libraryLatest[library.id]
        let kind = CatalogKind(rawValue: library.kind)
        // Names given by the users are longer than those of the kinds.
        HomeTile(title: library.name, subtitle: titleCount(latest?.total), symbol: kind.map(kindSymbol) ?? "square.stack",
                 kind: kind, latest: latest?.items ?? [], slim: slim, titleFont: .plysBodyMedium) { model.open(library: library) }
    }
}

/// A kind, a library or every library. `symbol` stands in for the pictures of `latest` while there are none.
private struct HomeTile: View {
    let title: String
    let subtitle: String
    let symbol: String
    var kind: CatalogKind? = nil
    var latest: [ItemCard] = []
    var slim = false
    var titleFont = Font.plysSection
    let action: () -> Void

    private let picturesEnd: CGFloat = 10
    private var video: Bool { kind == .other }
    private var pictures: [String] { Array(latest.compactMap(\.posterUrl).prefix(2)) }
    private var size: CGSize {
        if video { return slim ? CGSize(width: 64, height: 36) : CGSize(width: 72, height: 40) }
        return slim ? CGSize(width: 42, height: 63) : CGSize(width: 58, height: 87)
    }
    private var shift: CGFloat { video ? 12 : 18 }
    /// A name goes under the thumbnails of a full tile, and stops before the other pictures.
    private var taken: CGFloat {
        pictures.isEmpty || (video && !slim) ? 8 : picturesEnd + shift * CGFloat(pictures.count - 1) + size.width + 4
    }

    var body: some View {
        Button(action: action) {
            Plys.gradient(kind)
                .overlay(alignment: slim ? .trailing : .topTrailing) {
                    if pictures.isEmpty { Image(systemName: symbol).font(.title3).foregroundStyle(Plys.text.opacity(0.85)).padding(12) }
                }
                .overlay(alignment: .topTrailing) { fan }
                .overlay(alignment: slim ? .leading : .bottomLeading) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title).font(titleFont.weight(.bold)).foregroundStyle(Plys.text)
                            .lineLimit(slim || (video && !pictures.isEmpty) ? 1 : 2).multilineTextAlignment(.leading)
                        Text(subtitle).font(.plysCaption).foregroundStyle(Plys.text.opacity(0.75)).lineLimit(1)
                    }
                    .padding(.leading, 12).padding(.trailing, taken).padding(.bottom, slim ? 0 : 12)
                }
                .frame(height: slim ? 60 : 96)
                .clipShape(RoundedRectangle(cornerRadius: Plys.card, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: Plys.card, style: .continuous).strokeBorder(Plys.hairline, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    /// The newest title in front. Posters run off the bottom of the tile, thumbnails fit in it.
    private var fan: some View {
        ZStack(alignment: .topTrailing) {
            ForEach(Array(pictures.enumerated().reversed()), id: \.offset) { index, path in
                Poster(path: path)
                    .frame(width: size.width, height: size.height)
                    .clipShape(RoundedRectangle(cornerRadius: Plys.small, style: .continuous))
                    .shadow(color: .black.opacity(0.5), radius: 5, y: 2)
                    .padding(.top, video ? (slim ? 12 : 8) : 10 + 5 * CGFloat(index))
                    .padding(.trailing, picturesEnd + shift * CGFloat(index))
            }
        }
    }
}

/// Continue watching or next episodes: thumbnails with the time left and the resume bar.
private struct HomeRail: View {
    let title: String
    let entries: [HomeItem]
    @Environment(AppModel.self) private var model

    var body: some View {
        Rail(title: title) {
            ForEach(entries, id: \.rowId) { item in
                let left = item.positionSeconds > 0 && item.durationSeconds > 0 ? item.durationSeconds - item.positionSeconds : nil
                PosterTile(title: item.showTitle.isEmpty ? item.title : item.showTitle, image: item.backdropUrl ?? item.posterUrl,
                           subtitle: [item.showTitle.isEmpty ? nil : item.title, left.map { L("time_left", durationLabel($0)) },
                                      item.source.serverName.isEmpty ? nil : item.source.serverName].compactMap { $0 }.joined(separator: " · "),
                           source: item.source, landscape: true,
                           // Without a landscape image, only videos have a thumbnail that fills the frame: posters are portrait.
                           whole: item.backdropUrl == nil && item.kind != "video",
                           // The landscape image alone hardly tells the title. A poster shown in its place already carries it.
                           logo: item.backdropUrl == nil ? nil : item.logoUrl, labelOnTop: true,
                           progress: item.durationSeconds > 0 ? item.positionSeconds / item.durationSeconds : nil,
                           label: episodeCode(season: item.seasonNumber, episode: item.episodeNumber),
                           onPlay: { model.play(id: item.id, source: item.source) }) {
                    model.open(id: item.id, source: item.source)
                }
                .frame(width: Plys.thumbCardWidth)
            }
        }
    }
}

extension HomeItem {
    var rowId: String { source.serverId + id }
}

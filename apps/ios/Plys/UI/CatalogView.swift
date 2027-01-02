import SwiftUI

/// The loaded pages of one catalog listing. Each catalog screen owns its own, kept while the screen stays in the
/// navigation history: back to it shows the titles it was left with, scrolled where they were.
@MainActor
@Observable
final class CatalogModel {
    private(set) var query: CatalogQuery
    private(set) var items: [ItemCard] = []
    private(set) var total = 0
    private(set) var unavailableServers = 0
    private(set) var unavailableServerNames: [String] = []
    private(set) var loading = false
    private(set) var loaded = false
    private(set) var error: ClientError?
    private var generation = 0
    private var ids = Set<String>()

    init(query: CatalogQuery) {
        self.query = query
    }

    var complete: Bool { loaded && items.count >= total }

    /// Shows another listing from its start; only the last one asked is kept.
    func change(_ query: CatalogQuery, _ model: AppModel) async {
        self.query = query
        generation += 1
        items = []
        ids = []
        total = 0
        loaded = false
        loading = false
        await loadMore(model)
    }

    func reload(_ model: AppModel) async { await change(query, model) }

    func loadMore(_ model: AppModel) async {
        guard !loading, !complete else { return }
        let current = generation
        loading = true
        error = nil
        defer { if current == generation { loading = false } }
        do {
            let page = try await model.api.catalog(query, offset: items.count)
            guard current == generation else { return }
            // A title moved between two pages while scrolling is listed once.
            let fresh = page.items.filter { ids.insert($0.id).inserted }
            items += fresh
            total = page.items.isEmpty ? items.count : page.total
            unavailableServers = page.unavailableServers
            unavailableServerNames = page.unavailableServerNames
            loaded = true
        } catch {
            guard current == generation else { return }
            model.handle(error, quiet: true)
            self.error = error as? ClientError ?? ClientError(failure: .network)
        }
    }
}

/// A grid of titles of one kind, with its search, filters, sort and library. The header scrolls away with the cards to
/// leave them the height of the screen.
struct CatalogView: View {
    @Environment(AppModel.self) private var model
    @State private var catalog: CatalogModel
    @State private var search: String
    @State private var sheet: CatalogSheet?

    init(query: CatalogQuery) {
        _catalog = State(initialValue: CatalogModel(query: query))
        _search = State(initialValue: query.query)
    }

    var body: some View {
        GeometryReader { proxy in
            let columns = Array(repeating: GridItem(.flexible(), spacing: 10, alignment: .top), count: catalogColumns(width: proxy.size.width))
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    header
                    LazyVGrid(columns: columns, spacing: 14) {
                        ForEach(catalog.items) { card in
                            MediaCard(card: card)
                                .onAppear { if card.id == catalog.items.last?.id { Task { await catalog.loadMore(model) } } }
                        }
                    }
                    if catalog.loading {
                        ProgressView().tint(Plys.accent400).frame(maxWidth: .infinity).padding(12)
                    }
                    if let error = catalog.error {
                        ErrorBanner(message: errorMessage(error)) { Task { await catalog.loadMore(model) } }
                    }
                }
                .padding(.horizontal, Plys.gutter).padding(.top, 8).padding(.bottom, Plys.gutter)
            }
            .scrollDismissesKeyboard(.immediately)
            .refreshable { await catalog.reload(model) }
        }
        .background(Plys.surface950)
        .navigationBarTitleDisplayMode(.inline)
        .task { if !catalog.loaded { await catalog.loadMore(model) } }
        .task { await model.loadKindLibraries(catalog.query.kind) }
        .task(id: search) {
            guard search != catalog.query.query else { return }
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard !Task.isCancelled else { return }
            var query = catalog.query
            query.query = search
            await catalog.change(query, model)
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .library: librarySheet
            case .sort: sortSheet
            case .filters:
                FiltersSheet(query: catalog.query) { filters in
                    var query = catalog.query
                    query.filters = filters
                    Task { await catalog.change(query, model) }
                }
            }
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .lastTextBaseline, spacing: 16) {
                Text(kindLabel(catalog.query.kind)).font(.plysHeadline).foregroundStyle(Plys.textStrong)
                if catalog.loaded { Text(L("title_count", catalog.total)).font(.plysBody).foregroundStyle(Plys.muted) }
            }
            if catalog.unavailableServers > 0 {
                Text(partialResults(catalog.unavailableServers, names: catalog.unavailableServerNames)).font(.plysCaption).foregroundStyle(Plys.warning)
            }
            SearchField(text: $search, prompt: L("search"))
            // The filters, sort and library buttons follow on a line that scrolls sideways.
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    if catalog.query.kind != .other {
                        toolbarButton("line.3.horizontal.decrease", L("filters_count", catalog.query.filters.count),
                                      highlighted: catalog.query.filters.count > 0) { sheet = .filters }
                    }
                    toolbarButton("arrow.up.arrow.down", sortButtonLabel(L("sort"), sortLabel(catalog.query.sort), reversed: catalog.query.reverse ? L("sort_reversed") : nil),
                                  highlighted: catalog.query.reverse) { sheet = .sort }
                    let libraries = model.catalogLibraries(catalog.query.kind)
                    if libraries.count > 1 || catalog.query.libraryId != nil {
                        toolbarButton("square.stack", libraries.first { $0.id == catalog.query.libraryId }?.label
                                      ?? L(catalog.query.libraryId == nil ? "all_libraries" : "libraries")) { sheet = .library }
                    }
                }
                .padding(.horizontal, Plys.gutter)
            }
            .padding(.horizontal, -Plys.gutter)
            if catalog.query.filters.count > 0 { FilterChips(catalog: catalog) }
            if catalog.loaded && catalog.items.isEmpty { EmptyState(message: L("empty")).padding(.vertical, 12) }
        }
    }

    private func toolbarButton(_ symbol: String, _ label: String, highlighted: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: symbol).foregroundStyle(highlighted ? Plys.accent400 : Plys.text)
                Text(label).lineLimit(1)
            }
        }
        .buttonStyle(PlysButtonStyle(padding: EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12)))
    }

    private var librarySheet: some View {
        let libraries = model.catalogLibraries(catalog.query.kind)
        // Named by server once a paired one shares some.
        let grouped = libraries.contains { !$0.local }
        var servers: [String] = []
        for library in libraries where !servers.contains(library.serverId) { servers.append(library.serverId) }
        return ChoiceSheet(title: L("libraries")) {
            ChoiceRow(label: L("all_libraries"), selected: catalog.query.libraryId == nil) { setLibrary(nil) }
            ForEach(servers, id: \.self) { server in
                let shared = libraries.filter { $0.serverId == server }
                Section {
                    ForEach(shared) { library in
                        ChoiceRow(label: library.name, selected: library.id == catalog.query.libraryId) { setLibrary(library) }
                    }
                } header: {
                    if grouped { Text(shared.first?.serverName ?? "") }
                }
            }
        }
    }

    private var sortSheet: some View {
        ChoiceSheet(title: L("sort")) {
            Section {
                ForEach(catalogSorts, id: \.self) { value in
                    ChoiceRow(label: sortLabel(value), selected: value == catalog.query.sort) {
                        var query = catalog.query
                        query.sort = value
                        sheet = nil
                        Task { await catalog.change(query, model) }
                    }
                }
            }
            // Applies at once and keeps the sheet open; it stays on when another sort is chosen.
            Section {
                Toggle(isOn: Binding(get: { catalog.query.reverse }, set: { reverse in
                    var query = catalog.query
                    query.reverse = reverse
                    Task { await catalog.change(query, model) }
                })) {
                    Label(L("sort_reverse"), systemImage: "arrow.up.arrow.down")
                }
                .tint(Plys.accent500)
            }
        }
    }

    private func setLibrary(_ library: KindLibrary?) {
        var query = catalog.query
        query.libraryId = library?.id
        query.serverId = library?.remoteServerId
        sheet = nil
        Task { await catalog.change(query, model) }
    }
}

enum CatalogSheet: String, Identifiable {
    case library, sort, filters
    var id: String { rawValue }
}

/// The filters set, each removed by a tap, then a reset of them all.
private struct FilterChips: View {
    let catalog: CatalogModel
    @Environment(AppModel.self) private var model

    var body: some View {
        let filters = catalog.query.filters
        let kind = catalog.query.kind
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(filterCategories, id: \.self) { key in
                    ForEach(filterSelection(filters, key), id: \.self) { value in
                        chip("\(filterLabel(key, kind)): \(model.api.filterOptionLabel(category: key == "excludeGenres" ? "genres" : key, id: value))") {
                            withFilterSelection(filters, key, filterSelection(filters, key).filter { $0 != value })
                        }
                    }
                }
                ForEach(filterChoices, id: \.self) { key in
                    if let value = choiceValue(filters, key) {
                        chip("\(filterLabel(key, kind)): \(choiceLabel(key, value))") { withChoice(filters, key, nil) }
                    }
                }
                ForEach(numericFilterKeys, id: \.self) { key in
                    if let value = numericValue(filters, key) {
                        chip("\(filterLabel(key, kind)): \(value)") { withNumber(filters, key, nil) }
                    }
                }
                Button { apply(CatalogFilters()) } label: { Label(L("reset"), systemImage: "arrow.counterclockwise") }
                    .buttonStyle(.plys)
            }
            .padding(.horizontal, Plys.gutter).padding(.vertical, 4)
        }
        .padding(.horizontal, -Plys.gutter)
    }

    private func chip(_ label: String, removed: @escaping () -> CatalogFilters) -> some View {
        Button { apply(removed()) } label: {
            HStack(spacing: 6) {
                Text(label).lineLimit(1)
                Image(systemName: "xmark").font(.caption2)
            }
        }
        .buttonStyle(.plys)
        .accessibilityLabel(L("remove_filter", label))
    }

    private func apply(_ filters: CatalogFilters) {
        var query = catalog.query
        query.filters = filters
        Task { await catalog.change(query, model) }
    }
}

import SwiftUI

/// The advanced filters of a catalog: one value per category, the technical choices and the numeric bounds, applied
/// together once checked.
struct FiltersSheet: View {
    let query: CatalogQuery
    let apply: (CatalogFilters) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var draft: CatalogFilters
    @State private var numbers: [String: String]
    @State private var invalid = false

    init(query: CatalogQuery, apply: @escaping (CatalogFilters) -> Void) {
        self.query = query
        self.apply = apply
        _draft = State(initialValue: filterCategories.reduce(query.filters) { withFilterSelection($0, $1, filterSelection($0, $1)) })
        _numbers = State(initialValue: Dictionary(uniqueKeysWithValues: numericFilterKeys.map { ($0, numericValue(query.filters, $0).map(String.init) ?? "") }))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(filterCategories, id: \.self) { key in
                        NavigationLink {
                            FilterPicker(query: query, category: key, draft: draft) { values in draft = withFilterSelection(draft, key, values) }
                        } label: {
                            LabeledContent(filterLabel(key, query.kind)) {
                                Text(filterSelection(draft, key).first.map { model.api.filterOptionLabel(category: key == "excludeGenres" ? "genres" : key, id: $0) } ?? "")
                            }
                        }
                    }
                    ForEach(filterChoices, id: \.self) { key in
                        Picker(filterLabel(key, query.kind), selection: Binding(get: { choiceValue(draft, key) }, set: { draft = withChoice(draft, key, $0) })) {
                            Text(L("none")).tag(String?.none)
                            ForEach(key == "resolution" ? CatalogFilters.resolutions : CatalogFilters.audioFormats, id: \.self) { value in
                                Text(choiceLabel(key, value)).tag(String?.some(value))
                            }
                        }
                    }
                }
                .listRowBackground(Plys.surface800)
                Section { numberField("votesMin", L("filter_votes")) }.listRowBackground(Plys.surface800)
                Section(L("filter_group_year")) {
                    numberField("yearMin", L("filter_from"))
                    numberField("yearMax", L("filter_to"))
                }
                .listRowBackground(Plys.surface800)
                if query.kind == .movies {
                    Section(L("filter_group_runtime")) {
                        numberField("runtimeMin", L("filter_minimum"))
                        numberField("runtimeMax", L("filter_maximum"))
                    }
                    .listRowBackground(Plys.surface800)
                }
                if invalid { Text(L("invalid_filters")).foregroundStyle(Plys.error).listRowBackground(Color.clear) }
                Section {
                    Button(L("reset"), role: .destructive) {
                        draft = CatalogFilters()
                        numbers = Dictionary(uniqueKeysWithValues: numericFilterKeys.map { ($0, "") })
                        invalid = false
                    }
                }
                .listRowBackground(Plys.surface800)
            }
            .scrollContentBackground(.hidden)
            .background(Plys.surface900)
            .navigationTitle(L("advanced_filters"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(L("apply"), action: check).fontWeight(.semibold) }
            }
        }
        .presentationBackground(Plys.surface900)
    }

    private func numberField(_ key: String, _ label: String) -> some View {
        LabeledContent(label) {
            TextField("", text: Binding(get: { numbers[key] ?? "" }, set: { numbers[key] = $0; invalid = false }))
                .keyboardType(.numberPad)
                .multilineTextAlignment(.trailing)
                .accessibilityLabel(label)
        }
    }

    private func check() {
        let trimmed = numbers.mapValues { $0.trimmingCharacters(in: .whitespaces) }
        let valuesValid = trimmed.values.allSatisfy { $0.isEmpty || Int($0) != nil }
        var result = draft
        for key in numericFilterKeys {
            let movieOnly = key.hasPrefix("runtime") && query.kind != .movies
            result = withNumber(result, key, movieOnly ? nil : trimmed[key].flatMap { Int($0) })
        }
        if valuesValid && result.valid {
            apply(result)
            dismiss()
        } else {
            invalid = true
        }
    }
}

/// The values of one filter category. Long lists wait for a search of three characters; short ones are read whole
/// once, then searched here.
private struct FilterPicker: View {
    let query: CatalogQuery
    let category: String
    let draft: CatalogFilters
    let pick: ([String]) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var options: [FilterOption] = []
    @State private var loading = false
    @State private var error: String?

    private var apiCategory: String { category == "excludeGenres" ? "genres" : category }
    private var searchOnly: Bool { searchOnlyFilters.contains(apiCategory) }
    private var waiting: Bool { searchOnly && search.trimmingCharacters(in: .whitespaces).count < minSearchLength }
    private var selected: [String] { Array(filterSelection(draft, category).prefix(1)) }
    private var excluded: [String] {
        switch category {
        case "genres": return filterSelection(draft, "excludeGenres")
        case "excludeGenres": return filterSelection(draft, "genres")
        default: return []
        }
    }

    var body: some View {
        List {
            if waiting { Text(L("search_hint", minSearchLength)).foregroundStyle(Plys.muted).listRowBackground(Color.clear) }
            if loading { Text(L("loading")).foregroundStyle(Plys.muted).listRowBackground(Color.clear) }
            if let error { Text(error).foregroundStyle(Plys.error).listRowBackground(Color.clear) }
            if !waiting && !loading && options.isEmpty && error == nil { Text(L("empty")).foregroundStyle(Plys.muted).listRowBackground(Color.clear) }
            if !selected.isEmpty {
                ChoiceRow(label: L("none"), selected: false) { pick([]); dismiss() }
            }
            ForEach(options) { option in
                ChoiceRow(label: option.label, selected: selected.contains(option.id), enabled: !excluded.contains(option.id)) {
                    pick([option.id])
                    dismiss()
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Plys.surface900)
        .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: L("search"))
        .navigationTitle(filterLabel(category, query.kind))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: search) { await load() }
    }

    private func load() async {
        error = nil
        let locale = filterLocale(interfaceLanguage())
        if waiting {
            loading = false
            options = selected.map { FilterOption(id: $0, label: model.api.filterOptionLabel(category: apiCategory, id: $0)) }
            return
        }
        // Servers released before pt-BR support reject that locale: fall back to English names.
        func fetch(_ term: String, _ selection: [String]) async throws -> FilterOptions {
            do {
                return try await model.api.filterOptions(kind: query.kind, category: apiCategory, query: term, library: query.libraryId, server: query.serverId, selected: selection, locale: locale)
            } catch where locale == "pt-BR" {
                return try await model.api.filterOptions(kind: query.kind, category: apiCategory, query: term, library: query.libraryId, server: query.serverId, selected: selection, locale: "en")
            }
        }
        do {
            if searchOnly {
                try await Task.sleep(nanoseconds: 300_000_000)
                loading = true
                options = try await fetch(search, selected).options[apiCategory] ?? []
            } else {
                if options.isEmpty { loading = true }
                let page = try await model.api.cachedFilterOptions(kind: query.kind, category: apiCategory, library: query.libraryId, locale: locale) {
                    try await fetch("", [])
                }
                options = searchFilterOptions(page.options[apiCategory] ?? [], query: search, selected: selected)
            }
        } catch is CancellationError {
            return
        } catch {
            self.error = errorMessage(error)
        }
        loading = false
    }
}

import SwiftUI

/// A title's page and its actions.
@MainActor
@Observable
final class DetailModel {
    let id: String
    let source: ServerRef?
    let sources: [ServerRef]
    private(set) var state: TitleState?
    private(set) var loading = false
    private(set) var error: ClientError?

    init(id: String, source: ServerRef?, sources: [ServerRef]) {
        self.id = id
        self.source = source
        self.sources = sources
    }

    func load(_ model: AppModel, keepSelection: Bool = true) async {
        await run(model) {
            if let state = self.state {
                self.state = try await model.titles.refreshed(state, keepSelection: keepSelection)
            } else {
                self.state = try await model.titles.load(self.id, source: self.source, sources: self.sources)
            }
        }
    }

    func selectSource(_ source: ServerRef, _ model: AppModel) async {
        guard let state else { return }
        await run(model) { self.state = try await model.titles.selectSource(state, source: source) }
    }

    func selectVersion(_ choice: VersionChoice, _ model: AppModel) {
        guard let state else { return }
        self.state = model.titles.selectVersion(state, choice: choice)
    }

    /// A track picked on the page also teaches the rules the next titles open with.
    func selectPlayback(_ selection: PlaybackSelection, _ model: AppModel) {
        guard var state else { return }
        let previous = state.selection.normalized(state.playable)
        let picked = selection.normalized(state.playable)
        if let patch = learnedRules(state.playable, previous: previous, next: picked) { model.api.learnTrackRules(patch) }
        state.selection = model.api.trackPreferences.afterPick(state.playable, previous: previous, next: picked)
        self.state = state
    }

    func toggleWatched(_ model: AppModel) async {
        guard let state else { return }
        await run(model) {
            try await model.api.setWatched(state.item.id, watched: !state.item.watched, source: state.source)
            self.state = try await model.titles.refreshed(state)
        }
    }

    func toggleWatchlist(_ model: AppModel) async {
        guard var state else { return }
        await run(model) {
            let listed = !state.item.inWatchlist
            // Removing goes through the user's server, which removes every copy of the title, whichever server holds it.
            if !listed, let tmdbId = state.item.tmdbId {
                try await model.api.removeTitleFromWatchlist(kind: state.item.kind, tmdbId: tmdbId)
            } else {
                try await model.api.setWatchlisted(state.item.id, listed: listed, source: state.source)
            }
            state.item.inWatchlist = listed
            self.state = state
        }
    }

    func play(_ model: AppModel, restart: Bool = false) async {
        guard let state else { return }
        await run(model) { model.play(try await model.titles.play(state, restart: restart)) }
    }

    private func run(_ model: AppModel, _ action: () async throws -> Void) async {
        guard !loading else { return }
        loading = true
        error = nil
        defer { loading = false }
        do {
            try await action()
        } catch {
            model.handle(error, quiet: true)
            self.error = error as? ClientError ?? ClientError(failure: .network)
        }
    }
}

/// The web's item page on a phone: the backdrop across the top of the screen, the title and the actions over its faded
/// bottom, then the tracks, seasons, episodes, cast and crew as rows swiped sideways. The poster beside the title only
/// shows once the screen is wide enough for it.
struct DetailView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var detail: DetailModel
    @State private var synopsis = false
    @State private var seenGeneration: Int?

    init(id: String, source: ServerRef?, sources: [ServerRef]) {
        _detail = State(initialValue: DetailModel(id: id, source: source, sources: sources))
    }

    var body: some View {
        ZStack(alignment: .top) {
            Plys.surface950.ignoresSafeArea()
            if let state = detail.state {
                page(state)
            } else if let error = detail.error {
                ErrorBanner(message: errorMessage(error)) { Task { await detail.load(model) } }.padding(Plys.gutter)
            }
        }
        .overlay(alignment: .topTrailing) { if detail.loading { BusyIndicator() } }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        // Back to the page, it shows its latest state; back from the player, the progress, the watched state, the next
        // episode and its tracks follow what was just watched.
        .task(id: model.playbackGeneration) {
            let afterPlayback = seenGeneration != nil && seenGeneration != model.playbackGeneration
            seenGeneration = model.playbackGeneration
            await detail.load(model, keepSelection: !afterPlayback)
        }
        .refreshable { await detail.load(model) }
    }

    private func page(_ state: TitleState) -> some View {
        let item = state.item
        let wide = sizeClass == .regular
        return GeometryReader { proxy in
            let backdropHeight = wide ? proxy.size.height * 0.6 : min(proxy.size.width * 9 / 16, proxy.size.height * 0.45) + proxy.safeAreaInsets.top
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    ZStack(alignment: .bottomLeading) {
                        Backdrop(path: item.backdropUrl ?? item.thumbUrl, source: state.source, wide: wide)
                            .frame(height: backdropHeight)
                        // Top-aligned, like the web: a long header (title, tagline, synopsis) no longer pushes the poster down.
                        HStack(alignment: .top, spacing: 24) {
                            if wide {
                                Poster(path: item.posterUrl ?? item.thumbUrl, source: state.source)
                                    .frame(width: 160, height: item.posterUrl == nil && item.thumbUrl != nil ? 90 : 240)
                                    .clipShape(RoundedRectangle(cornerRadius: Plys.card))
                                    .overlay(RoundedRectangle(cornerRadius: Plys.card).strokeBorder(Plys.hairline))
                                    .shadow(radius: 20)
                            }
                            DetailHeader(state: state, detail: detail, synopsis: $synopsis)
                        }
                        .padding(.horizontal, Plys.gutter)
                        .offset(y: wide ? 0 : 0)
                    }
                    SelectionControls(state: state, detail: detail).padding(.leading, wide ? 184 : 0)
                    if !item.children.isEmpty { ChildrenRail(state: state) }
                    if !item.cast.isEmpty {
                        PeopleRail(title: L("cast"), people: item.cast, source: state.source) { model.openPerson(item, category: "actors", person: $0) }
                    }
                    if !item.directorCredits.isEmpty {
                        PeopleRail(title: L(item.kind == "series" ? "creators_title" : "directors_title"), people: item.directorCredits, source: state.source) {
                            model.openPerson(item, category: "creators", person: $0)
                        }
                    }
                    if !item.collection.isEmpty { CollectionRail(item: item, source: state.source) }
                    if item.kind == "movie", let saga = item.tmdbCollectionId {
                        SagaRail(collectionId: saga, itemId: item.id, metadataLanguage: item.metadataLanguage)
                    }
                    if let error = detail.error {
                        ErrorBanner(message: errorMessage(error)).padding(.horizontal, Plys.gutter)
                    }
                }
                .padding(.bottom, 32)
            }
            .ignoresSafeArea(edges: .top)
        }
        .sheet(isPresented: $synopsis) {
            ChoiceSheet(title: detailTitle(item)) {
                Text(item.overview ?? "").font(.plysBody).foregroundStyle(Plys.text).listRowBackground(Color.clear)
            }
        }
    }
}

/// The backdrop: across the top of a phone, faded towards the bottom where the title starts; on a wide screen, faded
/// towards the left where the text is, as on the TV.
private struct Backdrop: View {
    let path: String?
    let source: ServerRef?
    let wide: Bool

    var body: some View {
        ZStack {
            if let path { Poster(path: path, source: source).opacity(wide ? 0.5 : 0.75) }
            if wide {
                LinearGradient(stops: [.init(color: Plys.surface950, location: 0), .init(color: Plys.surface950.opacity(0.85), location: 0.35),
                                       .init(color: .clear, location: 1)], startPoint: .leading, endPoint: .trailing)
            }
            LinearGradient(stops: [.init(color: Plys.surface950.opacity(0.6), location: 0), .init(color: .clear, location: 0.25),
                                   .init(color: .clear, location: 0.55), .init(color: Plys.surface950, location: 1)], startPoint: .top, endPoint: .bottom)
        }
        .frame(maxWidth: .infinity)
        .clipped()
    }
}

private struct DetailHeader: View {
    let state: TitleState
    let detail: DetailModel
    @Binding var synopsis: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        let item = state.item
        let canPlay = item.playableVersion != nil || item.playTarget != nil
        VStack(alignment: .leading, spacing: 8) {
            if !item.ancestors.isEmpty { breadcrumb(item.ancestors) }
            Text(detailTitle(item)).font(.plysHeadline).foregroundStyle(Plys.textStrong).lineLimit(3)
            if let original = item.originalTitle, !original.isEmpty, original != item.title {
                Text(original).font(.plysBodyMedium).foregroundStyle(Plys.muted).lineLimit(1)
            }
            facts(item)
            if let tagline = item.tagline, !tagline.isEmpty {
                Text(tagline).font(.plysBodyMedium.italic()).foregroundStyle(Plys.muted).lineLimit(2)
            }
            if let overview = item.overview, !overview.isEmpty {
                Button { synopsis = true } label: {
                    Text(overview).font(.plysBodyMedium).foregroundStyle(Plys.text).lineLimit(4).multilineTextAlignment(.leading)
                }
                .buttonStyle(.plain)
            }
            // Play holds its label; the other actions are icons, like on the web, and the line scrolls sideways if it
            // still runs out of room.
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    if canPlay {
                        let position = item.playTarget?.positionSeconds ?? item.positionSeconds
                        Button { Task { await detail.play(model) } } label: {
                            Label(playLabel(state, position: position), systemImage: "play.fill").font(.plysTitleSmall).lineLimit(1)
                        }
                        .buttonStyle(PlysButtonStyle(primary: true, padding: EdgeInsets(top: 10, leading: 18, bottom: 10, trailing: 18)))
                        if position > 0 && item.playableVersion != nil {
                            iconButton("arrow.counterclockwise", L("restart")) { await detail.play(model, restart: true) }
                        }
                        AirPlayButton().frame(width: 40, height: 40).accessibilityLabel(L("cast"))
                    } else if item.children.isEmpty {
                        Text(L("unavailable")).foregroundStyle(Plys.warning)
                    }
                    if canPlay || item.kind == "episode" {
                        iconButton(item.watched ? "checkmark.circle.badge.xmark" : "checkmark.circle", L(item.watched ? "mark_unwatched" : "mark_watched")) {
                            await detail.toggleWatched(model)
                        }
                    }
                    if item.canWatchlist {
                        iconButton(item.inWatchlist ? "heart.fill" : "heart", L(item.inWatchlist ? "remove_from_watchlist" : "add_to_watchlist"),
                                   tint: item.inWatchlist ? Plys.favorite : nil) { await detail.toggleWatchlist(model) }
                    }
                    if let next = item.next {
                        iconButton("forward.end", L("next_episode")) { model.open(id: next.id, source: state.source) }
                    }
                }
                .padding(.vertical, 4)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func iconButton(_ symbol: String, _ label: String, tint: Color? = nil, action: @escaping () async -> Void) -> some View {
        Button { Task { await action() } } label: { Image(systemName: symbol).foregroundStyle(tint ?? Plys.text).frame(width: 20, height: 20) }
            .buttonStyle(PlysButtonStyle(padding: EdgeInsets(top: 10, leading: 12, bottom: 10, trailing: 12)))
            .accessibilityLabel(label)
    }

    /// "Play", "Resume at 12:04" or, on a series, the episode that will play.
    private func playLabel(_ state: TitleState, position: Double) -> String {
        let base = position > 0 ? L("resume", clock(position)) : L("play")
        guard state.item.playableVersion == nil, state.playable.id != state.item.id,
              let code = episodeCode(season: state.playable.seasonNumber, episode: state.playable.episodeNumber) else { return base }
        return "\(base) · \(code)"
    }

    /// The series and season above an episode, or the series above a season: each one opens that level.
    private func breadcrumb(_ ancestors: [Ancestor]) -> some View {
        HStack(spacing: 6) {
            ForEach(Array(ancestors.enumerated()), id: \.offset) { index, ancestor in
                if index > 0 { Text("›").foregroundStyle(Plys.muted) }
                Button(ancestor.kind == "season" && ancestor.seasonNumber != nil ? L("season", ancestor.seasonNumber!) : ancestor.title) {
                    model.open(id: ancestor.id, source: state.source)
                }
                .font(.plysTitleSmall)
                .lineLimit(1)
                .buttonStyle(PlysButtonStyle(padding: EdgeInsets(top: 4, leading: 12, bottom: 4, trailing: 12)))
            }
        }
    }

    private func facts(_ item: ItemDetail) -> some View {
        let facts = [
            episodeCode(season: item.kind == "episode" ? item.seasonNumber : nil, episode: item.episodeNumber),
            item.year.map(String.init),
            item.runtimeMinutes.flatMap { $0 > 0 ? durationLabel(Double($0) * 60) : nil },
            item.watched ? L("watched") : nil,
        ].compactMap { $0 }
        return FlowLayout(spacing: 10) {
            if !facts.isEmpty { Text(facts.joined(separator: "  ·  ")).font(.plysBodyMedium).foregroundStyle(Plys.text) }
            if let rating = item.rating, rating > 0 { TmdbRating(rating: rating) }
            if let rating = item.imdbRating, rating > 0 { ImdbRating(rating: rating) }
            ForEach(item.genres.prefix(4), id: \.self) { genre in
                Text(genre).font(.plysCaption).foregroundStyle(Plys.text).lineLimit(1)
                    .padding(.horizontal, 10).padding(.vertical, 2)
                    .overlay(Capsule().strokeBorder(.white.opacity(0.18)))
            }
        }
    }
}

/// Lays its children on lines, wrapping like text.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        return CGSize(width: rows.map(\.width).max() ?? 0, height: rows.map(\.height).reduce(0, +) + spacing * CGFloat(max(0, rows.count - 1)))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(width: bounds.width, subviews: subviews) {
            var x = bounds.minX
            for index in row.indices {
                let size = subviews[index].sizeThatFits(.unspecified)
                subviews[index].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }

    private struct Row { var indices: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(width: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = [Row()]
        for index in subviews.indices {
            let size = subviews[index].sizeThatFits(.unspecified)
            if !rows[rows.count - 1].indices.isEmpty && rows[rows.count - 1].width + spacing + size.width > width { rows.append(Row()) }
            var row = rows[rows.count - 1]
            row.width += (row.indices.isEmpty ? 0 : spacing) + size.width
            row.height = max(row.height, size.height)
            row.indices.append(index)
            rows[rows.count - 1] = row
        }
        return rows.filter { !$0.indices.isEmpty }
    }
}

private struct ChildrenRail: View {
    let state: TitleState
    @Environment(AppModel.self) private var model

    var body: some View {
        let item = state.item
        Rail(title: L(item.kind == "series" ? "seasons" : "episodes")) {
            ForEach(item.children) { child in
                if child.kind == "season" {
                    PosterTile(title: childLabel(child), image: child.posterUrl, source: state.source, watched: child.watched,
                               unwatched: child.unwatchedCount, onPlay: { model.play(id: child.id, source: state.source) }) {
                        model.open(id: child.id, source: state.source)
                    }
                    .frame(width: Plys.posterCardWidth)
                } else {
                    let runtime = child.runtimeMinutes.flatMap { $0 > 0 ? $0 : nil }
                    PosterTile(title: child.title.isEmpty ? childLabel(child) : child.title, image: child.thumbUrl ?? child.posterUrl,
                               subtitle: [runtime.map { durationLabel(Double($0) * 60) }, child.overview.flatMap { $0.isEmpty ? nil : $0 }]
                                   .compactMap { $0 }.joined(separator: " · "),
                               source: state.source, landscape: true,
                               progress: runtime.flatMap { child.positionSeconds > 0 ? child.positionSeconds / (Double($0) * 60) : nil },
                               watched: child.watched, label: child.kind == "episode" ? child.episodeNumber.map { "E\($0)" } : nil,
                               onPlay: { model.play(id: child.id, source: state.source) }) {
                        model.open(id: child.id, source: state.source)
                    }
                    .frame(width: Plys.thumbCardWidth)
                }
            }
        }
    }
}

/// The other titles of the movie's or video's collection, like the web's section at the bottom of the page.
private struct CollectionRail: View {
    let item: ItemDetail
    let source: ServerRef?
    @Environment(AppModel.self) private var model

    var body: some View {
        Rail(title: L("collection")) {
            ForEach(item.collection) { card in
                PosterTile(title: card.title, image: card.posterUrl, subtitle: card.year.map(String.init), source: source,
                           landscape: card.kind == "video", watched: card.watched, onPlay: { model.play(id: card.id, source: source) }) {
                    model.open(id: card.id, source: source)
                }
                .frame(width: card.kind == "video" ? Plys.thumbCardWidth : Plys.posterCardWidth)
            }
        }
    }
}

/// The other movies of the TMDB saga across the servers; hidden until loaded and when the movie is alone in it.
private struct SagaRail: View {
    let collectionId: Int
    let itemId: String
    let metadataLanguage: String?
    @Environment(AppModel.self) private var model
    @State private var cards: [ItemCard]?
    @State private var error: ClientError?

    var body: some View {
        Group {
            if let error {
                VStack(alignment: .leading) {
                    RailTitle(title: L("tmdb_collection"))
                    ErrorBanner(message: errorMessage(error)) { Task { await load() } }.padding(.horizontal, Plys.gutter)
                }
            } else if let cards, !cards.isEmpty {
                Rail(title: L("tmdb_collection")) {
                    ForEach(cards) { card in
                        MediaCard(card: card, current: isCurrent(card)).frame(width: Plys.posterCardWidth)
                    }
                }
            }
        }
        .task(id: "\(collectionId)/\(itemId)") { await load() }
    }

    private func isCurrent(_ card: ItemCard) -> Bool { card.id == itemId || card.sources.contains { $0.itemId == itemId } }

    private func load() async {
        error = nil
        do {
            // The open movie keeps its place in the saga, set apart; a saga holding nothing else is not shown.
            let saga = try await model.api.tmdbCollection(collectionId, metadataLanguage: metadataLanguage)
            cards = saga.contains { !isCurrent($0) } ? saga : []
        } catch {
            self.error = error as? ClientError ?? ClientError(failure: .network)
        }
    }
}

/// Cast, directors or creators, each in a disc with the name below; a person with a TMDB ID opens their titles.
private struct PeopleRail: View {
    let title: String
    let people: [CastMember]
    let source: ServerRef?
    let open: (CastMember) -> Void

    var body: some View {
        Rail(title: title, spacing: 4) {
            ForEach(Array(people.enumerated()), id: \.offset) { _, person in
                let content = VStack(spacing: 4) {
                    ZStack {
                        Plys.surface800
                        if person.photoUrl != nil {
                            Poster(path: person.photoUrl, source: source)
                        } else {
                            Text(String(person.name.prefix(1))).font(.plysTitle).foregroundStyle(Plys.muted)
                        }
                    }
                    .frame(width: 76, height: 76)
                    .clipShape(Circle())
                    .overlay(Circle().strokeBorder(Plys.hairline))
                    Text(person.name).font(.plysBodyMedium).foregroundStyle(Plys.text).lineLimit(1)
                    if !person.character.isEmpty {
                        Text(person.character).font(.plysCaption).foregroundStyle(Plys.muted).lineLimit(1)
                    }
                }
                .frame(width: 96)
                if person.id != nil {
                    Button { open(person) } label: { content }.buttonStyle(.plain)
                } else {
                    content
                }
            }
        }
    }
}

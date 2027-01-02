import Foundation

// The API contract of docs/openapi.yaml, as the Android apps read it: optional fields the server leaves out decode to
// their default; fields it always sends are required.

extension KeyedDecodingContainer {
    /// The value at [key], or [fallback] when the server left it out or sent null.
    func value<T: Decodable>(_ key: Key, _ fallback: T) throws -> T {
        try decodeIfPresent(T.self, forKey: key) ?? fallback
    }
}

struct User: Codable, Equatable {
    var id: String
    var username: String
    var locale: String
    /// Starts the next episode when one ends; shared with the web player.
    var autoplayNext: Bool
    /// Track rules learnt from the user's choices, on any device.
    var trackPreferences: TrackPreferences
    var displayName: String
    /// Only set when the user has an avatar; changes with it.
    var avatarUpdatedAt: String?

    var name: String { displayName.isEmpty ? username : displayName }
    /// The date changes the address, so that a new avatar replaces the one in cache.
    var avatarPath: String? { avatarUpdatedAt.map { "/api/v1/images/avatars/\(id)?v=\($0)" } }

    init(id: String, username: String, locale: String = "en", autoplayNext: Bool = false, trackPreferences: TrackPreferences = TrackPreferences(),
         displayName: String = "", avatarUpdatedAt: String? = nil) {
        self.id = id
        self.username = username
        self.locale = locale
        self.autoplayNext = autoplayNext
        self.trackPreferences = trackPreferences
        self.displayName = displayName
        self.avatarUpdatedAt = avatarUpdatedAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        username = try c.decode(String.self, forKey: .username)
        locale = try c.value(.locale, "")
        autoplayNext = try c.value(.autoplayNext, false)
        trackPreferences = try c.value(.trackPreferences, TrackPreferences())
        displayName = try c.value(.displayName, "")
        avatarUpdatedAt = try c.decodeIfPresent(String.self, forKey: .avatarUpdatedAt)
    }
}

/// Audio by original language of the title ("original" or a language) and subtitles by language of the audio played
/// ("off" or a language), keyed by ISO 639-1 codes.
struct TrackPreferences: Codable, Equatable {
    var audio: [String: String] = [:]
    var subtitles: [String: String] = [:]

    init(audio: [String: String] = [:], subtitles: [String: String] = [:]) {
        self.audio = audio
        self.subtitles = subtitles
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        audio = try c.value(.audio, [:])
        subtitles = try c.value(.subtitles, [:])
    }

    /// These rules once [patch] is applied; a nil value forgets a rule.
    func merge(_ patch: TrackRulesPatch) -> TrackPreferences {
        TrackPreferences(audio: Self.merged(audio, patch.audio), subtitles: Self.merged(subtitles, patch.subtitles))
    }

    private static func merged(_ rules: [String: String], _ patch: [String: String?]) -> [String: String] {
        var result = rules
        for (key, value) in patch {
            if let value { result[key] = value } else { result.removeValue(forKey: key) }
        }
        return result
    }
}

/// Rules to add or, with a nil value, to forget; the server keeps the others.
struct TrackRulesPatch: Equatable, Encodable {
    var audio: [String: String?] = [:]
    var subtitles: [String: String?] = [:]

    func encode(to encoder: Encoder) throws {
        // A forgotten rule is sent as an explicit null.
        var c = encoder.container(keyedBy: DynamicKey.self)
        var audioContainer = c.nestedContainer(keyedBy: DynamicKey.self, forKey: DynamicKey("audio"))
        for (key, value) in audio { try audioContainer.encode(value, forKey: DynamicKey(key)) }
        var subtitleContainer = c.nestedContainer(keyedBy: DynamicKey.self, forKey: DynamicKey("subtitles"))
        for (key, value) in subtitles { try subtitleContainer.encode(value, forKey: DynamicKey(key)) }
    }
}

struct DynamicKey: CodingKey {
    var stringValue: String
    var intValue: Int? { nil }
    init(_ value: String) { stringValue = value }
    init?(stringValue: String) { self.stringValue = stringValue }
    init?(intValue: Int) { nil }
}

struct Session: Codable, Equatable {
    var accessToken: String
    var refreshToken: String
    var user: User
}

struct Library: Codable, Equatable, Hashable, Identifiable {
    var id: String
    var name: String
    var kind: String
    var pinned: Bool?
}

struct LibraryList: Decodable {
    var items: [Library]
}

/// A library to narrow a catalog to, on the user's server (`local`) or a paired one.
struct KindLibrary: Decodable, Equatable, Hashable, Identifiable {
    var id: String
    var name: String
    var serverId: String = ""
    var serverName: String = ""
    var local: Bool = true

    /// The server to name in a query: none for a library of the user's own server.
    var remoteServerId: String? { local ? nil : serverId }
    /// The name alone for a local library; paired servers may use the same names.
    var label: String { local ? name : "\(name) · \(serverName)" }
}

struct KindLibraryList: Decodable {
    var items: [KindLibrary]
}

enum CatalogKind: String, Codable, CaseIterable, Hashable, Identifiable {
    case movies, series, other
    var id: String { rawValue }
}

struct ServerRef: Codable, Equatable, Hashable {
    var serverId: String
    var serverName: String = ""
    var serverUrl: String? = nil
    var itemId: String = ""

    init(serverId: String, serverName: String = "", serverUrl: String? = nil, itemId: String = "") {
        self.serverId = serverId
        self.serverName = serverName
        self.serverUrl = serverUrl
        self.itemId = itemId
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverId = try c.decode(String.self, forKey: .serverId)
        serverName = try c.value(.serverName, "")
        serverUrl = try c.decodeIfPresent(String.self, forKey: .serverUrl)
        itemId = try c.value(.itemId, "")
    }

    /// A paired server is reached at its own address; the signed-in server has none.
    var remoteUrl: String? { serverUrl.flatMap { $0.trimmingCharacters(in: .whitespaces).isEmpty ? nil : $0 } }
}

struct ItemCard: Codable, Equatable, Hashable, Identifiable {
    var id: String
    var kind: String
    var title: String
    var year: Int? = nil
    var posterUrl: String? = nil
    var watched: Bool = false
    var rating: Double? = nil
    var sources: [ServerRef] = []
    var tmdbId: Int? = nil

    init(id: String, kind: String, title: String, year: Int? = nil, posterUrl: String? = nil, watched: Bool = false,
         rating: Double? = nil, sources: [ServerRef] = [], tmdbId: Int? = nil) {
        self.id = id
        self.kind = kind
        self.title = title
        self.year = year
        self.posterUrl = posterUrl
        self.watched = watched
        self.rating = rating
        self.sources = sources
        self.tmdbId = tmdbId
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.decode(String.self, forKey: .kind)
        title = try c.value(.title, "")
        year = try c.decodeIfPresent(Int.self, forKey: .year)
        posterUrl = try c.decodeIfPresent(String.self, forKey: .posterUrl)
        watched = try c.value(.watched, false)
        rating = try c.decodeIfPresent(Double.self, forKey: .rating)
        sources = try c.value(.sources, [])
        tmdbId = try c.decodeIfPresent(Int.self, forKey: .tmdbId)
    }
}

struct ItemPage: Decodable, Equatable {
    var items: [ItemCard]
    var total: Int
    var offset: Int
    var limit: Int
    var unavailableServers: Int = 0
    var unavailableServerNames: [String] = []

    init(items: [ItemCard], total: Int, offset: Int, limit: Int, unavailableServers: Int = 0, unavailableServerNames: [String] = []) {
        self.items = items
        self.total = total
        self.offset = offset
        self.limit = limit
        self.unavailableServers = unavailableServers
        self.unavailableServerNames = unavailableServerNames
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.value(.items, [])
        total = try c.value(.total, 0)
        offset = try c.value(.offset, 0)
        limit = try c.value(.limit, 40)
        unavailableServers = try c.value(.unavailableServers, 0)
        unavailableServerNames = try c.value(.unavailableServerNames, [])
    }

    private enum CodingKeys: String, CodingKey {
        case items, total, offset, limit, unavailableServers, unavailableServerNames
    }
}

/// The best matches of one library kind; total counts every matching title.
struct SearchGroup: Decodable, Equatable {
    var kind: String
    var items: [ItemCard] = []
    var total: Int = 0

    var catalogKind: CatalogKind? { CatalogKind(rawValue: kind) }

    init(kind: String, items: [ItemCard] = [], total: Int = 0) {
        self.kind = kind
        self.items = items
        self.total = total
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decode(String.self, forKey: .kind)
        items = try c.value(.items, [])
        total = try c.value(.total, 0)
    }

    private enum CodingKeys: String, CodingKey { case kind, items, total }
}

struct SearchResult: Decodable, Equatable {
    var groups: [SearchGroup] = []
    var unavailableServers: Int = 0
    var unavailableServerNames: [String] = []

    init(groups: [SearchGroup] = [], unavailableServers: Int = 0, unavailableServerNames: [String] = []) {
        self.groups = groups
        self.unavailableServers = unavailableServers
        self.unavailableServerNames = unavailableServerNames
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        groups = try c.value(.groups, [])
        unavailableServers = try c.value(.unavailableServers, 0)
        unavailableServerNames = try c.value(.unavailableServerNames, [])
    }

    private enum CodingKeys: String, CodingKey { case groups, unavailableServers, unavailableServerNames }
}

/// Searches shorter than this, once trimmed, are rejected by the API.
let minSearchLength = 3

struct CatalogCount: Equatable {
    var total: Int
    var partial: Bool = false
}

struct HomeItem: Decodable, Equatable, Identifiable {
    var id: String
    var kind: String
    var title: String
    var source: ServerRef
    var showTitle: String = ""
    var seasonNumber: Int? = nil
    var episodeNumber: Int? = nil
    var posterUrl: String? = nil
    /// Landscape image; servers that predate it leave it out.
    var backdropUrl: String? = nil
    /// Title logo of the movie or series; missing from the same servers.
    var logoUrl: String? = nil
    var positionSeconds: Double = 0
    var durationSeconds: Double = 0

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.value(.kind, "")
        title = try c.value(.title, "")
        source = try c.decode(ServerRef.self, forKey: .source)
        showTitle = try c.value(.showTitle, "")
        seasonNumber = try c.decodeIfPresent(Int.self, forKey: .seasonNumber)
        episodeNumber = try c.decodeIfPresent(Int.self, forKey: .episodeNumber)
        posterUrl = try c.decodeIfPresent(String.self, forKey: .posterUrl)
        backdropUrl = try c.decodeIfPresent(String.self, forKey: .backdropUrl)
        logoUrl = try c.decodeIfPresent(String.self, forKey: .logoUrl)
        positionSeconds = try c.value(.positionSeconds, 0)
        durationSeconds = try c.value(.durationSeconds, 0)
    }

    private enum CodingKeys: String, CodingKey {
        case id, kind, title, source, showTitle, seasonNumber, episodeNumber, posterUrl, backdropUrl, logoUrl, positionSeconds, durationSeconds
    }
}

struct HomeResponse: Decodable, Equatable {
    var continueWatching: [HomeItem] = []
    var nextUp: [HomeItem] = []
    var unavailableServers: Int = 0
    var unavailableServerNames: [String] = []

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        continueWatching = try c.value(.continueWatching, [])
        nextUp = try c.value(.nextUp, [])
        unavailableServers = try c.value(.unavailableServers, 0)
        unavailableServerNames = try c.value(.unavailableServerNames, [])
    }

    private enum CodingKeys: String, CodingKey { case continueWatching, nextUp, unavailableServers, unavailableServerNames }
}

struct WatchlistItem: Decodable, Equatable, Identifiable {
    var id: String
    var kind: String
    var title: String
    var source: ServerRef
    var year: Int? = nil
    var posterUrl: String? = nil
    /// Groups the copies of a title.
    var tmdbId: Int? = nil

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.value(.kind, "")
        title = try c.value(.title, "")
        source = try c.decode(ServerRef.self, forKey: .source)
        year = try c.decodeIfPresent(Int.self, forKey: .year)
        posterUrl = try c.decodeIfPresent(String.self, forKey: .posterUrl)
        tmdbId = try c.decode(Int?.self, forKey: .tmdbId)
    }

    private enum CodingKeys: String, CodingKey { case id, kind, title, source, year, posterUrl, tmdbId }

    /// The item to open: the copy held by its source server.
    var itemId: String { source.itemId.isEmpty ? id : source.itemId }
    /// Item IDs are unique per server only.
    var gridId: String { "\(source.serverId)/\(id)" }
}

struct WatchlistResponse: Decodable, Equatable {
    var items: [WatchlistItem] = []
    var unavailableServers: Int = 0
    var unavailableServerNames: [String] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.value(.items, [])
        unavailableServers = try c.value(.unavailableServers, 0)
        unavailableServerNames = try c.value(.unavailableServerNames, [])
    }

    private enum CodingKeys: String, CodingKey { case items, unavailableServers, unavailableServerNames }
}

/// The copies of a title, as the user's own server sees them.
struct TitleSources: Decodable {
    var sources: [ServerRef] = []
    var inWatchlist: Bool = false

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sources = try c.value(.sources, [])
        inWatchlist = try c.decode(Bool.self, forKey: .inWatchlist)
    }

    private enum CodingKeys: String, CodingKey { case sources, inWatchlist }
}

struct CatalogFilters: Codable, Equatable, Hashable {
    var genres: [Int] = []
    var excludeGenres: [Int] = []
    var actors: [Int] = []
    var creators: [Int] = []
    var languages: [String] = []
    var countries: [String] = []
    var yearMin: Int? = nil
    var yearMax: Int? = nil
    var votesMin: Int? = nil
    var runtimeMin: Int? = nil
    var runtimeMax: Int? = nil
    var resolution: String? = nil
    var audio: String? = nil

    /// Values accepted by the API for the technical filters (see CatalogFilters in docs/openapi.yaml).
    static let resolutions = ["2160p", "1080p", "720p", "SD"]
    static let audioFormats = ["atmos", "truehd", "eac3", "ac3", "dtsHdMa", "dts", "flac", "pcm", "aac", "opus", "mp3"]

    init(genres: [Int] = [], excludeGenres: [Int] = [], actors: [Int] = [], creators: [Int] = [], languages: [String] = [],
         countries: [String] = [], yearMin: Int? = nil, yearMax: Int? = nil, votesMin: Int? = nil, runtimeMin: Int? = nil,
         runtimeMax: Int? = nil, resolution: String? = nil, audio: String? = nil) {
        self.genres = genres
        self.excludeGenres = excludeGenres
        self.actors = actors
        self.creators = creators
        self.languages = languages
        self.countries = countries
        self.yearMin = yearMin
        self.yearMax = yearMax
        self.votesMin = votesMin
        self.runtimeMin = runtimeMin
        self.runtimeMax = runtimeMax
        self.resolution = resolution
        self.audio = audio
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        genres = try c.value(.genres, [])
        excludeGenres = try c.value(.excludeGenres, [])
        actors = try c.value(.actors, [])
        creators = try c.value(.creators, [])
        languages = try c.value(.languages, [])
        countries = try c.value(.countries, [])
        yearMin = try c.decodeIfPresent(Int.self, forKey: .yearMin)
        yearMax = try c.decodeIfPresent(Int.self, forKey: .yearMax)
        votesMin = try c.decodeIfPresent(Int.self, forKey: .votesMin)
        runtimeMin = try c.decodeIfPresent(Int.self, forKey: .runtimeMin)
        runtimeMax = try c.decodeIfPresent(Int.self, forKey: .runtimeMax)
        resolution = try c.decodeIfPresent(String.self, forKey: .resolution)
        audio = try c.decodeIfPresent(String.self, forKey: .audio)
    }

    /// Only the criteria set are sent, like the Android apps.
    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        if !genres.isEmpty { try c.encode(genres, forKey: .genres) }
        if !excludeGenres.isEmpty { try c.encode(excludeGenres, forKey: .excludeGenres) }
        if !actors.isEmpty { try c.encode(actors, forKey: .actors) }
        if !creators.isEmpty { try c.encode(creators, forKey: .creators) }
        if !languages.isEmpty { try c.encode(languages, forKey: .languages) }
        if !countries.isEmpty { try c.encode(countries, forKey: .countries) }
        try c.encodeIfPresent(yearMin, forKey: .yearMin)
        try c.encodeIfPresent(yearMax, forKey: .yearMax)
        try c.encodeIfPresent(votesMin, forKey: .votesMin)
        try c.encodeIfPresent(runtimeMin, forKey: .runtimeMin)
        try c.encodeIfPresent(runtimeMax, forKey: .runtimeMax)
        try c.encodeIfPresent(resolution, forKey: .resolution)
        try c.encodeIfPresent(audio, forKey: .audio)
    }

    private enum CodingKeys: String, CodingKey {
        case genres, excludeGenres, actors, creators, languages, countries, yearMin, yearMax, votesMin, runtimeMin, runtimeMax, resolution, audio
    }

    var count: Int {
        [genres.isEmpty, excludeGenres.isEmpty, actors.isEmpty, creators.isEmpty, languages.isEmpty, countries.isEmpty].filter { !$0 }.count +
            [yearMin, yearMax, votesMin, runtimeMin, runtimeMax].compactMap { $0 }.count +
            [resolution, audio].compactMap { $0 }.count
    }

    var valid: Bool {
        let code = /^[a-zA-Z]{2}$/
        return genres.allSatisfy { !excludeGenres.contains($0) } &&
            [genres, excludeGenres, actors, creators].allSatisfy { $0.count <= 20 && $0.allSatisfy { $0 > 0 } } &&
            [languages, countries].allSatisfy { $0.count <= 20 && $0.allSatisfy { $0.wholeMatch(of: code) != nil } } &&
            [yearMin, yearMax].compactMap { $0 }.allSatisfy { (1800...9999).contains($0) } &&
            (yearMin == nil || yearMax == nil || yearMin! <= yearMax!) &&
            (runtimeMin == nil || runtimeMax == nil || runtimeMin! <= runtimeMax!) &&
            [runtimeMin, runtimeMax].compactMap { $0 }.allSatisfy { (0...10000).contains($0) } &&
            (votesMin == nil || votesMin! >= 0) &&
            (resolution == nil || Self.resolutions.contains(resolution!)) && (audio == nil || Self.audioFormats.contains(audio!))
    }
}

struct CatalogQuery: Codable, Equatable, Hashable {
    var kind: CatalogKind
    var libraryId: String? = nil
    /// The paired server holding the library; nil when it is on the user's own server.
    var serverId: String? = nil
    var query: String = ""
    var sort: String = "title"
    /// Reverses the default order of `sort`; kept when another sort is chosen.
    var reverse: Bool = false
    var filters: CatalogFilters = CatalogFilters()
}

struct FilterOption: Decodable, Equatable, Hashable, Identifiable {
    var id: String
    var label: String
}

/// Filter categories too long to list whole: their picker waits for a search of [minSearchLength] characters.
let searchOnlyFilters: Set<String> = ["actors", "creators", "countries"]

/// How long the whole list of a short filter category (genres, languages) is reused once read.
let filterCacheSeconds: TimeInterval = 24 * 60 * 60

private func foldFilterText(_ text: String) -> String {
    text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).lowercased()
}

/// Searches a cached list like the server does (case and accent insensitive, on the label), keeping the selected
/// values, which come first.
func searchFilterOptions(_ options: [FilterOption], query: String, selected: [String]) -> [FilterOption] {
    let term = foldFilterText(query.trimmingCharacters(in: .whitespaces))
    let matching = options.filter { selected.contains($0.id) || term.isEmpty || foldFilterText($0.label).contains(term) }
    return matching.filter { selected.contains($0.id) } + matching.filter { !selected.contains($0.id) }
}

struct FilterOptions: Decodable {
    var options: [String: [FilterOption]] = [:]
    var unavailableServers: Int = 0
    var unavailableServerNames: [String] = []

    init(options: [String: [FilterOption]] = [:], unavailableServers: Int = 0) {
        self.options = options
        self.unavailableServers = unavailableServers
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        options = try c.value(.options, [:])
        unavailableServers = try c.value(.unavailableServers, 0)
        unavailableServerNames = try c.value(.unavailableServerNames, [])
    }

    private enum CodingKeys: String, CodingKey { case options, unavailableServers, unavailableServerNames }
}

struct ServerInfo: Decodable {
    var id: String
    var name: String = ""
    var version: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.value(.name, "")
        version = try c.value(.version, "")
    }

    private enum CodingKeys: String, CodingKey { case id, name, version }
}

struct FederatedToken: Decodable {
    var token: String
    var expiresAt: String
}

struct MediaTrack: Codable, Equatable, Hashable {
    var index: Int
    var language: String = ""
    var title: String = ""
    var codec: String = ""
    var channels: Int = 0
    var `default`: Bool = false
    var forced: Bool = false
    var imageBased: Bool = false

    init(index: Int, language: String = "", title: String = "", codec: String = "", channels: Int = 0, default isDefault: Bool = false,
         forced: Bool = false, imageBased: Bool = false) {
        self.index = index
        self.language = language
        self.title = title
        self.codec = codec
        self.channels = channels
        self.default = isDefault
        self.forced = forced
        self.imageBased = imageBased
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        index = try c.decode(Int.self, forKey: .index)
        language = try c.value(.language, "")
        title = try c.value(.title, "")
        codec = try c.value(.codec, "")
        channels = try c.value(.channels, 0)
        self.default = try c.value(.default, false)
        forced = try c.value(.forced, false)
        imageBased = try c.value(.imageBased, false)
    }
}

/// A subtitle downloaded from OpenSubtitles; the language is an OpenSubtitles code ("fr", "pt-BR").
struct ExternalSubtitle: Codable, Equatable, Hashable, Identifiable {
    var id: String
    var language: String
    var release: String = ""
    var hearingImpaired: Bool = false

    init(id: String, language: String, release: String = "", hearingImpaired: Bool = false) {
        self.id = id
        self.language = language
        self.release = release
        self.hearingImpaired = hearingImpaired
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        language = try c.value(.language, "")
        release = try c.value(.release, "")
        hearingImpaired = try c.value(.hearingImpaired, false)
    }
}

/// A subtitle found online; hashMatch means it was made for this exact file.
struct SubtitleResult: Decodable, Equatable, Identifiable {
    var fileId: Int
    var language: String
    var release: String = ""
    var downloadCount: Int = 0
    var hearingImpaired: Bool = false
    var machineTranslated: Bool = false
    var hashMatch: Bool = false

    var id: Int { fileId }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        fileId = try c.decode(Int.self, forKey: .fileId)
        language = try c.value(.language, "")
        release = try c.value(.release, "")
        downloadCount = try c.value(.downloadCount, 0)
        hearingImpaired = try c.value(.hearingImpaired, false)
        machineTranslated = try c.value(.machineTranslated, false)
        hashMatch = try c.value(.hashMatch, false)
    }

    private enum CodingKeys: String, CodingKey { case fileId, language, release, downloadCount, hearingImpaired, machineTranslated, hashMatch }
}

struct SubtitleSearchResponse: Decodable {
    var results: [SubtitleResult] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        results = try c.value(.results, [])
    }

    private enum CodingKeys: String, CodingKey { case results }
}

struct Version: Codable, Equatable, Hashable {
    var id: String
    var label: String = ""
    var durationSeconds: Double? = nil
    var error: String? = nil
    var audio: [MediaTrack] = []
    var subtitles: [MediaTrack] = []
    var resolution: String = ""
    var hdr: Bool = false
    var videoCodec: String = ""
    var colorTransfer: String = ""
    /// File size in bytes.
    var size: Int64 = 0
    /// Subtitles downloaded online for this file.
    var externalSubtitles: [ExternalSubtitle] = []

    init(id: String, label: String = "", durationSeconds: Double? = nil, error: String? = nil, audio: [MediaTrack] = [],
         subtitles: [MediaTrack] = [], resolution: String = "", hdr: Bool = false, videoCodec: String = "", size: Int64 = 0,
         externalSubtitles: [ExternalSubtitle] = []) {
        self.id = id
        self.label = label
        self.durationSeconds = durationSeconds
        self.error = error
        self.audio = audio
        self.subtitles = subtitles
        self.resolution = resolution
        self.hdr = hdr
        self.videoCodec = videoCodec
        self.size = size
        self.externalSubtitles = externalSubtitles
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        label = try c.value(.label, "")
        durationSeconds = try c.decodeIfPresent(Double.self, forKey: .durationSeconds)
        error = try c.decodeIfPresent(String.self, forKey: .error)
        audio = try c.value(.audio, [])
        subtitles = try c.value(.subtitles, [])
        resolution = try c.value(.resolution, "")
        hdr = try c.value(.hdr, false)
        videoCodec = try c.value(.videoCodec, "")
        colorTransfer = try c.value(.colorTransfer, "")
        size = try c.value(.size, 0)
        externalSubtitles = try c.decode([ExternalSubtitle].self, forKey: .externalSubtitles)
    }
}

/// The item a server holds for a title, with the server it is read from (nil for the signed-in server).
struct TitleCopy: Equatable {
    var source: ServerRef?
    var item: ItemDetail
}

/// A version of a title the user can pick, with the copy holding it.
struct VersionChoice: Equatable {
    var copy: TitleCopy
    var version: Version
}

// id is the TMDB person, the value of the actors and creators filters; absent when unknown.
struct CastMember: Codable, Equatable, Hashable {
    var name: String
    var character: String = ""
    var photoUrl: String? = nil
    var id: Int? = nil

    init(name: String, character: String = "", photoUrl: String? = nil, id: Int? = nil) {
        self.name = name
        self.character = character
        self.photoUrl = photoUrl
        self.id = id
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.value(.name, "")
        character = try c.value(.character, "")
        photoUrl = try c.decodeIfPresent(String.self, forKey: .photoUrl)
        id = try c.decodeIfPresent(Int.self, forKey: .id)
    }
}

/// Catalog of a title's kind filtered on one person (category "actors" or "creators"), opened from its detail page.
func personCatalogQuery(itemKind: String, category: String, personId: Int) -> CatalogQuery {
    let kind: CatalogKind
    switch itemKind {
    case "series", "season", "episode": kind = .series
    case "video": kind = .other
    default: kind = .movies
    }
    let filters = category == "creators" ? CatalogFilters(creators: [personId]) : CatalogFilters(actors: [personId])
    return CatalogQuery(kind: kind, filters: filters)
}

/// subtitleIndex picks a track of the file, externalSubtitleId a downloaded subtitle; at most one is set.
struct PlaybackSelection: Codable, Equatable, Hashable {
    var versionId: String? = nil
    var audioIndex: Int? = nil
    var subtitleIndex: Int? = nil
    var externalSubtitleId: String? = nil

    func version(_ item: ItemDetail) -> Version? {
        item.versions.first { $0.id == versionId && $0.error == nil } ?? item.playableVersion
    }

    func normalized(_ item: ItemDetail) -> PlaybackSelection {
        guard let selected = version(item) else { return PlaybackSelection() }
        let audio = selected.audio.first { $0.index == audioIndex } ?? selected.audio.first { $0.default } ?? selected.audio.first
        let subtitle = subtitleIndex.flatMap { index in selected.subtitles.contains { $0.index == index } ? index : nil }
        let external = externalSubtitleId.flatMap { id in subtitle == nil && selected.externalSubtitles.contains { $0.id == id } ? id : nil }
        return PlaybackSelection(versionId: selected.id, audioIndex: audio?.index, subtitleIndex: subtitle, externalSubtitleId: external)
    }
}

struct ChildItem: Decodable, Equatable, Identifiable {
    var id: String
    var kind: String
    var title: String
    var posterUrl: String? = nil
    var thumbUrl: String? = nil
    var seasonNumber: Int? = nil
    var episodeNumber: Int? = nil
    var watched: Bool = false
    var overview: String? = nil
    var runtimeMinutes: Int? = nil
    var positionSeconds: Double = 0
    /// Episodes of a season the caller has not watched yet.
    var unwatchedCount: Int? = nil

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.value(.kind, "")
        title = try c.value(.title, "")
        posterUrl = try c.decodeIfPresent(String.self, forKey: .posterUrl)
        thumbUrl = try c.decodeIfPresent(String.self, forKey: .thumbUrl)
        seasonNumber = try c.decodeIfPresent(Int.self, forKey: .seasonNumber)
        episodeNumber = try c.decodeIfPresent(Int.self, forKey: .episodeNumber)
        watched = try c.value(.watched, false)
        overview = try c.decodeIfPresent(String.self, forKey: .overview)
        runtimeMinutes = try c.decodeIfPresent(Int.self, forKey: .runtimeMinutes)
        positionSeconds = try c.value(.positionSeconds, 0)
        unwatchedCount = try c.decodeIfPresent(Int.self, forKey: .unwatchedCount)
    }

    private enum CodingKeys: String, CodingKey {
        case id, kind, title, posterUrl, thumbUrl, seasonNumber, episodeNumber, watched, overview, runtimeMinutes, positionSeconds, unwatchedCount
    }
}

struct Ancestor: Decodable, Equatable {
    var id: String
    var kind: String
    var title: String
    var seasonNumber: Int? = nil

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.value(.kind, "")
        title = try c.value(.title, "")
        seasonNumber = try c.decodeIfPresent(Int.self, forKey: .seasonNumber)
    }

    private enum CodingKeys: String, CodingKey { case id, kind, title, seasonNumber }
}

struct PlayTarget: Decodable, Equatable {
    var id: String
    var positionSeconds: Double = 0

    init(id: String, positionSeconds: Double = 0) {
        self.id = id
        self.positionSeconds = positionSeconds
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        positionSeconds = try c.value(.positionSeconds, 0)
    }

    private enum CodingKeys: String, CodingKey { case id, positionSeconds }
}

struct ItemDetail: Decodable, Equatable {
    var id: String
    var kind: String
    var title: String
    var overview: String? = nil
    var year: Int? = nil
    var posterUrl: String? = nil
    var versions: [Version] = []
    /// Server sequence: season number, then episode number; do not sort by title.
    var children: [ChildItem] = []
    var positionSeconds: Double = 0
    var watched: Bool = false
    var resumeSelection: PlaybackSelection? = nil
    var playTarget: PlayTarget? = nil
    var next: PlayTarget? = nil
    var cast: [CastMember] = []
    /// Directors or creators with their picture.
    var directorCredits: [CastMember] = []
    var seasonNumber: Int? = nil
    var episodeNumber: Int? = nil
    var originalTitle: String? = nil
    /// TMDB code of the original language; episodes carry their series'.
    var originalLanguage: String? = nil
    var tagline: String? = nil
    var runtimeMinutes: Int? = nil
    var rating: Double? = nil
    /// IMDb public rating (0–10) from IMDb's daily dataset.
    var imdbRating: Double? = nil
    var genres: [String] = []
    var backdropUrl: String? = nil
    /// Title logo shown while paused; episodes carry their series'.
    var logoUrl: String? = nil
    var thumbUrl: String? = nil
    /// Series then season for an episode.
    var ancestors: [Ancestor] = []
    /// Set on top-level titles the user added to their watchlist, through this copy or another copy of the title.
    var inWatchlist: Bool = false
    /// Groups the copies of a title held by several libraries or servers.
    var tmdbId: Int? = nil
    /// TMDB saga of a movie.
    var tmdbCollectionId: Int? = nil
    /// TMDB language used to enrich this copy; absent when unknown.
    var metadataLanguage: String? = nil
    /// The copies of a top-level title across the servers, sent by the user's own server for its items only.
    var sources: [ServerRef] = []
    /// Subtitles can be searched online for the versions of this item.
    var subtitleSearch: Bool = false
    /// Other titles an administrator grouped with this movie or video, in release order.
    var collection: [ItemCard] = []

    init(id: String, kind: String, title: String, versions: [Version] = [], children: [ChildItem] = [], positionSeconds: Double = 0,
         watched: Bool = false, resumeSelection: PlaybackSelection? = nil, playTarget: PlayTarget? = nil, next: PlayTarget? = nil,
         originalLanguage: String? = nil, ancestors: [Ancestor] = [], tmdbId: Int? = nil) {
        self.id = id
        self.kind = kind
        self.title = title
        self.versions = versions
        self.children = children
        self.positionSeconds = positionSeconds
        self.watched = watched
        self.resumeSelection = resumeSelection
        self.playTarget = playTarget
        self.next = next
        self.originalLanguage = originalLanguage
        self.ancestors = ancestors
        self.tmdbId = tmdbId
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        kind = try c.value(.kind, "")
        title = try c.value(.title, "")
        overview = try c.decodeIfPresent(String.self, forKey: .overview)
        year = try c.decodeIfPresent(Int.self, forKey: .year)
        posterUrl = try c.decodeIfPresent(String.self, forKey: .posterUrl)
        versions = try c.value(.versions, [])
        children = try c.value(.children, [])
        positionSeconds = try c.value(.positionSeconds, 0)
        watched = try c.value(.watched, false)
        resumeSelection = try c.decode(PlaybackSelection?.self, forKey: .resumeSelection)
        playTarget = try c.decodeIfPresent(PlayTarget.self, forKey: .playTarget)
        next = try c.decodeIfPresent(PlayTarget.self, forKey: .next)
        cast = try c.value(.cast, [])
        directorCredits = try c.decode([CastMember].self, forKey: .directorCredits)
        seasonNumber = try c.decodeIfPresent(Int.self, forKey: .seasonNumber)
        episodeNumber = try c.decodeIfPresent(Int.self, forKey: .episodeNumber)
        originalTitle = try c.decodeIfPresent(String.self, forKey: .originalTitle)
        originalLanguage = try c.decode(String?.self, forKey: .originalLanguage)
        tagline = try c.decodeIfPresent(String.self, forKey: .tagline)
        runtimeMinutes = try c.decodeIfPresent(Int.self, forKey: .runtimeMinutes)
        rating = try c.decodeIfPresent(Double.self, forKey: .rating)
        imdbRating = try c.decode(Double?.self, forKey: .imdbRating)
        genres = try c.value(.genres, [])
        backdropUrl = try c.decodeIfPresent(String.self, forKey: .backdropUrl)
        logoUrl = try c.decode(String?.self, forKey: .logoUrl)
        thumbUrl = try c.decodeIfPresent(String.self, forKey: .thumbUrl)
        ancestors = try c.value(.ancestors, [])
        inWatchlist = try c.decode(Bool.self, forKey: .inWatchlist)
        tmdbId = try c.decodeIfPresent(Int.self, forKey: .tmdbId)
        tmdbCollectionId = try c.decode(Int?.self, forKey: .tmdbCollectionId)
        metadataLanguage = try c.decodeIfPresent(String.self, forKey: .metadataLanguage)
        sources = try c.value(.sources, [])
        subtitleSearch = try c.value(.subtitleSearch, false)
        collection = try c.decode([ItemCard].self, forKey: .collection)
    }

    private enum CodingKeys: String, CodingKey {
        case id, kind, title, overview, year, posterUrl, versions, children, positionSeconds, watched, resumeSelection, playTarget, next,
             cast, directorCredits, seasonNumber, episodeNumber, originalTitle, originalLanguage, tagline, runtimeMinutes,
             rating, imdbRating, genres, backdropUrl, logoUrl, thumbUrl, ancestors, inWatchlist, tmdbId, tmdbCollectionId,
             metadataLanguage, sources, subtitleSearch, collection
    }

    /// Movies, series and videos can be watchlisted; seasons, episodes and parts cannot.
    var canWatchlist: Bool { ancestors.isEmpty && ["movie", "series", "video"].contains(kind) }
    var playableVersion: Version? { versions.first { $0.error == nil } }
}

struct ClientCaps: Encodable, Equatable {
    var videoCodecs: [String]
    var audioCodecs: [String]
    var hdr: Bool = false
    var maxHeight: Int = 1080
    var preferredAudioCodec: String = ""
    /// Bandwidth limit in bits per second, left out when unset.
    var maxBitrate: Int64? = nil
}

struct PlaybackRequest: Encodable {
    var versionId: String
    var start: Double
    var caps: ClientCaps
    var audioIndex: Int?
    var subtitleIndex: Int?
    var externalSubtitleId: String?
}

struct PlaybackSession: Decodable, Equatable {
    var id: String
    var playlistUrl: String
    var start: Double
    var duration: Double
    var subtitleUrl: String? = nil
    var burnedSubtitle: Bool = false
    var copyVideo: Bool? = nil
    /// Expected stream bitrate in bits per second; absent when only measuring can tell.
    var bitrate: Int64? = nil
    /// Height of the picture sent.
    var height: Int? = nil

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        playlistUrl = try c.decode(String.self, forKey: .playlistUrl)
        start = try c.value(.start, 0)
        duration = try c.value(.duration, 0)
        subtitleUrl = try c.decodeIfPresent(String.self, forKey: .subtitleUrl)
        burnedSubtitle = try c.value(.burnedSubtitle, false)
        copyVideo = try c.decodeIfPresent(Bool.self, forKey: .copyVideo)
        bitrate = try c.decodeIfPresent(Int64.self, forKey: .bitrate)
        height = try c.decodeIfPresent(Int.self, forKey: .height)
    }

    private enum CodingKeys: String, CodingKey { case id, playlistUrl, start, duration, subtitleUrl, burnedSubtitle, copyVideo, bitrate, height }
}

struct ProgressRequest: Encodable {
    var positionSeconds: Double
    var durationSeconds: Double
    var selection: PlaybackSelection?
}

struct LoginRequest: Encodable {
    var username: String
    var password: String
    var deviceName: String
    var tokenDelivery = "body"
}

struct SubtitleDownloadRequest: Encodable {
    var versionId: String
    var fileId: Int
    var language: String
    var release: String
    var hearingImpaired: Bool
}

struct SetupStatus: Decodable {
    var needsSetup: Bool
}

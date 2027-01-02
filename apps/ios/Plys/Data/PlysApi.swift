import Foundation

enum Failure: Equatable {
    case url, network, credentials, session, setup, busy, rateLimited, notFound, homeUnavailable, subtitles, subtitlesQuota,
         subtitlesOnline, storage, response, server
}

struct ClientError: Error, Equatable {
    var failure: Failure
    var status: Int = 0
}

/// A session's WebVTT subtitle; an incomplete one is still being written and is fetched again later.
struct SubtitleFile: Equatable {
    var vtt: String
    var complete: Bool
}

struct StoredSession: Equatable {
    var server: String
    var refreshToken: String
}

@MainActor
protocol SessionStore {
    func read() throws -> StoredSession?
    func save(_ session: StoredSession) throws
    func clear() throws
    var server: String { get }
}

/// The app version, as written by scripts/bump.sh into the project.
let appVersion = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"

/// Sent with every API request; the server records the platform of playback sessions from it.
let userAgent = "Plys-iOS/\(appVersion)"

/// The root of a Plys server from what the user typed: HTTP or HTTPS, without credentials, query or fragment, at the
/// root or at its API path.
func serverUrl(_ value: String) throws -> URL {
    guard var components = URLComponents(string: value.trimmingCharacters(in: .whitespacesAndNewlines)),
          let scheme = components.scheme?.lowercased(), scheme == "http" || scheme == "https",
          let host = components.host, !host.isEmpty,
          components.user == nil, components.password == nil, components.query == nil, components.fragment == nil
    else { throw ClientError(failure: .url) }
    let path = components.percentEncodedPath
    let trimmed = path.hasSuffix("/") ? String(path.dropLast()) : path
    guard trimmed == "" || trimmed == "/api/v1" else { throw ClientError(failure: .url) }
    components.scheme = scheme
    components.percentEncodedPath = "/"
    guard let url = components.url else { throw ClientError(failure: .url) }
    return url
}

private struct HttpReply {
    var status: Int
    var body: Data
    var headers: [AnyHashable: Any]

    func header(_ name: String) -> String? {
        headers.first { ($0.key as? String)?.caseInsensitiveCompare(name) == .orderedSame }?.value as? String
    }
}

/// Never follows redirects: a server moving the client elsewhere could receive its tokens.
private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

/// The Plys API, as the Android clients use it: a refresh token in the device's secure storage, short-lived access
/// tokens, and federated tokens for the items of paired servers.
@MainActor
final class PlysApi {
    private let store: SessionStore
    private let http: URLSession
    private let clock: () -> Date
    private let mutex = AsyncMutex()
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()
    private var base: URL?
    private var session: Session?
    private var localServerId: String?
    private var localServerName: String?
    private var peerTokens: [String: FederatedToken] = [:]
    private var filterLabels: [String: String] = [:]
    private var filterCache: [String: (Date, FilterOptions)] = [:]

    var signedIn: Bool { session != nil }
    var user: User? { session?.user }
    var savedServer: String { store.server }
    /// The signed-in user's preference, as the server last returned it.
    var autoplayNext: Bool { session?.user.autoplayNext ?? false }
    /// The track rules of the signed-in user, with those learnt on this device not yet saved.
    var trackPreferences: TrackPreferences { session?.user.trackPreferences ?? TrackPreferences() }

    init(store: SessionStore, clock: @escaping () -> Date = Date.init) {
        self.store = store
        self.clock = clock
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 60
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.httpAdditionalHeaders = ["User-Agent": userAgent]
        http = URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil)
    }

    /// Rotation is serialized with all API calls; a refresh token must never be submitted twice.
    private func locked<T>(_ action: () async throws -> T) async throws -> T {
        try await mutex.withLock(action)
    }

    func restore() async throws -> Bool {
        try await locked {
            guard let stored = try store.read() else { return false }
            base = try serverUrl(stored.server)
            try await rotate(stored.refreshToken)
            return true
        }
    }

    func login(server: String, username: String, password: String) async throws {
        try await locked {
            try await connect(server)
            let device = deviceName()
            try apply(decode(Session.self, try await request("auth/login", method: "POST",
                body: encode(LoginRequest(username: username, password: password, deviceName: device)), authenticated: false)))
        }
    }

    private func deviceName() -> String { "iOS" }

    /// Points the client at [server], forgetting what belonged to the previous one, and checks it is set up.
    private func connect(_ server: String) async throws {
        peerTokens.removeAll()
        filterLabels.removeAll()
        filterCache.removeAll()
        localServerId = nil
        localServerName = nil
        base = try serverUrl(server)
        let setup = try decode(SetupStatus.self, try await request("setup/status", authenticated: false))
        if setup.needsSetup { throw ClientError(failure: .setup) }
    }

    func logout() async throws {
        try await locked {
            let token = session?.refreshToken ?? (try? store.read())?.refreshToken
            if let token {
                // Signing out always succeeds on the device, even when the server cannot be told.
                _ = try? await request("auth/logout", method: "POST", body: encode(["refreshToken": token]), authenticated: false)
            }
            try store.clear()
            session = nil
            peerTokens.removeAll()
            filterLabels.removeAll()
            filterCache.removeAll()
            localServerId = nil
            localServerName = nil
        }
    }

    /// Saves the auto next preference on the server, where the web player reads it too, and returns the saved value.
    func setAutoplayNext(_ enabled: Bool) async throws -> Bool {
        try await locked {
            let user = try decode(User.self, try await request("me", method: "PATCH", body: encode(["autoplayNext": enabled])))
            session?.user = user
            return user.autoplayNext
        }
    }

    /// Applies track rules learnt from the user's choices at once, then saves them on the server in the background,
    /// which merges them with the rules learnt on other devices. A failed save only loses these rules.
    func learnTrackRules(_ patch: TrackRulesPatch) {
        guard session != nil else { return }
        session?.user.trackPreferences = trackPreferences.merge(patch)
        Task {
            struct Body: Encodable { var trackPreferences: TrackRulesPatch }
            _ = try? await locked {
                let user = try decode(User.self, try await request("me", method: "PATCH", body: encode(Body(trackPreferences: patch))))
                session?.user = user
            }
        }
    }

    /// Public identity of the signed-in server, shown in the menu.
    func serverInfo() async throws -> ServerInfo {
        try await locked { try await readServerInfo() }
    }

    private func readServerInfo() async throws -> ServerInfo {
        let info = try decode(ServerInfo.self, try await request("server", authenticated: false))
        localServerId = info.id
        localServerName = info.name
        return info
    }

    /// The signed-in server, to name it on the items opened without their source.
    func localSource() async throws -> ServerRef {
        try await locked {
            if let localServerId, let localServerName { return ServerRef(serverId: localServerId, serverName: localServerName) }
            let info = try await readServerInfo()
            return ServerRef(serverId: info.id, serverName: info.name)
        }
    }

    func libraries() async throws -> [Library] {
        try await locked { try decode(LibraryList.self, try await request("libraries")).items }
    }

    /// The libraries of one kind on every server, local ones first; older servers answer 404.
    func kindLibraries(_ kind: CatalogKind) async throws -> [KindLibrary] {
        try await locked { try decode(KindLibraryList.self, try await request("kinds/\(kind.rawValue)/libraries")).items }
    }

    /// The latest titles of a library of this server, with its number of titles.
    func latest(libraryId: String, limit: Int) async throws -> ItemPage {
        try await locked { try decode(ItemPage.self, try await request("libraries/\(libraryId)/items?sort=added&limit=\(limit)")) }
    }

    func setLibraryPinned(_ id: String, pinned: Bool) async throws {
        try await locked { _ = try await request("libraries/\(id)/pin", method: pinned ? "PUT" : "DELETE") }
    }

    func home() async throws -> HomeResponse {
        try await locked {
            do {
                return try decode(HomeResponse.self, try await request("me/home"))
            } catch let error as ClientError where error.status == 404 {
                throw ClientError(failure: .homeUnavailable, status: 404)
            }
        }
    }

    /// The watchlist across the server and its peers; local entries come without a server URL, like the home rails.
    func watchlist() async throws -> WatchlistResponse {
        try await locked { try decode(WatchlistResponse.self, try await request("me/watchlist")) }
    }

    func setWatchlisted(_ id: String, listed: Bool, source: ServerRef? = nil) async throws {
        try await locked { _ = try await sourceRequest(source, "items/\(id)/watchlist", method: listed ? "POST" : "DELETE") }
    }

    /// The copies of a title on the user's server and its paired servers, and whether any of them is in the watchlist.
    func titleSources(kind: String, tmdbId: Int) async throws -> TitleSources {
        try await locked { try decode(TitleSources.self, try await request("kinds/\(kind)/titles/\(tmdbId)/sources")) }
    }

    /// Removes a title from the watchlist on every server, whichever copy was added.
    func removeTitleFromWatchlist(kind: String, tmdbId: Int) async throws {
        try await locked { _ = try await request("kinds/\(kind)/titles/\(tmdbId)/watchlist", method: "DELETE") }
    }

    func catalog(_ query: CatalogQuery, offset: Int = 0, limit: Int = 40) async throws -> ItemPage {
        try await locked {
            try await ensureLocalServerId()
            var items = [
                URLQueryItem(name: "query", value: query.query), URLQueryItem(name: "sort", value: query.sort),
                URLQueryItem(name: "offset", value: String(offset)), URLQueryItem(name: "limit", value: String(limit)),
            ]
            if let library = query.libraryId { items.append(URLQueryItem(name: "library", value: library)) }
            if let server = query.serverId { items.append(URLQueryItem(name: "server", value: server)) }
            if query.reverse { items.append(URLQueryItem(name: "reverse", value: "true")) }
            if query.filters.count > 0 {
                items.append(URLQueryItem(name: "filters", value: String(decoding: try encoder.encode(query.filters), as: UTF8.self)))
            }
            var page = try decode(ItemPage.self, try await request("kinds/\(query.kind.rawValue)/items?\(queryString(items))"))
            page.items = page.items.map(withLocalSources)
            return page
        }
    }

    /// Movies of a TMDB saga on this server and its peers, oldest first; peers that do not know sagas are left out.
    func tmdbCollection(_ collectionId: Int, metadataLanguage: String?) async throws -> [ItemCard] {
        try await locked {
            try await ensureLocalServerId()
            var items = [
                URLQueryItem(name: "sort", value: "release"), URLQueryItem(name: "limit", value: "100"),
                URLQueryItem(name: "filters", value: "{\"tmdbCollections\":[\(collectionId)]}"),
            ]
            if let metadataLanguage { items.append(URLQueryItem(name: "preferMetadataLanguage", value: metadataLanguage)) }
            return try decode(ItemPage.self, try await request("kinds/movies/items?\(queryString(items))")).items.map(withLocalSources)
        }
    }

    /// Titles of every kind, on this server and its peers, whose title contains [query]; at most [limit] per kind.
    func search(_ query: String, limit: Int = 20) async throws -> SearchResult {
        try await locked {
            try await ensureLocalServerId()
            let items = [URLQueryItem(name: "query", value: query.trimmingCharacters(in: .whitespaces)), URLQueryItem(name: "limit", value: String(limit))]
            var result = try decode(SearchResult.self, try await request("search?\(queryString(items))"))
            result.groups = result.groups.filter { $0.catalogKind != nil }.map { group in
                var group = group
                group.items = group.items.map(withLocalSources)
                return group
            }
            return result
        }
    }

    private func ensureLocalServerId() async throws {
        if localServerId == nil { localServerId = try decode(ServerInfo.self, try await request("server", authenticated: false)).id }
    }

    // The local server is reached through the address the user signed in with, not its advertised public one.
    private func withLocalSources(_ card: ItemCard) -> ItemCard {
        var card = card
        card.sources = card.sources.map { source in
            var source = source
            if source.serverId == localServerId { source.serverUrl = nil }
            return source
        }
        return card
    }

    func filterOptions(kind: CatalogKind, category: String, query: String, library: String?, server: String? = nil, selected: [String], locale: String) async throws -> FilterOptions {
        try await locked {
            var items = [
                URLQueryItem(name: "category", value: category), URLQueryItem(name: "query", value: query),
                URLQueryItem(name: "locale", value: locale), URLQueryItem(name: "selected", value: selected.joined(separator: ",")),
            ]
            if let library { items.append(URLQueryItem(name: "library", value: library)) }
            if let server { items.append(URLQueryItem(name: "server", value: server)) }
            let result = try decode(FilterOptions.self, try await request("kinds/\(kind.rawValue)/filters?\(queryString(items))"))
            for (key, options) in result.options { for option in options { filterLabels["\(key):\(option.id)"] = option.label } }
            return result
        }
    }

    /// The whole list of a short filter category, read through [load] and kept in memory for [filterCacheSeconds].
    /// A list missing unavailable servers is not kept, so the next opening asks again.
    func cachedFilterOptions(kind: CatalogKind, category: String, library: String?, locale: String,
                             load: () async throws -> FilterOptions) async throws -> FilterOptions {
        let key = [kind.rawValue, category, library ?? "", locale].joined(separator: "\u{0}")
        if let cached = filterCache[key], clock().timeIntervalSince(cached.0) < filterCacheSeconds { return cached.1 }
        let loaded = try await load()
        if loaded.unavailableServers == 0 { filterCache[key] = (clock(), loaded) }
        return loaded
    }

    func filterOptionLabel(category: String, id: String) -> String { filterLabels["\(category):\(id)"] ?? id }

    /// Names a filter value picked outside the filter dialog, such as a person of a detail page.
    func rememberFilterLabel(category: String, id: String, label: String) { filterLabels["\(category):\(id)"] = label }

    func item(_ id: String, source: ServerRef? = nil) async throws -> ItemDetail {
        try await locked { try decode(ItemDetail.self, try await sourceRequest(source, "items/\(id)")) }
    }

    func start(versionId: String, position: Double, caps: ClientCaps, source: ServerRef? = nil, audioIndex: Int? = nil,
               subtitleIndex: Int? = nil, externalSubtitleId: String? = nil) async throws -> PlaybackSession {
        try await locked {
            let body = PlaybackRequest(versionId: versionId, start: position, caps: caps, audioIndex: audioIndex,
                                       subtitleIndex: subtitleIndex, externalSubtitleId: externalSubtitleId)
            return try decode(PlaybackSession.self, try await sourceRequest(source, "playback/sessions", method: "POST", body: encode(body)))
        }
    }

    /// Searches OpenSubtitles through the server holding the file.
    func searchSubtitles(itemId: String, versionId: String, language: String, source: ServerRef? = nil) async throws -> [SubtitleResult] {
        try await locked {
            try await onlineSubtitles {
                let items = [URLQueryItem(name: "versionId", value: versionId), URLQueryItem(name: "language", value: language)]
                return try decode(SubtitleSearchResponse.self, try await sourceRequest(source, "items/\(itemId)/subtitles/search?\(queryString(items))")).results
            }
        }
    }

    /// Stores a found subtitle on the server; it is then listed in the version's externalSubtitles.
    func downloadSubtitle(itemId: String, versionId: String, result: SubtitleResult, source: ServerRef? = nil) async throws -> ExternalSubtitle {
        try await locked {
            try await onlineSubtitles {
                let body = SubtitleDownloadRequest(versionId: versionId, fileId: result.fileId, language: result.language,
                                                   release: result.release, hearingImpaired: result.hearingImpaired)
                return try decode(ExternalSubtitle.self, try await sourceRequest(source, "items/\(itemId)/subtitles", method: "POST", body: encode(body)))
            }
        }
    }

    // The server answers 429 once the OpenSubtitles quota is used up, 409 or 502 when the service is not usable.
    private func onlineSubtitles<T>(_ action: () async throws -> T) async throws -> T {
        do {
            return try await action()
        } catch let error as ClientError {
            switch error.status {
            case 429: throw ClientError(failure: .subtitlesQuota, status: error.status)
            case 409, 502: throw ClientError(failure: .subtitlesOnline, status: error.status)
            default: throw error
            }
        }
    }

    func stop(_ id: String, source: ServerRef? = nil) async throws {
        try await locked {
            do {
                _ = try await sourceRequest(source, "playback/sessions/\(id)", method: "DELETE")
            } catch let error as ClientError where error.failure == .notFound {
                // Expired sessions are already stopped; deletion is idempotent for the client.
            }
        }
    }

    func setWatched(_ id: String, watched: Bool, source: ServerRef? = nil) async throws {
        try await locked { _ = try await sourceRequest(source, "items/\(id)/watched", method: watched ? "POST" : "DELETE") }
    }

    func progress(_ id: String, position: Double, duration: Double, source: ServerRef? = nil, selection: PlaybackSelection? = nil) async throws {
        try await locked {
            let body = ProgressRequest(positionSeconds: position, durationSeconds: duration, selection: selection)
            _ = try await sourceRequest(source, "items/\(id)/progress", method: "PUT", body: encode(body))
        }
    }

    /// The absolute URL of a path the server returned, which must stay on the server it came from.
    func mediaUrl(_ path: String, source: ServerRef? = nil) throws -> URL {
        let origin: URL
        if let remote = source?.remoteUrl { origin = try serverUrl(remote) }
        else if let base { origin = base }
        else { throw ClientError(failure: .session) }
        guard let url = URL(string: path, relativeTo: origin)?.absoluteURL else { throw ClientError(failure: .response) }
        guard url.scheme == origin.scheme, url.host == origin.host, url.port == origin.port, url.user == nil, url.password == nil else {
            throw ClientError(failure: .response)
        }
        return url
    }

    /// Images may be served from elsewhere (TMDB) when the server sends an absolute address.
    func posterUrl(_ path: String, source: ServerRef? = nil) -> URL? {
        if source == nil, let absolute = URL(string: path), let scheme = absolute.scheme, ["http", "https"].contains(scheme.lowercased()),
           absolute.host != nil, absolute.user == nil, absolute.password == nil {
            return absolute
        }
        return try? mediaUrl(path, source: source)
    }

    /// Fetches a session's WebVTT subtitle, waiting while the server prepares it (202). While the session is still
    /// writing it, the server sends the cues so far with `X-Subtitles-Complete: false`: fetch it again later.
    func subtitleFile(_ path: String, source: ServerRef? = nil) async throws -> SubtitleFile {
        let url = try mediaUrl(path, source: source)
        let deadline = Date().addingTimeInterval(60)
        while Date() < deadline {
            let reply = try await execute(URLRequest(url: url))
            switch reply.status {
            case 200:
                let text = String(decoding: reply.body, as: UTF8.self)
                guard text.drop(while: { $0.isWhitespace || $0 == "\u{FEFF}" }).hasPrefix("WEBVTT") else {
                    throw ClientError(failure: .subtitles, status: reply.status)
                }
                return SubtitleFile(vtt: text, complete: reply.header("X-Subtitles-Complete") != "false")
            case 202:
                try await Task.sleep(nanoseconds: 500_000_000)
            default:
                throw ClientError(failure: .subtitles, status: reply.status)
            }
        }
        throw ClientError(failure: .subtitles)
    }

    /// Fetches a playlist, which also keeps a paused or prepared server session alive. Returns the HTTP status.
    func touch(_ url: URL) async -> Int? {
        try? await execute(URLRequest(url: url)).status
    }

    private func sourceRequest(_ source: ServerRef?, _ path: String, method: String = "GET", body: Data? = nil, retried: Bool = false) async throws -> Data {
        guard let source, let address = source.remoteUrl else { return try await request(path, method: method, body: body) }
        let peer = try serverUrl(address)
        let token: FederatedToken
        if let cached = peerTokens[source.serverId], let expiry = parseDate(cached.expiresAt), expiry.timeIntervalSince(clock()) > 30 {
            token = cached
        } else {
            token = try decode(FederatedToken.self, try await request("me/federation-token", method: "POST", body: encode(["audience": source.serverId])))
            peerTokens[source.serverId] = token
        }
        guard let url = URL(string: "api/v1/\(path)", relativeTo: peer)?.absoluteURL else { throw ClientError(failure: .url) }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer \(token.token)", forHTTPHeaderField: "Authorization")
        attach(body, method: method, to: &request)
        let reply = try await execute(request)
        if reply.status == 401 && !retried {
            peerTokens.removeValue(forKey: source.serverId)
            return try await sourceRequest(source, path, method: method, body: body, retried: true)
        }
        guard (200...299).contains(reply.status) else {
            throw ClientError(failure: reply.status == 404 ? .notFound : .server, status: reply.status)
        }
        return reply.body
    }

    private func parseDate(_ value: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: value) { return date }
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.date(from: value)
    }

    private func encode<T: Encodable>(_ value: T) throws -> Data {
        do { return try encoder.encode(value) } catch { throw ClientError(failure: .response) }
    }

    private func decode<T: Decodable>(_ type: T.Type, _ body: Data) throws -> T {
        do { return try decoder.decode(type, from: body) } catch { throw ClientError(failure: .response) }
    }

    private func queryString(_ items: [URLQueryItem]) -> String {
        var components = URLComponents()
        components.queryItems = items
        // "+" is a space for the server's form decoding: it must be escaped in values.
        return (components.percentEncodedQuery ?? "").replacingOccurrences(of: "+", with: "%2B")
    }

    private func apply(_ value: Session) throws {
        guard !value.refreshToken.isEmpty, !value.accessToken.isEmpty, let base else { throw ClientError(failure: .response) }
        do {
            try store.save(StoredSession(server: base.absoluteString, refreshToken: value.refreshToken))
        } catch {
            session = nil
            try? store.clear()
            throw error
        }
        session = value
    }

    private func rotate(_ token: String) async throws {
        do {
            try apply(decode(Session.self, try await request("auth/refresh", method: "POST", body: encode(["refreshToken": token]), authenticated: false)))
        } catch let error as ClientError where error.status == 401 {
            session = nil
            try? store.clear()
            throw ClientError(failure: .session)
        }
    }

    private func request(_ path: String, method: String = "GET", body: Data? = nil, authenticated: Bool = true, retried: Bool = false) async throws -> Data {
        guard let origin = base else { throw ClientError(failure: .session) }
        guard let url = URL(string: "api/v1/\(path)", relativeTo: origin)?.absoluteURL else { throw ClientError(failure: .url) }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if authenticated {
            guard let token = session?.accessToken else { throw ClientError(failure: .session) }
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        attach(body, method: method, to: &request)
        let reply = try await execute(request)
        if reply.status == 401 && authenticated && !retried {
            guard let refresh = session?.refreshToken else { throw ClientError(failure: .session) }
            try await rotate(refresh)
            return try await self.request(path, method: method, body: body, authenticated: true, retried: true)
        }
        guard (200...299).contains(reply.status) else {
            let failure: Failure
            switch reply.status {
            case 401: failure = authenticated ? .session : .credentials
            case 404: failure = .notFound
            case 429: failure = .rateLimited
            case 503: failure = .busy
            default: failure = .server
            }
            if failure == .session {
                session = nil
                try? store.clear()
            }
            throw ClientError(failure: failure, status: reply.status)
        }
        return reply.body
    }

    private func attach(_ body: Data?, method: String, to request: inout URLRequest) {
        if let body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        } else if method == "POST" || method == "PUT" {
            request.httpBody = Data()
        }
    }

    // A request that never reached the server, or one safe to repeat, is sent again once: a pooled connection may
    // have been closed by the server or a proxy just before being reused. POST is never repeated.
    private func execute(_ request: URLRequest) async throws -> HttpReply {
        do {
            return try await send(request)
        } catch let error as ClientError where error.failure == .network && ["GET", "PUT", "DELETE"].contains(request.httpMethod ?? "GET") {
            return try await send(request)
        }
    }

    private func send(_ request: URLRequest) async throws -> HttpReply {
        do {
            let (data, response) = try await http.data(for: request)
            guard let response = response as? HTTPURLResponse else { throw ClientError(failure: .network) }
            return HttpReply(status: response.statusCode, body: data, headers: response.allHeaderFields)
        } catch let error as ClientError {
            throw error
        } catch is CancellationError {
            throw CancellationError()
        } catch let error as URLError where error.code == .cancelled {
            throw CancellationError()
        } catch {
            throw ClientError(failure: .network)
        }
    }
}

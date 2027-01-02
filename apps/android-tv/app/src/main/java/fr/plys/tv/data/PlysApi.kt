package fr.plys.tv.data

import fr.plys.tv.BuildConfig
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class Failure {
    URL, NETWORK, CREDENTIALS, SESSION, SETUP, DEVICE_LOGIN, BUSY, RATE_LIMITED, NOT_FOUND, HOME_UNAVAILABLE, SUBTITLES, SUBTITLES_QUOTA,
    SUBTITLES_ONLINE, STORAGE, RESPONSE, SERVER, NOT_PLYS,
}

class ClientException(val failure: Failure, val status: Int = 0, cause: Throwable? = null) :
    Exception(failure.name, cause)

/** A session's WebVTT subtitle; an incomplete one is still being written and is fetched again later. */
data class SubtitleFile(val vtt: String, val complete: Boolean)

private data class HttpReply(val status: Int, val body: String, val headers: Headers) {
    fun header(name: String): String? = headers[name]
}

interface SessionStore {
    fun read(): SavedAccounts
    fun save(accounts: SavedAccounts)
    fun clear()
    /** The server last signed in to, kept once signed out. */
    fun server(): String
}

/** Sent with every API request; the server records the platform of playback sessions from it. */
val USER_AGENT = "${BuildConfig.CLIENT_NAME}/${BuildConfig.VERSION_NAME}"

fun serverUrl(value: String): HttpUrl {
    val url = value.trim().toHttpUrlOrNull() ?: throw ClientException(Failure.URL)
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
        throw ClientException(Failure.URL)
    }
    if (url.encodedPath.trimEnd('/') !in listOf("", "/api/v1")) throw ClientException(Failure.URL)
    return url.newBuilder().encodedPath("/").build()
}

class PlysApi(
    private val store: SessionStore,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        // OkHttp would silently resend any request, refresh tokens included; idempotent ones are retried below.
        .retryOnConnectionFailure(false)
        // Idle connections outlive proxies by default (OkHttp keeps them 5 min, nginx closes them after 75 s):
        // the next request then fails on a connection the server already closed.
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .build(),
    private val clock: () -> Long = System::currentTimeMillis,
    // Sign-in first checks the server: an address that never answers must fail quickly, not after every timeout.
    private val probeTimeoutMillis: Long = 10_000,
    private val logoutTimeoutMillis: Long = 5_000,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    // Outlives the screens that start its work, so that leaving the player does not cancel a save.
    // Saves nobody waits for: an unexpected failure only loses the save instead of crashing the app.
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private var base: HttpUrl? = null
    private var session: Session? = null
    /** The accounts of the store, once read. */
    private var saved: SavedAccounts? = null
    private var localServerId: String? = null
    private var localServerName: String? = null
    private val peerTokens = mutableMapOf<String, FederatedToken>()
    private val filterLabels = mutableMapOf<String, String>()
    private val filterCache = mutableMapOf<String, Pair<Long, FilterOptions>>()
    val signedIn: Boolean get() = session != null
    val savedServer: String get() = store.server()
    /** The accounts signed in on this device, in the order they were added. */
    val accounts: List<Account> get() = saved?.let { all ->
        all.sessions.mapIndexed { index, stored ->
            Account(stored.server, stored.user?.id, stored.user?.name ?: stored.server.toHttpUrlOrNull()?.host ?: stored.server,
                avatarUrl(stored), signedIn && index == all.current)
        }
    }.orEmpty()
    /** The signed-in user's preference, as the server last returned it. */
    val autoplayNext: Boolean get() = session?.user?.autoplayNext ?: false
    /** The track rules of the signed-in user, with those learnt on this device not yet saved. */
    val trackPreferences: TrackPreferences get() = session?.user?.trackPreferences ?: TrackPreferences()

    // Rotation is serialized with all API calls; a refresh token must never be submitted twice.
    private suspend fun <T> locked(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { action() }
    }

    suspend fun restore(): Boolean = locked {
        val stored = store.read().also { saved = it }.currentSession ?: return@locked false
        reopen(stored)
        true
    }

    /** Signs in to one more account; the one in use stays open until this one is. */
    suspend fun login(server: String, username: String, password: String) = locked {
        val origin = connect(server)
        open(origin, decode<Session>(request(
            "auth/login", "POST", json.encodeToString(LoginRequest(username, password)), false, origin = origin,
        )))
    }

    /** Uses another account of this device. The one in use stays open when the server of [account] cannot be reached. */
    suspend fun switchAccount(account: Account) = locked {
        reopen(find(account) ?: throw ClientException(Failure.SESSION))
    }

    private fun savedAccounts(): SavedAccounts =
        saved ?: (try { store.read() } catch (_: ClientException) { SavedAccounts() }).also { saved = it }

    private fun find(account: Account): StoredSession? =
        savedAccounts().sessions.find { it.server == account.server && it.user?.id == account.userId }

    /** The avatar is public, like posters; its date changes the address when the user picks another one. */
    private fun avatarUrl(stored: StoredSession): String? {
        val user = stored.user ?: return null
        val version = user.avatarUpdatedAt ?: return null
        return stored.server.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("api/v1/images/avatars")
            ?.addPathSegment(user.id)?.addQueryParameter("v", version)?.build()?.toString()
    }

    /** Checks that a Plys server, already set up, answers at [server], before any credential is sent to it. */
    private suspend fun connect(server: String): HttpUrl {
        val origin = serverUrl(server)
        if (probe(origin).needsSetup) throw ClientException(Failure.SETUP)
        return origin
    }

    /**
     * Reads the setup status of a server not yet known to answer: a silent address is a network failure,
     * and anything that does not answer like Plys (another site, a redirect, a missing API) is [Failure.NOT_PLYS].
     */
    private suspend fun probe(origin: HttpUrl): SetupStatus {
        val text = try {
            withTimeoutOrNull(probeTimeoutMillis) { request("setup/status", authenticated = false, origin = origin) }
                ?: throw ClientException(Failure.NETWORK)
        } catch (error: ClientException) {
            throw when {
                error.failure == Failure.NETWORK || error.failure == Failure.RATE_LIMITED -> error
                // A proxy in front of a stopped server answers 502, 503 or 504.
                error.status in 502..504 -> ClientException(Failure.NETWORK, error.status, error)
                else -> ClientException(Failure.NOT_PLYS, error.status, error)
            }
        }
        return try {
            decode<SetupStatus>(text)
        } catch (error: ClientException) {
            throw ClientException(Failure.NOT_PLYS, cause = error)
        }
    }

    /** Starts a sign-in approved from a phone; [pollDeviceLogin] then waits for the approval. */
    suspend fun startDeviceLogin(server: String): DeviceLogin = locked {
        val origin = connect(server)
        val start = decode<DeviceLoginStart>(request("auth/device", "POST", json.encodeToString(DeviceLoginRequest()), false, origin = origin))
        // Without a public URL the phone opens the address the TV uses, which reaches the same server.
        val verification = start.verificationUrl.takeIf { it.isNotBlank() }?.toHttpUrlOrNull()
            ?: origin.newBuilder().addPathSegment("link").addQueryParameter("code", start.userCode).build()
        DeviceLogin(
            deviceCode = start.deviceCode,
            userCode = start.userCode,
            verificationUrl = verification.toString(),
            manualUrl = verification.newBuilder().query(null).build().toString(),
            intervalMillis = start.interval.coerceIn(1, 60) * 1000L,
            server = origin.toString(),
        )
    }

    /**
     * Asks once whether the phone approved [login]: true once signed in, false while waiting.
     * Throws [Failure.DEVICE_LOGIN] when the request expired, was declined or already used: the server tells, so the
     * TV's own clock, often wrong, never decides.
     */
    suspend fun pollDeviceLogin(login: DeviceLogin): Boolean = locked {
        val origin = serverUrl(login.server)
        val body = try {
            request("auth/device/token", "POST", json.encodeToString(DeviceTokenRequest(login.deviceCode)), false, origin = origin)
        } catch (error: ClientException) {
            when (error.status) {
                409 -> return@locked false
                404 -> throw ClientException(Failure.DEVICE_LOGIN, error.status, error)
                else -> throw error
            }
        }
        open(origin, decode<Session>(body))
        true
    }

    /** Signs out of [account], or of the one in use; the other accounts stay signed in, and none of them is opened. */
    suspend fun logout(account: Account? = null) = locked {
        val current = savedAccounts().currentSession
        val target = if (account == null) current else find(account)
        // Signing out always succeeds on the device, even when the server cannot be told.
        if (target != null) withTimeoutOrNull(logoutTimeoutMillis) {
            try {
                request("auth/logout", "POST", json.encodeToString(RefreshRequest(target.refreshToken)), false, origin = serverUrl(target.server))
            } catch (_: ClientException) {}
        }
        if (account == null || target != null && target == current) {
            session = null
            forgetServer()
        }
        keep(if (target == null) savedAccounts() else savedAccounts().without(target))
    }

    /** Forgets what was read for the account in use, before another one is. */
    private fun forgetServer() {
        peerTokens.clear()
        filterLabels.clear()
        synchronized(filterCache) { filterCache.clear() }
        localServerId = null
        localServerName = null
    }

    /** Saves the auto next preference on the server, where the web player reads it too, and returns the saved value. */
    suspend fun setAutoplayNext(enabled: Boolean): Boolean = locked {
        val user = decode<User>(request("me", "PATCH", json.encodeToString(AutoplayRequest(enabled))))
        session = session?.copy(user = user)
        user.autoplayNext
    }

    /**
     * Applies track rules learnt from the user's choices at once, then saves them on the server in the background, which
     * merges them with the rules learnt on other devices. A failed save only loses these rules.
     */
    fun learnTrackRules(patch: TrackRulesPatch) {
        val current = session ?: return
        val origin = base
        session = current.copy(user = current.user.copy(trackPreferences = current.user.trackPreferences.merge(patch)))
        background.launch {
            try {
                locked {
                    // Another account may have been opened meanwhile: the rules are not its own.
                    if (session?.user?.id != current.user.id || base != origin) return@locked
                    val user = decode<User>(request("me", "PATCH", json.encodeToString(TrackPreferencesRequest(patch))))
                    session = session?.copy(user = user)
                }
            } catch (_: ClientException) {
            } catch (_: IOException) {
            }
        }
    }

    /** Public identity of the signed-in server, shown at the bottom of the side rail. */
    suspend fun serverInfo(): ServerInfo = locked {
        readServerInfo()
    }

    private suspend fun readServerInfo(): ServerInfo = decode<ServerInfo>(request("server", authenticated = false)).also {
        localServerId = it.id
        localServerName = it.name
    }

    /** The signed-in server, to name it on the items opened without their source. */
    suspend fun localSource(): ServerRef = locked {
        val id = localServerId
        val name = localServerName
        if (id != null && name != null) ServerRef(id, name) else readServerInfo().let { ServerRef(it.id, it.name) }
    }

    suspend fun libraries(): List<Library> = locked {
        decode<LibraryList>(request("libraries")).items
    }

    /** The libraries of one kind on every server, local ones first; older servers answer 404. */
    suspend fun kindLibraries(kind: CatalogKind): List<KindLibrary> = locked {
        decode<KindLibraryList>(request("kinds/${kind.value}/libraries")).items
    }

    suspend fun setLibraryPinned(id: String, pinned: Boolean) = locked {
        request("libraries/$id/pin", if (pinned) "PUT" else "DELETE")
        Unit
    }

    suspend fun items(libraryId: String, offset: Int): ItemPage = locked {
        decode(request("libraries/$libraryId/items?sort=title&offset=$offset&limit=40"))
    }

    /** The latest titles of a library of this server, with its number of titles. */
    suspend fun latest(libraryId: String, limit: Int): ItemPage = locked {
        decode(request("libraries/$libraryId/items?sort=added&limit=$limit"))
    }

    suspend fun home(): HomeResponse = locked {
        try { decode(request("me/home")) }
        catch (error: ClientException) {
            if (error.status == 404) throw ClientException(Failure.HOME_UNAVAILABLE, error.status, error)
            throw error
        }
    }

    /** The watchlist across the server and its peers; local entries come without a server URL, like the home rails. */
    suspend fun watchlist(): WatchlistResponse = locked { decode(request("me/watchlist")) }

    suspend fun setWatchlisted(id: String, listed: Boolean, source: ServerRef? = null) = locked {
        sourceRequest(source, "items/$id/watchlist", if (listed) "POST" else "DELETE")
        Unit
    }

    /** The copies of a title on the user's server and its paired servers, and whether any of them is in the watchlist. */
    suspend fun titleSources(kind: String, tmdbId: Int): TitleSources = locked {
        decode(request("kinds/$kind/titles/$tmdbId/sources"))
    }

    /** Whether any copy of a title is in the watchlist, on the user's server or a paired one. */
    suspend fun titleInWatchlist(kind: String, tmdbId: Int): Boolean = titleSources(kind, tmdbId).inWatchlist

    /** Removes a title from the watchlist on every server, whichever copy was added. */
    suspend fun removeTitleFromWatchlist(kind: String, tmdbId: Int) = locked {
        request("kinds/$kind/titles/$tmdbId/watchlist", "DELETE")
        Unit
    }

    suspend fun catalogCount(kind: CatalogKind): CatalogCount {
        val page = catalog(CatalogQuery(kind), limit = 1)
        return CatalogCount(page.total, page.unavailableServers > 0)
    }

    suspend fun catalog(query: CatalogQuery, limit: Int = 40): ItemPage = locked {
        if (localServerId == null) localServerId = decode<ServerInfo>(request("server", authenticated = false)).id
        val params = checkNotNull(base).newBuilder().addQueryParameter("query", query.query)
            .addQueryParameter("sort", query.sort).addQueryParameter("offset", query.offset.toString())
            .addQueryParameter("limit", limit.toString())
        query.libraryId?.let { params.addQueryParameter("library", it) }
        query.serverId?.let { params.addQueryParameter("server", it) }
        if (query.reverse) params.addQueryParameter("reverse", "true")
        if (query.filters.count > 0) params.addQueryParameter("filters", Json.encodeToString(query.filters))
        val page = decode<ItemPage>(request("kinds/${query.kind.value}/items?${params.build().encodedQuery}"))
        page.copy(items = page.items.map(::withLocalSources))
    }

    /** Movies of a TMDB saga on this server and its peers, oldest first; peers that do not know sagas are left out. */
    suspend fun tmdbCollection(collectionId: Int, metadataLanguage: String?): List<ItemCard> = locked {
        if (localServerId == null) localServerId = decode<ServerInfo>(request("server", authenticated = false)).id
        val params = checkNotNull(base).newBuilder().addQueryParameter("sort", "release").addQueryParameter("limit", "100")
            .addQueryParameter("filters", "{\"tmdbCollections\":[$collectionId]}")
        metadataLanguage?.let { params.addQueryParameter("preferMetadataLanguage", it) }
        decode<ItemPage>(request("kinds/movies/items?${params.build().encodedQuery}")).items.map(::withLocalSources)
    }

    /** Titles of every kind, on this server and its peers, whose title contains [query]; at most [limit] per kind. */
    suspend fun search(query: String, limit: Int = 20): SearchResult = locked {
        if (localServerId == null) localServerId = decode<ServerInfo>(request("server", authenticated = false)).id
        val params = checkNotNull(base).newBuilder().addQueryParameter("query", query.trim()).addQueryParameter("limit", limit.toString())
        val result = decode<SearchResult>(request("search?${params.build().encodedQuery}"))
        result.copy(groups = result.groups.filter { it.catalogKind != null }.map { group -> group.copy(items = group.items.map(::withLocalSources)) })
    }

    // The local server is reached through the address the user signed in with, not its advertised public one.
    private fun withLocalSources(card: ItemCard) = card.copy(sources = card.sources.map { source ->
        if (source.serverId == localServerId) source.copy(serverUrl = null) else source
    })

    suspend fun filterOptions(kind: CatalogKind, category: String, query: String, library: String?, selected: List<String>, locale: String, server: String? = null): FilterOptions = locked {
        val params = checkNotNull(base).newBuilder().addQueryParameter("category", category)
            .addQueryParameter("query", query).addQueryParameter("locale", locale)
            .addQueryParameter("selected", selected.joinToString(","))
        library?.let { params.addQueryParameter("library", it) }
        server?.let { params.addQueryParameter("server", it) }
        decode<FilterOptions>(request("kinds/${kind.value}/filters?${params.build().encodedQuery}")).also { result ->
            result.options.forEach { (key, options) -> options.forEach { filterLabels["$key:${it.id}"] = it.label } }
        }
    }

    /**
     * The whole list of a short filter category, read through [load] and kept in memory for [FILTER_CACHE_MILLIS].
     * A list missing unavailable servers is not kept, so the next opening asks again.
     */
    suspend fun cachedFilterOptions(kind: CatalogKind, category: String, library: String?, locale: String, load: suspend () -> FilterOptions): FilterOptions {
        val key = listOf(kind.value, category, library.orEmpty(), locale).joinToString("\u0000")
        synchronized(filterCache) { filterCache[key]?.takeIf { clock() - it.first < FILTER_CACHE_MILLIS }?.let { return it.second } }
        return load().also { if (it.unavailableServers == 0) synchronized(filterCache) { filterCache[key] = clock() to it } }
    }

    fun filterOptionLabel(category: String, id: String): String = filterLabels["$category:$id"] ?: id

    /** Names a filter value picked outside the filter dialog, such as a person of a detail page. */
    fun rememberFilterLabel(category: String, id: String, label: String) { filterLabels["$category:$id"] = label }

    suspend fun item(id: String, source: ServerRef? = null): ItemDetail = locked {
        decode(sourceRequest(source, "items/$id"))
    }

    suspend fun start(
        versionId: String, position: Double, caps: ClientCaps, source: ServerRef? = null, audioIndex: Int? = null,
        subtitleIndex: Int? = null, externalSubtitleId: String? = null,
    ): PlaybackSession = locked {
        decode(sourceRequest(source, "playback/sessions", "POST",
            json.encodeToString(PlaybackRequest(versionId, position, caps, audioIndex, subtitleIndex, externalSubtitleId))))
    }

    /** Searches OpenSubtitles through the server holding the file. */
    suspend fun searchSubtitles(itemId: String, versionId: String, language: String, source: ServerRef? = null): List<SubtitleResult> = locked {
        onlineSubtitles {
            decode<SubtitleSearchResponse>(sourceRequest(source, "items/$itemId/subtitles/search?versionId=$versionId&language=$language")).results
        }
    }

    /** Stores a found subtitle on the server; it is then listed in the version's externalSubtitles. */
    suspend fun downloadSubtitle(itemId: String, versionId: String, result: SubtitleResult, source: ServerRef? = null): ExternalSubtitle = locked {
        onlineSubtitles {
            decode(sourceRequest(source, "items/$itemId/subtitles", "POST", json.encodeToString(
                SubtitleDownloadRequest(versionId, result.fileId, result.language, result.release, result.hearingImpaired))))
        }
    }

    // The server answers 429 once the OpenSubtitles quota is used up, 409 or 502 when the service is not usable.
    private inline fun <T> onlineSubtitles(action: () -> T): T = try {
        action()
    } catch (error: ClientException) {
        throw when (error.status) {
            429 -> ClientException(Failure.SUBTITLES_QUOTA, error.status, error)
            409, 502 -> ClientException(Failure.SUBTITLES_ONLINE, error.status, error)
            else -> error
        }
    }

    suspend fun stop(id: String, source: ServerRef? = null) = locked {
        try {
            sourceRequest(source, "playback/sessions/$id", "DELETE")
        } catch (error: ClientException) {
            // Expired sessions are already stopped; deletion is idempotent for the client.
            if (error.failure != Failure.NOT_FOUND) throw error
        }
        Unit
    }

    suspend fun setWatched(id: String, watched: Boolean, source: ServerRef? = null) = locked {
        sourceRequest(source, "items/$id/watched", if (watched) "POST" else "DELETE")
        Unit
    }

    suspend fun progress(id: String, position: Double, duration: Double, source: ServerRef? = null, selection: PlaybackSelection? = null) = locked {
        sourceRequest(source, "items/$id/progress", "PUT", json.encodeToString(ProgressRequest(position, duration, selection)))
        Unit
    }

    fun mediaUrl(path: String, source: ServerRef? = null): String {
        val origin = source?.serverUrl?.takeIf { it.isNotBlank() }?.let(::serverUrl) ?: base ?: throw ClientException(Failure.SESSION)
        val url = origin.resolve(path) ?: throw ClientException(Failure.RESPONSE)
        if (url.scheme != origin.scheme || url.host != origin.host || url.port != origin.port ||
            url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw ClientException(Failure.RESPONSE)
        }
        return url.toString()
    }

    fun posterUrl(path: String, source: ServerRef? = null): String {
        if (source != null) return mediaUrl(path, source)
        val absolute = path.toHttpUrlOrNull()
        if (absolute != null && absolute.username.isEmpty() && absolute.password.isEmpty()) return absolute.toString()
        return mediaUrl(path)
    }

    /**
     * Fetches a session's WebVTT subtitle, waiting while the server prepares it (202). While the session is still
     * writing it, the server sends the cues so far with `X-Subtitles-Complete: false`: fetch it again later.
     */
    suspend fun subtitleFile(path: String, source: ServerRef? = null): SubtitleFile {
        val url = mediaUrl(path, source)
        return withTimeoutOrNull(60_000) {
            var file: SubtitleFile? = null
            while (file == null) {
                val reply = execute(Request.Builder().url(url).build())
                when (reply.status) {
                    200 -> {
                        if (!reply.body.trimStart().startsWith("WEBVTT")) throw ClientException(Failure.SUBTITLES, reply.status)
                        file = SubtitleFile(reply.body, reply.header("X-Subtitles-Complete") != "false")
                    }
                    202 -> delay(500)
                    else -> throw ClientException(Failure.SUBTITLES, reply.status)
                }
            }
            file
        } ?: throw ClientException(Failure.SUBTITLES)
    }

    private suspend fun sourceRequest(source: ServerRef?, path: String, method: String = "GET", body: String? = null, retried: Boolean = false): String {
        val address = source?.serverUrl?.takeIf { it.isNotBlank() } ?: return request(path, method, body)
        val peer = serverUrl(address)
        val cached = peerTokens[source.serverId]
        val valid = cached != null && runCatching { Instant.parse(cached.expiresAt).epochSecond - Instant.now().epochSecond > 30 }.getOrDefault(false)
        val token = if (valid) cached!! else decode<FederatedToken>(request("me/federation-token", "POST", json.encodeToString(mapOf("audience" to source.serverId)))).also { peerTokens[source.serverId] = it }
        val builder = Request.Builder().url(checkNotNull(peer.resolve("api/v1/$path")))
            .header("Accept", "application/json").header("Authorization", "Bearer ${token.token}")
        builder.method(method, when { body != null -> body.toRequestBody("application/json".toMediaType()); method == "POST" || method == "PUT" -> "".toRequestBody(); else -> null })
        val (status, text) = execute(builder.build())
        if (status == 401 && !retried) { peerTokens.remove(source.serverId); return sourceRequest(source, path, method, body, true) }
        if (status !in 200..299) throw ClientException(if (status == 404) Failure.NOT_FOUND else Failure.SERVER, status)
        return text
    }

    private inline fun <reified T> decode(body: String): T = try {
        json.decodeFromString<T>(body)
    } catch (error: SerializationException) {
        throw ClientException(Failure.RESPONSE, cause = error)
    }

    /** Makes [value] the session in use, on the server at [origin], and keeps it on the device. */
    private fun open(origin: HttpUrl, value: Session) {
        if (value.refreshToken.isBlank() || value.accessToken.isBlank()) throw ClientException(Failure.RESPONSE)
        val user = value.user
        val stored = StoredSession(origin.toString(), value.refreshToken,
            AccountUser(user.id, user.displayName.ifBlank { user.username }, user.avatarUpdatedAt))
        try {
            keep(savedAccounts().opened(stored))
        } catch (error: ClientException) {
            // The token kept on the device is no longer valid.
            forget(stored)
            throw error
        }
        if (base != origin || session?.user?.id != user.id) forgetServer()
        base = origin
        session = value
    }

    private fun keep(accounts: SavedAccounts) {
        if (accounts.sessions.isEmpty()) store.clear() else store.save(accounts)
        saved = accounts
    }

    /** Drops an account whose session is over, and closes it when it is the one in use. */
    private fun forget(stored: StoredSession) {
        val all = savedAccounts()
        if (all.currentSession?.isSameAccount(stored) != false) session = null
        val left = all.without(stored)
        try {
            keep(left)
        } catch (_: ClientException) {
            // A store that cannot be written must not keep a token already used.
            store.clear()
            saved = left
        }
    }

    /**
     * Opens a saved session with a new token. The server revokes a session whose token is used twice: the new one is
     * saved at once, and an account whose token is refused is dropped.
     */
    private suspend fun reopen(stored: StoredSession) {
        val origin = serverUrl(stored.server)
        val body = try {
            request("auth/refresh", "POST", json.encodeToString(RefreshRequest(stored.refreshToken)), false, origin = origin)
        } catch (error: ClientException) {
            if (error.status != 401) throw error
            forget(stored)
            throw ClientException(Failure.SESSION)
        }
        open(origin, decode(body))
    }

    private suspend fun request(
        path: String,
        method: String = "GET",
        body: String? = null,
        authenticated: Boolean = true,
        retried: Boolean = false,
        // Only a request without the session's token may go to another server than that of the session.
        origin: HttpUrl = base ?: throw ClientException(Failure.SESSION),
    ): String {
        val url = origin.resolve("api/v1/$path") ?: throw ClientException(Failure.URL)
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (authenticated) {
            val token = session?.accessToken ?: throw ClientException(Failure.SESSION)
            builder.header("Authorization", "Bearer $token")
        }
        builder.method(method, when {
            body != null -> body.toRequestBody("application/json".toMediaType())
            method == "POST" || method == "PUT" -> "".toRequestBody()
            else -> null
        })
        val response = execute(builder.build())
        val (status, text) = response
        if (status == 401 && authenticated && !retried) {
            reopen(savedAccounts().currentSession ?: throw ClientException(Failure.SESSION))
            return request(path, method, body, true, true)
        }
        if (status !in 200..299) {
            val failure = when (status) {
                401 -> if (authenticated) Failure.SESSION else Failure.CREDENTIALS
                404 -> Failure.NOT_FOUND
                429 -> Failure.RATE_LIMITED
                503 -> Failure.BUSY
                else -> Failure.SERVER
            }
            if (failure == Failure.SESSION) savedAccounts().currentSession?.let(::forget)
            throw ClientException(failure, status)
        }
        return text
    }

    // A request that never reached the server, or one safe to repeat, is sent again once: a pooled connection
    // may have been closed by the server or a proxy just before being reused. POST is never repeated.
    private suspend fun execute(request: Request): HttpReply {
        val identified = request.newBuilder().header("User-Agent", USER_AGENT).build()
        return try {
            send(identified)
        } catch (error: ClientException) {
            if (error.failure != Failure.NETWORK || request.method !in setOf("GET", "PUT", "DELETE")) throw error
            send(identified)
        }
    }

    private suspend fun send(request: Request): HttpReply = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(ClientException(Failure.NETWORK, cause = error))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { HttpReply(it.code, it.body?.string() ?: "", it.headers) }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(ClientException(Failure.NETWORK, cause = error))
                }
            }
        })
    }
}

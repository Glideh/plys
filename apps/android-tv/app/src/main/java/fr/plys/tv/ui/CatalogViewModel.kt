package fr.plys.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.plys.tv.data.personCatalogQuery
import fr.plys.tv.data.CastMember
import fr.plys.tv.PlysApplication
import fr.plys.tv.data.Account
import fr.plys.tv.data.ClientException
import fr.plys.tv.data.DeviceLogin
import fr.plys.tv.data.Failure
import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.ItemPage
import fr.plys.tv.data.KindLibrary
import fr.plys.tv.data.Library
import fr.plys.tv.data.CatalogKind
import fr.plys.tv.data.CatalogCount
import fr.plys.tv.data.CatalogQuery
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.WatchlistItem
import fr.plys.tv.data.WatchlistResponse
import fr.plys.tv.data.ItemCard
import fr.plys.tv.data.ServerRef
import fr.plys.tv.data.TitleCopy
import fr.plys.tv.data.Version
import fr.plys.tv.data.VersionChoice
import fr.plys.tv.data.MIN_SEARCH_LENGTH
import fr.plys.tv.data.SearchResult
import fr.plys.tv.data.PlaybackSelection
import fr.plys.tv.launcher.DeepLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface Screen {
    /** Shown at launch while a stored session is restored, so a signed-in user never sees the sign-in form. */
    data object Splash : Screen
    data object Login : Screen
    /** The accounts of this device: to switch between them, sign out of one or add another. */
    data object Accounts : Screen
    data object Libraries : Screen
    data class Home(val data: HomeResponse, val navigation: HomeNavigation = HomeNavigation()) : Screen
    data class Watchlist(val data: WatchlistResponse, val navigation: WatchlistNavigation = WatchlistNavigation()) : Screen
    /** The global search, opened from the rail: empty at first, back returns to where it was opened from. */
    data object Search : Screen
    /** [list] holds the titles loaded for [query]: each catalog screen keeps its own while it stays in the history. */
    data class Catalog(val library: Library, val page: ItemPage, val query: CatalogQuery, val list: CatalogList, val focusedId: String? = null,
        val focusedIndex: Int = 0, val focusedPosition: Int? = null) : Screen
    // target is the episode a series or season plays next: its versions drive the audio and subtitle choices.
    // copies are the items every server holds for a playable title, the shown one included: their versions are
    // offered together, and picking one held by another server shows that server's copy.
    data class Detail(
        val item: ItemDetail, val source: ServerRef? = null, val sources: List<ServerRef> = emptyList(),
        val selection: PlaybackSelection = PlaybackSelection(), val target: ItemDetail? = null,
        val copies: List<TitleCopy> = emptyList(),
    ) : Screen {
        val playable: ItemDetail get() = target ?: item

        /** Versions of the playable item across every server holding it, the heaviest first, the shown copy's always up to date. */
        val versionChoices: List<VersionChoice> get() {
            val shown = TitleCopy(source, playable)
            val all = if (target != null || copies.isEmpty()) listOf(shown) else copies.map { if (isShown(it)) shown else it }
            return all.flatMap { copy -> copy.item.versions.map { VersionChoice(copy, it) } }.sortedByDescending { it.version.size }
        }

        /** The other servers holding a series, which has no version to merge: it switches server as a whole. */
        val serverChoices: List<ServerRef> get() =
            if (item.children.isEmpty()) emptyList() else sources.filter { it.itemId.isNotBlank() && it.itemId != item.id }

        fun isShown(copy: TitleCopy): Boolean = copy.source?.serverId == source?.serverId && copy.item.id == item.id
    }
}

/** The global search, of the home screen and of the search page; [result] keeps the previous matches while a new search runs. */
data class SearchState(
    val query: String = "",
    val result: SearchResult? = null,
    val loading: Boolean = false,
    val error: ClientException? = null,
) {
    val term: String get() = query.trim()
    val active: Boolean get() = term.codePointCount(0, term.length) >= MIN_SEARCH_LENGTH
}

data class CatalogState(
    val screen: Screen = Screen.Splash,
    val loading: Boolean = false,
    val error: ClientException? = null,
    val canRetry: Boolean = true,
    val playback: ItemDetail? = null,
    val playbackPosition: Double = 0.0,
    val playbackSource: ServerRef? = null,
    val playbackSelection: PlaybackSelection = PlaybackSelection(),
    val libraries: List<Library> = emptyList(),
    /** Libraries offered by the catalog of each kind, those of the paired servers included. */
    val kindLibraries: Map<CatalogKind, List<KindLibrary>> = emptyMap(),
    val catalogCounts: Map<CatalogKind, CatalogCount> = emptyMap(),
    /** Latest additions of each kind, shown on the home screen. */
    val recent: Map<CatalogKind, List<ItemCard>> = emptyMap(),
    /** Latest additions of the libraries, by library id: their tiles on the home screen and the libraries page show them. */
    val libraryLatest: Map<String, ItemPage> = emptyMap(),
    val search: SearchState = SearchState(),
    /** The search entry of the rail was selected: the search page focuses its field and opens the keyboard. */
    val searchFocusRequested: Boolean = false,
    /** Searches validated by the account in use, most recent first, kept on this device between sessions. */
    val searchHistory: List<String> = emptyList(),
    /** Version of the signed-in server, empty until it answered. */
    val serverVersion: String = "",
    /** A sign-in waiting for a phone to approve it: the sign-in screen shows its code and QR code. */
    val phoneLogin: DeviceLogin? = null,
    /** The accounts signed in on this device, the one in use included. */
    val accounts: List<Account> = emptyList(),
) {
    val account: Account? get() = accounts.find { it.current }
}

private const val RECENT_ITEMS = 20
private const val LIBRARY_ITEMS = 3
private const val SEARCH_DEBOUNCE_MS = 350L

class CatalogViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    val api = (application as PlysApplication).api
    val updater = (application as PlysApplication).updater
    private val watchNext = (application as PlysApplication).watchNext
    private val searchHistoryStore = SearchHistoryStore(application)
    private val mutableState = MutableStateFlow(CatalogState())
    val state = mutableState.asStateFlow()
    private val history = mutableListOf<Screen>()
    private var retryAction: suspend () -> Unit = { restore() }
    private var activeJob: Job? = null
    private var countsJob: Job? = null
    private var libraryLatestJob: Job? = null
    private var kindLibrariesJob: Job? = null
    private var searchJob: Job? = null
    private var phoneLoginJob: Job? = null
    private var generation = 0
    /** Every catalog list created and not closed yet; one is closed as soon as no screen reachable with back holds it. */
    private val openLists = mutableSetOf<CatalogList>()
    /** A link the app was opened with, followed once the user is signed in and nothing is loading. */
    private var pendingLink: DeepLink? = null

    init {
        perform { restore() }
        viewModelScope.launch { state.collect { releaseCatalogLists(); followPendingLink() } }
    }

    fun openLink(link: DeepLink) {
        pendingLink = link
        followPendingLink()
    }

    private fun followPendingLink() {
        val state = mutableState.value
        if (state.loading || !api.signedIn || state.screen == Screen.Splash || state.screen == Screen.Login) return
        val link = pendingLink ?: return
        pendingLink = null
        val source = watchNext.source(link.serverId, link.itemId)
        when (link.action) {
            DeepLink.Action.PLAY -> playItem(link.itemId, source)
            DeepLink.Action.OPEN -> {
                if (state.playback != null) mutableState.value = state.copy(playback = null)
                openItem(link.itemId, source)
            }
        }
    }

    private suspend fun restore() {
        if (!api.signedIn && !api.restore()) {
            showSignedOut()
            return
        }
        loadHome()
        savedState.get<String>("catalogQuery")?.let { raw ->
            val stored = runCatching { Json.decodeFromString<CatalogQuery>(raw) }.getOrNull()
            if (stored != null) {
                val position = savedState.get<Int>("focusedPosition") ?: stored.offset
                val query = stored.copy(offset = position / 40 * 40)
                val page = api.catalog(query)
                navigate(Screen.Catalog(Library(query.kind.value, query.kind.value, query.kind.value), page, query, catalogList(query, page),
                    savedState["focusedItem"], position - query.offset, position.takeIf { savedState.get<String>("focusedItem") != null }))
            }
        }
    }

    /**
     * The server last typed on the sign-in form: the form leaves the screen while a phone sign-in is shown, and comes
     * back with this address rather than that of the last server signed in to.
     */
    val loginServer: String get() = savedState.get<String>("loginServer") ?: api.savedServer

    fun login(server: String, username: String, password: String) = perform(retryable = false) {
        savedState["loginServer"] = server
        cancelPhoneLogin()
        val previous = mutableState.value.account
        api.login(server, username, password)
        enterAccount(previous)
    }

    /** Shows a code and a QR code, then waits for a signed-in phone to approve the sign-in. */
    fun loginWithPhone(server: String) = perform(retryable = false) {
        savedState["loginServer"] = server
        cancelPhoneLogin()
        val login = api.startDeviceLogin(server)
        mutableState.value = mutableState.value.copy(phoneLogin = login)
        phoneLoginJob = viewModelScope.launch { waitForPhone(login) }
    }

    /** Back to the password form; the pending request simply expires on the server. */
    fun cancelPhoneLogin() {
        phoneLoginJob?.cancel()
        phoneLoginJob = null
        if (mutableState.value.phoneLogin != null) mutableState.value = mutableState.value.copy(phoneLogin = null)
    }

    private suspend fun waitForPhone(login: DeviceLogin) {
        try {
            do {
                delay(login.intervalMillis)
                val approved = try {
                    api.pollDeviceLogin(login)
                } catch (error: ClientException) {
                    // A dropped connection is retried at the next poll: only the server ends the request.
                    if (error.failure != Failure.NETWORK && error.failure != Failure.BUSY) throw error
                    false
                }
            } while (!approved)
        } catch (error: ClientException) {
            mutableState.value = mutableState.value.copy(phoneLogin = null, error = error)
            return
        }
        phoneLoginJob = null
        val previous = mutableState.value.account
        mutableState.value = mutableState.value.copy(phoneLogin = null)
        perform(retryable = false) { enterAccount(previous) }
    }

    /** Opens the home of the account just signed in to, without anything of the [previous] one. */
    private suspend fun enterAccount(previous: Account?) {
        if (previous != null) watchNext.clear()
        countsJob?.cancel()
        libraryLatestJob?.cancel()
        clearSearch()
        clearCatalogState()
        history.clear()
        // From here on the account is open: a failure is one of its home, which can be tried again.
        retryAction = { loadHome() }
        kindLibrariesJob?.cancel()
        mutableState.value = mutableState.value.withAccounts().copy(screen = Screen.Home(HomeResponse()), canRetry = true,
            libraries = emptyList(), kindLibraries = emptyMap(), catalogCounts = emptyMap(), recent = emptyMap(), libraryLatest = emptyMap(), serverVersion = "")
        loadHome()
    }

    /** Without an account in use: the other accounts of this device if any, the sign-in form otherwise. */
    private fun showSignedOut() {
        history.clear()
        val state = mutableState.value.withAccounts()
        mutableState.value = state.copy(screen = if (state.accounts.isEmpty()) Screen.Login else Screen.Accounts)
    }

    /** The accounts as they are now, always with the search history of the one in use: nobody sees that of another. */
    private fun CatalogState.withAccounts(): CatalogState {
        val state = copy(accounts = api.accounts)
        return state.copy(searchHistory = state.account?.let(searchHistoryStore::read).orEmpty())
    }

    fun openAccounts() {
        if (mutableState.value.loading || mutableState.value.screen == Screen.Accounts) return
        navigate(Screen.Accounts)
        mutableState.value = mutableState.value.copy(error = null)
    }

    /** The sign-in form for one more account; back returns to the accounts, and the one in use stays open meanwhile. */
    fun addAccount() {
        if (mutableState.value.loading) return
        navigate(Screen.Login)
        mutableState.value = mutableState.value.copy(error = null)
    }

    fun switchAccount(account: Account) {
        if (account.current) return home()
        perform(retryable = false) {
            val previous = mutableState.value.account
            api.switchAccount(account)
            enterAccount(previous)
        }
    }

    private suspend fun loadHome(previous: Screen.Home? = null) {
        countsJob?.cancel()
        refreshLibraries()
        if (previous == null) mutableState.value = mutableState.value.withAccounts().copy(screen = Screen.Home(HomeResponse()))
        try {
            val data = api.home()
            watchNext.publish(data)
            mutableState.value = mutableState.value.copy(screen = previous?.copy(data = data) ?: Screen.Home(data))
        } catch (error: ClientException) {
            if (!api.signedIn) throw error
            mutableState.value = mutableState.value.copy(error = error, canRetry = true)
            retryAction = { loadHome(previous) }
        }
        refreshCatalogCounts()
        refreshServerVersion()
    }

    /** Informative only: the rail simply shows nothing when the server does not answer. */
    private fun refreshServerVersion() {
        viewModelScope.launch {
            try {
                val version = api.serverInfo().version
                mutableState.value = mutableState.value.copy(serverVersion = version)
            } catch (_: ClientException) {}
        }
    }

    /** One request per kind gives both its title count and its latest additions. */
    private fun refreshCatalogCounts() {
        countsJob?.cancel()
        countsJob = viewModelScope.launch {
            for (kind in CatalogKind.entries) {
                try {
                    val page = api.catalog(CatalogQuery(kind, sort = "added"), limit = RECENT_ITEMS)
                    val state = mutableState.value
                    mutableState.value = state.copy(
                        catalogCounts = state.catalogCounts + (kind to CatalogCount(page.total, page.unavailableServers > 0)),
                        recent = state.recent + (kind to page.items),
                    )
                } catch (_: ClientException) {}
            }
            mutableState.value.libraries.filter { it.pinned == true }.forEach { loadLibraryLatest(it) }
        }
    }

    private suspend fun loadLibraryLatest(library: Library) {
        try {
            val page = api.latest(library.id, LIBRARY_ITEMS)
            val state = mutableState.value
            mutableState.value = state.copy(libraryLatest = state.libraryLatest + (library.id to page))
        } catch (_: ClientException) {}
    }

    fun home() = perform { clearCatalogState(); clearSearch(); history.clear(); loadHome() }

    fun openLibraries() = perform {
        refreshLibraries()
        navigate(Screen.Libraries)
        libraryLatestJob?.cancel()
        libraryLatestJob = viewModelScope.launch { mutableState.value.libraries.forEach { loadLibraryLatest(it) } }
    }

    private suspend fun refreshLibraries() {
        val libraries = api.libraries()
        mutableState.value = mutableState.value.copy(libraries = libraries)
    }

    /** Without an answer (older server, network), the catalog offers the libraries of the user's own server. */
    fun loadKindLibraries(kind: CatalogKind) {
        kindLibrariesJob?.cancel()
        kindLibrariesJob = viewModelScope.launch {
            try {
                val libraries = api.kindLibraries(kind)
                mutableState.value = mutableState.value.let { it.copy(kindLibraries = it.kindLibraries + (kind to libraries)) }
            } catch (_: ClientException) {}
        }
    }

    fun setLibraryPinned(library: Library, pinned: Boolean) = perform {
        api.setLibraryPinned(library.id, pinned)
        val state = mutableState.value
        mutableState.value = state.copy(libraries = state.libraries.map { if (it.id == library.id) it.copy(pinned = pinned) else it })
    }

    /**
     * Searches every kind while the viewer types, once the query is long enough; only the last query is answered.
     * [force] runs it again even when the query did not change, to retry after an error.
     */
    fun search(query: String, force: Boolean = false) {
        val current = mutableState.value.search
        val next = current.copy(query = query)
        if (!next.active) {
            searchJob?.cancel()
            mutableState.value = mutableState.value.copy(search = SearchState(query))
            return
        }
        if (!force && next.term == current.term && (current.loading || current.result != null)) {
            mutableState.value = mutableState.value.copy(search = next)
            return
        }
        searchJob?.cancel()
        mutableState.value = mutableState.value.copy(search = next.copy(loading = true, error = null))
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            try {
                val result = api.search(next.term)
                mutableState.value = mutableState.value.copy(search = mutableState.value.search.copy(result = result, loading = false))
            } catch (error: ClientException) {
                if (!api.signedIn) {
                    showSignedOut()
                    mutableState.value = mutableState.value.copy(error = error, search = SearchState())
                } else {
                    mutableState.value = mutableState.value.copy(search = mutableState.value.search.copy(error = error, loading = false))
                }
            }
        }
    }

    fun clearSearch() = search("")

    /**
     * The search query was validated, with the keyboard's button on the home screen or the search page, or from the
     * history: it goes first in the history. Only a query long enough to search is kept.
     */
    fun validateSearch() {
        val search = mutableState.value.search
        if (!search.active) return
        saveSearchHistory(withSearch(mutableState.value.searchHistory, search.term))
    }

    /** A previous search removed from the history by the viewer. */
    fun removeSearch(term: String) = saveSearchHistory(withoutSearch(mutableState.value.searchHistory, term))

    private fun saveSearchHistory(history: List<String>) {
        val account = mutableState.value.account ?: return
        searchHistoryStore.save(account, history)
        mutableState.value = mutableState.value.copy(searchHistory = history)
    }

    /** A previous search selected on the search page: searched again and validated, without the keyboard. */
    fun searchAgain(term: String) {
        search(term)
        validateSearch()
    }

    /**
     * The search entry of the rail: a page of its own, empty at first, stacked over the current screen so that back
     * returns to it. Selected again on the search page, it only gives the field the focus back with the query kept.
     */
    fun openSearch() {
        if (mutableState.value.loading) return
        if (mutableState.value.screen != Screen.Search) {
            clearSearch()
            navigate(Screen.Search)
        }
        mutableState.value = mutableState.value.copy(searchFocusRequested = true, error = null)
    }

    fun searchFocusHandled() {
        mutableState.value = mutableState.value.copy(searchFocusRequested = false)
    }

    fun openKind(kind: CatalogKind) = openCatalog(CatalogQuery(kind))

    /** The catalog filtered on a person of the detail page; back returns to the title. */
    fun openPerson(item: ItemDetail, category: String, person: CastMember) {
        val id = person.id ?: return
        api.rememberFilterLabel(category, id.toString(), person.name)
        openCatalog(personCatalogQuery(item.kind, category, id))
    }

    /** The full listing of one kind for the current search, from the home screen. */
    fun openSearchKind(kind: CatalogKind) = openCatalog(CatalogQuery(kind, query = mutableState.value.search.term))

    private fun openCatalog(query: CatalogQuery) = perform {
        val kind = query.kind
        val page = api.catalog(query)
        navigate(Screen.Catalog(Library(kind.value, kind.value, kind.value), page, query, catalogList(query, page)))
        savedState["catalogQuery"] = Json.encodeToString(query)
    }

    fun openWatchlist() = perform { navigate(Screen.Watchlist(api.watchlist())) }

    fun openWatchlistItem(item: WatchlistItem) = openItem(item.source.itemId.ifBlank { item.id }, item.source)

    fun playWatchlistItem(item: WatchlistItem) = playItem(item.source.itemId.ifBlank { item.id }, item.source)

    /** Signs out of [account], or of the one in use, without opening another one. */
    fun logout(account: Account? = null) = perform(retryable = false) {
        if (account != null && !account.current) {
            api.logout(account)
            if (!api.signedIn) showSignedOut()
            return@perform
        }
        countsJob?.cancel()
        libraryLatestJob?.cancel()
        clearSearch()
        mutableState.value = mutableState.value.copy(catalogCounts = emptyMap(), recent = emptyMap(), libraryLatest = emptyMap())
        api.logout()
        watchNext.clear()
        clearCatalogState()
        showSignedOut()
    }

    fun openLibrary(library: Library) = perform {
        val query = CatalogQuery(CatalogKind.entries.first { it.value == library.kind }, libraryId = library.id)
        val page = api.catalog(query)
        navigate(Screen.Catalog(library, page, query, catalogList(query, page)))
    }

    fun changeQuery(query: CatalogQuery) = perform(replace = true) {
        val screen = mutableState.value.screen as? Screen.Catalog ?: return@perform
        val page = api.catalog(query)
        // The listing left is not reachable with back: its list is closed once replaced.
        mutableState.value = mutableState.value.copy(screen = screen.copy(query = query, page = page, list = catalogList(query, page),
            focusedId = null, focusedIndex = 0, focusedPosition = null))
        savedState["catalogQuery"] = Json.encodeToString(query)
        savedState.remove<String>("focusedItem")
        savedState.remove<Int>("focusedPosition")
    }

    fun rememberFocus(id: String, index: Int = 0) {
        val screen = mutableState.value.screen as? Screen.Catalog ?: return
        if (screen.focusedId == id) return
        val position = screen.list.positions[id] ?: (screen.query.offset + index)
        mutableState.value = mutableState.value.copy(screen = screen.copy(focusedId = id, focusedIndex = index, focusedPosition = position))
        savedState["focusedItem"] = id
        savedState["focusedPosition"] = position
    }

    fun openCard(card: ItemCard) {
        val source = card.sources.firstOrNull()
        openItem(source?.itemId?.takeIf { it.isNotBlank() } ?: card.id, source, card.sources)
    }

    fun openItem(id: String, from: ServerRef? = null, sources: List<ServerRef> = emptyList()) = perform {
        val item = api.item(id, from)
        // The page names the server of its version, the user's own one included.
        val local = localSource()
        val source = from ?: local
        val grouped = titleSources(item, sources)
        val copies = copies(item, source, grouped)
        val shown = shownCopy(item, source, copies, local)
        val shownItem = withTitleWatchlist(shown.item, shown.source)
        val target = playTarget(shownItem, shown.source)
        navigate(Screen.Detail(shownItem, shown.source, grouped, defaultSelection(target ?: shownItem), target, copies))
    }

    /**
     * A paired server only knows the copies it holds: the user's own server tells whether the title is in the
     * watchlist through any copy, on any server.
     */
    private suspend fun withTitleWatchlist(item: ItemDetail, source: ServerRef?): ItemDetail {
        val tmdbId = item.tmdbId
        if (item.inWatchlist || !item.canWatchlist || tmdbId == null || source?.serverUrl.isNullOrBlank()) return item
        return try { item.copy(inWatchlist = api.titleInWatchlist(item.kind, tmdbId)) } catch (_: ClientException) { item }
    }

    private suspend fun localSource(): ServerRef? = try { api.localSource() } catch (_: ClientException) { null }

    /** The copy a title opens on, holding the version selected first. */
    private fun shownCopy(item: ItemDetail, source: ServerRef?, copies: List<TitleCopy>, local: ServerRef?): TitleCopy =
        defaultCopy(copies, local?.serverId, ::playsDirectly) ?: TitleCopy(source, item)

    private fun playsDirectly(version: Version): Boolean =
        playsDirectly(getApplication(), version)

    private fun defaultSelection(item: ItemDetail): PlaybackSelection =
        api.trackPreferences.defaultSelection(item, ::playsDirectly)

    /** The remote's play key on a card: plays what its detail page would, without opening it. */
    fun playCard(card: ItemCard) {
        val source = card.sources.firstOrNull()
        playItem(source?.itemId?.takeIf { it.isNotBlank() } ?: card.id, source, card.sources)
    }

    /**
     * Plays a title straight away, as its detail page's play button would with the preferred tracks: a film or an
     * episode from where it was left, a series or a season from its next episode.
     */
    fun playItem(id: String, source: ServerRef? = null, sources: List<ServerRef> = emptyList()) = perform {
        val item = api.item(id, source)
        val shown = shownCopy(item, source, copies(item, source, titleSources(item, sources)), localSource())
        val playable = playTarget(shown.item, shown.source) ?: shown.item
        if (playable.playableVersion == null) throw ClientException(fr.plys.tv.data.Failure.NOT_FOUND)
        mutableState.value = mutableState.value.copy(
            playback = playable,
            playbackPosition = shown.item.playTarget?.positionSeconds ?: playable.positionSeconds,
            playbackSource = shown.source,
            playbackSelection = defaultSelection(playable),
        )
    }

    /**
     * Every server's copies of a top-level title, as a catalog card lists them: opened from anywhere else (watchlist,
     * home, breadcrumb), the title is grouped the same way. Empty for seasons, episodes and unmatched titles.
     */
    private suspend fun titleSources(item: ItemDetail, known: List<ServerRef>): List<ServerRef> {
        val tmdbId = item.tmdbId
        if (known.isNotEmpty() || !item.canWatchlist || tmdbId == null) return known
        // The user's server lists them on its own items; a paired server only knows its own copies.
        if (item.sources.isNotEmpty()) return item.sources
        return try { api.titleSources(item.kind, tmdbId).sources } catch (_: ClientException) { emptyList() }
    }

    /** The items each server holds for a playable title, the given one first; servers that fail to answer are left out. */
    private suspend fun copies(item: ItemDetail, source: ServerRef?, sources: List<ServerRef>): List<TitleCopy> {
        if (item.children.isNotEmpty() || sources.size < 2) return emptyList()
        val others = sources
            // Item IDs are unique across servers: the given item is left out even when its source is unknown.
            .filterNot { it.itemId == item.id || (it.serverId == source?.serverId && it.itemId.isBlank()) }
            .filter { it.itemId.isNotBlank() }
            .distinctBy { it.serverId to it.itemId }
            .mapNotNull { other ->
                try { TitleCopy(other, api.item(other.itemId, other)) } catch (_: ClientException) { null }
            }
        return if (others.isEmpty()) emptyList() else listOf(TitleCopy(source, item)) + others
    }

    /** Shows a series or season as another server holds it. */
    fun selectSource(source: ServerRef) = perform {
        val screen = mutableState.value.screen as? Screen.Detail ?: return@perform
        val item = withTitleWatchlist(api.item(source.itemId, source), source)
        val target = playTarget(item, source)
        mutableState.value = mutableState.value.copy(screen = screen.copy(item = item, source = source, selection = defaultSelection(target ?: item), target = target))
    }

    /** Picks a version; one held by another server shows that server's copy, with its own progress and watched state. */
    fun selectVersion(choice: VersionChoice) {
        val screen = mutableState.value.screen as? Screen.Detail ?: return
        val copy = choice.copy
        val next = if (screen.target != null || screen.isShown(copy)) screen
            else screen.copy(
                // The watchlist holds the title, not one copy of it.
                item = copy.item.copy(inWatchlist = screen.item.inWatchlist), source = copy.source,
                // Keeps what was loaded for the copy left, so coming back to it shows its latest state.
                copies = screen.copies.map { if (screen.isShown(it)) TitleCopy(screen.source, screen.item) else it },
            )
        mutableState.value = mutableState.value.copy(screen = next.copy(selection = api.trackPreferences.selection(next.playable, choice.version.id)))
    }

    /** The episode a series or season would play; null for playable items or when it cannot be loaded. */
    private suspend fun playTarget(item: ItemDetail, source: ServerRef?): ItemDetail? {
        val target = item.playTarget?.takeIf { item.playableVersion == null && it.id != item.id } ?: return null
        return try { api.item(target.id, source) } catch (_: ClientException) { null }
    }

    private suspend fun refreshed(screen: Screen.Detail, keepSelection: Boolean = true): Screen.Detail {
        val item = withTitleWatchlist(api.item(screen.item.id, screen.source), screen.source)
        val target = playTarget(item, screen.source)
        // Keep the selection while the same episode stays next; a new episode follows the user's rules.
        val selection = when {
            !keepSelection -> defaultSelection(target ?: item)
            target == null -> screen.selection.normalized(item)
            screen.target?.id == target.id -> screen.selection.normalized(target)
            else -> defaultSelection(target)
        }
        return screen.copy(item = item, target = target, selection = selection)
    }

    /** A track picked on the detail page also teaches the rules the next titles open with. */
    fun selectPlayback(selection: PlaybackSelection) {
        val screen = mutableState.value.screen as? Screen.Detail ?: return
        val previous = screen.selection.normalized(screen.playable)
        val picked = selection.normalized(screen.playable)
        learnedRules(screen.playable, previous, picked)?.let(api::learnTrackRules)
        val next = api.trackPreferences.afterPick(screen.playable, previous, picked)
        mutableState.value = mutableState.value.copy(screen = screen.copy(selection = next))
    }

    fun toggleWatched() = perform {
        val screen = mutableState.value.screen as? Screen.Detail ?: return@perform
        api.setWatched(screen.item.id, !screen.item.watched, screen.source)
        mutableState.value = mutableState.value.copy(screen = refreshed(screen))
    }

    fun toggleWatchlist() = perform {
        val screen = mutableState.value.screen as? Screen.Detail ?: return@perform
        val listed = !screen.item.inWatchlist
        val tmdbId = screen.item.tmdbId
        // Removing goes through the user's server, which removes every copy of the title, whichever server holds it.
        if (!listed && tmdbId != null) api.removeTitleFromWatchlist(screen.item.kind, tmdbId)
        else api.setWatchlisted(screen.item.id, listed, screen.source)
        mutableState.value = mutableState.value.copy(screen = screen.copy(item = screen.item.copy(inWatchlist = listed)))
    }

    fun play(item: ItemDetail, restart: Boolean = false) = perform {
        val target = item.playTarget
        val screen = mutableState.value.screen as? Screen.Detail
        val source = screen?.source
        val chosenFor = screen?.playable ?: item
        val playable = if (target == null) item
            else screen?.target?.takeIf { it.id == target.id } ?: api.item(target.id, source)
        val selection = screen?.selection ?: defaultSelection(chosenFor)
        if (playable.playableVersion == null) {
            throw ClientException(fr.plys.tv.data.Failure.NOT_FOUND)
        }
        mutableState.value = mutableState.value.copy(
            playback = playable,
            playbackPosition = if (restart) 0.0 else target?.positionSeconds ?: playable.positionSeconds,
            playbackSource = source,
            playbackSelection = if (playable.id == chosenFor.id) selection.normalized(playable) else defaultSelection(playable),
        )
    }

    fun closePlayer() {
        mutableState.value = mutableState.value.copy(playback = null)
        val screen = mutableState.value.screen
        if (screen is Screen.Detail) perform {
            mutableState.value = mutableState.value.copy(screen = refreshed(screen, keepSelection = false))
        }
        // Played from the home with the play key: the resume and next-up rows follow what was just watched.
        if (screen is Screen.Home) viewModelScope.launch {
            try {
                val data = api.home()
                watchNext.publish(data)
                if (mutableState.value.screen is Screen.Home) mutableState.value = mutableState.value.copy(screen = Screen.Home(data))
            } catch (_: ClientException) {}
        }
    }

    fun retry() = perform(action = retryAction)

    fun back(): Boolean {
        if (mutableState.value.loading) return true
        if (history.isEmpty()) return false
        // The search page shares its query with the home screen's field: leaving it does not leave a search behind.
        if (mutableState.value.screen == Screen.Search) clearSearch()
        val screen = history.removeAt(history.lastIndex)
        if (screen is Screen.Home) clearCatalogState()
        // Back to a catalog shows it as it was left, with its own query, titles and focus.
        if (screen is Screen.Catalog) saveCatalogState(screen)
        mutableState.value = mutableState.value.copy(screen = screen, error = null)
        perform {
            val refreshed = when (screen) {
                Screen.Splash, Screen.Login, Screen.Accounts, Screen.Search -> screen
                is Screen.Home -> { loadHome(screen); mutableState.value.screen }
                Screen.Libraries -> { refreshLibraries(); screen }
                is Screen.Watchlist -> screen.copy(data = api.watchlist())
                is Screen.Catalog -> screen
                is Screen.Detail -> refreshed(screen)
            }
            mutableState.value = mutableState.value.copy(screen = refreshed)
        }
        return true
    }

    val canGoBack: Boolean get() = history.isNotEmpty()

    private fun clearCatalogState() {
        savedState.remove<String>("catalogQuery")
        savedState.remove<String>("focusedItem")
        savedState.remove<Int>("focusedPosition")
    }

    private fun saveCatalogState(screen: Screen.Catalog) {
        savedState["catalogQuery"] = Json.encodeToString(screen.query)
        if (screen.focusedId != null && screen.focusedPosition != null) {
            savedState["focusedItem"] = screen.focusedId
            savedState["focusedPosition"] = screen.focusedPosition
        } else {
            savedState.remove<String>("focusedItem")
            savedState.remove<Int>("focusedPosition")
        }
    }

    private fun catalogList(query: CatalogQuery, page: ItemPage): CatalogList =
        CatalogList(viewModelScope, api, query, page).also { openLists += it }

    /** Closes the lists of the catalog screens back no longer leads to, freeing their loaded titles. */
    private fun releaseCatalogLists() {
        val inUse = catalogListsInUse(history, mutableState.value.screen)
        val unused = openLists.filterNot { it in inUse }
        unused.forEach { it.close() }
        openLists -= unused.toSet()
    }

    private fun navigate(screen: Screen) {
        history.add(mutableState.value.screen)
        mutableState.value = mutableState.value.copy(screen = screen)
    }

    private fun perform(retryable: Boolean = true, replace: Boolean = false, action: suspend () -> Unit) {
        if (mutableState.value.loading && !replace) return
        if (mutableState.value.screen is Screen.Home) countsJob?.cancel()
        if (replace) activeJob?.cancel()
        val current = ++generation
        if (retryable) retryAction = action
        mutableState.value = mutableState.value.copy(loading = true, error = null, canRetry = retryable)
        activeJob = viewModelScope.launch {
            try {
                action()
            } catch (error: ClientException) {
                if (!api.signedIn) {
                    // A sign-in that failed stays on its form, from which back returns to the accounts.
                    if (mutableState.value.screen != Screen.Login) {
                        watchNext.clear()
                        showSignedOut()
                    }
                } else if (mutableState.value.screen == Screen.Splash) {
                    retryAction = { restore() }
                    mutableState.value = mutableState.value.copy(screen = Screen.Home(HomeResponse()), canRetry = true)
                }
                mutableState.value = mutableState.value.copy(error = error)
            } finally {
                if (generation == current) mutableState.value = mutableState.value.withAccounts().copy(loading = false)
            }
        }
    }
}

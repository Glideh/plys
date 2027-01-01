package fr.plys.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.plys.tv.R
import fr.plys.tv.data.CatalogCount
import fr.plys.tv.data.CatalogKind
import fr.plys.tv.data.HomeItem
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.ItemCard
import fr.plys.tv.data.ItemPage
import fr.plys.tv.data.Library
import fr.plys.tv.data.MIN_SEARCH_LENGTH
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.SearchGroup

// Focused tiles draw a ring and a glow: rows keep this room around them so nothing is clipped,
// and every element of the screen starts at the same horizontal gutter.
val FocusGutter = 16.dp
val RowFocusPadding = PaddingValues(horizontal = FocusGutter, vertical = FocusGutter)

// A row clips what overflows its scrolling axis, so the glow of its first card was cut at the rail. The home's rows extend
// as far left as the vertical list lets its children overflow (15 dp, like the catalog's grid), and pad their cards as much.
internal val GlowBleed = 15.dp
private val HomeRowPadding = PaddingValues(start = FocusGutter + GlowBleed, end = FocusGutter, top = FocusGutter, bottom = FocusGutter)

// A row inside a padded list (the detail page) also covers that padding, given as start and end, to reach the rail and the screen's edge.
// The faded layer also overflows above and below, without taking room, so it does not cut the bottom of the focused card's shadow.
private val GlowFall = 32.dp
internal fun Modifier.glowBleed(start: Dp = 0.dp, end: Dp = 0.dp) = this
    .layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth) return@layout measurable.measure(constraints).run { layout(width, height) { place(0, 0) } }
        val left = GlowBleed.roundToPx() + start.roundToPx()
        val vertical = GlowFall.roundToPx()
        val width = constraints.maxWidth + left + end.roundToPx()
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width).offset(vertical = 2 * vertical))
        layout(constraints.maxWidth, placeable.height - 2 * vertical) { placeable.place(-left, -vertical) }
    }
    // Fades what reaches the rail, the glow's tail as the cards scrolled away, instead of a sharp edge or cards over its icons.
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val bleed = GlowBleed.toPx()
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = bleed),
            size = Size(bleed, size.height), blendMode = BlendMode.DstIn)
    }
    .padding(vertical = GlowFall)

fun kindLabel(kind: CatalogKind): Int = when (kind) {
    CatalogKind.MOVIES -> R.string.movies
    CatalogKind.SERIES -> R.string.series
    CatalogKind.OTHER -> R.string.other
}

fun kindIcon(kind: CatalogKind): ImageVector = when (kind) {
    CatalogKind.MOVIES -> Icons.Outlined.Movie
    CatalogKind.SERIES -> Icons.Outlined.Tv
    CatalogKind.OTHER -> Icons.Outlined.VideoLibrary
}

private fun recentLabel(kind: CatalogKind): Int = when (kind) {
    CatalogKind.MOVIES -> R.string.recent_movies
    CatalogKind.SERIES -> R.string.recent_series
    CatalogKind.OTHER -> R.string.recent_other
}

/** Kept with the home entry in navigation history, including while its data is refreshed. */
class HomeNavigation {
    val column = LazyListState()
    private val rows = mutableMapOf<String, LazyListState>()
    internal var focused: Pair<String, String>? = null
    internal var typed by mutableStateOf(false)
    /** The focusable elements as last shown, row by row, to find where the focused one was once it is gone. */
    internal var shown: HomeRows = emptyList()
    /** The element that takes the focus because the focused one left the screen. */
    internal var replacement by mutableStateOf<Pair<String, String>?>(null)

    /**
     * When the element that held the focus is no longer shown (a title marked as watched leaves the resume row while
     * the home is refreshed), another one must take the focus: otherwise nothing on screen holds it and the rail does.
     */
    internal fun update(rows: HomeRows) {
        if (rows == shown) return
        homeFocusReplacement(focused, shown, rows) { row(it).firstVisibleItemIndex }?.let { replacement = it }
        shown = rows
    }

    fun row(key: String): LazyListState = rows.getOrPut(key) { LazyListState() }
}

/** The keys of the focusable elements of the home, row by row, in screen order. */
internal typealias HomeRows = List<Pair<String, List<String>>>

/**
 * The element that replaces [focused] once it is missing from [current]: the one now at its place in its row, else
 * the visible one of the row that took the row's place, else of the row before. Null while [focused] is still shown.
 */
internal fun homeFocusReplacement(focused: Pair<String, String>?, previous: HomeRows, current: HomeRows, firstVisible: (String) -> Int = { 0 }): Pair<String, String>? {
    val (row, item) = focused ?: return null
    val rows = current.filter { it.second.isNotEmpty() }
    if (rows.isEmpty() || rows.any { it.first == row && item in it.second }) return null
    fun at(key: String, index: Int) = rows.firstOrNull { it.first == key }?.let { (_, items) -> key to items[index.coerceIn(0, items.lastIndex)] }
    val position = previous.indexOfFirst { it.first == row }
    at(row, previous.getOrNull(position)?.second?.indexOf(item) ?: 0)?.let { return it }
    val after = previous.drop(position + 1).map { it.first }
    val before = previous.take(maxOf(position, 0)).map { it.first }.reversed()
    return (after + before).firstNotNullOfOrNull { key -> at(key, firstVisible(key)) } ?: at(rows.first().first, 0)
}

@Composable
private fun Modifier.homeFocus(navigation: HomeNavigation?, row: String, item: String, requestInitial: Boolean = false): Modifier {
    if (navigation == null) return focusInitially(requestInitial)
    val target = row to item
    val restore = remember(navigation) { navigation.focused?.let { it == target } ?: requestInitial }
    val requester = remember { FocusRequester() }
    val replaces = navigation.replacement == target
    LaunchedEffect(replaces) { if (replaces) requester.requestFocus() }
    return focusInitially(restore).focusRequester(requester).onFocusChanged {
        if (it.hasFocus) {
            navigation.focused = target
            navigation.replacement = null
        }
    }
}

/**
 * Rows stacked vertically, the TV convention: up and down change row, left and right browse it. Only the resume and next
 * episode rails share a row, while both fit in it.
 * The search field comes first; from [MIN_SEARCH_LENGTH] characters one row per kind of matches replaces the
 * other rows. Otherwise what the viewer was watching comes first, then the libraries and what was added lately,
 * so the home stays useful even before anything has been watched.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    data: HomeResponse, model: CatalogViewModel, catalogCounts: Map<CatalogKind, CatalogCount>,
    recent: Map<CatalogKind, List<ItemCard>> = emptyMap(), search: SearchState = SearchState(),
    navigation: HomeNavigation = remember { HomeNavigation() },
    libraries: List<Library> = emptyList(), libraryLatest: Map<String, ItemPage> = emptyMap(),
) {
    // Once the viewer has typed, rows that come and go with the results must not take the focus from the field.
    BackHandler(search.query.isNotEmpty()) { model.clearSearch() }
    val firstRail = data.continueWatching.ifEmpty { data.nextUp }
    val pinnedLibraries = libraries.filter { it.pinned == true }
    val rows = homeRows(data, recent, search, pinnedLibraries)
    SideEffect { navigation.update(rows) }
    val firstMatch = rememberFirstMatchFocus(search)
    LazyColumn(Modifier.fillMaxSize(), state = navigation.column, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
        item("search") {
            // Validated with the keyboard's button, the search joins the history shown on the search page and its
            // first match takes the focus.
            GlobalSearchField(search, modifier = Modifier.homeFocus(navigation, "search", "field"), onDone = {
                if (search.active) {
                    model.validateSearch()
                    firstMatch.request()
                }
            }) {
                navigation.typed = true; firstMatch.cancel(); model.search(it)
            }
        }
        if (search.active) {
            searchResults(search, model, requestInitial = !navigation.typed, navigation = navigation, firstMatch = firstMatch.requester)
            return@LazyColumn
        }
        if (data.unavailableServers > 0) item("partial") {
            Text(partialResults(data.unavailableServers, data.unavailableServerNames), color = Plys.Warning, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = FocusGutter))
        }
        // Both rails share a row while they fit, otherwise the second one wraps. Always in the same item, so the focused
        // card stays composed when a refresh moves them.
        if (firstRail.isNotEmpty()) item("watching") {
            FlowRow(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (data.continueWatching.isNotEmpty())
                    HomeRail(R.string.continue_watching, data.continueWatching, model, navigation, "continue", requestInitial = !navigation.typed)
                if (data.nextUp.isNotEmpty())
                    HomeRail(R.string.next_up, data.nextUp, model, navigation, "next", requestInitial = !navigation.typed && data.continueWatching.isEmpty())
            }
        }
        item("libraries") {
            Column {
                RailTitle(R.string.libraries)
                Row(Modifier.padding(horizontal = FocusGutter, vertical = FocusGutter), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CatalogKind.entries.forEach { kind ->
                        KindTile(kind, catalogCounts[kind], recent[kind].orEmpty(), model.api,
                            Modifier.weight(1f).homeFocus(navigation, "libraries", kind.value, !navigation.typed && firstRail.isEmpty() && kind == CatalogKind.MOVIES)) { model.openKind(kind) }
                    }
                    HomeTile(stringResource(R.string.all_libraries),
                        pluralStringResource(R.plurals.library_count, libraries.size, libraries.size),
                        null, Icons.Outlined.VideoLibrary, emptyList(), model.api,
                        Modifier.weight(1f).homeFocus(navigation, "libraries", "all"), onClick = model::openLibraries)
                }
            }
        }
        if (pinnedLibraries.isNotEmpty()) item("library-shortcuts") {
            LazyRow(Modifier.glowBleed(), state = navigation.row("library-shortcuts"),
                horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = HomeRowPadding) {
                items(pinnedLibraries, key = { it.id }) { library ->
                    LibraryTile(library, libraryLatest[library.id], model.api,
                        Modifier.width(232.dp).homeFocus(navigation, "library-shortcuts", library.id), slim = true) { model.openLibrary(library) }
                }
            }
        }
        CatalogKind.entries.forEach { kind ->
            val cards = recent[kind].orEmpty()
            if (cards.isNotEmpty()) item("recent-${kind.value}") {
                Column {
                    RailTitle(recentLabel(kind))
                    LazyRow(Modifier.glowBleed(), state = navigation.row("recent-${kind.value}"), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = HomeRowPadding) {
                        items(cards, key = { it.id }) { card ->
                            MediaCard(card, model.api, Modifier.width(if (card.kind == "video") 232.dp else 132.dp)
                                .homeFocus(navigation, "recent-${kind.value}", card.id), onPlay = { model.playCard(card) }) { model.openCard(card) }
                        }
                    }
                }
            }
        }
    }
}

private fun homeRows(data: HomeResponse, recent: Map<CatalogKind, List<ItemCard>>, search: SearchState, pinnedLibraries: List<Library>): HomeRows {
    val field = "search" to listOf("field")
    if (search.active) return listOf(field) + search.result?.groups.orEmpty().filter { it.catalogKind != null }.map { group ->
        "search-${group.kind}" to group.items.map { it.id } + listOfNotNull("all".takeIf { group.total > group.items.size })
    }
    return listOf(
        field,
        "continue" to data.continueWatching.map { it.source.serverId + it.id },
        "next" to data.nextUp.map { it.source.serverId + it.id },
        "libraries" to CatalogKind.entries.map { it.value } + "all",
        "library-shortcuts" to pinnedLibraries.map { it.id },
    ) + CatalogKind.entries.map { kind -> "recent-${kind.value}" to recent[kind].orEmpty().map { it.id } }
}

/**
 * The page of the rail's search entry: the home screen's search field and result rows, alone. It opens empty with
 * the field being edited; back returns to the screen it was opened from. While nothing is searched, the previous
 * searches show below the field, each with a button on its right that removes it. A search validated with the
 * keyboard's button, or picked from them, joins the history and gives the focus to its first match.
 */
@Composable
fun SearchScreen(search: SearchState, model: CatalogViewModel, focusRequested: Boolean, history: List<String> = emptyList()) {
    // Opened from the rail the field holds the focus; back from a result, the first match takes it.
    var typed by remember { mutableStateOf(focusRequested) }
    var editSearch by remember { mutableStateOf(false) }
    val firstMatch = rememberFirstMatchFocus(search)
    val field = remember { FocusRequester() }
    LaunchedEffect(focusRequested) {
        if (focusRequested) {
            typed = true
            editSearch = true
            model.searchFocusHandled()
        }
    }
    // An entry removed from the history: the focus goes to the next one, else the previous one, else the field.
    val removeButtons = remember { mutableMapOf<String, FocusRequester>() }
    var focusAfterRemoval by remember { mutableStateOf<String?>(null) }
    var removed by remember { mutableStateOf(false) }
    LaunchedEffect(history, removed) {
        if (!removed) return@LaunchedEffect
        removed = false
        withFrameNanos {}
        val target = focusAfterRemoval?.let { removeButtons[it] } ?: field
        focusAfterRemoval = null
        runCatching { target.requestFocus() }
    }
    fun validate() {
        if (!search.active) return
        model.validateSearch()
        firstMatch.request()
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
        item("search") {
            GlobalSearchField(search, startEditing = editSearch, onEditingStarted = { editSearch = false }, fieldModifier = Modifier.focusRequester(field),
                onDone = ::validate) { typed = true; firstMatch.cancel(); model.search(it) }
        }
        if (search.active) searchResults(search, model, requestInitial = !typed, firstMatch = firstMatch.requester)
        else if (search.term.isEmpty() && history.isNotEmpty()) {
            item("history-title") { RailTitle(R.string.recent_searches) }
            items(history, key = { "history-$it" }) { term ->
                val removeButton = remember(term) { FocusRequester() }
                DisposableEffect(term) {
                    removeButtons[term] = removeButton
                    onDispose { if (removeButtons[term] === removeButton) removeButtons.remove(term) }
                }
                Row(Modifier.padding(horizontal = FocusGutter).fillMaxWidth(0.6f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlysButton(onClick = {
                        // The entry goes away with the history: the field holds the focus until the matches take it.
                        runCatching { field.requestFocus() }
                        typed = true
                        model.searchAgain(term)
                        firstMatch.request()
                    }, modifier = Modifier.weight(1f), transparent = true) {
                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(term, modifier = Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Right of the entry: removes only this search from the history.
                    PlysButton(onClick = {
                        val index = history.indexOf(term)
                        focusAfterRemoval = history.getOrNull(index + 1) ?: history.getOrNull(index - 1)
                        removed = true
                        model.removeSearch(term)
                    }, modifier = Modifier.focusRequester(removeButton), transparent = true, shape = CircleShape, contentPadding = PaddingValues(10.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.remove_recent_search, term), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** Gives the focus to the first match of a validated search once its results arrive; it stays put without matches. */
private class FirstMatchFocus {
    val requester = FocusRequester()
    var pending by mutableStateOf(false)
    fun request() { pending = true }
    fun cancel() { pending = false }
}

@Composable
private fun rememberFirstMatchFocus(search: SearchState): FirstMatchFocus {
    val focus = remember { FirstMatchFocus() }
    val hasMatches = search.result?.groups.orEmpty().any { it.catalogKind != null && it.items.isNotEmpty() }
    LaunchedEffect(focus.pending, search.loading, search.result, search.error) {
        if (!focus.pending || search.loading) return@LaunchedEffect
        focus.pending = false
        if (!search.active || search.error != null || !hasMatches) return@LaunchedEffect
        // The rows are laid out on the next frame.
        withFrameNanos {}
        runCatching { focus.requester.requestFocus() }
    }
    return focus
}

@Composable
private fun GlobalSearchField(
    search: SearchState, modifier: Modifier = Modifier, startEditing: Boolean = false, onEditingStarted: () -> Unit = {},
    fieldModifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (String) -> Unit,
) {
    Column(modifier.padding(horizontal = FocusGutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SearchField(search.query, onChange, stringResource(R.string.search_everything),
            fieldModifier.fillMaxWidth(0.6f), height = 48.dp, startEditing = startEditing, onEditingStarted = onEditingStarted, onDone = onDone)
        if (search.term.isNotEmpty() && !search.active) Text(stringResource(R.string.search_hint, MIN_SEARCH_LENGTH),
            style = MaterialTheme.typography.bodySmall, color = Plys.Muted)
    }
}

/** One row per kind with matches; the first match takes the focus when coming back from a result. */
private fun androidx.compose.foundation.lazy.LazyListScope.searchResults(
    search: SearchState, model: CatalogViewModel, requestInitial: Boolean, navigation: HomeNavigation? = null, firstMatch: FocusRequester? = null,
) {
    val result = search.result
    val groups = result?.groups.orEmpty()
    val unavailable = result?.unavailableServers ?: 0
    if (unavailable > 0) item("search-partial") {
        Text(partialResults(unavailable, result?.unavailableServerNames.orEmpty()), color = Plys.Warning, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = FocusGutter))
    }
    search.error?.let { error -> item("search-error") {
        ErrorBanner(LocalContext.current.errorMessage(error), { model.search(search.query, force = true) }, Modifier.padding(horizontal = FocusGutter))
    } }
    if (search.loading && groups.isEmpty()) item("search-loading") {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(32.dp), color = Plys.Accent400, strokeWidth = 3.dp)
        }
    }
    if (result != null && groups.isEmpty() && !search.loading && search.error == null) item("search-empty") {
        EmptyState(stringResource(R.string.no_results), Modifier.padding(horizontal = FocusGutter))
    }
    groups.forEach { group ->
        val first = group == groups.firstOrNull { it.catalogKind != null }
        item("search-${group.kind}") { SearchRow(group, model, requestInitial && group == groups.first(), navigation, firstMatch.takeIf { first }) }
    }
}

@Composable
private fun SearchRow(group: SearchGroup, model: CatalogViewModel, requestInitial: Boolean, navigation: HomeNavigation?, firstMatch: FocusRequester? = null) {
    val kind = group.catalogKind ?: return
    Column {
        RailTitle("${stringResource(kindLabel(kind))} · ${pluralStringResource(R.plurals.title_count, group.total, group.total)}")
        LazyRow(Modifier.glowBleed(), state = navigation?.row("search-${group.kind}") ?: rememberLazyListState(), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = HomeRowPadding, verticalAlignment = Alignment.CenterVertically) {
            items(group.items, key = { it.id }) { card ->
                MediaCard(card, model.api, Modifier.width(if (card.kind == "video") 232.dp else 132.dp)
                    .then(if (firstMatch != null && card == group.items.first()) Modifier.focusRequester(firstMatch) else Modifier)
                    .homeFocus(navigation, "search-${group.kind}", card.id, requestInitial && card == group.items.first()), onPlay = { model.playCard(card) }) { model.openCard(card) }
            }
            if (group.total > group.items.size) item("all") {
                PlysButton(onClick = { model.openSearchKind(kind) }, modifier = Modifier.homeFocus(navigation, "search-${group.kind}", "all")) { Text(stringResource(R.string.see_all)) }
            }
        }
    }
}

@Composable
fun RailTitle(title: Int, modifier: Modifier = Modifier) = RailTitle(stringResource(title), modifier)

@Composable
fun RailTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = MaterialTheme.typography.titleLarge, color = Plys.TextStrong,
        modifier = modifier.padding(horizontal = FocusGutter).padding(top = 8.dp))
}

private fun kindGradient(kind: CatalogKind?) = when (kind) {
    CatalogKind.MOVIES -> Plys.MoviesGradient
    CatalogKind.SERIES -> Plys.SeriesGradient
    CatalogKind.OTHER -> Plys.OtherGradient
    null -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.03f)))
}

@Composable
private fun titleCount(total: Int?) = total?.let { pluralStringResource(R.plurals.title_count, it, it) } ?: stringResource(R.string.title_count_pending)

/** A library kind in the colours of the web home: its latest titles and their number across all servers. */
@Composable
private fun KindTile(kind: CatalogKind, titles: CatalogCount?, latest: List<ItemCard>, api: PlysApi, modifier: Modifier, onClick: () -> Unit) {
    val count = titleCount(titles?.total)
    HomeTile(stringResource(kindLabel(kind)), if (titles?.partial == true) "≥ $count" else count, kind, kindIcon(kind), latest, api, modifier, onClick = onClick)
}

/** A library in the colours of its kind, with its latest titles; [slim] is the lower tile of a shortcut. */
@Composable
internal fun LibraryTile(library: Library, latest: ItemPage?, api: PlysApi, modifier: Modifier, slim: Boolean = false, onClick: () -> Unit) {
    val kind = CatalogKind.entries.firstOrNull { it.value == library.kind }
    HomeTile(library.name, titleCount(latest?.total), kind, kind?.let(::kindIcon) ?: Icons.Outlined.VideoLibrary, latest?.items.orEmpty(), api, modifier, slim,
        // Names given by the users are longer than those of the kinds.
        if (slim) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, onClick)
}

/** [icon] stands in for the pictures of [latest] while there are none. */
@Composable
private fun HomeTile(title: String, subtitle: String, kind: CatalogKind?, icon: ImageVector, latest: List<ItemCard>, api: PlysApi, modifier: Modifier,
    slim: Boolean = false, titleStyle: TextStyle = MaterialTheme.typography.titleLarge, onClick: () -> Unit) {
    val video = kind == CatalogKind.OTHER
    val pictures = latest.mapNotNull { it.posterUrl }.take(if (slim || video) 2 else 3)
    val size = if (video) { if (slim) DpSize(72.dp, 40.dp) else DpSize(80.dp, 45.dp) } else if (slim) DpSize(46.dp, 69.dp) else DpSize(70.dp, 105.dp)
    val shift = if (video) 12.dp else if (slim) 20.dp else 16.dp
    // The colours of the button and of the gradient are translucent: the watermark of the screen must not show through them.
    PlysButton(onClick = onClick, modifier = modifier.height(if (slim) 64.dp else 112.dp).background(Plys.Surface950, Plys.Card),
        shape = Plys.Card, contentPadding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize().background(kindGradient(kind)).clipToBounds()) {
            if (pictures.isEmpty()) Icon(icon, contentDescription = null, tint = LocalContentColor.current.copy(alpha = 0.85f),
                modifier = Modifier.align(if (slim) Alignment.CenterEnd else Alignment.TopEnd).padding(16.dp).size(30.dp))
            // The newest title in front. Posters run off the bottom of the tile, thumbnails fit in it.
            for (index in pictures.indices.reversed()) Poster(pictures[index], api, Modifier.align(Alignment.TopEnd)
                .padding(top = if (video) (if (slim) 12.dp else 8.dp) else 10.dp + 5.dp * index, end = PicturesEnd + shift * index)
                .wrapContentHeight(Alignment.Top, unbounded = true).size(size).shadow(6.dp, Plys.Small).clip(Plys.Small))
            // A name goes under the thumbnails of a full tile, and stops before the other pictures.
            val taken = if (pictures.isEmpty() || video && !slim) 0.dp else PicturesEnd + shift * (pictures.size - 1) + size.width + 4.dp
            Column(Modifier.align(if (slim) Alignment.CenterStart else Alignment.BottomStart).padding(start = 16.dp, end = maxOf(taken, 8.dp), bottom = if (slim) 0.dp else 16.dp)) {
                Text(title, style = titleStyle, fontWeight = FontWeight.Bold,
                    maxLines = if (slim || video && pictures.isNotEmpty()) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val PicturesEnd = 10.dp

private val HomeCardWidth = 232.dp
private val HomeCardGap = 20.dp

/** As wide as its cards, up to the whole row, so that short rails can share one. */
@Composable
private fun HomeRail(title: Int, entries: List<HomeItem>, model: CatalogViewModel, navigation: HomeNavigation, row: String, requestInitial: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.width(FocusGutter * 2 + HomeCardWidth * entries.size + HomeCardGap * (entries.size - 1))) {
        RailTitle(title)
        LazyRow(Modifier.glowBleed(), state = navigation.row(row), horizontalArrangement = Arrangement.spacedBy(HomeCardGap), contentPadding = HomeRowPadding) {
            items(entries, key = { it.source.serverId + it.id }) { item ->
                val episode = episodeCode(item.seasonNumber, item.episodeNumber)
                val left = (item.durationSeconds - item.positionSeconds).takeIf { item.positionSeconds > 0 && item.durationSeconds > 0 }
                PosterTile(title = item.showTitle.ifBlank { item.title }, image = item.backdropUrl ?: item.posterUrl, api = model.api, source = item.source,
                    // Without a landscape image, only videos have a thumbnail that fills the frame: posters are portrait.
                    whole = item.backdropUrl == null && item.kind != "video",
                    // The landscape image alone hardly tells the title. A poster shown in its place already carries it.
                    logo = item.logoUrl?.takeIf { item.backdropUrl != null }, labelOnTop = true,
                    modifier = Modifier.width(HomeCardWidth).homeFocus(navigation, row, item.source.serverId + item.id, requestInitial && item == entries.first()), landscape = true,
                    label = episode,
                    subtitle = listOfNotNull(
                        item.title.takeIf { item.showTitle.isNotBlank() },
                        left?.let { stringResource(R.string.time_left, durationLabel(it)) },
                        item.source.serverName.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    progress = if (item.durationSeconds > 0) (item.positionSeconds / item.durationSeconds).toFloat() else null,
                    onPlay = { model.playItem(item.id, item.source) },
                ) { model.openItem(item.id, item.source) }
            }
        }
    }
}

/** "S1 · E4", or null outside series. */
fun episodeCode(season: Int?, episode: Int?): String? = when {
    season != null && episode != null -> "S$season · E$episode"
    episode != null -> "E$episode"
    else -> null
}

/** A duration for people, e.g. "1 h 05" or "42 min". */
fun durationLabel(seconds: Double): String {
    val minutes = kotlin.math.max(1L, kotlin.math.round(seconds / 60).toLong())
    return if (minutes >= 60) "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}" else "$minutes min"
}

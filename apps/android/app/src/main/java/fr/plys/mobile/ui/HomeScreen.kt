package fr.plys.mobile.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import fr.plys.mobile.R
import fr.plys.mobile.data.CatalogCount
import fr.plys.mobile.data.CatalogKind
import fr.plys.mobile.data.HomeItem
import fr.plys.mobile.data.HomeResponse
import fr.plys.mobile.data.ItemCard
import fr.plys.mobile.data.ItemPage
import fr.plys.mobile.data.Library
import fr.plys.mobile.data.MIN_SEARCH_LENGTH
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.SearchGroup

/** Gutter of every screen: rows, grids and titles start at it. */
val FocusGutter = 16.dp
val RowFocusPadding = PaddingValues(horizontal = FocusGutter, vertical = 8.dp)
private val HomeRowPadding = RowFocusPadding

/** Width of a card in a home row: posters show three and a bit on a phone held upright, thumbnails one and a half. */
internal val PosterCardWidth = 112.dp
internal val ThumbCardWidth = 200.dp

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

    fun row(key: String): LazyListState = rows.getOrPut(key) { LazyListState() }
}

@Composable
private fun Modifier.homeFocus(navigation: HomeNavigation?, row: String, item: String, requestInitial: Boolean = false): Modifier {
    if (navigation == null) return focusInitially(requestInitial)
    val target = row to item
    val restore = remember(navigation) { navigation.focused?.let { it == target } ?: requestInitial }
    return focusInitially(restore).onFocusChanged { if (it.hasFocus) navigation.focused = target }
}

/**
 * Full-width rows stacked vertically, as on the TV: scroll down to change row, swipe a row to browse it.
 * The search field comes first; from [MIN_SEARCH_LENGTH] characters one row per kind of matches replaces the
 * other rows. Otherwise what the viewer was watching comes first, then the libraries and what was added lately,
 * so the home stays useful even before anything has been watched.
 */
@Composable
fun HomeScreen(
    data: HomeResponse, model: CatalogViewModel, catalogCounts: Map<CatalogKind, CatalogCount>,
    recent: Map<CatalogKind, List<ItemCard>> = emptyMap(), search: SearchState = SearchState(),
    navigation: HomeNavigation = remember { HomeNavigation() },
    libraries: List<Library> = emptyList(), libraryLatest: Map<String, ItemPage> = emptyMap(),
) {
    // Once the viewer has typed, rows that come and go with the results must not take the focus from the field.
    BackHandler(search.query.isNotEmpty()) { model.clearSearch() }
    LazyColumn(Modifier.fillMaxSize(), state = navigation.column, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
        item("search") { GlobalSearchField(search, modifier = Modifier.homeFocus(navigation, "search", "field")) { navigation.typed = true; model.search(it) } }
        if (search.active) {
            searchResults(search, model, requestInitial = !navigation.typed, navigation = navigation)
            return@LazyColumn
        }
        if (data.unavailableServers > 0) item("partial") {
            Text(partialResults(data.unavailableServers, data.unavailableServerNames), color = Plys.Warning, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = FocusGutter))
        }
        if (data.continueWatching.isNotEmpty()) item("continue") {
            HomeRail(R.string.continue_watching, data.continueWatching, model, navigation, "continue", requestInitial = !navigation.typed)
        }
        if (data.nextUp.isNotEmpty()) item("next") {
            HomeRail(R.string.next_up, data.nextUp, model, navigation, "next", requestInitial = !navigation.typed && data.continueWatching.isEmpty())
        }
        item("libraries") {
            Column {
                RailTitle(R.string.libraries)
                // Two tiles a line on a phone held upright, the four on one line once there is room for them.
                BoxWithConstraints(Modifier.padding(horizontal = FocusGutter, vertical = 8.dp)) {
                    val perLine = if (maxWidth < 600.dp) 2 else 4
                    // Each library kind, then every library (null).
                    val tiles: List<CatalogKind?> = CatalogKind.entries + null
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        tiles.chunked(perLine).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                line.forEach { kind ->
                                    if (kind != null) KindTile(kind, catalogCounts[kind], recent[kind].orEmpty(), model.api, Modifier.weight(1f)) { model.openKind(kind) }
                                    else HomeTile(stringResource(R.string.all_libraries),
                                        pluralStringResource(R.plurals.library_count, libraries.size, libraries.size),
                                        null, Icons.Outlined.VideoLibrary, emptyList(), model.api,
                                        Modifier.weight(1f), onClick = model::openLibraries)
                                }
                            }
                        }
                    }
                }
            }
        }
        val pinnedLibraries = libraries.filter { it.pinned == true }
        if (pinnedLibraries.isNotEmpty()) item("library-shortcuts") {
            LazyRow(state = navigation.row("library-shortcuts"),
                horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = HomeRowPadding) {
                items(pinnedLibraries, key = { it.id }) { library ->
                    LibraryTile(library, libraryLatest[library.id], model.api,
                        Modifier.width(ThumbCardWidth).homeFocus(navigation, "library-shortcuts", library.id), slim = true) { model.openLibrary(library) }
                }
            }
        }
        CatalogKind.entries.forEach { kind ->
            val cards = recent[kind].orEmpty()
            if (cards.isNotEmpty()) item("recent-${kind.value}") {
                Column {
                    RailTitle(recentLabel(kind))
                    LazyRow(state = navigation.row("recent-${kind.value}"), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = HomeRowPadding) {
                        items(cards, key = { it.id }) { card ->
                            MediaCard(card, model.api, Modifier.width(if (card.kind == "video") ThumbCardWidth else PosterCardWidth)
                                .homeFocus(navigation, "recent-${kind.value}", card.id), onPlay = { model.playCard(card) }) { model.openCard(card) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The page of the rail's search entry: the home screen's search field and result rows, alone. It opens empty with
 * the field being edited; back returns to the screen it was opened from.
 */
@Composable
fun SearchScreen(search: SearchState, model: CatalogViewModel, focusRequested: Boolean) {
    // Opened from the rail the field holds the focus; back from a result, the first match takes it.
    var typed by remember { mutableStateOf(focusRequested) }
    var editSearch by remember { mutableStateOf(false) }
    LaunchedEffect(focusRequested) {
        if (focusRequested) {
            typed = true
            editSearch = true
            model.searchFocusHandled()
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)) {
        item("search") { GlobalSearchField(search, startEditing = editSearch, onEditingStarted = { editSearch = false }) { typed = true; model.search(it) } }
        if (search.active) searchResults(search, model, requestInitial = !typed)
    }
}

@Composable
private fun GlobalSearchField(search: SearchState, startEditing: Boolean = false, onEditingStarted: () -> Unit = {}, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    Column(modifier.padding(horizontal = FocusGutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SearchField(search.query, onChange, stringResource(R.string.search_everything),
            Modifier.fillMaxWidth(), height = 48.dp, startEditing = startEditing, onEditingStarted = onEditingStarted)
        if (search.term.isNotEmpty() && !search.active) Text(stringResource(R.string.search_hint, MIN_SEARCH_LENGTH),
            style = MaterialTheme.typography.bodySmall, color = Plys.Muted)
    }
}

/** One row per kind with matches; the first match takes the focus when coming back from a result. */
private fun androidx.compose.foundation.lazy.LazyListScope.searchResults(search: SearchState, model: CatalogViewModel, requestInitial: Boolean, navigation: HomeNavigation? = null) {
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
        item("search-${group.kind}") { SearchRow(group, model, requestInitial && group == groups.first(), navigation) }
    }
}

@Composable
private fun SearchRow(group: SearchGroup, model: CatalogViewModel, requestInitial: Boolean, navigation: HomeNavigation?) {
    val kind = group.catalogKind ?: return
    Column {
        RailTitle("${stringResource(kindLabel(kind))} · ${pluralStringResource(R.plurals.title_count, group.total, group.total)}")
        LazyRow(state = navigation?.row("search-${group.kind}") ?: rememberLazyListState(), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = HomeRowPadding, verticalAlignment = Alignment.CenterVertically) {
            items(group.items, key = { it.id }) { card ->
                MediaCard(card, model.api, Modifier.width(if (card.kind == "video") ThumbCardWidth else PosterCardWidth)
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
    Text(title, style = MaterialTheme.typography.titleMedium, color = Plys.TextStrong,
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
        // Names given by the users are longer than those of the kinds: a word may not fit beside the pictures.
        MaterialTheme.typography.titleSmall.copy(hyphens = Hyphens.Auto), onClick)
}

/** [icon] stands in for the pictures of [latest] while there are none. */
@Composable
private fun HomeTile(title: String, subtitle: String, kind: CatalogKind?, icon: ImageVector, latest: List<ItemCard>, api: PlysApi, modifier: Modifier,
    slim: Boolean = false, titleStyle: TextStyle = MaterialTheme.typography.titleMedium, onClick: () -> Unit) {
    val video = kind == CatalogKind.OTHER
    val pictures = latest.mapNotNull { it.posterUrl }.take(2)
    val size = if (video) { if (slim) DpSize(64.dp, 36.dp) else DpSize(72.dp, 40.dp) } else if (slim) DpSize(42.dp, 63.dp) else DpSize(58.dp, 87.dp)
    val shift = if (video) 12.dp else 18.dp
    // The colours of the button and of the gradient are translucent: the watermark of the screen must not show through them.
    PlysButton(onClick = onClick, modifier = modifier.height(if (slim) 60.dp else 96.dp).background(Plys.Surface950, Plys.Card),
        shape = Plys.Card, contentPadding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize().background(kindGradient(kind)).clipToBounds()) {
            if (pictures.isEmpty()) Icon(icon, contentDescription = null, tint = LocalContentColor.current.copy(alpha = 0.85f),
                modifier = Modifier.align(if (slim) Alignment.CenterEnd else Alignment.TopEnd).padding(12.dp).size(24.dp))
            // The newest title in front. Posters run off the bottom of the tile, thumbnails fit in it.
            for (index in pictures.indices.reversed()) Poster(pictures[index], api, Modifier.align(Alignment.TopEnd)
                .padding(top = if (video) (if (slim) 12.dp else 8.dp) else 10.dp + 5.dp * index, end = PicturesEnd + shift * index)
                .wrapContentHeight(Alignment.Top, unbounded = true).size(size).shadow(6.dp, Plys.Small).clip(Plys.Small))
            // A name goes under the thumbnails of a full tile, and stops before the other pictures.
            val taken = if (pictures.isEmpty() || video && !slim) 0.dp else PicturesEnd + shift * (pictures.size - 1) + size.width + 4.dp
            Column(Modifier.align(if (slim) Alignment.CenterStart else Alignment.BottomStart).padding(start = 12.dp, end = maxOf(taken, 8.dp), bottom = if (slim) 0.dp else 12.dp)) {
                Text(title, style = titleStyle, fontWeight = FontWeight.Bold,
                    maxLines = if (slim || video && pictures.isNotEmpty()) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val PicturesEnd = 10.dp

@Composable
private fun HomeRail(title: Int, entries: List<HomeItem>, model: CatalogViewModel, navigation: HomeNavigation, row: String, requestInitial: Boolean, modifier: Modifier = Modifier) {
    Column(modifier) {
        RailTitle(title)
        LazyRow(state = navigation.row(row), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = HomeRowPadding) {
            items(entries, key = { it.source.serverId + it.id }) { item ->
                val episode = episodeCode(item.seasonNumber, item.episodeNumber)
                val left = (item.durationSeconds - item.positionSeconds).takeIf { item.positionSeconds > 0 && item.durationSeconds > 0 }
                PosterTile(title = item.showTitle.ifBlank { item.title }, image = item.backdropUrl ?: item.posterUrl, api = model.api, source = item.source,
                    // Without a landscape image, only videos have a thumbnail that fills the frame: posters are portrait.
                    whole = item.backdropUrl == null && item.kind != "video",
                    // The landscape image alone hardly tells the title. A poster shown in its place already carries it.
                    logo = item.logoUrl?.takeIf { item.backdropUrl != null }, labelOnTop = true,
                    modifier = Modifier.width(ThumbCardWidth).homeFocus(navigation, row, item.source.serverId + item.id, requestInitial && item == entries.first()), landscape = true,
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

package fr.plys.mobile.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import fr.plys.mobile.R
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.KindLibrary

@Composable
fun CatalogScreen(screen: Screen.Catalog, model: CatalogViewModel, libraries: List<KindLibrary>) {
    LaunchedEffect(screen.query.kind) { model.loadKindLibraries(screen.query.kind) }
    // Each listing has its own pages and scroll: back to a catalog shows its titles where they were left, a new filter starts at the top.
    val items = screen.list.pages.collectAsLazyPagingItems()
    val columns = catalogColumns(LocalConfiguration.current.screenWidthDp.dp)
    val grid = remember(screen.list) { LazyGridState(gridIndexOf(screen.focusedIndex, columns)) }
    var restored by remember(screen.list) { mutableStateOf(false) }
    LaunchedEffect(screen.list, items.itemCount) {
        if (!restored && items.itemCount > screen.focusedIndex) {
            grid.scrollToItem(gridIndexOf(screen.focusedIndex, columns))
            restored = true
        }
    }
    val scope = rememberCoroutineScope()
    // Back from a scrolled grid returns to the top on the search, without editing it; back again leaves the catalog.
    val search = remember { FocusRequester() }
    var focusSearch by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    // A list replaced while typing in the search field leaves the focus there: its first card taking it would end the editing and close the keyboard.
    val cardsTakeFocus = remember(screen.list) { !searchFocused }
    BackHandler(!searchFocused && (grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0)) {
        scope.launch { grid.scrollToItem(0) }
        focusSearch = true
    }
    val focusId = initialCardFocus(screen.focusedId, screen.page.items.firstOrNull()?.id, cardsTakeFocus)
    // Down from the search goes to the first card, which the geometric search missed under the wide field.
    val firstCard = remember(screen.list) { FocusRequester() }
    var firstCardShown by remember(screen.list) { mutableStateOf(false) }
    val total = screen.page.total
    val countLabel = scrollPosition(screen.focusedPosition, total)
        ?.let { pluralStringResource(R.plurals.title_position, total, it, total) }
        ?: pluralStringResource(R.plurals.title_count, total, total)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = FocusGutter, end = FocusGutter, top = 8.dp, bottom = FocusGutter),
            horizontalArrangement = Arrangement.spacedBy(CardSpacing), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The header scrolls away with the cards to leave them the height of the screen. Back on the toolbar the
            // grid returns to the top, as the focus alone would only bring the toolbar into view and leave the title hidden.
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { grid.animateScrollToItem(0) } }) {
                    // The header was out of the composition while scrolled away: the field is focused once it is back.
                    LaunchedEffect(focusSearch) {
                        if (focusSearch) {
                            search.requestFocus()
                            focusSearch = false
                        }
                    }
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(kindLabel(screen.query.kind)), style = MaterialTheme.typography.headlineMedium, color = Plys.TextStrong)
                        Text(countLabel, style = MaterialTheme.typography.bodyLarge, color = Plys.Muted, modifier = Modifier.padding(bottom = 4.dp))
                        if (screen.page.unavailableServers > 0) Text(partialResults(screen.page.unavailableServers, screen.page.unavailableServerNames),
                            style = MaterialTheme.typography.bodySmall, color = Plys.Warning, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    CatalogToolbar(screen, model, libraries, firstCard.takeIf { firstCardShown }, search) { searchFocused = it }
                    if (items.itemCount == 0 && items.loadState.refresh is LoadState.NotLoading) EmptyState(stringResource(R.string.empty), Modifier.padding(vertical = 12.dp))
                }
            }
            items(count = items.itemCount, key = items.itemKey { it.id }) { index ->
                val card = items[index]
                if (index == 0 && card != null) DisposableEffect(Unit) {
                    firstCardShown = true
                    onDispose { firstCardShown = false }
                }
                if (card != null) MediaCard(card, model.api,
                    Modifier.then(if (index == 0) Modifier.focusRequester(firstCard) else Modifier).focusInitially(card.id == focusId).onFocusChanged { if (it.hasFocus) model.rememberFocus(card.id, index) },
                    onPlay = { model.playCard(card) },
                ) { model.openCard(card) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                val loading = items.loadState.append is LoadState.Loading || items.loadState.refresh is LoadState.Loading
                val error = (items.loadState.append as? LoadState.Error)?.error ?: (items.loadState.refresh as? LoadState.Error)?.error
                if (loading) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp), color = Plys.Accent400, strokeWidth = 3.dp)
                }
                if (error != null) ErrorBanner(if (error is ClientException) LocalContext.current.errorMessage(error) else stringResource(R.string.error_network),
                    { items.retry() })
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Box(Modifier.fillMaxWidth().height(16.dp).background(
                Brush.verticalGradient(listOf(Plys.Surface950, Color.Transparent)),
            ))
        }
        // Once the header has scrolled away, the count stays in a corner.
        androidx.compose.animation.AnimatedVisibility(
            visible = grid.firstVisibleItemIndex > 0,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = FocusGutter),
        ) {
            Text(countLabel, style = MaterialTheme.typography.bodySmall, color = Plys.Muted,
                modifier = Modifier.background(Plys.Surface950.copy(alpha = 0.85f), Plys.Small).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

/** Narrowest poster of the catalog grid: its title stays readable, three a row on a common phone held upright. */
internal val MinCardWidth = 100.dp
private val CardSpacing = 10.dp

/** Columns of the catalog grid for a screen [width] wide: as many cards of at least [MinCardWidth] as fit, two at least. */
internal fun catalogColumns(width: Dp): Int =
    ((width - FocusGutter * 2 + CardSpacing) / (MinCardWidth + CardSpacing)).toInt().coerceIn(2, 10)

/**
 * Where the grid scrolls to show the card at [cardIndex]: the header comes first, and stays shown while the card is on
 * the first row.
 */
internal fun gridIndexOf(cardIndex: Int, columns: Int): Int = if (cardIndex < columns) 0 else cardIndex + 1

/** 1-based position of the focused title shown beside the total ("42/9394 titles"), or null when nothing is focused yet. */
internal fun scrollPosition(focusedPosition: Int?, total: Int): Int? =
    focusedPosition?.takeIf { total > 0 && it >= 0 }?.let { (it + 1).coerceAtMost(total) }

/**
 * The card that takes the focus when a list is shown: the one left focused, else the first. None when the list was
 * replaced while the search field held the focus, so that typing goes on with the keyboard open.
 */
internal fun initialCardFocus(focusedId: String?, firstId: String?, cardsTakeFocus: Boolean): String? =
    if (cardsTakeFocus) focusedId ?: firstId else null

package fr.plys.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.plys.tv.R
import fr.plys.tv.data.WatchlistItem

/** Kept with the watchlist entry in navigation history, including while its data is refreshed. */
class WatchlistNavigation {
    val grid = LazyGridState()
    internal var focused: String? = null
    /** The cards in the composition, by title. */
    internal val cards = mutableMapOf<String, FocusRequester>()
    private var shown: List<String> = emptyList()

    /**
     * A title removed from its page is gone when coming back: a neighbour takes the focus while the card is still there.
     * Once it is gone the focus goes to the first visible card, which scrolls the list.
     */
    internal fun update(keys: List<String>) {
        if (keys == shown) return
        watchlistNeighbours(focused, shown, keys).firstOrNull { cards[it]?.requestFocus() == true }
        shown = keys
    }
}

private val WatchlistItem.key: String get() = "${source.serverId}/$id"

/** The titles still listed that can replace [focused], best first: those after it, then those before. None while it is still shown. */
internal fun watchlistNeighbours(focused: String?, previous: List<String>, current: List<String>): List<String> {
    val position = previous.indexOf(focused)
    if (position < 0 || focused in current) return emptyList()
    val kept = current.toSet()
    return (previous.drop(position + 1) + previous.take(position).reversed()).filter { it in kept }
}

@Composable
private fun Modifier.watchlistFocus(navigation: WatchlistNavigation, key: String, first: Boolean): Modifier {
    val restore = remember(navigation) { navigation.focused?.let { it == key } ?: first }
    val requester = remember { FocusRequester() }
    DisposableEffect(navigation, key) {
        navigation.cards[key] = requester
        onDispose { navigation.cards.remove(key) }
    }
    return focusInitially(restore).focusRequester(requester).onFocusChanged { if (it.hasFocus) navigation.focused = key }
}

/** The titles the user plans to watch, from every server, most recently added first. */
@Composable
fun WatchlistScreen(screen: Screen.Watchlist, model: CatalogViewModel) {
    val items = screen.data.items
    val navigation = screen.navigation
    SideEffect { navigation.update(items.map { it.key }) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.watchlist), style = MaterialTheme.typography.headlineLarge, color = Plys.TextStrong)
            Text(pluralStringResource(R.plurals.title_count, items.size, items.size), style = MaterialTheme.typography.bodyLarge,
                color = Plys.Muted, modifier = Modifier.padding(bottom = 4.dp))
            if (screen.data.unavailableServers > 0) Text(partialResults(screen.data.unavailableServers, screen.data.unavailableServerNames),
                style = MaterialTheme.typography.bodySmall, color = Plys.Warning, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (items.isEmpty()) EmptyState(stringResource(R.string.watchlist_empty), Modifier.padding(top = 12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(128.dp), state = navigation.grid, modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp),
            contentPadding = PaddingValues(FocusGutter), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                // Videos are cropped like posters: the list mixes them with movies and series.
                PosterTile(title = item.title, image = item.posterUrl, api = model.api, source = item.source,
                    modifier = Modifier.watchlistFocus(navigation, item.key, first = index == 0),
                    subtitle = listOfNotNull(item.year?.toString(), item.source.serverName.takeIf { item.source.serverUrl != null && it.isNotBlank() })
                        .joinToString(" · "), onPlay = { model.playWatchlistItem(item) }) { model.openWatchlistItem(item) }
            }
        }
    }
}

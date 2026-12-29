package fr.plys.mobile.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import fr.plys.mobile.R

/** The titles the user plans to watch, from every server, most recently added first. */
@Composable
fun WatchlistScreen(screen: Screen.Watchlist, model: CatalogViewModel) {
    val items = screen.data.items
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.watchlist), style = MaterialTheme.typography.headlineMedium, color = Plys.TextStrong)
            Text(pluralStringResource(R.plurals.title_count, items.size, items.size), style = MaterialTheme.typography.bodyLarge,
                color = Plys.Muted, modifier = Modifier.padding(bottom = 4.dp))
            if (screen.data.unavailableServers > 0) Text(partialResults(screen.data.unavailableServers, screen.data.unavailableServerNames),
                style = MaterialTheme.typography.bodySmall, color = Plys.Warning, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (items.isEmpty()) EmptyState(stringResource(R.string.watchlist_empty), Modifier.padding(top = 12.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(catalogColumns(LocalConfiguration.current.screenWidthDp.dp)), state = screen.grid, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(items, key = { _, item -> "${item.source.serverId}/${item.id}" }) { _, item ->
                // Videos are cropped like posters: the list mixes them with movies and series.
                PosterTile(title = item.title, image = item.posterUrl, api = model.api, source = item.source,
                    subtitle = listOfNotNull(item.year?.toString(), item.source.serverName.takeIf { item.source.serverUrl != null && it.isNotBlank() })
                        .joinToString(" · "), onPlay = { model.playWatchlistItem(item) }) { model.openWatchlistItem(item) }
            }
        }
    }
}

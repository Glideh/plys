package fr.plys.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.plys.tv.R
import fr.plys.tv.data.ItemPage
import fr.plys.tv.data.Library

/** Every library of the server: the tiles of the home screen, each with its home shortcut below. */
@Composable
fun LibrariesScreen(libraries: List<Library>, latest: Map<String, ItemPage>, model: CatalogViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.libraries), style = MaterialTheme.typography.headlineMedium)
        if (libraries.isEmpty()) EmptyState(stringResource(R.string.empty))
        LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp)) {
            items(libraries, key = { it.id }) { library ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibraryTile(library, latest[library.id], model.api, Modifier.fillMaxWidth().focusInitially(library == libraries.first())) { model.openLibrary(library) }
                    library.pinned?.let { pinned ->
                        TileAction(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            stringResource(if (pinned) R.string.unpin_library else R.string.pin_library)) { model.setLibraryPinned(library, !pinned) }
                    }
                }
            }
        }
    }
}

/** The secondary action of a tile, below it and as wide: quiet until it takes the focus. */
@Composable
internal fun TileAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    PlysButton(onClick = onClick, transparent = true, modifier = modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Spacer(Modifier.weight(1f))
        Icon(icon, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
    }
}

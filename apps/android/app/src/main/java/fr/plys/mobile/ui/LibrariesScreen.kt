package fr.plys.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.plys.mobile.R
import fr.plys.mobile.data.ItemPage
import fr.plys.mobile.data.Library

/** Every library the account can open: the tiles of the home screen, each with its home shortcut below. */
@Composable
fun LibrariesScreen(libraries: List<Library>, latest: Map<String, ItemPage>, model: CatalogViewModel) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.libraries), style = MaterialTheme.typography.headlineMedium)
        if (libraries.isEmpty()) EmptyState(stringResource(R.string.empty))
        BoxWithConstraints {
            // As many tiles a line as on the home screen.
            LazyVerticalGrid(GridCells.Fixed(if (maxWidth < 600.dp) 2 else 4), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(libraries, key = { it.id }) { library ->
                    Column {
                        LibraryTile(library, latest[library.id], model.api, Modifier.fillMaxWidth()) { model.openLibrary(library) }
                        library.pinned?.let { pinned -> PinAction(pinned) { model.setLibraryPinned(library, !pinned) } }
                    }
                }
            }
        }
    }
}

/** The secondary action of a tile, below it and as wide. */
@Composable
private fun PinAction(pinned: Boolean, onClick: () -> Unit) {
    PlysButton(onClick = onClick, transparent = true, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) {
        Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(if (pinned) R.string.unpin_library else R.string.pin_library), style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

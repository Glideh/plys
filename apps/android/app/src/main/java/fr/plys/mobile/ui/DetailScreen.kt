package fr.plys.mobile.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import coil.compose.AsyncImage
import fr.plys.mobile.R
import fr.plys.mobile.data.Ancestor
import fr.plys.mobile.data.ChildItem
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.ItemCard
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.ServerRef
import kotlinx.coroutines.launch
import fr.plys.mobile.ui.PlysButton as Button

/**
 * The web's item page on a phone: the backdrop fills the top of the screen under the status bar, the title and the
 * actions follow over its faded bottom, then seasons, episodes, cast and crew as rows swiped sideways. The poster
 * thumbnail beside the title only shows once the screen is wide enough for it; on a narrow screen the backdrop is enough.
 */
@Composable
fun DetailScreen(screen: Screen.Detail, model: CatalogViewModel) {
    val item = screen.item
    val source = screen.source
    val playable = screen.playable
    val list = rememberLazyListState()
    var synopsis by remember { mutableStateOf(false) }
    val canPlay = item.playableVersion != null || item.playTarget != null
    BoxWithConstraints(Modifier.fillMaxSize().onPlayKey(if (canPlay) ({ model.play(item) }) else null)) {
        val wide = maxWidth >= 600.dp
        // The backdrop keeps the picture's 16:9 on a phone, and a third of the screen at most once it is wide.
        val backdropHeight = if (wide) maxHeight * 0.6f else (maxWidth * 9f / 16f).coerceAtMost(maxHeight * 0.45f)
        val backdropScroll = with(LocalDensity.current) { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toDp() else backdropHeight }
        Backdrop(item.backdropUrl ?: item.thumbUrl, model, screen, backdropHeight, wide, Modifier.offset { IntOffset(0, -(backdropScroll / 2).roundToPx()) })
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 32.dp)) {
            item("header") {
                // The title starts over the faded bottom of the backdrop.
                Row(Modifier.statusBarsPadding().padding(top = if (wide) 36.dp else (backdropHeight - 72.dp).coerceAtLeast(48.dp))
                    .padding(horizontal = FocusGutter), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    if (wide) Poster(item.posterUrl ?: item.thumbUrl, model.api,
                        Modifier.width(160.dp).height(if (item.posterUrl == null && item.thumbUrl != null) 90.dp else 240.dp)
                            .shadow(20.dp, Plys.Card).clip(Plys.Card).border(1.dp, Plys.Hairline, Plys.Card), source)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Header(item) { model.openItem(it.id, source) }
                        item.overview?.takeIf { it.isNotBlank() }?.let { Synopsis(it) { synopsis = true } }
                        // Play holds its label; the other actions (restart, watched, watchlist, next episode) are icons, like
                        // on the web, and the line scrolls sideways if it still runs out of room.
                        Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (canPlay) {
                                val position = item.playTarget?.positionSeconds ?: item.positionSeconds
                                Button(onClick = { model.play(item) }, primary = true,
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp), tint = LocalContentColor.current)
                                    Spacer(Modifier.width(6.dp))
                                    Text(playLabel(item, playable, position), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                                }
                                if (position > 0 && item.playableVersion != null) Action(R.string.restart, iconOnly = true) { model.play(item, restart = true) }
                                // Where the play button sends the video: the phone, or the renderer picked here.
                                CastButton(model.cast)
                            } else if (item.children.isEmpty()) Text(stringResource(R.string.unavailable), color = Plys.Warning)
                            if (canPlay || item.kind == "episode") Action(if (item.watched) R.string.mark_unwatched else R.string.mark_watched, iconOnly = true) { model.toggleWatched() }
                            if (item.canWatchlist) Action(if (item.inWatchlist) R.string.remove_from_watchlist else R.string.add_to_watchlist, iconOnly = true) { model.toggleWatchlist() }
                            item.next?.let { next -> Action(R.string.next_episode, iconOnly = true) { model.openItem(next.id, source) } }
                        }
                    }
                }
            }
            item("tracks") {
                Box(Modifier.fillMaxWidth().padding(start = if (wide) 160.dp + 24.dp else 0.dp)) { PlaybackSelectionControls(screen, model) }
            }
            if (item.children.isNotEmpty()) item("children") {
                ChildrenRow(item, model, source)
            }
            if (item.cast.isNotEmpty()) item("cast") {
                PeopleRow(R.string.cast, item.cast, model.api, source) { model.openPerson(item, "actors", it) }
            }
            val directors = item.directorCredits
            if (directors.isNotEmpty()) item("directors") {
                PeopleRow(if (item.kind == "series") R.string.creators_title else R.string.directors_title, directors, model.api, source) {
                    model.openPerson(item, "creators", it)
                }
            }
            if (item.collection.isNotEmpty()) item("collection") { CollectionRow(item, model, source) }
            val saga = item.tmdbCollectionId
            if (item.kind == "movie" && saga != null) item("tmdb-collection") {
                TmdbCollectionRow(saga, item.id, item.metadataLanguage, model)
            }
        }
    }
    if (synopsis) SynopsisDialog(detailTitle(item), item.overview.orEmpty()) { synopsis = false }
}

/** The other movies of the TMDB saga across the servers; hidden until loaded and when the movie is alone in it. */
@Composable
private fun TmdbCollectionRow(collectionId: Int, itemId: String, metadataLanguage: String?, model: CatalogViewModel) {
    var cards by remember(collectionId, itemId, metadataLanguage) { mutableStateOf<List<ItemCard>?>(null) }
    var error by remember(collectionId, itemId, metadataLanguage) { mutableStateOf<ClientException?>(null) }
    var attempt by remember(collectionId, itemId, metadataLanguage) { mutableStateOf(0) }
    LaunchedEffect(collectionId, itemId, metadataLanguage, attempt) {
        error = null
        try {
            // The open movie keeps its place in the saga, set apart; a saga holding nothing else is not shown.
            cards = model.api.tmdbCollection(collectionId, metadataLanguage).takeIf { saga -> saga.any { !isCurrent(it, itemId) } }.orEmpty()
        } catch (failure: ClientException) {
            error = failure
        }
    }
    val data = cards
    val failure = error
    if (failure == null && data.isNullOrEmpty()) return
    if (failure != null) Column {
        RailTitle(R.string.tmdb_collection)
        ErrorBanner(LocalContext.current.errorMessage(failure), { attempt++ }, Modifier.padding(horizontal = FocusGutter))
    } else if (data != null) DetailRow(R.string.tmdb_collection) {
        items(data, key = { it.id }) { card ->
            MediaCard(card, model.api, Modifier.width(PosterCardWidth), onPlay = { model.playCard(card) }, current = isCurrent(card, itemId)) { model.openCard(card) }
        }
    }
}

private fun isCurrent(card: ItemCard, itemId: String) = card.id == itemId || card.sources.any { it.itemId == itemId }

/**
 * The backdrop: across the top of a phone, faded towards the bottom where the title starts; on a wide screen, behind the
 * page and faded towards the left where the text is, as on the TV.
 */
@Composable
private fun Backdrop(path: String?, model: CatalogViewModel, screen: Screen.Detail, height: Dp, wide: Boolean, modifier: Modifier = Modifier) {
    // Without a picture, the fades would only darken the glow behind the screens.
    if (path == null) return
    Box(modifier.fillMaxWidth().height(height)) {
        AsyncImage(model = model.api.posterUrl(path, screen.source), contentDescription = null,
            modifier = Modifier.fillMaxSize().alpha(if (wide) 0.5f else 0.75f), contentScale = ContentScale.Crop)
        if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Plys.Surface950, 0.35f to Plys.Surface950.copy(alpha = 0.85f), 1f to Color.Transparent)))
        // Darkens the status bar's icons' background and fades into the page below.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Plys.Surface950.copy(alpha = 0.6f), 0.25f to Color.Transparent, 0.55f to Color.Transparent, 1f to Plys.Surface950)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(item: ItemDetail, openAncestor: (Ancestor) -> Unit) {
    if (item.ancestors.isNotEmpty()) Breadcrumb(item.ancestors, openAncestor)
    Text(detailTitle(item), style = MaterialTheme.typography.headlineMedium, color = Plys.TextStrong, maxLines = 3, overflow = TextOverflow.Ellipsis)
    item.originalTitle?.takeIf { it.isNotBlank() && it != item.title }?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = Plys.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val facts = listOfNotNull(
        episodeCode(item.seasonNumber.takeIf { item.kind == "episode" }, item.episodeNumber),
        item.year?.toString(),
        item.runtimeMinutes?.takeIf { it > 0 }?.let { durationLabel(it * 60.0) },
        stringResource(R.string.watched).takeIf { item.watched },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Plys.Text)
        item.rating?.takeIf { it > 0 }?.let { TmdbRating(it) }
        item.imdbRating?.takeIf { it > 0 }?.let { ImdbRating(it) }
        item.genres.take(4).forEach { genre ->
            Text(genre, style = MaterialTheme.typography.labelMedium, color = Plys.Text, maxLines = 1,
                modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 2.dp))
        }
    }
    item.tagline?.takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = Plys.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The series and season above an episode, or the series above a season, like the web's breadcrumb: each one is a
 * button, reached by pressing up from the actions, that opens that level (back returns here).
 */
@Composable
private fun Breadcrumb(ancestors: List<Ancestor>, open: (Ancestor) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ancestors.forEachIndexed { index, ancestor ->
            if (index > 0) Text("›", style = MaterialTheme.typography.titleSmall, color = Plys.Muted)
            val label = if (ancestor.kind == "season" && ancestor.seasonNumber != null) stringResource(R.string.season, ancestor.seasonNumber) else ancestor.title
            Button(onClick = { open(ancestor) }, modifier = Modifier.weight(1f, fill = false), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "Play", "Resume at 12:04" or, on a series, the episode that will play. */
@Composable
private fun playLabel(item: ItemDetail, playable: ItemDetail, position: Double): String {
    val base = if (position > 0) stringResource(R.string.resume, clock(position)) else stringResource(R.string.play)
    if (item.playableVersion != null || playable.id == item.id) return base
    val code = episodeCode(playable.seasonNumber, playable.episodeNumber) ?: return base
    return "$base · $code"
}

@Composable
private fun ChildrenRow(item: ItemDetail, model: CatalogViewModel, source: ServerRef?) {
    val title = if (item.kind == "series") R.string.seasons else R.string.episodes
    DetailRow(title) {
        items(item.children, key = { it.id }) { child ->
            val modifier = Modifier
            if (child.kind == "season") PosterTile(
                title = childLabel(child), image = child.posterUrl, api = model.api, source = source,
                modifier = modifier.width(PosterCardWidth), watched = child.watched, unwatched = child.unwatchedCount,
                onPlay = { model.playItem(child.id, source) },
            ) { model.openItem(child.id, source) }
            else {
                val runtime = child.runtimeMinutes?.takeIf { it > 0 }
                PosterTile(
                    title = child.title.ifBlank { childLabel(child) }, image = child.thumbUrl ?: child.posterUrl, api = model.api, source = source,
                    modifier = modifier.width(ThumbCardWidth), landscape = true, watched = child.watched,
                    label = when (child.kind) {
                        "episode" -> child.episodeNumber?.let { "E$it" }
                        else -> null
                    },
                    subtitle = listOfNotNull(
                        runtime?.let { durationLabel(it * 60.0) },
                        child.overview?.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    progress = runtime?.let { (child.positionSeconds / (it * 60.0)).toFloat() }?.takeIf { child.positionSeconds > 0 },
                    onPlay = { model.playItem(child.id, source) },
                ) { model.openItem(child.id, source) }
            }
        }
    }
}

/** The other titles of the movie's or video's collection, like the web's section at the bottom of the page. */
@Composable
private fun CollectionRow(item: ItemDetail, model: CatalogViewModel, source: ServerRef?) {
    DetailRow(R.string.collection) {
        items(item.collection, key = { it.id }) { card ->
            val landscape = card.kind == "video"
            PosterTile(
                title = card.title, image = card.posterUrl, api = model.api, source = source,
                modifier = Modifier.width(if (landscape) ThumbCardWidth else PosterCardWidth), landscape = landscape,
                subtitle = card.year?.toString(), watched = card.watched,
                onPlay = { model.playItem(card.id, source) },
            ) { model.openItem(card.id, source) }
        }
    }
}

/** A titled row of the detail page, swiped sideways. */
@Composable
internal fun DetailRow(title: Int, spacing: Dp = 12.dp, content: LazyListScope.() -> Unit) {
    Column {
        RailTitle(title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing), contentPadding = RowFocusPadding, content = content)
    }
}

/** Seasons and episodes without metadata have no title: show their number instead. */
@Composable
fun detailTitle(item: ItemDetail): String = item.title.ifBlank {
    when {
        item.kind == "season" && item.seasonNumber != null -> stringResource(R.string.season, item.seasonNumber)
        item.kind == "episode" && item.episodeNumber != null -> stringResource(R.string.episode, item.episodeNumber)
        else -> ""
    }
}

@Composable
private fun childLabel(item: ChildItem): String {
    val label = when (item.kind) {
        "season" -> stringResource(R.string.season, item.seasonNumber ?: 0)
        "episode" -> stringResource(R.string.episode, item.episodeNumber ?: 0)
        else -> ""
    }
    return listOf(label, item.title).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

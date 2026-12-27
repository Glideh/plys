package fr.plys.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import fr.plys.mobile.PlysApplication
import fr.plys.mobile.R
import fr.plys.mobile.cast.CastManager
import fr.plys.mobile.cast.CastTransport
import fr.plys.mobile.cast.GoogleCastDevice
import fr.plys.mobile.cast.Receiver
import fr.plys.mobile.cast.Renderer
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.PlaybackSelection
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.ServerRef

/** Opens the choice of the device videos play on; lit while a renderer is picked. */
@Composable
fun CastButton(cast: CastManager, modifier: Modifier = Modifier) {
    val target by cast.target.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(if (target != null) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
            contentDescription = target?.let { stringResource(R.string.cast_playing_on, it.name) } ?: stringResource(R.string.cast_button),
            tint = if (target != null) Plys.Accent400 else Plys.Text)
    }
    if (open) CastDialog(cast) { open = false }
}

/**
 * The phone, then the DLNA renderers and Google Cast devices of the local network as they answer the search started
 * on opening, each with its protocol, since a TV may offer both.
 */
@Composable
fun CastDialog(cast: CastManager, dismiss: () -> Unit) {
    val target by cast.target.collectAsStateWithLifecycle()
    val devices by cast.devices.collectAsStateWithLifecycle()
    val searching by cast.searching.collectAsStateWithLifecycle()
    DisposableEffect(cast) {
        cast.search()
        onDispose { cast.stopSearch() }
    }
    fun pick(receiver: Receiver?) {
        cast.select(receiver)
        dismiss()
    }
    ChoiceDialog(stringResource(R.string.cast_to), dismiss) {
        item("phone") { Choice(stringResource(R.string.cast_this_phone), target == null) { pick(null) } }
        devices.forEach { receiver ->
            val protocol = when (receiver) {
                is Renderer -> R.string.cast_protocol_dlna
                is GoogleCastDevice -> R.string.cast_protocol_google_cast
            }
            item(receiver.id) { Choice(receiver.name, receiver.id == target?.id, detail = stringResource(protocol)) { pick(receiver) } }
        }
        item("search") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (searching) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Plys.Accent400, strokeWidth = 2.dp)
                    Text(stringResource(R.string.cast_searching), style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                } else {
                    if (devices.isEmpty()) Text(stringResource(R.string.cast_none), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                    else androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    Action(R.string.cast_search_again) { cast.search() }
                }
            }
        }
    }
}

/**
 * The phone as the remote of a video playing on a renderer: the artwork, the progress and the transport controls.
 * Leaving the screen stops the video on the device and saves where it was.
 */
@Composable
fun CastScreen(
    item: ItemDetail, initialPosition: Double, api: PlysApi, transport: CastTransport, onClosed: () -> Unit,
    source: ServerRef? = null, selection: PlaybackSelection = PlaybackSelection(),
) {
    val context = LocalContext.current
    val application = context.applicationContext as PlysApplication
    val model = remember(source?.serverId, item.id, selection, transport) {
        CastController(AndroidCastPlatform(application), api, transport, item, initialPosition, source, selection)
    }
    DisposableEffect(model) {
        model.start()
        onDispose { model.close() }
    }
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { model.close(onClosed) }
    Column(Modifier.fillMaxSize().background(Plys.Surface950).safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.close(onClosed) }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back), tint = Plys.Text)
            }
            Icon(Icons.Outlined.CastConnected, contentDescription = null, tint = Plys.Accent400, modifier = Modifier.padding(start = 4.dp, end = 8.dp))
            Text(stringResource(R.string.cast_playing_on, model.deviceName), style = MaterialTheme.typography.titleSmall,
                color = Plys.Accent300, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val artwork = state.item.thumbUrl ?: state.item.backdropUrl ?: state.item.posterUrl
            if (artwork != null) AsyncImage(model = api.posterUrl(artwork, source), contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(Plys.Card).background(Color.Black))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val heading = listOfNotNull(
                state.item.ancestors.firstOrNull()?.title?.takeIf { it.isNotBlank() },
                episodeCode(state.item.seasonNumber.takeIf { state.item.kind == "episode" }, state.item.episodeNumber),
            ).joinToString(" · ")
            if (heading.isNotBlank()) Text(heading, style = MaterialTheme.typography.titleSmall, color = Plys.Accent300)
            Text(detailTitle(state.item), style = MaterialTheme.typography.titleLarge, color = Plys.TextStrong, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        Progress(
            position = state.position, duration = state.duration,
            showEnd = !state.paused && !state.loading && !state.ended && state.error == null,
            streamInfo = versionSummary(state.item, state.selection),
            onSeek = if (state.duration > 0 && !state.ended && state.error == null) model::seekTo else null,
        )
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.ended) Text(stringResource(R.string.ended), color = Plys.Muted)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Outlined.Replay10, R.string.rewind, enabled = !state.ended && state.error == null) { model.seek(-DPAD_SEEK_SECONDS) }
            when {
                state.error != null -> IconAction(Icons.Outlined.Refresh, R.string.retry, primary = true, onClick = model::retry)
                else -> IconAction(if (state.paused || state.ended) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    if (state.paused || state.ended) R.string.play else R.string.pause, primary = true,
                    enabled = !state.loading && !state.ended, onClick = model::togglePause)
            }
            IconAction(Icons.Outlined.Forward10, R.string.forward, enabled = !state.ended && state.error == null) { model.seek(DPAD_SEEK_SECONDS) }
            if (state.item.next != null) IconAction(Icons.Outlined.SkipNext, R.string.next_episode, onClick = model::next)
            IconAction(Icons.Outlined.Stop, R.string.cast_stop) { model.close(onClosed) }
            if (state.loading) CircularProgressIndicator(Modifier.size(28.dp), color = Plys.Accent400, strokeWidth = 3.dp)
        }
    }
}

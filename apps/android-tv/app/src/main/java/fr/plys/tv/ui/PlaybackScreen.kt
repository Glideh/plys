package fr.plys.tv.ui

import android.text.format.DateFormat
import android.util.TypedValue
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.plys.tv.MainActivity
import fr.plys.tv.PlysApplication
import fr.plys.tv.R
import fr.plys.tv.data.ClientException
import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.PlaybackSelection
import fr.plys.tv.data.PlaybackSession
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.ServerRef
import fr.plys.tv.data.Version
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import fr.plys.tv.ui.PlysButton as Button

/** Seconds moved by one left or right press while the controls are hidden, or by the rewind and forward buttons. */
private const val DPAD_SEEK_SECONDS = 10.0

/** Seconds moved by one press of the remote's seek keys (rewind, fast forward, previous, next). */
private const val SKIP_SEEK_SECONDS = 60.0

/** Delay after the last seek press before the accumulated seek is applied. */
private const val DPAD_SEEK_DELAY_MS = 700L
private const val SEEK_PREVIEW_FADE_MS = 250
private data class SeekPreview(val offset: Double, val target: Double)

/** What the subtitle view needs from the composition, read again each time the picture's frame is laid out. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitlePlacement {
    /** Height of the controls while they show, null while they are hidden. */
    var controlsHeight: Int? = null
    /** Draws the text cues, over Media3's subtitle view and in the same frame; Media3's view keeps the image cues. */
    var cueView: SubtitleCueView? = null

    fun place(playerView: PlayerView) {
        val view = playerView.subtitleView ?: return
        val screen = IntArray(2).also(playerView::getLocationInWindow)
        val frame = IntArray(2).also(view::getLocationInWindow)
        val gap = (screen[1] + playerView.height) - (frame[1] + view.height)
        val bottom = subtitleBottomPadding(playerView.height, gap, controlsHeight)
        if (view.paddingBottom != bottom) view.setPadding(0, 0, 0, bottom)
        cueView?.let { if (it.paddingBottom != bottom) it.setPadding(0, 0, 0, bottom) }
    }
}
internal fun playbackControlsVisible(
    requested: Boolean,
    loading: Boolean,
    seekInProgress: Boolean,
    autoAdvancing: Boolean = false,
): Boolean = !autoAdvancing && (requested || (loading && !seekInProgress))

/**
 * What left or right moves by: the same while the controls are hidden and on the focused timeline. Null when the key
 * moves the focus between the buttons instead, 0 when there is nothing left to move to.
 */
internal fun dpadSeek(keyCode: Int, controlsVisible: Boolean, timelineFocused: Boolean, ended: Boolean): Double? = when {
    controlsVisible && !timelineFocused -> null
    keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> -DPAD_SEEK_SECONDS
    ended -> 0.0
    else -> DPAD_SEEK_SECONDS
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun PlaybackScreen(item: ItemDetail, initialPosition: Double, api: PlysApi, onClosed: () -> Unit, source: ServerRef? = null, selection: PlaybackSelection = PlaybackSelection()) {
    val context = LocalContext.current
    val activity = context as MainActivity
    val model = remember(source?.serverId, item.id, selection) {
        PlayerController(context.applicationContext as PlysApplication, api, item, initialPosition, source, selection)
    }
    DisposableEffect(model) { onDispose { model.dispose() } }
    val state by model.state.collectAsStateWithLifecycle()
    val subtitleSearch by model.subtitleSearch.collectAsStateWithLifecycle()
    val cues by model.cues.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(model, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.start()
                Lifecycle.Event.ON_STOP -> model.background()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.start()
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            lifecycle.removeObserver(observer)
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    var showControls by remember { mutableStateOf(true) }
    var controlsHeight by remember { mutableIntStateOf(0) }
    var interaction by remember { mutableIntStateOf(0) }
    // The open pages of the player menu, the last one shown; empty while it is closed.
    var menu by remember { mutableStateOf(emptyList<PlayerMenu>()) }
    fun showMenu(path: List<PlayerMenu>) {
        // The online search lives as long as its page.
        if (PlayerMenu.SubtitleSearch in menu && PlayerMenu.SubtitleSearch !in path) model.closeSubtitleSearch()
        menu = path
    }
    fun openMenu(page: PlayerMenu) = showMenu(menu + page)
    fun menuBack() = showMenu(menu.dropLast(1))
    fun closeMenu() = showMenu(emptyList())
    val subtitleStore = remember { SubtitleStyleStore(context.applicationContext) }
    var subtitleStyle by remember { mutableStateOf(subtitleStore.read()) }
    fun setSubtitleStyle(style: SubtitleStyle) {
        subtitleStyle = style
        subtitleStore.save(style)
        menuBack()
    }
    val placement = remember { SubtitlePlacement() }
    val typeface = remember(subtitleStyle.weight) { subtitleTypeface(context, subtitleStyle.weight) }
    val scope = rememberCoroutineScope()
    // The preference is the user's, shared with the web player.
    var autoplay by remember { mutableStateOf(api.autoplayNext) }
    var autoAdvancing by remember(model) { mutableStateOf(false) }
    LaunchedEffect(model, autoplay) { model.setAutoplay(autoplay) }
    val upNext = state.ended && state.item.next != null && autoplay && state.error == null && !state.loading
    fun toggleAutoplay() {
        val wanted = !autoplay
        autoplay = wanted
        scope.launch { autoplay = try { api.setAutoplayNext(wanted) } catch (_: ClientException) { !wanted } }
    }
    LaunchedEffect(model, state.item.id, upNext) {
        if (!upNext) return@LaunchedEffect
        autoAdvancing = true
        showControls = false
        closeMenu()
        model.closeSubtitleSearch()
        model.next()
    }
    LaunchedEffect(state.loading, state.ended, state.error) {
        if ((!state.loading && !state.ended) || state.error != null) autoAdvancing = false
    }
    // Every seek press (left and right on the timeline or while the controls are hidden, the remote's seek keys, the
    // rewind and forward buttons) adds to one offset, applied once the presses stop: one server session is opened, not one per press.
    var pendingSeek by remember { mutableDoubleStateOf(0.0) }
    var seekPresses by remember { mutableIntStateOf(0) }
    var seekPreview by remember { mutableStateOf<SeekPreview?>(null) }
    var seekInProgress by remember { mutableStateOf(false) }
    val controlsRequested = showControls || menu.isNotEmpty() || subtitleSearch != null || state.paused || state.error != null || state.ended
    fun queueSeek(delta: Double) {
        pendingSeek += delta
        seekPreview = SeekPreview(
            offset = pendingSeek,
            target = (state.position + pendingSeek).coerceIn(0.0, state.duration.takeIf { it > 0 } ?: Double.MAX_VALUE),
        )
        seekPresses++
    }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    var timelineFocused by remember { mutableStateOf(false) }
    val visible = playbackControlsVisible(
        controlsRequested, state.loading, seekInProgress,
        autoAdvancing = (upNext || autoAdvancing) && state.error == null,
    )
    LaunchedEffect(interaction, state.paused, state.loading, state.error, state.ended, menu, subtitleSearch != null) {
        if (!state.paused && !state.loading && state.error == null && !state.ended && menu.isEmpty() && subtitleSearch == null) {
            delay(5000)
            showControls = false
        }
    }
    LaunchedEffect(seekPresses) {
        if (seekPresses == 0) return@LaunchedEffect
        delay(DPAD_SEEK_DELAY_MS)
        seekInProgress = true
        model.seek(pendingSeek)
        pendingSeek = 0.0
        seekPresses = 0
    }
    LaunchedEffect(seekPresses) {
        if (seekPresses == 0 && seekPreview != null) {
            delay(SEEK_PREVIEW_FADE_MS.toLong())
            seekPreview = null
        }
    }
    LaunchedEffect(state.loading, seekPresses) {
        if (seekInProgress && !state.loading && seekPresses == 0) seekInProgress = false
    }
    // Focus goes to the first button when the controls appear, or when an error or the end replaces it; a seek
    // keeps the focus on the button that was pressed, so it can be pressed again.
    LaunchedEffect(visible, state.ended, state.error != null, upNext) {
        androidx.compose.runtime.withFrameNanos { }
        if (visible) playFocus.requestFocus() else {
            rootFocus.requestFocus()
            timelineFocused = false
        }
    }
    fun back() {
        if (visible && !state.paused && !state.loading && state.error == null && !state.ended) {
            showControls = false
        } else model.close(onClosed)
    }
    BackHandler { back() }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { event ->
                // Read as a key too: from a focused button, Compose would use the first press to move the focus to this
                // box, and only the second one would reach the BackHandler.
                if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.type == KeyEventType.KeyUp) back()
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interaction++
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { model.togglePause(); showControls = true; true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { model.setPaused(true); showControls = true; true }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { model.setPaused(false); showControls = true; true }
                    // The remote's seek keys move by a minute, whether the controls are shown or not: they move no focus.
                    KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { queueSeek(-SKIP_SEEK_SECONDS); true }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> { queueSeek(SKIP_SEEK_SECONDS); true }
                    // Hidden controls or focused timeline: left and right move through the video, in the same way.
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val delta = dpadSeek(event.nativeKeyEvent.keyCode, visible, timelineFocused, state.ended)
                        if (delta != null && delta != 0.0) queueSeek(delta)
                        delta != null
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val wasHidden = !visible
                        showControls = true
                        wasHidden
                    }
                    else -> false
                }
            }.focusRequester(rootFocus).focusable(),
    ) {
        AndroidView(
            factory = { PlayerView(it).apply {
                player = model.player
                useController = false
                isFocusable = false
                val playerView = this
                subtitleView?.apply {
                    // Cues and stream styles must not change the chosen size, nor the controls' padding.
                    setApplyEmbeddedFontSizes(false)
                    // The frame follows the picture's shape once the video size is known: the padding is computed again.
                    addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> view.post { placement.place(playerView) } }
                    (parent as? android.view.ViewGroup)?.let { frame ->
                        val cueView = SubtitleCueView(it)
                        frame.addView(cueView, frame.indexOfChild(this) + 1, android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
                        placement.cueView = cueView
                    }
                }
            } },
            update = {
                it.player = model.player
                // Text cues are drawn with an outline proportional to their size; image cues stay with Media3.
                val cueView = placement.cueView
                it.subtitleView?.setCues(if (cueView == null) cues else cues.filter { cue -> cue.bitmap != null })
                cueView?.setCues(cues.filter { cue -> cue.bitmap == null })
                cueView?.setStyle(
                    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, subtitleStyle.size.sp, it.resources.displayMetrics),
                    typeface, subtitleStyle.weight, subtitleStyle.background,
                )
                // WebVTT cues sit on the last line, which ignores the bottom padding fraction: a padding keeps them
                // above the controls, or off the bottom edge that TVs may crop.
                placement.controlsHeight = if (visible) controlsHeight else null
                placement.place(it)
            },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = !visible && seekPreview != null,
            enter = fadeIn(animationSpec = tween(SEEK_PREVIEW_FADE_MS)),
            exit = fadeOut(animationSpec = tween(SEEK_PREVIEW_FADE_MS)),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 28.dp),
        ) {
            SeekProgress(
                preview = seekPreview ?: return@AnimatedVisibility,
                duration = state.duration,
            )
        }
        // Scrims keep the text readable over bright pictures without hiding the video behind a solid bar.
        if (visible) {
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(160.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)))))
            Column(Modifier.align(Alignment.TopStart).padding(horizontal = 48.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val context = listOfNotNull(
                    state.item.ancestors.firstOrNull()?.title?.takeIf { it.isNotBlank() },
                    episodeCode(state.item.seasonNumber.takeIf { state.item.kind == "episode" }, state.item.episodeNumber),
                ).joinToString(" · ")
                if (context.isNotBlank()) Text(context, style = MaterialTheme.typography.titleMedium, color = Plys.Accent300)
                val year = playerYear(state.item)
                Text(buildAnnotatedString {
                    append(detailTitle(state.item))
                    if (year != null) withStyle(SpanStyle(color = Plys.Muted)) { append("  $year") }
                }, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                // Under the title rather than over the middle of the picture, which stays visible while paused.
                pauseLogo(state)?.let { logo ->
                    AsyncImage(model = api.posterUrl(logo, source), contentDescription = detailTitle(state.item),
                        modifier = Modifier.padding(top = 16.dp).fillMaxWidth(0.3f).height(110.dp),
                        alignment = Alignment.TopStart, contentScale = ContentScale.Fit)
                }
            }
        }
        if (visible) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { controlsHeight = it.height }
                .padding(horizontal = 48.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val version = state.selection.version(state.item)
            val streamInfo = streamInfo(state, stringResource(R.string.transcode_video), stringResource(R.string.transcode_audio))
            Progress(
                position = seekPreview?.target ?: state.position,
                duration = state.duration,
                showEnd = !state.ended && seekPreview == null,
                showCursor = seekPreview != null,
                streamInfo = streamInfo,
                seekOffset = seekPreview?.let { seekOffset(it.offset) },
                focused = timelineFocused,
                // Down always returns to the first button, whatever is level with the middle of the timeline.
                timelineModifier = Modifier.testTag("player-timeline").focusProperties { down = playFocus }
                    .onFocusChanged { timelineFocused = it.isFocused }.focusable(),
            )
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.ended && !upNext) Text(stringResource(R.string.ended), color = Plys.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    state.error != null -> IconAction(Icons.Outlined.Refresh, R.string.retry, Modifier.focusRequester(playFocus), onClick = model::retry)
                    state.ended -> IconAction(Icons.AutoMirrored.Outlined.ArrowBack, R.string.back, Modifier.focusRequester(playFocus)) { model.close(onClosed) }
                    // Stays enabled while loading (pausing is ignored then) so it never loses the focus.
                    else -> IconAction(if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (state.paused) R.string.play else R.string.pause,
                        Modifier.focusRequester(playFocus), primary = true, onClick = model::togglePause)
                }
                // Presses add up like left and right; seeking while a seek loads moves from the position already requested.
                IconAction(Icons.Outlined.Replay10, R.string.rewind) { queueSeek(-DPAD_SEEK_SECONDS) }
                IconAction(Icons.Outlined.Forward10, R.string.forward, enabled = !state.ended) { queueSeek(DPAD_SEEK_SECONDS) }
                if (version != null && version.audio.size > 1) IconAction(Icons.Outlined.Audiotrack, R.string.audio) { showMenu(listOf(PlayerMenu.Audio)) }
                if (version != null && (version.subtitles.isNotEmpty() || version.externalSubtitles.isNotEmpty() || state.item.subtitleSearch)) IconAction(Icons.Outlined.Subtitles, R.string.subtitles) { showMenu(listOf(PlayerMenu.Subtitles)) }
                IconAction(Icons.Outlined.Speed, R.string.quality) { showMenu(listOf(PlayerMenu.Quality)) }
                if (state.item.next != null) IconAction(Icons.Outlined.SkipNext, R.string.next_episode) { model.next() }
                if (state.item.next != null) AutoplayToggle(autoplay, ::toggleAutoplay)
                if (state.loading) CircularProgressIndicator(Modifier.size(28.dp), color = Plys.Accent400, strokeWidth = 3.dp)
            }
        }
    }
    val version = state.selection.version(state.item)
    // A downloaded subtitle is selected at once: the search ends and the menu closes on it.
    LaunchedEffect(subtitleSearch == null) {
        if (subtitleSearch == null && PlayerMenu.SubtitleSearch in menu) menu = emptyList()
    }
    MenuDialog(menu, ::menuBack) { page ->
        when (page) {
            PlayerMenu.Quality -> MenuPage(stringResource(R.string.quality), ::menuBack) {
                item {
                    Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.detected_bandwidth,
                            if (state.detectedBandwidth > 0) formatBitrate(state.detectedBandwidth) else stringResource(R.string.bandwidth_measuring)),
                            style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                        val current = streamQuality(state).ifBlank { stringResource(R.string.bandwidth_unknown) }
                        Text(stringResource(R.string.stream_bitrate, current) +
                            (if (state.maxBitrate > 0) " · " + stringResource(R.string.bandwidth_limited, formatBitrate(state.maxBitrate)) else ""),
                            style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                    }
                }
                item { Choice(stringResource(R.string.bandwidth_auto), state.bandwidth == null) { model.setBandwidth(null); closeMenu() } }
                items(BANDWIDTH_LIMITS) { limit ->
                    val label = if (limit == 0L) stringResource(R.string.bandwidth_original) else stringResource(R.string.bandwidth_limit, formatBitrate(limit))
                    Choice(label, state.bandwidth == limit) { model.setBandwidth(limit); closeMenu() }
                }
            }
            PlayerMenu.Audio -> MenuPage(stringResource(R.string.audio), ::menuBack) {
                if (version != null) items(version.audio, key = { it.index }) { track ->
                    Choice(track.audioLabel(state.item), track.index == state.selection.audioIndex) {
                        model.select(state.selection.copy(audioIndex = track.index)); closeMenu()
                    }
                }
            }
            // Only "Off" and the subtitles are listed; the search and the text style are one level down, in the options.
            PlayerMenu.Subtitles -> MenuPage(stringResource(R.string.subtitles), ::menuBack, action = {
                Action(R.string.subtitle_options) { openMenu(PlayerMenu.SubtitleOptions) }
            }) {
                val off = state.selection.subtitleIndex == null && state.selection.externalSubtitleId == null
                item { Choice(stringResource(R.string.no_subtitles), off) { model.select(state.selection.copy(subtitleIndex = null, externalSubtitleId = null)); closeMenu() } }
                if (version != null && (version.subtitles.isNotEmpty() || version.externalSubtitles.isNotEmpty())) item { ChoiceSeparator() }
                if (version != null) {
                    items(version.subtitles, key = { it.index }) { track ->
                        Choice(track.subtitleLabel(), track.index == state.selection.subtitleIndex, warning = track.transcodeWarning()) {
                            model.select(state.selection.copy(subtitleIndex = track.index, externalSubtitleId = null)); closeMenu()
                        }
                    }
                    items(version.externalSubtitles, key = { it.id }) { subtitle ->
                        Choice(subtitle.label(), subtitle.id == state.selection.externalSubtitleId) {
                            model.select(state.selection.copy(subtitleIndex = null, externalSubtitleId = subtitle.id)); closeMenu()
                        }
                    }
                }
            }
            PlayerMenu.SubtitleOptions -> MenuPage(stringResource(R.string.subtitle_options), ::menuBack) {
                if (state.item.subtitleSearch) item {
                    MenuLink(Icons.Outlined.Search, stringResource(R.string.subtitles_search)) {
                        model.searchSubtitles(defaultSubtitleLanguage())
                        openMenu(PlayerMenu.SubtitleSearch)
                    }
                }
                item {
                    MenuLink(Icons.Outlined.FormatSize, stringResource(R.string.subtitle_size), stringResource(subtitleStyle.size.label)) {
                        openMenu(PlayerMenu.SubtitleSize)
                    }
                }
                item {
                    MenuLink(Icons.Outlined.FormatBold, stringResource(R.string.subtitle_weight), stringResource(subtitleStyle.weight.label)) {
                        openMenu(PlayerMenu.SubtitleWeight)
                    }
                }
                item {
                    MenuLink(Icons.Outlined.FormatColorFill, stringResource(R.string.subtitle_background), stringResource(subtitleStyle.background.label)) {
                        openMenu(PlayerMenu.SubtitleBackground)
                    }
                }
            }
            PlayerMenu.SubtitleSize -> MenuPage(stringResource(R.string.subtitle_size), ::menuBack) {
                items(SubtitleSize.entries) { size ->
                    Choice(stringResource(size.label), size == subtitleStyle.size) { setSubtitleStyle(subtitleStyle.copy(size = size)) }
                }
            }
            PlayerMenu.SubtitleWeight -> MenuPage(stringResource(R.string.subtitle_weight), ::menuBack) {
                items(SubtitleWeight.entries) { weight ->
                    Choice(stringResource(weight.label), weight == subtitleStyle.weight) { setSubtitleStyle(subtitleStyle.copy(weight = weight)) }
                }
            }
            PlayerMenu.SubtitleBackground -> MenuPage(stringResource(R.string.subtitle_background), ::menuBack) {
                items(SubtitleBackground.entries) { background ->
                    Choice(stringResource(background.label), background == subtitleStyle.background) { setSubtitleStyle(subtitleStyle.copy(background = background)) }
                }
            }
            // Both need the search, which ends as the menu closes on a downloaded subtitle.
            PlayerMenu.SubtitleSearch -> subtitleSearch?.let { search ->
                SubtitleSearchPage(search, model, ::menuBack) { openMenu(PlayerMenu.SubtitleLanguage) }
            }
            PlayerMenu.SubtitleLanguage -> subtitleSearch?.let { search -> SubtitleLanguagePage(search, model, ::menuBack) }
        }
    }
}

/** The pages of the player menu: each opens over the one before it, and going back returns to it. */
private enum class PlayerMenu { Quality, Audio, Subtitles, SubtitleOptions, SubtitleSize, SubtitleWeight, SubtitleBackground, SubtitleSearch, SubtitleLanguage }

/** Seek text and the player's normal timeline, kept at the same position with or without controls. */
@Composable
private fun SeekProgress(preview: SeekPreview, duration: Double) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(seekOffset(preview.offset), modifier = Modifier.align(Alignment.End),
            style = MaterialTheme.typography.titleMedium, color = Color.White)
        PlaybackTimeline(preview.target, duration, showCursor = true)
        Row(Modifier.fillMaxWidth()) {
            Text("${clock(preview.target)} / ${clock(duration)}", style = MaterialTheme.typography.bodyMedium,
                color = Color.White, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun seekOffset(offset: Double): String {
    val sign = if (offset < 0) "−" else "+"
    return stringResource(R.string.seek_by, sign + kotlin.math.abs(offset).toInt())
}

/** Height and bitrate of the stream being played, as measured from its segments when possible. */
internal fun streamQuality(state: PlayerState): String = listOfNotNull(
    state.streamHeight?.takeIf { it > 0 }?.let { "${it}p" },
    state.streamBitrate.takeIf { it > 0 }?.let { formatBitrate(it) },
).joinToString(" · ")

/** The file, then the bitrate of the stream, then in color what the server transcodes. */
internal fun streamInfo(state: PlayerState, videoLabel: String, audioLabel: String): AnnotatedString = buildAnnotatedString {
    fun add(text: String?, color: Color = Color.Unspecified) {
        if (text.isNullOrBlank()) return
        if (length > 0) append(" · ")
        withStyle(SpanStyle(color = color)) { append(text) }
    }
    add(versionSummary(state.item, state.selection))
    add(state.streamBitrate.takeIf { it > 0 }?.let { formatBitrate(it) })
    if (state.videoTranscoded) add(videoLabel, Plys.VideoTranscode)
    if (state.audioTranscoded) add(audioLabel, Plys.Accent400)
}

/** The server also reports the audio as not copied when the file has none. */
internal fun audioTranscoded(session: PlaybackSession, version: Version?): Boolean =
    session.copyAudio == false && !version?.audio.isNullOrEmpty()

/** Films and videos show their year next to the title; episodes and parts already carry their context. */
internal fun playerYear(item: ItemDetail): Int? = item.year?.takeIf { item.kind != "episode" && it > 0 }

/** The title logo shown over the paused video, or null while it plays, loads, has ended or failed. */
internal fun pauseLogo(state: PlayerState): String? =
    state.item.logoUrl?.takeIf { it.isNotBlank() && state.paused && !state.loading && !state.ended && state.error == null }

/** Switches the auto next preference, filled with the accent while it is on, like the web player's toggle. */
@Composable
private fun AutoplayToggle(enabled: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (enabled) R.string.autoplay_on else R.string.autoplay_off)
    Button(onClick = onToggle, primary = enabled, shape = androidx.compose.foundation.shape.CircleShape,
        modifier = Modifier.semantics { role = Role.Switch; toggleableState = ToggleableState(enabled); stateDescription = state }) {
        Text(stringResource(R.string.autoplay), style = MaterialTheme.typography.labelLarge)
    }
}

/** Position, duration and, while playing, the time left and the time the video will end. */
@Composable
private fun Progress(
    position: Double,
    duration: Double,
    showEnd: Boolean,
    showCursor: Boolean = false,
    streamInfo: AnnotatedString = AnnotatedString(""),
    seekOffset: String? = null,
    focused: Boolean = false,
    timelineModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(28.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(streamInfo, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = Plys.Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (seekOffset != null) Text(seekOffset, style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
        PlaybackTimeline(position, duration, showCursor, focused, timelineModifier)
        val remaining = (duration - position).coerceAtLeast(0.0)
        Row(Modifier.fillMaxWidth()) {
            Text("${clock(position)} / ${clock(duration)}", style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = Modifier.weight(1f))
            if (showEnd && duration > 0) Text("−${clock(remaining)} · " + stringResource(R.string.ends_at,
                DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + (remaining * 1000).toLong()))),
                style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
        }
    }
}

@Composable
private fun PlaybackTimeline(position: Double, duration: Double, showCursor: Boolean = false, focused: Boolean = false, modifier: Modifier = Modifier) {
    if (duration <= 0) return
    val progress = (position / duration).toFloat().coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier.fillMaxWidth().height(10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(3.dp)))
        Box(Modifier.fillMaxWidth(progress).height(6.dp).background(Plys.Accent400, RoundedCornerShape(3.dp)))
        // The focused cursor is larger, with the ring of the focused buttons; it overflows without moving anything.
        val cursor = if (focused) 20.dp else 10.dp
        if (showCursor || focused) Box(
            Modifier.offset(x = (maxWidth - cursor) * progress).requiredSize(cursor)
                .background(Color.White, androidx.compose.foundation.shape.CircleShape)
                .then(if (focused) Modifier.border(FocusRingWidth, Plys.Accent300, androidx.compose.foundation.shape.CircleShape) else Modifier),
        )
    }
}

@Composable
private fun IconAction(icon: ImageVector, label: Int, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled, primary = primary, shape = androidx.compose.foundation.shape.CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Icon(icon, contentDescription = stringResource(label), modifier = Modifier.size(28.dp), tint = androidx.tv.material3.LocalContentColor.current)
    }
}

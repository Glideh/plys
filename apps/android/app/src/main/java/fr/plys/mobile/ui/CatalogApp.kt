package fr.plys.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import fr.plys.mobile.R
import fr.plys.mobile.data.ItemCard
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.Scheme
import fr.plys.mobile.data.ServerAddress
import fr.plys.mobile.data.ServerRef
import fr.plys.mobile.ui.PlysButton as Button

@Composable
fun CatalogApp(model: CatalogViewModel, state: CatalogState, modifier: Modifier = Modifier) {
    Crossfade(
        targetState = state.screen == Screen.Splash,
        animationSpec = tween(320),
        label = "startupSplash",
    ) { showingSplash ->
        if (showingSplash) SplashScreen(modifier) else CatalogAppContent(model, state, modifier)
    }
}

/**
 * The phone layout of the TV app: the brand and its menu on top, the screen, and the sections in a bottom bar where
 * the TV had its side rail. The detail page draws its backdrop up to the top of the screen, under the status bar.
 */
@Composable
private fun CatalogAppContent(model: CatalogViewModel, state: CatalogState, modifier: Modifier) {
    BackHandler(model.canGoBack || state.loading) { model.back() }
    if (state.screen == Screen.Login) {
        Box(modifier) {
            Login(model, state)
            if (state.loading) BusyIndicator(Modifier.align(Alignment.TopEnd).statusBarsPadding())
        }
        return
    }
    val detail = state.screen is Screen.Detail
    // The catalog, the home and the search draw their own gutters and scroll to the edges of the screen.
    val edgeToEdge = detail || state.screen is Screen.Catalog || state.screen is Screen.Home || state.screen == Screen.Search
    val update by model.updater.state.collectAsStateWithLifecycle()
    Column(modifier) {
        if (!detail) TopBar(state.user, model.api, state.serverVersion, update, model.cast, model.updater::install, model::logout)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().padding(horizontal = if (edgeToEdge) 0.dp else FocusGutter)) {
                state.error?.let {
                    ErrorBanner(LocalContext.current.errorMessage(it), if (state.canRetry) ({ model.retry() }) else null,
                        Modifier.then(if (detail) Modifier.statusBarsPadding() else Modifier)
                            .padding(horizontal = if (edgeToEdge) FocusGutter else 0.dp).padding(top = 8.dp, bottom = 8.dp))
                }
                when (val screen = state.screen) {
                    Screen.Splash, Screen.Login -> Unit
                    is Screen.Home -> key(screen.navigation) { HomeScreen(screen.data, model, state.catalogCounts, state.recent, state.search, screen.navigation, state.libraries) }
                    Screen.Search -> key("search") { SearchScreen(state.search, model, state.searchFocusRequested) }
                    Screen.Libraries -> key("libraries") { LibrariesScreen(model, state) }
                    is Screen.Watchlist -> key(screen.grid) { WatchlistScreen(screen, model) }
                    is Screen.Catalog -> key(screen.query.kind, screen.query.libraryId) { CatalogScreen(screen, model, state.libraries) }
                    is Screen.Detail -> key(screen.source?.serverId, screen.item.id) { DetailScreen(screen, model) }
                }
            }
            if (state.loading) BusyIndicator(Modifier.align(Alignment.TopEnd).then(if (detail) Modifier.statusBarsPadding() else Modifier).zIndex(2f))
        }
        BottomNavigation(sectionOf(state.screen), home = model::home, search = model::openSearch, watchlist = model::openWatchlist, openKind = model::openKind)
    }
}

/** Every library the account can open, each with its pin switch, as on the web home. */
@Composable
private fun LibrariesScreen(model: CatalogViewModel, state: CatalogState) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.libraries), style = MaterialTheme.typography.headlineMedium)
        if (state.libraries.isEmpty()) EmptyState(stringResource(R.string.empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(state.libraries, key = { it.id }) { library ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { model.openLibrary(library) }, modifier = Modifier.weight(1f)) {
                        Text(library.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                    }
                    library.pinned?.let { pinned ->
                        Button(onClick = { model.setLibraryPinned(library, !pinned) }) {
                            Text(stringResource(if (pinned) R.string.unpin_library else R.string.pin_library), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** Loading never moves the screen: a small spinner in the corner. */
@Composable
private fun BusyIndicator(modifier: Modifier) {
    Box(modifier.padding(12.dp).size(40.dp).background(Plys.Surface900.copy(alpha = 0.9f), Plys.Card), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), color = Plys.Accent400, strokeWidth = 3.dp)
    }
}

@Composable
fun ErrorBanner(message: String, retry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(Plys.Error.copy(alpha = 0.1f), Plys.Card).border(1.dp, Plys.Error.copy(alpha = 0.3f), Plys.Card)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = Plys.Error, modifier = Modifier.size(22.dp))
        Text(message, color = Plys.Error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (retry != null) Action(R.string.retry, iconOnly = true, onClick = retry)
    }
}

@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier) {
    Text(message, style = MaterialTheme.typography.bodyLarge, color = Plys.Muted,
        modifier = modifier.fillMaxWidth().border(1.dp, Plys.Surface600, Plys.Card).padding(24.dp))
}

/** The web's sign-in card, centred on the brand: one column of fields, as wide as the screen allows. */
@Composable
private fun Login(model: CatalogViewModel, state: CatalogState) {
    val loading = state.loading
    val saved = remember { ServerAddress.from(model.api.savedServer) }
    var scheme by rememberSaveable { mutableStateOf(saved.scheme) }
    var address by rememberSaveable { mutableStateOf(saved.address) }
    val server = ServerAddress(scheme, address).url
    val editServer = { value: String -> ServerAddress(scheme, address).edit(value).let { scheme = it.scheme; address = it.address } }
    var username by rememberSaveable { mutableStateOf("") }
    // Do not put credentials into saved instance state.
    var password by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val canSignIn = !loading && server.isNotBlank() && username.isNotBlank() && password.isNotEmpty()
    val signIn = {
        focus.clearFocus()
        model.login(server, username.trim(), password)
        password = ""
    }
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Plys.Accent600.copy(alpha = 0.18f), Plys.Surface950), radius = 1400f))
        .safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().background(Plys.Surface900.copy(alpha = 0.85f), Plys.Large).border(1.dp, Plys.Hairline, Plys.Large)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Brand()
            Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.bodyLarge, color = Plys.Muted)
            state.error?.let { Text(LocalContext.current.errorMessage(it), color = Plys.Error, style = MaterialTheme.typography.bodyMedium) }
            // The picker takes the height of the field's outline, not that of the label floating above it.
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SchemePicker(scheme, { scheme = it }, enabled = !loading,
                    modifier = Modifier.padding(top = with(LocalDensity.current) { OutlinedFieldLabelGap.toDp() }).fillMaxHeight())
                LoginField(address, editServer, stringResource(R.string.server), Modifier.weight(1f), enabled = !loading,
                    keyboardType = KeyboardType.Uri, next = { focus.moveFocus(FocusDirection.Down) })
            }
            LoginField(username, { username = it }, stringResource(R.string.username), enabled = !loading,
                next = { focus.moveFocus(FocusDirection.Down) })
            LoginField(password, { password = it }, stringResource(R.string.password), enabled = !loading,
                keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation(), done = { if (canSignIn) signIn() })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = Plys.Subtle, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.http_warning), style = MaterialTheme.typography.bodySmall, color = Plys.Subtle)
            }
            Button(onClick = signIn, modifier = Modifier.fillMaxWidth(), primary = true, enabled = canSignIn) {
                Text(stringResource(R.string.sign_in), modifier = Modifier.fillMaxWidth(),
                    color = LocalContentColor.current, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Space that [OutlinedTextField] keeps above its outline for half of its floating label: Material 3's
 * `OutlinedTextFieldTopPadding`, half the 16sp line height of `bodySmall`, so it follows the font scale.
 */
private val OutlinedFieldLabelGap = 8.sp

/** HTTPS or HTTP, so that the scheme is not typed in the server address; HTTPS unless the user picks HTTP. */
@Composable
private fun SchemePicker(scheme: Scheme, onChange: (Scheme) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.server_scheme)
    Button(onClick = { onChange(if (scheme == Scheme.HTTPS) Scheme.HTTP else Scheme.HTTPS) }, enabled = enabled,
        modifier = modifier.testTag("login-scheme").semantics { contentDescription = description }) {
        Text(scheme.prefix, color = LocalContentColor.current, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun LoginField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    next: (() -> Unit)? = null, done: () -> Unit = {},
) {
    OutlinedTextField(value, onValueChange, modifier.fillMaxWidth().testTag("login-input-$label"),
        label = { Text(label) }, singleLine = true, enabled = enabled,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Plys.Accent400, unfocusedBorderColor = Plys.Surface600,
            focusedLabelColor = Plys.Accent300, unfocusedLabelColor = Plys.Muted,
            cursorColor = Plys.Accent400, focusedContainerColor = Plys.Surface800,
            unfocusedContainerColor = Plys.Surface800.copy(alpha = 0.5f),
        ),
        shape = Plys.Small, visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (next != null) ImeAction.Next else ImeAction.Done,
            autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onNext = { next?.invoke() }, onDone = { done() }),
    )
}

@Composable
fun MediaCard(item: ItemCard, api: PlysApi, modifier: Modifier, onPlay: (() -> Unit)? = null, current: Boolean = false, onClick: () -> Unit) {
    PosterTile(title = item.title, image = item.posterUrl, api = api, modifier = modifier,
        subtitle = listOfNotNull(item.year?.toString(), item.sources.firstOrNull()?.serverName?.takeIf { it.isNotBlank() }).joinToString(" · "),
        landscape = item.kind == "video", watched = item.watched, label = if (current) stringResource(R.string.this_movie) else null,
        onPlay = onPlay, current = current, onClick = onClick)
}

@Composable
fun Poster(path: String?, api: PlysApi, modifier: Modifier, source: ServerRef? = null, contentScale: ContentScale = ContentScale.Crop,
    colorFilter: ColorFilter? = null) {
    Box(modifier.background(Plys.Surface800)) {
        if (path != null) AsyncImage(
            model = api.posterUrl(path, source), contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = contentScale, colorFilter = colorFilter,
        )
    }
}

@Composable
fun Action(label: Int, enabled: Boolean = true, modifier: Modifier = Modifier, primary: Boolean = false, iconOnly: Boolean = false, onClick: () -> Unit) {
    val icon = when (label) {
        R.string.home -> Icons.Outlined.Home
        R.string.back -> Icons.AutoMirrored.Outlined.ArrowBack
        R.string.sign_out -> Icons.AutoMirrored.Outlined.Logout
        R.string.retry -> Icons.Outlined.Refresh
        // A cross: reset clears the filters, it does not reload anything.
        R.string.reset -> Icons.Outlined.Close
        R.string.apply -> Icons.Outlined.Check
        R.string.cancel -> Icons.Outlined.Close
        R.string.play -> Icons.Outlined.PlayArrow
        R.string.pause -> Icons.Outlined.Pause
        R.string.restart -> Icons.Outlined.Replay
        R.string.mark_watched -> Icons.Outlined.Done
        R.string.mark_unwatched -> Icons.Outlined.RemoveDone
        // The heart is outlined while the title is not in the watchlist, filled once it is.
        R.string.add_to_watchlist -> Icons.Outlined.FavoriteBorder
        R.string.remove_from_watchlist -> Icons.Filled.Favorite
        R.string.next_episode, R.string.play_next_now -> Icons.Outlined.SkipNext
        else -> null
    }
    // Read inside the button content, the content color follows the focus: light at rest, dark on the focused light button.
    val tint: @Composable () -> Color = { if (label == R.string.remove_from_watchlist) Plys.Favorite else LocalContentColor.current }
    // An icon-only action, like the web's restart and watchlist buttons, names itself to accessibility services.
    if (iconOnly && icon != null) Button(onClick = onClick, enabled = enabled, modifier = modifier, primary = primary,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Icon(icon, contentDescription = stringResource(label), modifier = Modifier.size(20.dp), tint = tint())
    } else Button(onClick = onClick, enabled = enabled, modifier = modifier, primary = primary) {
        if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint()); Spacer(Modifier.width(8.dp)) }
        // A label never wraps: squeezed into a narrow button it broke onto many lines and made the whole row tall.
        Text(stringResource(label), maxLines = 1, softWrap = false)
    }
}

/**
 * Kept from the TV app, where it gave the remote a starting point. Touch screens have no such focus: moving it would
 * only open the keyboard on a field or draw a focus state nobody asked for.
 */
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
fun Modifier.focusInitially(enabled: Boolean = true): Modifier = this

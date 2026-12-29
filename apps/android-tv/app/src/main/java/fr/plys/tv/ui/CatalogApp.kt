package fr.plys.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.plys.tv.R
import fr.plys.tv.data.DeviceLogin
import fr.plys.tv.data.ItemCard
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.Scheme
import fr.plys.tv.data.ServerAddress
import fr.plys.tv.data.ServerRef
import fr.plys.tv.ui.PlysButton as Button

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

@Composable
private fun CatalogAppContent(model: CatalogViewModel, state: CatalogState, modifier: Modifier) {
    BackHandler(model.canGoBack || state.loading) { model.back() }
    if (state.screen == Screen.Login) {
        Box(modifier) {
            state.phoneLogin?.let { PhoneLogin(model, it) } ?: Login(model, state)
            if (state.loading) BusyIndicator(Modifier.align(Alignment.TopEnd))
        }
        return
    }
    // Without an account in use there is nothing to navigate to: no rail, like the sign-in form.
    if (state.screen == Screen.Accounts && state.account == null) {
        Box(modifier) {
            SignInCard(560.dp) {
                Text(stringResource(R.string.choose_account), style = MaterialTheme.typography.bodyLarge, color = Plys.Muted)
                state.error?.let { Text(LocalContext.current.errorMessage(it), color = Plys.Error, style = MaterialTheme.typography.bodyMedium) }
                AccountList(state.accounts, model)
            }
            if (state.loading) BusyIndicator(Modifier.align(Alignment.TopEnd))
        }
        return
    }
    val section = sectionOf(state.screen)
    Box(modifier) {
        // The detail page draws its backdrop under the rail; the other screens start after it.
        val detail = state.screen is Screen.Detail
        // The catalog and the home draw their own gutters and scroll to the edges of the screen.
        val edgeToEdge = state.screen is Screen.Catalog || state.screen is Screen.Home
        // Right from the rail returns to the element that last held the focus: on the detail page the unfolded rail
        // covers the start of the content, so a geometric search found nothing to its right and the focus was stuck.
        val content = remember { FocusRequester() }
        val view = LocalView.current
        val focusMemory = remember(view) { FocusMemory(view, content) }
        // The folded rail is opaque and drawn last: while the catalog or the home holds the focus it is drawn above the rail,
        // so the glow of a card in the first column is not cut. The rail unfolds when it takes the focus, and comes back on top.
        var contentFocused by remember { mutableStateOf(false) }
        CompositionLocalProvider(LocalFocusMemory provides focusMemory) {
            Box(Modifier.fillMaxSize().zIndex(if (edgeToEdge && contentFocused) 1f else 0f).focusRequester(content)
                .onFocusChanged { contentFocused = it.hasFocus }.focusGroup()) {
                Column(Modifier.fillMaxSize().padding(
                    start = when { detail -> 0.dp; edgeToEdge -> RailWidth; else -> RailWidth + 24.dp },
                    end = if (detail || edgeToEdge) 0.dp else 40.dp,
                    top = if (detail || edgeToEdge) 0.dp else 20.dp,
                )
                    // Only left reaches the rail: up or down past the edge of the screen, or below a row still loading, stays put
                    // instead of landing on the nearest rail item (sign out, at the bottom).
                    .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) cancelFocusChange() } }
                    .focusGroup()) {
                    state.error?.let {
                        ErrorBanner(LocalContext.current.errorMessage(it), if (state.canRetry) ({ model.retry() }) else null,
                            Modifier.padding(
                                start = when { detail -> RailWidth + 24.dp; edgeToEdge -> FocusGutter; else -> 0.dp },
                                end = when { detail -> 40.dp; edgeToEdge -> FocusGutter; else -> 0.dp },
                                top = if (detail || edgeToEdge) 20.dp else 0.dp, bottom = 12.dp,
                            ))
                    }
                    when (val screen = state.screen) {
                        Screen.Splash, Screen.Login -> Unit
                        is Screen.Home -> key(screen.navigation) { HomeScreen(screen.data, model, state.catalogCounts, state.recent, state.search, screen.navigation, state.libraries) }
                        Screen.Search -> key("search") { SearchScreen(state.search, model, state.searchFocusRequested, state.searchHistory) }
                        Screen.Libraries -> key("libraries") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.libraries), style = MaterialTheme.typography.headlineMedium)
                                if (state.libraries.isEmpty()) EmptyState(stringResource(R.string.empty))
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(state.libraries, key = { it.id }) { library ->
                                        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Button(onClick = { model.openLibrary(library) },
                                                modifier = Modifier.weight(1f).focusInitially(library == state.libraries.first())) {
                                                Text(library.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            library.pinned?.let { pinned ->
                                                Button(onClick = { model.setLibraryPinned(library, !pinned) }) {
                                                    Text(stringResource(if (pinned) R.string.unpin_library else R.string.pin_library))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Screen.Accounts -> key("accounts") {
                            Column(Modifier.width(620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.accounts), style = MaterialTheme.typography.headlineMedium)
                                AccountList(state.accounts, model)
                            }
                        }
                        is Screen.Watchlist -> key(screen.navigation) { WatchlistScreen(screen, model) }
                        is Screen.Catalog -> key(screen.query.kind, screen.query.libraryId) { CatalogScreen(screen, model, state.libraries) }
                        is Screen.Detail -> key(screen.source?.serverId, screen.item.id) { DetailScreen(screen, model) }
                    }
                }
            }
        }
        val update by model.updater.state.collectAsStateWithLifecycle()
        SideRail(section, state.serverVersion, focusMemory::restore, Modifier.align(Alignment.CenterStart), content, home = model::home, search = model::openSearch,
            watchlist = model::openWatchlist, openKind = model::openKind, signOut = { model.logout() }, update = update, installUpdate = model.updater::install,
            account = state.account, accounts = model::openAccounts)
        if (state.loading) BusyIndicator(Modifier.align(Alignment.TopEnd).zIndex(2f))
    }
}

/** Loading never moves the screen: a small spinner in the corner, where TV apps show activity. */
@Composable
private fun BusyIndicator(modifier: Modifier) {
    Box(modifier.padding(24.dp).size(44.dp).background(Plys.Surface900.copy(alpha = 0.9f), Plys.Card), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), color = Plys.Accent400, strokeWidth = 3.dp)
    }
}

@Composable
fun ErrorBanner(message: String, retry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(Plys.Error.copy(alpha = 0.1f), Plys.Card).border(1.dp, Plys.Error.copy(alpha = 0.3f), Plys.Card)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = Plys.Error, modifier = Modifier.size(24.dp))
        Text(message, color = Plys.Error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (retry != null) Action(R.string.retry, onClick = retry)
    }
}

@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier) {
    Text(message, style = MaterialTheme.typography.bodyLarge, color = Plys.Muted,
        modifier = modifier.fillMaxWidth().border(1.dp, Plys.Surface600, Plys.Card).padding(32.dp))
}

@Composable
private fun SignInBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(
        listOf(Plys.Accent600.copy(alpha = 0.18f), Plys.Surface950), radius = 1400f)), contentAlignment = Alignment.Center) {
        content()
    }
}

/** A panel of the signed-out app, under the brand. */
@Composable
private fun SignInCard(width: Dp, content: @Composable ColumnScope.() -> Unit) {
    SignInBackground {
        Column(
            Modifier.padding(vertical = 20.dp).width(width).background(Plys.Surface900.copy(alpha = 0.85f), Plys.Large).border(1.dp, Plys.Hairline, Plys.Large)
                .padding(horizontal = 40.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Brand()
            content()
        }
    }
}

/** The web's sign-in card, centred on the brand: one column of fields, the remote moves down through them. */
@Composable
private fun Login(model: CatalogViewModel, state: CatalogState) {
    val loading = state.loading
    val saved = remember { ServerAddress.from(model.loginServer) }
    var scheme by rememberSaveable { mutableStateOf(saved.scheme) }
    var address by rememberSaveable { mutableStateOf(saved.address) }
    val server = ServerAddress(scheme, address).url
    val editServer = { value: String -> ServerAddress(scheme, address).edit(value).let { scheme = it.scheme; address = it.address } }
    var username by rememberSaveable { mutableStateOf("") }
    // Do not put credentials into saved instance state.
    var password by remember { mutableStateOf("") }
    SignInBackground {
        Column(
            Modifier.width(560.dp).background(Plys.Surface900.copy(alpha = 0.85f), Plys.Large).border(1.dp, Plys.Hairline, Plys.Large)
                .verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Brand()
            Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.bodyLarge, color = Plys.Muted)
            state.error?.let { Text(LocalContext.current.errorMessage(it), color = Plys.Error, style = MaterialTheme.typography.bodyMedium) }
            // The picker takes the height of the field's outline, not that of the label floating above it.
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SchemePicker(scheme, { scheme = it }, enabled = !loading,
                    modifier = Modifier.padding(top = with(LocalDensity.current) { OutlinedFieldLabelGap.toDp() }).fillMaxHeight())
                LoginField(address, editServer, stringResource(R.string.server), Modifier.weight(1f).focusInitially(!loading),
                    enabled = !loading, keyboardType = KeyboardType.Uri)
            }
            LoginField(username, { username = it }, stringResource(R.string.username), enabled = !loading)
            LoginField(password, { password = it }, stringResource(R.string.password), enabled = !loading,
                keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = Plys.Subtle, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.http_warning), style = MaterialTheme.typography.bodySmall, color = Plys.Subtle)
            }
            Row(Modifier.align(Alignment.End).width(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { model.loginWithPhone(server) }, modifier = Modifier.weight(1f), enabled = !loading && server.isNotBlank()) {
                    Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalContentColor.current)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_in_with_phone), color = LocalContentColor.current, maxLines = 1, softWrap = false)
                }
                Button(onClick = {
                    model.login(server, username.trim(), password)
                    password = ""
                }, modifier = Modifier.weight(1f), primary = true,
                    enabled = !loading && server.isNotBlank() && username.isNotBlank() && password.isNotEmpty()) {
                    Text(stringResource(R.string.sign_in), modifier = Modifier.fillMaxWidth(),
                        color = LocalContentColor.current, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                }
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
        // The button is stretched to the field's height, but lays its content out at the top: centre it here.
        Text(scheme.prefix, Modifier.fillMaxHeight().wrapContentHeight(Alignment.CenterVertically),
            color = LocalContentColor.current, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun LoginField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val box = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) {
        if (editing) {
            field.requestFocus()
            keyboard?.show()
        }
    }
    val done = {
        keyboard?.hide()
        box.requestFocus()
        editing = false
    }
    Box(modifier.fillMaxWidth().testTag("login-field-$label").focusRequester(box).onFocusChanged { focused = it.hasFocus }
        .clickable(enabled = enabled, interactionSource = null, indication = null) { editing = true }) {
        OutlinedTextField(value, onValueChange,
            Modifier.fillMaxWidth().testTag("login-input-$label").focusRequester(field).focusProperties { canFocus = editing }
                .onFocusChanged { if (!it.isFocused && editing) editing = false }
                .onPreviewKeyEvent {
                    if (it.key == Key.DirectionCenter && it.type == KeyEventType.KeyUp) { keyboard?.show(); true } else false
                },
            label = { androidx.compose.material3.Text(label) }, singleLine = true, enabled = enabled,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Plys.Accent400, unfocusedBorderColor = if (focused) Plys.Accent400 else Plys.Surface600,
                focusedLabelColor = Plys.Accent300, unfocusedLabelColor = if (focused) Plys.Accent300 else Plys.Muted,
                cursorColor = Plys.Accent400, focusedContainerColor = Plys.Surface800,
                unfocusedContainerColor = if (focused) Plys.Surface800 else Plys.Surface800.copy(alpha = 0.5f),
            ),
            shape = Plys.Small, visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
    }
}

/** The code and QR code of a sign-in waiting for a phone; it signs in on its own once approved. */
@Composable
private fun PhoneLogin(model: CatalogViewModel, login: DeviceLogin) {
    BackHandler { model.cancelPhoneLogin() }
    SignInBackground {
        Column(
            Modifier.width(820.dp).background(Plys.Surface900.copy(alpha = 0.85f), Plys.Large).border(1.dp, Plys.Hairline, Plys.Large)
                .padding(horizontal = 40.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Brand()
            Text(stringResource(R.string.phone_sign_in_title), style = MaterialTheme.typography.headlineSmall, color = Plys.TextStrong)
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(login.verificationUrl, stringResource(R.string.phone_sign_in_qr), Modifier.size(260.dp))
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.phone_sign_in_scan), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.phone_sign_in_manual, login.manualUrl), style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                    Text(login.userCode, style = MaterialTheme.typography.displaySmall, color = Plys.TextStrong,
                        fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Plys.Accent400, strokeWidth = 2.dp)
                        Text(stringResource(R.string.phone_sign_in_waiting), style = MaterialTheme.typography.bodyMedium, color = Plys.Muted)
                    }
                }
            }
            Button(onClick = model::cancelPhoneLogin, modifier = Modifier.focusInitially()) {
                Icon(Icons.Outlined.Password, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.phone_sign_in_back), maxLines = 1, softWrap = false)
            }
        }
    }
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
        R.string.subtitle_options -> Icons.Outlined.Tune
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

@Composable
fun Modifier.focusInitially(enabled: Boolean = true): Modifier {
    val requester = remember { FocusRequester() }
    // Saveable: a lazy list keeps it for items scrolled out of view, which otherwise took the focus back when scrolled in again.
    var requested by rememberSaveable { mutableStateOf(false) }
    return focusRequester(requester).onGloballyPositioned {
        if (enabled && !requested) {
            requested = true
            requester.requestFocus()
        }
    }
}

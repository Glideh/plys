package fr.plys.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.plys.mobile.BuildConfig
import fr.plys.mobile.R
import fr.plys.mobile.cast.CastManager
import fr.plys.mobile.data.CatalogKind
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.User
import fr.plys.mobile.update.UpdateFailure
import fr.plys.mobile.update.UpdateState

enum class Section { HOME, SEARCH, WATCHLIST, MOVIES, SERIES, OTHER, NONE }

/** The navigation entry of a screen. */
fun sectionOf(screen: Screen): Section = when (screen) {
    is Screen.Home -> Section.HOME
    Screen.Search -> Section.SEARCH
    is Screen.Watchlist -> Section.WATCHLIST
    is Screen.Catalog -> sectionOf(screen.query.kind)
    else -> Section.NONE
}

fun sectionOf(kind: CatalogKind) = when (kind) {
    CatalogKind.MOVIES -> Section.MOVIES
    CatalogKind.SERIES -> Section.SERIES
    CatalogKind.OTHER -> Section.OTHER
}

/**
 * The TV's side rail as a phone's bottom bar: the main sections are one tap away. "Other" videos, the least used kind,
 * stay on the home's library tiles, so the bar keeps the five entries a phone's width allows.
 */
@Composable
fun BottomNavigation(
    current: Section, home: () -> Unit, search: () -> Unit, watchlist: () -> Unit, openKind: (CatalogKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier, containerColor = Plys.Surface900, contentColor = Plys.Text, tonalElevation = 0.dp) {
        NavItem(Icons.Outlined.Home, R.string.home, current == Section.HOME, home)
        NavItem(Icons.Outlined.Search, R.string.search, current == Section.SEARCH, search)
        NavItem(kindIcon(CatalogKind.MOVIES), R.string.movies, current == Section.MOVIES) { openKind(CatalogKind.MOVIES) }
        NavItem(kindIcon(CatalogKind.SERIES), R.string.series, current == Section.SERIES) { openKind(CatalogKind.SERIES) }
        NavItem(Icons.Outlined.FavoriteBorder, R.string.watchlist, current == Section.WATCHLIST, watchlist)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(icon: ImageVector, label: Int, selected: Boolean, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected, onClick = onClick,
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(stringResource(label), maxLines = 1, style = MaterialTheme.typography.labelSmall) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Plys.Accent300, selectedTextColor = Plys.Accent300, indicatorColor = Plys.Accent600.copy(alpha = 0.25f),
            unselectedIconColor = Plys.Muted, unselectedTextColor = Plys.Muted,
        ),
    )
}

/**
 * The web header: the brand, the cast button, and the avatar of the user, which opens a menu holding what the TV's rail kept at its bottom (an available update, sign out
 * and the server and client versions).
 */
@Composable
fun TopBar(
    user: User?, api: PlysApi, serverVersion: String, update: UpdateState, cast: CastManager, installUpdate: () -> Unit, signOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().background(Plys.Surface950).statusBarsPadding().height(56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Brand(Modifier.weight(1f), markSize = 30.dp)
        CastButton(cast)
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { open = true }) {
                // A badge keeps an available update noticeable while the menu is closed, and screen readers announce it.
                val pending = update != UpdateState.None
                BadgedBox(badge = { if (pending) Badge(containerColor = Plys.Accent400) }) {
                    val description = stringResource(if (pending) R.string.menu_update_available else R.string.menu)
                    if (user == null) Icon(Icons.Outlined.MoreVert, tint = Plys.Text, contentDescription = description)
                    else Avatar(user, api, 32.dp, Modifier.semantics { contentDescription = description })
                }
            }
            DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Plys.Surface800) {
                if (update != UpdateState.None) {
                    DropdownMenuItem(
                        text = {
                            androidx.compose.foundation.layout.Column {
                                Text(updateLabel(update))
                                updateHint(update)?.let { Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = Plys.Subtle) }
                            }
                        },
                        leadingIcon = { Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = Plys.Accent400) },
                        onClick = { open = false; installUpdate() },
                    )
                }
                // The web's footer: the server and client versions.
                val client = stringResource(R.string.client_version, BuildConfig.VERSION_NAME)
                val versions = if (serverVersion.isEmpty()) client else "${stringResource(R.string.server_version, serverVersion)} · $client"
                Text(versions, style = MaterialTheme.typography.labelSmall, color = Plys.Subtle,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                HorizontalDivider(color = Plys.Hairline)
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sign_out)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null) },
                    onClick = { open = false; signOut() },
                )
            }
        }
    }
}

/** The web's `UserAvatar`: the picture of the user, or their initial without one and until it is loaded. */
@Composable
private fun Avatar(user: User, api: PlysApi, size: Dp, modifier: Modifier = Modifier) {
    val url = remember(user.avatarPath) { user.avatarPath?.let { runCatching { api.mediaUrl(it) }.getOrNull() } }
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.size(size).clip(CircleShape).background(Plys.Surface700), contentAlignment = Alignment.Center) {
        // The menu button already names itself: the initial is a picture, not a text to read out.
        if (!loaded) Text(user.name.trim().take(1).uppercase().ifEmpty { "?" }, style = MaterialTheme.typography.titleSmall,
            color = Plys.TextStrong, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
        if (url != null) AsyncImage(url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onSuccess = { loaded = true })
    }
}

/** The brand mark and name, matching the web header. */
@Composable
fun Brand(modifier: Modifier = Modifier, markSize: Dp = 40.dp) {
    Row(modifier.height(markSize), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.brand_mark), contentDescription = null, modifier = Modifier.size(markSize))
        Text(stringResource(R.string.brand), style = if (markSize < 36.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold, color = Plys.TextStrong, maxLines = 1, softWrap = false)
    }
}

/** The menu entry of an available update, naming the step it is at. */
@Composable
private fun updateLabel(state: UpdateState): String = when (state) {
    UpdateState.None -> ""
    is UpdateState.Available -> stringResource(R.string.update_available, state.update.version)
    is UpdateState.Downloading -> state.progress?.let { stringResource(R.string.update_downloading_progress, (it * 100).toInt()) }
        ?: stringResource(R.string.update_downloading)
    is UpdateState.Installing -> stringResource(R.string.update_installing)
    is UpdateState.NeedsPermission -> stringResource(R.string.update_available, state.update.version)
    is UpdateState.Failed -> stringResource(R.string.update_available, state.update.version)
}

/** What to do next, under the entry. */
private fun updateHint(state: UpdateState): Int? = when (state) {
    is UpdateState.NeedsPermission -> R.string.update_permission
    is UpdateState.Failed -> when (state.reason) {
        UpdateFailure.DOWNLOAD -> R.string.update_download_failed
        UpdateFailure.SIGNATURE -> R.string.update_signature
        UpdateFailure.INSTALL -> R.string.update_install_failed
    }
    else -> null
}

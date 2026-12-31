package fr.plys.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.plys.tv.R
import fr.plys.tv.data.Account
import fr.plys.tv.data.ServerAddress

/** The web's `UserAvatar`: the picture of the user, or their initial without one and until it is loaded. */
@Composable
fun Avatar(account: Account, size: Dp, modifier: Modifier = Modifier, selected: Boolean = false) {
    var loaded by remember(account.avatarUrl) { mutableStateOf(false) }
    Box(modifier.requiredSize(size).clip(CircleShape).background(Plys.Surface700)
        .border(if (selected) 2.dp else 0.dp, if (selected) Plys.Accent400 else Plys.Surface700, CircleShape), contentAlignment = Alignment.Center) {
        if (!loaded) Text(account.name.trim().take(1).uppercase().ifEmpty { "?" }, color = Plys.TextStrong, fontWeight = FontWeight.SemiBold,
            fontSize = with(LocalDensity.current) { (size * 0.45f).toSp() }, maxLines = 1)
        if (account.avatarUrl != null) AsyncImage(account.avatarUrl, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, onSuccess = { loaded = true })
    }
}

/**
 * The accounts of this device side by side, each with its own sign-out below: an account whose server is gone could not be
 * opened to sign out of it. The one in use takes the focus, or the first one.
 */
@Composable
fun AccountList(accounts: List<Account>, model: CatalogViewModel, modifier: Modifier = Modifier) {
    val initial = remember { FocusRequester() }
    val focused = accounts.indexOfFirst { it.current }.coerceAtLeast(0)
    // Again when an account leaves the list, with the card that held the focus.
    LaunchedEffect(accounts.size) {
        withFrameNanos { }
        runCatching { initial.requestFocus() }
    }
    LazyRow(modifier.fillMaxWidth(), state = rememberLazyListState(focused), horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(4.dp)) {
        itemsIndexed(accounts, key = { _, account -> account.key }) { index, account ->
            Column(Modifier.width(AccountCardWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Never disabled while loading: a disabled button loses the focus. The model ignores a second press.
                AccountCard(onClick = { model.switchAccount(account) }, name = account.name, detail = ServerAddress.from(account.server).address.trimEnd('/'),
                    modifier = Modifier.testTag("account-$index").then(if (index == focused) Modifier.focusRequester(initial) else Modifier)) {
                    Avatar(account, AccountPictureSize, selected = account.current)
                    if (account.current) Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.account_current), tint = Plys.Surface950,
                        modifier = Modifier.align(Alignment.BottomEnd).size(26.dp).background(Plys.Accent400, CircleShape).padding(4.dp))
                }
                val signOut = stringResource(R.string.sign_out_account, account.name)
                TileAction(Icons.AutoMirrored.Outlined.Logout, stringResource(R.string.sign_out),
                    Modifier.testTag("account-sign-out-$index").semantics { contentDescription = signOut }) { model.logout(account) }
            }
        }
        item(key = "add") {
            AccountCard(onClick = model::addAccount, name = stringResource(R.string.add_account), detail = null,
                modifier = Modifier.width(AccountCardWidth).testTag("account-add")) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(36.dp))
            }
        }
    }
}

/** A picture over a name, which takes the line of [detail] too when there is none. */
@Composable
private fun AccountCard(onClick: () -> Unit, name: String, detail: String?, modifier: Modifier, picture: @Composable BoxScope.() -> Unit) {
    PlysButton(onClick = onClick, shape = Plys.Card, contentPadding = PaddingValues(12.dp), modifier = modifier.fillMaxWidth().height(156.dp)) {
        val content = LocalContentColor.current
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(AccountPictureSize), contentAlignment = Alignment.Center, content = picture)
            Spacer(Modifier.height(12.dp))
            Text(name, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = if (detail == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val AccountCardWidth = 144.dp
private val AccountPictureSize = 84.dp

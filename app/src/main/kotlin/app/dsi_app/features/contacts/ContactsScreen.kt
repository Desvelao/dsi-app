package app.dsi_app.features.contacts

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.res.pluralStringResource
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.data.ContactEntity
import app.dsi_app.data.ContactKind
import app.dsi_app.data.IdentityStatus
import app.dsi_app.ui.components.AccountPill
import app.dsi_app.ui.components.Avatar
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.FilterPill
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.midSentence
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.StatusChip
import app.dsi_app.ui.components.Tone
import app.dsi_app.ui.theme.AccountPalette
import app.dsi_app.ui.theme.Dsi

/** The view model is shared by all screens (it holds the active account), so it is scoped to the activity. */
@Composable
fun appViewModel(): AppViewModel = hiltViewModel(LocalActivity.current as ComponentActivity)

@Composable
fun ContactsScreen(nav: NavHostController) {
    val vm = appViewModel()
    val active by vm.active.collectAsState()
    val all by vm.allContacts.collectAsState()
    val list by vm.visible.collectAsState()
    val query by vm.query.collectAsState()
    val filter by vm.filter.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val account = active ?: return
    val c = Dsi.colors
    val accent = Color(AccountPalette[account.colorIndex.mod(AccountPalette.size)])
    val cards = all.filter { it.kind != ContactKind.ME }
    val lastChecked = cards.maxOfOrNull { it.lastChecked } ?: 0L

    LaunchedEffect(account.id) { vm.ensureIndexed() }

    // Multi-select: long-press a row to start; paths of the selected contacts.
    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var confirmRemove by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    BackHandler(selecting) { selected = emptySet() }
    // Drop selections that disappeared (removed, filtered out by search).
    LaunchedEffect(list) { selected = selected.intersect(list.map { it.fileName }.toSet()) }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (selecting) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(DsiIcons.Close, stringResource(R.string.cancel)) { selected = emptySet() }
                Text(pluralStringResource(R.plurals.n_selected, selected.size, selected.size), Modifier.weight(1f).padding(start = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                IconAction(DsiIcons.Check, stringResource(R.string.select_all)) { selected = list.map { it.fileName }.toSet() }
                if (list.any { it.fileName in selected && it.kind == ContactKind.SUBSCRIBED })
                    IconAction(DsiIcons.Refresh, stringResource(R.string.refresh)) { vm.refreshMany(selected); selected = emptySet() }
                IconAction(DsiIcons.Trash, stringResource(R.string.remove_contact)) { confirmRemove = true }
            } else Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AccountPill(account.name, account.letter, account.colorIndex, { nav.navigate(Routes.ACCOUNTS) })
                Box(Modifier.weight(1f))
                IconAction(DsiIcons.Refresh, stringResource(R.string.refresh_all)) { vm.refreshAll() }
                IconAction(DsiIcons.Settings, stringResource(R.string.settings)) { nav.navigate(Routes.account(account.id)) }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                ScreenTitle(stringResource(R.string.contacts_title))
                val summary = if (lastChecked > 0)
                    stringResource(R.string.contacts_summary, cards.size, DateUtils.getRelativeTimeSpanString(lastChecked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).midSentence())
                else stringResource(R.string.contacts_summary_never, cards.size)
                Text(if (refreshing) stringResource(R.string.refreshing) else summary, color = c.textSecondary, fontSize = 13.sp)
                // Visible progress while contacts are being checked.
                if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            SearchField(query, { vm.query.value = it })
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterPill(stringResource(R.string.filter_all, cards.size), filter == ContactFilter.ALL) { vm.filter.value = ContactFilter.ALL }
                FilterPill(stringResource(R.string.filter_subscribed, cards.count { it.kind == ContactKind.SUBSCRIBED }), filter == ContactFilter.SUBSCRIBED) { vm.filter.value = ContactFilter.SUBSCRIBED }
                FilterPill(stringResource(R.string.filter_own, cards.count { it.kind == ContactKind.OWN }), filter == ContactFilter.OWN) { vm.filter.value = ContactFilter.OWN }
            }
            if (list.isEmpty()) {
                Column(Modifier.padding(32.dp)) {
                    Text(stringResource(R.string.empty_contacts), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text(stringResource(R.string.empty_contacts_hint), color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
                }
            } else {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 112.dp)) {
                    items(list, key = { it.fileName }) { e ->
                        val isSel = e.fileName in selected
                        ContactRow(
                            e, selecting, isSel,
                            onClick = { if (selecting) selected = if (isSel) selected - e.fileName else selected + e.fileName else nav.navigate(Routes.profile(e.fileName)) },
                            onLongClick = { selected = selected + e.fileName },
                        )
                    }
                }
            }
        }
        if (!selecting) Row(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp)
                .shadow(6.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(accent)
                .height(56.dp).clickable(role = Role.Button) { nav.navigate(Routes.ADD) }.padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(DsiIcons.Plus, null, Modifier.size(22.dp), tint = Color.White)
            Text(stringResource(R.string.add_contact), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }

    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text(pluralStringResource(R.plurals.remove_contacts_q, selected.size, selected.size)) },
        text = { Text(stringResource(R.string.delete_contact_hint)) },
        confirmButton = { TextButton({ confirmRemove = false; vm.deleteMany(selected); selected = emptySet() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmRemove = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val c = Dsi.colors
    val label = stringResource(R.string.search_label)
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth().height(48.dp)
            .clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(DsiIcons.Search, null, Modifier.size(18.dp), tint = c.textSecondary)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(stringResource(R.string.search_hint), color = c.textSecondary, fontSize = 15.sp)
            BasicTextField(
                value, onChange, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 15.sp),
                cursorBrush = SolidColor(c.text),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
    }
}

@Composable
fun statusOf(c: ContactEntity): Pair<String, Tone> = when {
    c.kind == ContactKind.OWN || c.kind == ContactKind.ME -> stringResource(R.string.badge_own) to Tone.NEUTRAL
    // A failed refresh keeps the earlier identity status and records lastError; MISMATCH has its own badge.
    c.identityStatus == IdentityStatus.MISMATCH -> stringResource(R.string.badge_mismatch) to Tone.BAD
    // A changed key is the most important thing to notice, so it outranks a failed refresh.
    c.keyChanged -> stringResource(R.string.badge_key_changed) to Tone.WARN
    c.identityStatus == IdentityStatus.UNREACHABLE || c.lastError != null -> stringResource(R.string.badge_unreachable) to Tone.BAD
    c.identityStatus == IdentityStatus.VERIFIED -> stringResource(R.string.badge_verified) to Tone.OK
    else -> stringResource(R.string.badge_unverified) to Tone.NEUTRAL
}

/** The help text behind a status chip: what it means and what to do. */
fun statusExplanation(c: ContactEntity): Int = when {
    c.kind == ContactKind.OWN || c.kind == ContactKind.ME -> R.string.status_help_own
    c.identityStatus == IdentityStatus.MISMATCH -> R.string.status_help_mismatch
    c.keyChanged -> R.string.status_help_key_changed
    c.identityStatus == IdentityStatus.UNREACHABLE || c.lastError != null -> R.string.status_help_unreachable
    c.identityStatus == IdentityStatus.VERIFIED -> R.string.status_help_verified
    else -> R.string.status_help_unverified
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRow(c: ContactEntity, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val (label, tone) = statusOf(c)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Dsi.colors.surface else Color.Transparent)
            .combinedClickable(role = if (selecting) Role.Checkbox else Role.Button, onClick = onClick, onLongClick = onLongClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selecting) Checkbox(selected, null)
        Avatar(c.fn)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(c.fn, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                c.sourceUrl?.substringAfter("://") ?: stringResource(R.string.created_on_phone),
                color = Dsi.colors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // An own contact is already described by its "created on this phone" line; the chip slot is kept for statuses that need attention.
        if (c.kind != ContactKind.OWN) StatusChip(label, tone)
    }
}

package app.dsi_app.social

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.core.dsi.rss.SigStatus
import app.dsi_app.data.PostRow
import app.dsi_app.features.contacts.Routes
import app.dsi_app.ui.components.AccountPill
import app.dsi_app.ui.components.Avatar
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.FilterPill
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.StatusChip
import app.dsi_app.ui.components.Tone
import app.dsi_app.ui.theme.Dsi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(nav: NavHostController) {
    val vm: TimelineViewModel = hiltViewModel()
    val account by vm.active.collectAsState()
    val posts by vm.visible.collectAsState()
    val signedOnly by vm.signedOnly.collectAsState()
    val language by vm.language.collectAsState()
    val tag by vm.tag.collectAsState()
    val languages by vm.languages.collectAsState()
    val tags by vm.tags.collectAsState()
    val unread by vm.unreadCount.collectAsState()
    val more by vm.canLoadMore.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val refreshFailed by vm.refreshFailed.collectAsState()
    val filtersActive by vm.filtersActive.collectAsState()
    val feedStats by vm.feedStats.collectAsState()
    val c = Dsi.colors
    val a = account ?: return

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AccountPill(a.name, a.letter, a.colorIndex, { nav.navigate(Routes.ACCOUNTS) })
            Box(Modifier.weight(1f))
            IconAction(DsiIcons.Refresh, stringResource(R.string.refresh_all)) { vm.refresh() }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            ScreenTitle(stringResource(R.string.timeline_title))
            // A polite live region keeps the line announced to TalkBack; the fixed height stops the header jumping.
            Box(Modifier.heightIn(min = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                if (refreshing) Text(stringResource(R.string.refreshing), color = c.textSecondary, fontSize = 13.sp)
                else if (refreshFailed) Text(stringResource(R.string.refresh_failed), color = c.badFg, fontSize = 13.sp)
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterPill(stringResource(R.string.filter_everything), !signedOnly && language == null && tag == null) {
                vm.signedOnly.value = false; vm.language.value = null; vm.tag.value = null
            }
            FilterPill(stringResource(R.string.filter_signed_only), signedOnly) { vm.signedOnly.value = !signedOnly }
            ChoicePill(
                if (language == null) stringResource(R.string.filter_language) else stringResource(R.string.filter_language_value, language.orEmpty()),
                language != null, languages, { vm.language.value = it },
            )
            ChoicePill(
                if (tag == null) stringResource(R.string.filter_tags) else stringResource(R.string.filter_tag_value, tag.orEmpty()),
                tag != null, tags, { vm.tag.value = it },
            )
        }
        if (if (filtersActive) posts.any { !it.post.read } else unread > 0) TextButton({ vm.markAllRead() }, Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.mark_all_read)) }
        // Pull down to refresh, on the list and on the empty state alike.
        PullToRefreshBox(refreshing, { vm.refresh() }, Modifier.weight(1f).fillMaxWidth()) {
            if (posts.isEmpty()) {
                val (total, failing) = feedStats
                val (title, hint) = when {
                    filtersActive && total > 0 -> R.string.timeline_no_match to R.string.timeline_no_match_hint
                    total == 0 -> R.string.timeline_no_feeds to R.string.timeline_no_feeds_hint
                    failing > 0 -> R.string.timeline_feeds_failing to R.string.timeline_feeds_failing_hint
                    else -> R.string.timeline_empty to R.string.timeline_empty_hint
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(title), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text(if (failing > 0 && total > 0 && !filtersActive) stringResource(hint, failing) else stringResource(hint), color = c.textSecondary)
                    if (filtersActive && total > 0) SecondaryButton(stringResource(R.string.clear_filters), { vm.clearFilters() })
                    else if (total == 0) SecondaryButton(stringResource(R.string.add_contact), { nav.navigate(Routes.ADD) })
                    else SecondaryButton(stringResource(R.string.refresh_now), { vm.refresh() })
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(posts, key = { it.post.id }) { row ->
                        PostCard(row) { nav.navigate(SocialRoutes.post(row.post.id)) }
                    }
                    if (more) item { TextButton({ vm.loadMore() }) { Text(stringResource(R.string.load_more)) } }
                }
            }
        }
    }
}

@Composable
private fun ChoicePill(label: String, selected: Boolean, options: List<String>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterPill(label, selected, opensMenu = true) { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.filter_any)) }, onClick = { onPick(null); open = false })
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false }) }
        }
    }
}

@Composable
fun SigChip(status: SigStatus) {
    val (text, tone) = when (status) {
        SigStatus.SIGNED -> stringResource(R.string.sig_signed) to Tone.OK
        SigStatus.UNSIGNED -> stringResource(R.string.sig_unsigned) to Tone.NEUTRAL
        SigStatus.INVALID -> stringResource(R.string.sig_invalid) to Tone.BAD
        SigStatus.REVOKED_KEY -> stringResource(R.string.sig_revoked) to Tone.BAD
    }
    StatusChip(text, tone)
}

@Composable
private fun PostCard(row: PostRow, onClick: () -> Unit) {
    val c = Dsi.colors
    val p = row.post
    val unreadLabel = stringResource(R.string.unread)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Avatar(row.contactName ?: "?", 36)
            Column(Modifier.weight(1f)) {
                Text(row.contactName ?: row.contactFile, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(
                    DateUtils.getRelativeTimeSpanString(p.pubDate, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    row.language, row.tags.split(',').filter { it.isNotBlank() }.joinToString(", ").ifEmpty { null },
                ).joinToString(" · ")
                Text(meta, color = c.textSecondary, fontSize = 12.sp)
            }
            if (!p.read) Box(Modifier.size(10.dp).clip(CircleShape).background(c.link).semantics { contentDescription = unreadLabel })
            SigChip(p.sigStatus)
        }
        Text(p.title, fontWeight = if (p.read) FontWeight.Medium else FontWeight.Bold, fontSize = 16.sp)
        when (p.sigStatus) {
            SigStatus.INVALID -> Text(stringResource(R.string.sig_invalid_hint), color = c.badFg, fontSize = 13.sp)
            SigStatus.REVOKED_KEY -> Text(stringResource(R.string.sig_revoked_hint), color = c.badFg, fontSize = 13.sp)
            else -> if (p.description.isNotBlank()) Text(p.description, color = c.textSecondary, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Posts" block on a contact's profile (contributed through [app.dsi_app.plugin.DsiPlugin.profileSections]). */
@Composable
fun PostsSection(nav: NavHostController, contactFile: String) {
    val vm: ContactPostsViewModel = hiltViewModel()
    val rows by remember(contactFile) { vm.forContact(contactFile) }.collectAsState()
    val c = Dsi.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.posts), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (rows.isEmpty()) Text(stringResource(R.string.posts_none), color = c.textSecondary, fontSize = 14.sp)
        rows.forEach { r ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { nav.navigate(SocialRoutes.post(r.post.id)) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.post.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        DateUtils.getRelativeTimeSpanString(r.post.pubDate, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString(),
                        color = c.textSecondary, fontSize = 12.sp,
                    )
                }
                SigChip(r.post.sigStatus)
            }
        }
    }
}

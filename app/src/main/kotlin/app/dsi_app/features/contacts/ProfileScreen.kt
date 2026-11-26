package app.dsi_app.features.contacts

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.ui.components.ErrorText
import app.dsi_app.core.dsi.CardDiff
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.KeyBadge
import app.dsi_app.core.dsi.Trust
import app.dsi_app.data.ContactKind
import app.dsi_app.data.IdentityStatus
import app.dsi_app.ui.components.Avatar
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.midSentence
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.ShareCardDialog
import kotlinx.coroutines.launch
import app.dsi_app.ui.components.SectionCard
import app.dsi_app.ui.components.StatusChip
import app.dsi_app.ui.components.Tone
import app.dsi_app.ui.theme.Dsi

@Composable
fun ProfileScreen(nav: NavHostController, path: String) {
    val vm = appViewModel()
    val data by remember(path) { vm.profile(path) }.collectAsState()
    val c = Dsi.colors
    val ctx = LocalContext.current
    var showDiff by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var statusHelp by remember { mutableStateOf(false) }
    var confirmEndorse by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var shareText by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val d = data

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(DsiIcons.Back, stringResource(R.string.back)) { nav.popBackStack() }
            Box(Modifier.weight(1f))
            if (d != null) IconAction(DsiIcons.Qr, stringResource(R.string.share_qr)) { scope.launch { shareText = vm.cardText(path) } }
            if (d != null && d.entity.kind != ContactKind.SUBSCRIBED) IconAction(DsiIcons.Edit, stringResource(R.string.edit)) { nav.navigate(Routes.editor(path)) }
            if (d != null && d.entity.kind != ContactKind.ME) Box {
                IconAction(DsiIcons.More, stringResource(R.string.more_options)) { menuOpen = true }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    if (d.entity.kind == ContactKind.SUBSCRIBED) DropdownMenuItem(
                        { Text(stringResource(R.string.refresh)) }, { menuOpen = false; vm.refresh(path) },
                    )
                    d.card?.let { card ->
                        DropdownMenuItem(
                            { Text(stringResource(R.string.add_to_phone_contacts)) }, { menuOpen = false; addToPhoneContacts(ctx, card) },
                        )
                    }
                    DropdownMenuItem(
                        { Text(stringResource(R.string.remove_contact), color = c.badFg) }, { menuOpen = false; confirmDelete = true },
                    )
                }
            }
        }
        if (d == null || d.card == null) {
            Text(stringResource(R.string.loading), Modifier.padding(24.dp), color = c.textSecondary)
            return@Column
        }
        val card = d.card
        val e = d.entity
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(card.fn, 64)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(card.fn, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                    listOfNotNull(card.title, card.org).joinToString(" · ").takeIf { it.isNotEmpty() }
                        ?.let { Text(it, color = c.textSecondary, fontSize = 14.sp) }
                    val (label, tone) = statusOf(e)
                    // Tapping the status explains it.
                    Box(Modifier.minimumInteractiveComponentSize().clickable(onClickLabel = stringResource(R.string.status_explain_action), role = Role.Button) { statusHelp = true }) {
                        StatusChip(
                            if (e.kind == ContactKind.SUBSCRIBED && e.identityStatus == IdentityStatus.VERIFIED && !e.keyChanged && e.lastError == null) stringResource(R.string.identity_verified_https) else label,
                            tone,
                        )
                    }
                }
            }
            // Quick actions for the most common reasons to open a contact.
            val mail = card.emails.firstOrNull()?.address
            val callNumber = card.phones.firstNotNullOfOrNull { it.dialable }
            if (mail != null || callNumber != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                mail?.let { SecondaryButton(stringResource(R.string.send_email), { openLink(ctx, "mailto:$it") }) }
                callNumber?.let { SecondaryButton(stringResource(R.string.call), { openLink(ctx, telUri(it)) }) }
            }
            if (e.kind == ContactKind.SUBSCRIBED) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // When the last check failed, retrying is the action that matters.
                    SecondaryButton(stringResource(R.string.refresh_now), { vm.refresh(path) }, filled = e.lastError != null)
                    card.currentKey()?.let { SecondaryButton(stringResource(R.string.endorse), { confirmEndorse = true }) }
                }
                SectionCard {
                    Label(stringResource(R.string.source))
                    SelectionContainer { Text(e.sourceUrl.orEmpty(), color = c.link, fontSize = 14.sp) }
                    Text(
                        if (e.lastChecked > 0) stringResource(R.string.checked_ago, DateUtils.getRelativeTimeSpanString(e.lastChecked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).midSentence())
                        else stringResource(R.string.never_checked),
                        color = c.textSecondary, fontSize = 13.sp,
                    )
                    e.lastError?.let { err -> ErrorText(err, c.badFg, 13.sp) { stringResource(R.string.last_error, it) } }
                }
            }
            if (d.change != null && !d.change.isEmpty) ChangeBanner(d.change, e.keyChanged, { showDiff = true }, { vm.acknowledge(path) })

            // Each row may carry a link (mailto:, tel:, http) that opens on tap; long-press copies the value.
            val rows = buildList {
                card.emails.forEach { add(Triple(stringResource(R.string.email), it.address, "mailto:${it.address}")) }
                card.phones.forEach { add(Triple(stringResource(R.string.phone), it.display, it.dialable?.let(::telUri))) }
                card.socials.forEach { add(Triple(it.platform, it.value, it.value.takeIf { v -> v.startsWith("https://") || v.startsWith("http://") })) }
            }
            if (rows.isNotEmpty()) SectionCard {
                Label(stringResource(R.string.contact_elsewhere))
                rows.forEach { (k, v, link) ->
                    // Both sides share the width and wrap, so long platform names or handles cannot squeeze each other out.
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).combinedClickable(
                            role = Role.Button,
                            onLongClickLabel = stringResource(R.string.copy_value),
                            onLongClick = { copyToClipboard(ctx, k, v) },
                            onClick = { if (link != null) openLink(ctx, link) else copyToClipboard(ctx, k, v) },
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(k, Modifier.weight(0.35f), color = c.textSecondary, fontSize = 14.sp)
                        Text(
                            v, Modifier.weight(0.65f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            color = if (link != null) c.link else Color.Unspecified,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                    }
                }
            }

            SectionCard {
                Label(stringResource(R.string.keys_trust))
                if (card.keys.isEmpty() && card.revokedKeys.isEmpty()) Text(stringResource(R.string.no_keys), color = c.textSecondary, fontSize = 14.sp)
                (card.keys.map { it.b64 } + card.revokedKeys.map { it.keyB64 }).distinct().forEach { k ->
                    val badge = Trust.badge(card, k)
                    val (txt, tone) = when (badge) {
                        KeyBadge.CURRENT -> stringResource(R.string.key_current) to Tone.OK
                        KeyBadge.ROTATED -> stringResource(R.string.key_rotated) to Tone.NEUTRAL
                        KeyBadge.DEPRECATED -> stringResource(R.string.key_deprecated) to Tone.WARN
                        KeyBadge.COMPROMISED -> stringResource(R.string.key_compromised) to Tone.BAD
                        KeyBadge.UNKNOWN -> stringResource(R.string.key_unknown) to Tone.NEUTRAL
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (k.length > 18) k.take(8) + "…" + k.takeLast(8) else k, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 13.sp)
                        StatusChip(txt, tone)
                    }
                }
                if (d.endorsedBy.isNotEmpty()) {
                    Text(
                        stringResource(R.string.endorsed_by, d.endorsedBy.joinToString(", ") { e -> e.confidence?.let { "${e.endorserName} ($it)" } ?: e.endorserName }),
                        fontSize = 14.sp,
                    )
                    // The spec does not sign DATE and CONFIDENCE, so they are shown as claims, not facts.
                    Text(stringResource(R.string.endorsement_unsigned_note), color = c.textSecondary, fontSize = 12.sp)
                }
                val endorses = card.endorsements.size
                if (endorses > 0) Text(stringResource(R.string.endorses_count, endorses), color = c.textSecondary, fontSize = 13.sp)
            }

            if (card.feeds.isNotEmpty()) SectionCard {
                Label(stringResource(R.string.feeds))
                card.feeds.forEach { f ->
                    Text(listOfNotNull(f.language, f.tags.joinToString(", ").ifEmpty { null }, f.url.substringAfter("://")).joinToString(" · "), fontSize = 13.sp)
                }
            }
            // Sections contributed by other plugins (the Social flavor adds recent posts here).
            vm.plugins.flatMap { it.profileSections() }.forEach { section -> section.content(nav, path) }
            Box(Modifier.padding(bottom = 24.dp))
        }
    }

    if (showDiff && d?.change != null) DiffDialog(d.change, if (d.entity.keyChanged && d.change.keysChanged) ({ vm.acknowledge(path) }) else null) { showDiff = false }
    if (statusHelp && d != null) AlertDialog(
        onDismissRequest = { statusHelp = false },
        title = { Text(statusOf(d.entity).first) },
        text = { Text(stringResource(statusExplanation(d.entity))) },
        confirmButton = { TextButton({ statusHelp = false }) { Text(stringResource(R.string.close)) } },
    )
    if (confirmEndorse && d?.card != null) AlertDialog(
        onDismissRequest = { confirmEndorse = false },
        title = { Text(stringResource(R.string.endorse_q, d.card.fn)) },
        text = { Text(stringResource(R.string.endorse_hint)) },
        confirmButton = { TextButton({ confirmEndorse = false; d.card.currentKey()?.let { vm.endorse(it.b64, "medium") } }) { Text(stringResource(R.string.endorse)) } },
        dismissButton = { TextButton({ confirmEndorse = false }) { Text(stringResource(R.string.cancel)) } },
    )
    shareText?.let { t -> ShareCardDialog(d?.card?.fn.orEmpty(), t, d?.card?.source) { shareText = null } }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_contact_q)) },
        text = { Text(stringResource(R.string.delete_contact_hint)) },
        confirmButton = { TextButton({ confirmDelete = false; vm.delete(path); nav.popBackStack() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Label(text: String) = Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun ChangeBanner(diff: CardDiff, unacknowledged: Boolean, onView: () -> Unit, onDismiss: () -> Unit) {
    val c = Dsi.colors
    val key = diff.keysChanged
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (key) c.warnBg else c.neutralBg).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            // An icon next to the colour, so the warning does not rely on colour alone.
            if (key) Icon(DsiIcons.Warning, null, Modifier.size(22.dp), tint = c.warnFg)
            Text(
                if (key) stringResource(R.string.change_keys) else stringResource(R.string.change_other),
                color = if (key) c.warnFg else c.neutralFg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The changes are reviewed first: for a key change the "I checked it" action lives in the review dialog.
            SecondaryButton(stringResource(R.string.view_changes), onView, filled = key)
            if (unacknowledged && !key) SecondaryButton(stringResource(R.string.dismiss_warning), onDismiss)
        }
    }
}

@Composable
private fun DiffDialog(diff: CardDiff, onAcknowledge: (() -> Unit)?, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.view_changes)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                diff.addedKeys.forEach { Text(stringResource(R.string.diff_key_added, it.take(10)), fontSize = 14.sp) }
                diff.removedKeys.forEach { Text(stringResource(R.string.diff_key_removed, it.take(10)), fontSize = 14.sp) }
                diff.newlyRevoked.forEach { Text(stringResource(R.string.diff_key_revoked, it.take(10)), fontSize = 14.sp) }
                diff.addedFeeds.forEach { Text(stringResource(R.string.diff_feed_added, it), fontSize = 14.sp) }
                diff.removedFeeds.forEach { Text(stringResource(R.string.diff_feed_removed, it), fontSize = 14.sp) }
                if (diff.nameChanged) Text(stringResource(R.string.diff_name), fontSize = 14.sp)
                if (diff.sourceChanged) Text(stringResource(R.string.diff_source), fontSize = 14.sp)
            }
        },
        confirmButton = {
            if (onAcknowledge != null) TextButton({ onAcknowledge(); onClose() }) { Text(stringResource(R.string.dismiss_warning)) }
            else TextButton(onClose) { Text(stringResource(R.string.close)) }
        },
        dismissButton = if (onAcknowledge != null) ({ TextButton(onClose) { Text(stringResource(R.string.close)) } }) else null,
    )
}

private fun openLink(ctx: android.content.Context, uri: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: android.content.ActivityNotFoundException) { android.widget.Toast.makeText(ctx, R.string.no_app_for_link, android.widget.Toast.LENGTH_SHORT).show() }
}

// Encoded so that "#" is not read as the start of a URI fragment.
private fun telUri(number: String) = "tel:${Uri.encode(number, "+*")}"

private fun copyToClipboard(ctx: android.content.Context, label: String, value: String) {
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
    // Android 13+ shows its own confirmation.
    if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(ctx, R.string.copied, android.widget.Toast.LENGTH_SHORT).show()
}

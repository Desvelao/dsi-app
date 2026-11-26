package app.dsi_app.features.contacts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.core.dsi.IdentityResult
import app.dsi_app.core.dsi.ValidationIssue
import app.dsi_app.data.CardPreview
import app.dsi_app.ui.components.AccountDot
import app.dsi_app.ui.components.Avatar
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.ErrorText
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.components.QrScannerScreen
import app.dsi_app.ui.components.SubTopBar
import app.dsi_app.ui.theme.AccountPalette
import app.dsi_app.ui.theme.Dsi

@Composable
fun AddContactScreen(nav: NavHostController) {
    val vm = appViewModel()
    val account by vm.active.collectAsState()
    val url by vm.addUrl.collectAsState()
    val state by vm.addState.collectAsState()
    val c = Dsi.colors
    val a = account ?: return
    val accent = Color(AccountPalette[a.colorIndex.mod(AccountPalette.size)])
    val openVcf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openVcf) }
    val scanQr = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::scanQrImage) }
    val ctx = LocalContext.current
    var scanning by remember { mutableStateOf(false) }

    // The live scanner covers the screen; a code that is read is fetched like a typed URL.
    if (scanning) {
        androidx.activity.compose.BackHandler { scanning = false }
        QrScannerScreen({ scanning = false; vm.handleScannedQr(it) }, { scanning = false })
        return
    }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(stringResource(R.string.add_contact), DsiIcons.Close, stringResource(R.string.close)) { nav.popBackStack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { nav.navigate(Routes.ACCOUNTS) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.save_to_account), Modifier.weight(1f), fontSize = 14.sp, color = c.textSecondary)
                AccountDot(a.letter, a.colorIndex, 22)
                Text(a.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.vcard_url), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        url, { vm.addUrl.value = it }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(stringResource(R.string.url_placeholder)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            // Paste a copied link and fetch it in one tap.
                            TextButton({
                                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                if (text.isNotEmpty()) { vm.addUrl.value = text; vm.fetch() }
                            }) { Text(stringResource(R.string.paste)) }
                        },
                    )
                    Box(
                        Modifier.height(56.dp).clip(RoundedCornerShape(12.dp)).background(c.text).clickable(role = Role.Button) { vm.fetch() }.padding(horizontal = 16.dp),
                        Alignment.Center,
                    ) { Text(stringResource(R.string.fetch), color = c.background, fontWeight = FontWeight.SemiBold) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(DsiIcons.File, stringResource(R.string.open_vcf), Modifier.weight(1f)) { openVcf.launch(arrayOf("text/vcard", "text/x-vcard", "text/plain", "application/octet-stream")) }
                Tile(DsiIcons.Qr, stringResource(R.string.scan_qr), Modifier.weight(1f)) { scanning = true }
                Tile(DsiIcons.Edit, stringResource(R.string.create_new), Modifier.weight(1f)) { nav.navigate(Routes.editor()) }
            }

            TextButton({ scanQr.launch("image/*") }) { Text(stringResource(R.string.scan_qr_image)) }

            when (val s = state) {
                AddState.Idle -> Unit
                AddState.Loading -> Text(stringResource(R.string.fetching), color = c.textSecondary)
                is AddState.Error -> ErrorText(s.reason, c.badFg, 14.sp) { stringResource(R.string.fetch_failed, it) }
                is AddState.Ready -> PreviewCard(s.preview)
            }
        }
        val ready = (state as? AddState.Ready)?.preview
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(stringResource(R.string.save_to, a.name), accent, { vm.saveFetched { nav.navigate(Routes.profile(it)) { popUpTo(Routes.CONTACTS) } } }, enabled = ready?.canSave == true)
            if (ready == null) Text(stringResource(R.string.save_needs_card), color = c.textSecondary, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
            ready?.let { Text(stringResource(R.string.saved_as_hint, app.dsi_app.core.dsi.UrlNormalizer.slug(it.card.source ?: it.url), a.refreshHours), color = c.textSecondary, fontSize = 12.sp, modifier = Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Dsi.colors
    Column(
        modifier.height(72.dp).clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun PreviewCard(p: CardPreview) {
    val c = Dsi.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(p.card.fn, 52)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.card.fn.ifBlank { "?" }, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val feat = p.card.features.joinToString(", ")
                Text(
                    if (feat.isEmpty()) stringResource(R.string.dsi_revision, p.card.dsiRevision) else stringResource(R.string.dsi_revision_features, p.card.dsiRevision, feat),
                    color = c.textSecondary, fontSize = 13.sp,
                )
            }
        }
        Check(p.identity == IdentityResult.MATCH, stringResource(if (p.identity == IdentityResult.MATCH) R.string.check_source_ok else R.string.check_source_bad))
        Check(p.https, stringResource(if (p.https) R.string.check_https_ok else R.string.check_https_bad))
        val cur = p.card.keys.size - p.card.revokedKeys.count { r -> p.card.keys.any { it.b64 == r.keyB64 } }
        Check(p.card.keys.isNotEmpty(), stringResource(R.string.check_keys, cur, p.card.revokedKeys.size))
        Check(true, stringResource(R.string.check_counts, p.card.feeds.size, p.card.endorsements.size, p.card.socials.size))
        p.issues.filter { it.severity == ValidationIssue.Severity.ERROR }.forEach { Check(false, it.message) }
    }
}

@Composable
private fun Check(ok: Boolean, text: String) {
    val c = Dsi.colors
    val state = stringResource(if (ok) app.dsi_app.R.string.check_state_ok else app.dsi_app.R.string.check_state_problem)
    Row(
        Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (ok) c.okBg else c.badBg), Alignment.Center) {
            Icon(if (ok) DsiIcons.Check else DsiIcons.Close, null, Modifier.size(13.dp), tint = if (ok) c.okFg else c.badFg)
        }
        // Text states the outcome too, so colour is never the only cue.
        Text(text, fontSize = 14.sp)
    }
}

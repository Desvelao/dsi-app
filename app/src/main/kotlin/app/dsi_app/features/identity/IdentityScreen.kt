package app.dsi_app.features.identity

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.data.AccountFolder
import app.dsi_app.data.IdentityKeyStatus
import app.dsi_app.features.contacts.Routes
import app.dsi_app.features.contacts.appViewModel
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.NoticeBox
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.SectionCard
import app.dsi_app.ui.components.ShareCardDialog
import app.dsi_app.ui.components.StatusChip
import app.dsi_app.ui.components.Tone
import app.dsi_app.ui.theme.Dsi

private val OPEN_TYPES = arrayOf("text/vcard", "text/x-vcard", "text/plain", "application/octet-stream")

/** The three ways to get an identity when there is none yet. */
@Composable
private fun LoadOrCreate(c: app.dsi_app.ui.theme.DsiColors, nav: NavHostController, onFile: () -> Unit, onUrl: () -> Unit) {
    SectionCard {
        Text(stringResource(R.string.identity_load), fontSize = 15.sp, color = c.text)
        SecondaryButton(stringResource(R.string.identity_from_file), onFile, Modifier.fillMaxWidth())
        SecondaryButton(stringResource(R.string.identity_from_url), onUrl, Modifier.fillMaxWidth())
        SecondaryButton(stringResource(R.string.identity_create), { nav.navigate(Routes.editor(AccountFolder.ME_PATH)) }, Modifier.fillMaxWidth())
    }
}

/** My identity: the card as it is read by others, with edit, share (QR), load (file / URL / create) and key backup. */
@Composable
fun IdentityScreen(nav: NavHostController) {
    val vm = appViewModel()
    val c = Dsi.colors
    val me by remember { vm.profile(AccountFolder.ME_PATH) }.collectAsState()
    val keyStatus by vm.identityKeyStatus.collectAsState()
    val account by vm.active.collectAsState()
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var shareText by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val openCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::loadIdentityFromUri) }
    LaunchedEffect(account?.id, me) { vm.refreshIdentity() }

    val card = me?.card
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        ScreenTitle(stringResource(R.string.nav_identity), Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (card == null) {
                SectionCard { Text(stringResource(R.string.identity_none), fontSize = 14.sp) }
                LoadOrCreate(c, nav, { openCard.launch(OPEN_TYPES) }, { dialog = "url" })
            } else {
                SectionCard {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(card.fn, Modifier.weight(1f).padding(top = 8.dp), fontSize = 22.sp, color = c.text)
                        IconAction(DsiIcons.Edit, stringResource(R.string.edit)) { nav.navigate(Routes.editor(AccountFolder.ME_PATH)) }
                        Box {
                            IconAction(DsiIcons.More, stringResource(R.string.more_options)) { menuOpen = true }
                            DropdownMenu(menuOpen, { menuOpen = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.identity_preview)) }, { menuOpen = false; nav.navigate(Routes.profile(AccountFolder.ME_PATH)) })
                                DropdownMenuItem({ Text(stringResource(R.string.identity_replace_file)) }, { menuOpen = false; openCard.launch(OPEN_TYPES) })
                                DropdownMenuItem({ Text(stringResource(R.string.identity_replace_url)) }, { menuOpen = false; dialog = "url" })
                                DropdownMenuItem({ Text(stringResource(R.string.identity_create)) }, { menuOpen = false; nav.navigate(Routes.editor(AccountFolder.ME_PATH)) })
                                DropdownMenuItem({ Text(stringResource(R.string.identity_remove), color = c.badFg) }, { menuOpen = false; dialog = "remove" })
                            }
                        }
                    }
                    listOfNotNull(card.title, card.org, card.email, card.tel).forEach { Text(it, color = c.textSecondary, fontSize = 14.sp) }
                    card.source?.let { Text(it, color = c.link, fontSize = 13.sp) }
                    card.currentKey()?.let { Text(stringResource(R.string.identity_public_key, it.b64.takeLast(16)), color = c.textSecondary, fontSize = 12.sp) }
                    when (keyStatus) {
                        IdentityKeyStatus.MATCHES_CARD -> StatusChip(stringResource(R.string.identity_key_ok), Tone.OK)
                        // The message wraps and carries the fix, instead of being cut off in a one-line chip.
                        IdentityKeyStatus.NO_KEY_ON_DEVICE -> NoticeBox(stringResource(R.string.identity_key_missing), Tone.WARN) {
                            SecondaryButton(stringResource(R.string.key_restore), { dialog = "restore" })
                        }
                        IdentityKeyStatus.DIFFERENT_FROM_CARD -> NoticeBox(stringResource(R.string.identity_key_different), Tone.BAD) {
                            SecondaryButton(stringResource(R.string.key_restore), { dialog = "restore" })
                        }
                        IdentityKeyStatus.NO_CARD -> {}
                    }
                }
                PrimaryButton(stringResource(R.string.share_qr), c.text, {
                    scope.launch { shareText = vm.cardText(AccountFolder.ME_PATH) }
                }, Modifier.fillMaxWidth())
            }
            SectionCard {
                Text(stringResource(R.string.key_backup), fontSize = 15.sp, color = c.text)
                SecondaryButton(stringResource(R.string.key_backup), { dialog = "backup" }, Modifier.fillMaxWidth())
                SecondaryButton(stringResource(R.string.key_restore), { dialog = "restore" }, Modifier.fillMaxWidth())
            }
        }
    }

    if (dialog == "url") {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.identity_from_url)) },
            text = { OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.identity_url_hint)) }, singleLine = true) },
            confirmButton = { TextButton({ vm.loadIdentityFromUrl(url); dialog = null }, enabled = url.isNotBlank()) { Text(stringResource(R.string.fetch)) } },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (dialog == "remove") {
        var deleteKey by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.identity_remove_q)) },
            text = {
                Column {
                    Text(stringResource(R.string.identity_remove_hint))
                    Row(Modifier.padding(top = 12.dp).fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Checkbox) { deleteKey = !deleteKey }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(deleteKey, null); Text(stringResource(R.string.identity_remove_key), Modifier.padding(start = 8.dp))
                    }
                }
            },
            confirmButton = { TextButton({ vm.removeIdentity(deleteKey); dialog = null }) { Text(stringResource(R.string.identity_remove)) } },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (dialog == "backup") KeyBackupDialog(vm, account?.name.orEmpty()) { dialog = null }
    if (dialog == "restore") KeyRestoreDialog(vm, { dialog = null }, onRestored = { vm.refreshIdentity() })
    shareText?.let { ShareCardDialog(card?.fn.orEmpty(), it, card?.source) { shareText = null } }
}

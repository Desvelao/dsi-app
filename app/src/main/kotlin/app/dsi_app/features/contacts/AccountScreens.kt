package app.dsi_app.features.contacts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.features.identity.KeyBackupDialog
import app.dsi_app.features.identity.KeyRestoreDialog
import app.dsi_app.ui.components.AccountDot
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.SectionCard
import app.dsi_app.ui.components.SettingRow
import app.dsi_app.ui.components.SubTopBar
import app.dsi_app.ui.theme.AccountPalette
import app.dsi_app.ui.theme.Dsi

private val colorNames = intArrayOf(R.string.color_blue, R.string.color_orange, R.string.color_purple, R.string.color_green)

@Composable
private fun ColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AccountPalette.forEachIndexed { i, hex ->
            val name = stringResource(colorNames[i])
            val desc = if (i == selected) stringResource(R.string.color_selected, name) else name
            Box(Modifier.size(48.dp).clickable(role = Role.RadioButton) { onSelect(i) }.semantics { contentDescription = desc }, Alignment.Center) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Color(hex))
                        .then(if (i == selected) Modifier.border(3.dp, Dsi.colors.text, CircleShape) else Modifier),
                )
            }
        }
    }
}

/** First run and "Add account": name, colour and a folder (new or an existing DSI folder, which is detected). */
@Composable
fun OnboardingScreen(nav: NavHostController, canCancel: Boolean) {
    val vm = appViewModel()
    val ctx = LocalContext.current
    val c = Dsi.colors
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(0) }
    val defaultName = stringResource(R.string.default_account_name)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.addAccount(name.ifBlank { defaultName }, color, uri)
            if (canCancel) nav.popBackStack() else nav.navigate(Routes.CONTACTS) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
        }
    }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        if (canCancel) SubTopBar(stringResource(R.string.add_account), DsiIcons.Close, stringResource(R.string.close)) { nav.popBackStack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!canCancel) {
                ScreenTitle(stringResource(R.string.welcome_title))
                Text(stringResource(R.string.welcome_body), color = c.textSecondary)
            }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.account_name)) }, singleLine = true, shape = RoundedCornerShape(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.colour), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                ColorPicker(color) { color = it }
            }
            Text(stringResource(R.string.folder_hint), color = c.textSecondary, fontSize = 13.sp)
        }
        Column(Modifier.padding(20.dp)) {
            PrimaryButton(stringResource(R.string.choose_folder), Color(AccountPalette[color]), { pick.launch(null) })
        }
    }
}

/** Account switcher: every account with its colour, contact count state and an "Add account" row. */
@Composable
fun SwitcherScreen(nav: NavHostController) {
    val vm = appViewModel()
    val accounts by vm.accounts.collectAsState()
    val active by vm.active.collectAsState()
    val c = Dsi.colors
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(stringResource(R.string.accounts), DsiIcons.Back, stringResource(R.string.back)) { nav.popBackStack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.orEmpty().forEach { a ->
                val isActive = a.id == active?.id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (isActive) c.selectedPill else c.surface)
                        .clickable(role = Role.Button) { vm.switchTo(a.id); nav.popBackStack() }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AccountDot(a.letter, a.colorIndex, 40)
                    Column(Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(Uri.parse(a.folderUri).lastPathSegment?.substringAfter(':').orEmpty(), color = c.textSecondary, fontSize = 13.sp)
                    }
                    if (isActive) Text(stringResource(R.string.active), color = c.link, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { nav.navigate(Routes.ONBOARDING_ADD) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.add_account), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            }
            active?.let { a ->
                SecondaryButton(stringResource(R.string.manage_account, a.name), { nav.navigate(Routes.account(a.id)) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun ManageAccountScreen(nav: NavHostController, id: String) {
    val vm = appViewModel()
    val accounts by vm.accounts.collectAsState()
    val a = accounts.orEmpty().firstOrNull { it.id == id } ?: return
    val c = Dsi.colors
    val ctx = LocalContext.current
    var name by rememberSaveable(a.id) { mutableStateOf(a.name) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteFolder by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::exportTo) }
    val repick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.updateAccount(a.copy(folderUri = uri.toString())); vm.rebuildIndex()
        }
    }
    val accessible = remember(a.folderUri) { vm.folderAccessible(a) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.updateAccount(a.copy(notify = granted))
    }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(stringResource(R.string.account_title, a.name), DsiIcons.Back, stringResource(R.string.back)) { nav.popBackStack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.account_name)) }, singleLine = true, shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (name.trim() != a.name && name.isNotBlank()) vm.updateAccount(a.copy(name = name.trim())) }),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.colour), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    ColorPicker(a.colorIndex) { vm.updateAccount(a.copy(colorIndex = it)) }
                }
                if (name.trim() != a.name && name.isNotBlank()) TextButton({ vm.updateAccount(a.copy(name = name.trim())) }) { Text(stringResource(R.string.save)) }
            }
            if (!accessible) SectionCard {
                Text(stringResource(R.string.folder_lost), color = c.badFg, fontWeight = FontWeight.SemiBold)
                SecondaryButton(stringResource(R.string.choose_folder), { repick.launch(null) })
            }
            SectionCard {
                SettingRow(stringResource(R.string.folder), Uri.parse(a.folderUri).lastPathSegment?.substringAfter(':').orEmpty(), { repick.launch(null) })
                SettingRow(stringResource(R.string.my_identity), stringResource(R.string.my_identity_value), { nav.navigate(Routes.editor("me/me.vcf")) })
                SettingRow(
                    stringResource(R.string.refresh),
                    if (a.refreshHours <= 0) stringResource(R.string.refresh_manual)
                    else stringResource(R.string.refresh_value, a.refreshHours, stringResource(if (a.wifiOnly) R.string.wifi_only else R.string.any_network)),
                    { dialog = "refresh" },
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.notifications), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(stringResource(R.string.notifications_hint), color = c.textSecondary, fontSize = 13.sp)
                    }
                    Switch(a.notify, { on ->
                        if (on && android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else vm.updateAccount(a.copy(notify = on))
                    })
                }
                SettingRow(stringResource(R.string.key_backup), stringResource(R.string.key_backup_hint), { dialog = "backup" })
                SettingRow(stringResource(R.string.key_restore), stringResource(R.string.key_restore_hint), { dialog = "restore" })
                SettingRow(stringResource(R.string.rebuild_index), stringResource(R.string.rebuild_index_hint), { vm.rebuildIndex() })
                SettingRow(stringResource(R.string.export), stringResource(R.string.export_hint), { export.launch("${a.name}.zip") }, divider = false)
            }
            SecondaryButton(stringResource(R.string.remove_account), { dialog = "remove" }, Modifier.fillMaxWidth(), danger = true)
            Text(stringResource(R.string.remove_hint), color = c.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }

    if (dialog == "refresh") {
        var hours by rememberSaveable { mutableStateOf(a.refreshHours) }
        var wifi by rememberSaveable { mutableStateOf(a.wifiOnly) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.refresh)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 6, 12, 24).forEach { h ->
                        Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { hours = h }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(hours == h, null)
                            Text(if (h == 0) stringResource(R.string.refresh_manual) else stringResource(R.string.every_hours, h), Modifier.padding(start = 8.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.wifi_only), Modifier.weight(1f)); Switch(wifi, { wifi = it })
                    }
                }
            },
            confirmButton = { TextButton({ vm.updateAccount(a.copy(refreshHours = hours, wifiOnly = wifi)); dialog = null }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (dialog == "backup") KeyBackupDialog(vm, a.name) { dialog = null }
    if (dialog == "restore") KeyRestoreDialog(vm, { dialog = null })
    if (dialog == "remove") AlertDialog(
        onDismissRequest = { dialog = null },
        title = { Text(stringResource(R.string.remove_account_q, a.name)) },
        text = {
            Column {
                Text(stringResource(R.string.remove_hint))
                Row(Modifier.padding(top = 12.dp).fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Checkbox) { deleteFolder = !deleteFolder }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(deleteFolder, null); Text(stringResource(R.string.also_delete_folder), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton({
                dialog = null; vm.removeAccount(a, deleteFolder)
                nav.navigate(Routes.CONTACTS) { popUpTo(0) }
            }) { Text(stringResource(R.string.remove_account)) }
        },
        dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
    )
}

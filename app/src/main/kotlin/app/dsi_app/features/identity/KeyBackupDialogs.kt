package app.dsi_app.features.identity

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dsi_app.R
import app.dsi_app.core.dsi.publish.KeyBackup
import app.dsi_app.data.KeyRestore
import app.dsi_app.features.contacts.AppViewModel
import app.dsi_app.ui.components.QrCode
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.theme.Dsi
import kotlinx.coroutines.launch

/** Creates a passphrase-encrypted backup of the identity key (QR, text, file). Shared by account settings and the Identity section. */
@Composable
fun KeyBackupDialog(vm: AppViewModel, fileName: String, onDismiss: () -> Unit) {
    val c = Dsi.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupText by rememberSaveable { mutableStateOf<String?>(null) } // the encrypted backup only; the passphrases below are deliberately not saved
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val blob = backupText?.let { KeyBackup.fromText(it) }
        if (uri != null && blob != null) ctx.contentResolver.openOutputStream(uri)?.use { it.write(blob) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.key_backup)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val text = backupText
                if (text == null) {
                    if (!vm.hasIdentityKey()) Text(stringResource(R.string.no_identity_key), color = c.badFg)
                    else {
                        Text(stringResource(R.string.backup_intro), fontSize = 14.sp)
                        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.passphrase)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        OutlinedTextField(pass2, { pass2 = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.passphrase_again)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        if (pass2.isNotEmpty() && pass != pass2) Text(stringResource(R.string.passphrase_mismatch), color = c.badFg, fontSize = 13.sp)
                    }
                } else {
                    Text(stringResource(R.string.backup_warning), color = c.warnFg, fontSize = 13.sp)
                    QrCode(text, 220.dp, stringResource(R.string.backup_qr_description), Modifier.align(Alignment.CenterHorizontally))
                    SelectionContainer { Text(text, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                    SecondaryButton(stringResource(R.string.backup_save_file), { save.launch("$fileName.dsikey") })
                }
            }
        },
        confirmButton = {
            if (backupText == null && vm.hasIdentityKey()) TextButton(
                { scope.launch { backupText = vm.exportKeyBackup(pass.toCharArray()) } }, enabled = pass.length >= 8 && pass == pass2,
            ) { Text(stringResource(R.string.backup_create)) }
            else TextButton(onDismiss) { Text(stringResource(R.string.close)) }
        },
        dismissButton = { if (backupText == null) TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Restores the identity key from pasted text, a file or a URL. [onRestored] runs after a successful restore. */
@Composable
fun KeyRestoreDialog(vm: AppViewModel, onDismiss: () -> Unit, onRestored: () -> Unit = {}) {
    val c = Dsi.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pasted by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<Int?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ctx.contentResolver.openInputStream(uri)?.use { bytes ->
            val raw = bytes.readBytes()
            // A .dsikey file is the raw blob; a text file carries the dsikey1: form.
            pasted = KeyBackup.fromText(String(raw, Charsets.UTF_8)) ?.let { KeyBackup.toText(it) } ?: KeyBackup.toText(raw)
        }
    }
    if (scanning) {
        // A key backup in a QR is the dsikey1: text; anything else is ignored by the restore step below.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { scanning = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                app.dsi_app.ui.components.QrScannerScreen({ pasted = it.trim(); scanning = false }, { scanning = false })
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.key_restore)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.restore_intro), fontSize = 14.sp)
                OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.restore_paste_hint)) }, minLines = 2, maxLines = 4)
                SecondaryButton(stringResource(R.string.scan_qr), { scanning = true })
                SecondaryButton(stringResource(R.string.restore_open_file), { open.launch(arrayOf("*/*")) })
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.restore_url_hint)) }, singleLine = true)
                SecondaryButton(stringResource(R.string.restore_fetch_url), { scope.launch { vm.fetchKeyBackupText(url)?.let { pasted = it } } })
                OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.passphrase)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                result?.let { Text(stringResource(it), color = if (it == R.string.restore_wrong) c.badFg else c.okFg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    val blob = KeyBackup.fromText(pasted)
                    if (blob == null) result = R.string.restore_wrong
                    else scope.launch {
                        val r = vm.importKeyBackup(blob, pass.toCharArray())
                        result = when (r) {
                            KeyRestore.RESTORED_MATCHES_CARD -> R.string.restore_ok_match
                            KeyRestore.RESTORED_DIFFERENT_FROM_CARD -> R.string.restore_ok_different
                            KeyRestore.WRONG_PASSPHRASE_OR_CORRUPT -> R.string.restore_wrong
                        }
                        if (r != KeyRestore.WRONG_PASSPHRASE_OR_CORRUPT) onRestored()
                    }
                },
                enabled = pasted.isNotBlank() && pass.isNotEmpty(),
            ) { Text(stringResource(R.string.key_restore_action)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

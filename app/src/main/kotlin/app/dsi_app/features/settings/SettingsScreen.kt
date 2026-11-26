package app.dsi_app.features.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import app.dsi_app.BuildConfig
import app.dsi_app.R
import app.dsi_app.features.contacts.appViewModel
import app.dsi_app.settings.AppSettings
import app.dsi_app.settings.LockTimeout
import app.dsi_app.settings.TextScale
import app.dsi_app.settings.ThemeMode
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.SectionCard
import app.dsi_app.ui.theme.Dsi
import kotlinx.coroutines.launch

/**
 * Languages the app is translated into, as BCP-47 tag to the name written in that language.
 * Keep in sync with `res/xml/locales_config.xml` and `androidResources.localeFilters` in `app/build.gradle.kts`.
 */
private val Languages = listOf("en" to "English", "es" to "Español")

@Composable
fun SettingsScreen() {
    val vm: SettingsViewModel = hiltViewModel()
    val app = appViewModel()
    val s by vm.settings.collectAsState()
    val c = Dsi.colors
    val ctx = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.update { it.copy(notifications = granted) }
    }
    val entries = remember { app.plugins.flatMap { it.navEntries() }.sortedBy { it.order } }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        ScreenTitle(stringResource(R.string.settings), Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // ---- Appearance ----
            SectionCard {
                Header(stringResource(R.string.settings_appearance))
                Select(
                    stringResource(R.string.settings_theme),
                    ThemeMode.entries.map { m -> m to stringResource(when (m) { ThemeMode.SYSTEM -> R.string.option_system; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.DARK -> R.string.theme_dark }) },
                    s.theme,
                ) { m -> vm.update { it.copy(theme = m) } }
                if (Build.VERSION.SDK_INT >= 31) {
                    SwitchRow(stringResource(R.string.dynamic_color), stringResource(R.string.dynamic_color_hint), s.dynamicColor) { on -> vm.update { it.copy(dynamicColor = on) } }
                }
                Select(
                    stringResource(R.string.text_size),
                    TextScale.entries.map { t -> t to stringResource(when (t) { TextScale.SYSTEM -> R.string.option_system; TextScale.LARGE -> R.string.text_size_large; TextScale.LARGER -> R.string.text_size_larger }) },
                    s.textScale,
                ) { t -> vm.update { it.copy(textScale = t) } }
                Select(
                    stringResource(R.string.settings_start),
                    listOf<Pair<String?, String>>(null to stringResource(R.string.option_default)) + entries.map { e -> e.route to stringResource(e.labelRes) },
                    s.startRoute,
                ) { r -> vm.update { it.copy(startRoute = r) } }
            }

            // ---- Language ----
            SectionCard {
                // The choice is stored by AppCompat (the system on Android 13+) and recreates the activity.
                val current = AppCompatDelegate.getApplicationLocales().takeIf { !it.isEmpty }?.get(0)?.language
                Select(
                    stringResource(R.string.language_setting),
                    listOf<Pair<String?, String>>(null to stringResource(R.string.option_system)) + Languages,
                    current,
                ) { tag ->
                    AppCompatDelegate.setApplicationLocales(if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                }
            }

            // ---- Background sync ----
            SectionCard {
                Header(stringResource(R.string.settings_sync))
                SwitchRow(stringResource(R.string.sync_pause), stringResource(R.string.sync_pause_hint), s.syncPaused) { on -> vm.updateSync { it.copy(syncPaused = on) } }
                SwitchRow(stringResource(R.string.sync_wifi), stringResource(R.string.sync_wifi_hint), s.wifiOnlyAll) { on -> vm.updateSync { it.copy(wifiOnlyAll = on) } }
            }

            // ---- Notifications ----
            SectionCard {
                Header(stringResource(R.string.notifications))
                // Re-read the system state when coming back from the system settings.
                var allowed by remember { mutableStateOf(NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
                val openSystemSettings = {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }
                // The switch shows what will actually happen: off while the system blocks notifications.
                SwitchRow(stringResource(R.string.notif_all), stringResource(R.string.notif_all_hint), s.notifications && allowed) { on ->
                    when {
                        !on -> vm.update { it.copy(notifications = false) }
                        allowed -> vm.update { it.copy(notifications = true) }
                        Build.VERSION.SDK_INT >= 33 -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else -> openSystemSettings()
                    }
                }
                if (!allowed) Text(stringResource(R.string.notif_system_off), color = c.textSecondary, fontSize = 13.sp)
                SecondaryButton(stringResource(R.string.notif_system_open), openSystemSettings, Modifier.fillMaxWidth())
            }

            // ---- Privacy and security ----
            SectionCard {
                Header(stringResource(R.string.settings_security))
                val lockAvailable = canUseAppLock(ctx)
                SwitchRow(
                    stringResource(R.string.lock_enable),
                    stringResource(if (lockAvailable) R.string.lock_enable_hint else R.string.lock_no_credential),
                    s.lockEnabled, enabled = lockAvailable || s.lockEnabled,
                ) { on -> vm.update { it.copy(lockEnabled = on) } }
                if (s.lockEnabled) {
                    Select(
                        stringResource(R.string.lock_after),
                        LockTimeout.entries.map { t -> t to stringResource(when (t) { LockTimeout.IMMEDIATE -> R.string.lock_immediately; LockTimeout.ONE_MINUTE -> R.string.lock_1min; LockTimeout.FIVE_MINUTES -> R.string.lock_5min }) },
                        s.lockTimeout,
                    ) { t -> vm.update { it.copy(lockTimeout = t) } }
                }
                SwitchRow(stringResource(R.string.hide_recents), stringResource(R.string.hide_recents_hint), s.hideInRecents) { on -> vm.update { it.copy(hideInRecents = on) } }
            }

            // ---- Data ----
            SectionCard {
                Header(stringResource(R.string.settings_data))
                Select(
                    stringResource(R.string.history_keep),
                    AppSettings.HISTORY_CHOICES.map { n ->
                        n to when (n) {
                            AppSettings.HISTORY_NONE -> stringResource(R.string.history_keep_none)
                            AppSettings.HISTORY_ALL -> stringResource(R.string.history_keep_all)
                            else -> stringResource(R.string.history_keep_n, n)
                        }
                    },
                    s.historyKeep,
                ) { n -> vm.update { it.copy(historyKeep = n) } }
                SecondaryButton(stringResource(R.string.history_clear), { dialog = "clear" }, Modifier.fillMaxWidth(), danger = true)
            }

            // ---- Version / About ----
            TextButton(
                onClick = { dialog = "about" },
                modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.settings_version, stringResource(R.string.app_name), BuildConfig.VERSION_NAME), fontSize = 13.sp, color = c.textSecondary)
            }
        }
    }

    when (dialog) {
        "about" -> AboutDialog(onLicenses = { dialog = "licenses" }) { dialog = null }
        "licenses" -> LicensesDialog { dialog = "about" }
        "clear" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.history_clear_q)) },
            text = { Text(stringResource(R.string.history_clear_hint)) },
            confirmButton = {
                TextButton({
                    app.clearHistory(); dialog = null
                    Toast.makeText(ctx, R.string.history_cleared, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.history_clear)) }
            },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AboutDialog(onLicenses: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = Dsi.colors
    val url = BuildConfig.APP_URL.trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), fontSize = 15.sp)
                if (url != null) {
                    // The link itself is the button: underlined (not colour only) and at least 48dp tall.
                    Text(
                        url, color = c.link, fontSize = 15.sp, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) {
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            catch (_: ActivityNotFoundException) { Toast.makeText(ctx, R.string.about_no_browser, Toast.LENGTH_SHORT).show() }
                        }.wrapContentHeight(Alignment.CenterVertically),
                    )
                }
                TextButton(onLicenses, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.about_licenses)) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_licenses)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                stringArrayResource(R.array.open_source_libs).forEach { Text(it, fontSize = 14.sp) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Header(text: String) = Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Dsi.colors.text)

/**
 * A single-choice setting: a row with the label and the current choice on the right; tapping it opens a dialog with the
 * options (the current one is ticked, so the state is not shown by colour alone).
 */
@Composable
private fun <T> Select(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clickable(role = Role.Button) { open = true }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(current, color = Dsi.colors.textSecondary, fontSize = 15.sp)
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { (value, text) ->
                        val isSelected = value == selected
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                .clickable(role = Role.RadioButton) { onSelect(value); open = false },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text, Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                            if (isSelected) Icon(DsiIcons.Check, null, Modifier.size(20.dp), tint = Dsi.colors.text)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(hint, color = Dsi.colors.textSecondary, fontSize = 13.sp)
        }
        // The default off state is a pale track with a grey thumb that reads as disabled; give it a visible outline.
        Switch(
            checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                uncheckedTrackColor = Dsi.colors.neutralBg,
                uncheckedBorderColor = Dsi.colors.textSecondary,
                uncheckedThumbColor = Dsi.colors.textSecondary,
            ),
        )
    }
}

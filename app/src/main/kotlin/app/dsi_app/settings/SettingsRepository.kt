package app.dsi_app.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Extra multiplier on top of the system font size. */
enum class TextScale(val factor: Float) { SYSTEM(1f), LARGE(1.15f), LARGER(1.3f) }

/** How long the app may stay in the background before it asks to unlock again. */
enum class LockTimeout(val millis: Long) { IMMEDIATE(0), ONE_MINUTE(60_000), FIVE_MINUTES(300_000) }

/** App-wide settings (per-account ones live in `Account`). Every default is "behave like before". */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val textScale: TextScale = TextScale.SYSTEM,
    val syncPaused: Boolean = false,
    val wifiOnlyAll: Boolean = true,
    val notifications: Boolean = true,
    val lockEnabled: Boolean = false,
    val lockTimeout: LockTimeout = LockTimeout.ONE_MINUTE,
    val hideInRecents: Boolean = false,
    /** Versions of a card kept in its history; [HISTORY_NONE] keeps none, [HISTORY_ALL] keeps everything. */
    val historyKeep: Int = HISTORY_NONE,
    /** Route of the tab to open on start; null = the flavor's default. */
    val startRoute: String? = null,
) {
    companion object {
        const val HISTORY_ALL = 0
        const val HISTORY_NONE = -1
        val HISTORY_CHOICES = listOf(HISTORY_NONE, 5, 20, HISTORY_ALL)
    }
}

/** Dark when the user picked dark, or picked "system" and the system is dark. */
fun resolveDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDark
}

/** The stored start tab if it still exists, otherwise [default]. */
fun resolveStart(stored: String?, routes: List<String>, default: String): String =
    stored?.takeIf { it in routes } ?: default

/** Lock when coming back after [timeout], or on a cold start ([stoppedAt] null). */
fun shouldLock(enabled: Boolean, stoppedAt: Long?, now: Long, timeout: LockTimeout): Boolean =
    enabled && (stoppedAt == null || now - stoppedAt >= timeout.millis)

/** Network type for background work: the global Wi-Fi-only switch wins over the account's own. */
fun wifiOnlyEffective(global: Boolean, account: Boolean): Boolean = global || account

private inline fun <reified E : Enum<E>> Preferences.enumOf(key: Preferences.Key<String>, default: E): E =
    this[key]?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    val settings: Flow<AppSettings> = context.settingsStore.data.map(::parse)

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsStore.edit { p ->
            val s = transform(parse(p))
            p[THEME] = s.theme.name; p[DYNAMIC] = s.dynamicColor; p[TEXT_SCALE] = s.textScale.name
            p[SYNC_PAUSED] = s.syncPaused; p[WIFI_ALL] = s.wifiOnlyAll; p[NOTIFICATIONS] = s.notifications
            p[LOCK] = s.lockEnabled; p[LOCK_TIMEOUT] = s.lockTimeout.name; p[HIDE_RECENTS] = s.hideInRecents
            p[HISTORY_KEEP] = s.historyKeep
            if (s.startRoute == null) p.remove(START) else p[START] = s.startRoute
        }
    }

    companion object {
        private val THEME = stringPreferencesKey("theme")
        private val DYNAMIC = booleanPreferencesKey("dynamic_color")
        private val TEXT_SCALE = stringPreferencesKey("text_scale")
        private val SYNC_PAUSED = booleanPreferencesKey("sync_paused")
        private val WIFI_ALL = booleanPreferencesKey("wifi_only_all")
        private val NOTIFICATIONS = booleanPreferencesKey("notifications")
        private val LOCK = booleanPreferencesKey("lock")
        private val LOCK_TIMEOUT = stringPreferencesKey("lock_timeout")
        private val HIDE_RECENTS = booleanPreferencesKey("hide_in_recents")
        private val HISTORY_KEEP = intPreferencesKey("history_keep")
        private val START = stringPreferencesKey("start_route")

        /** Unknown or missing values fall back to the defaults, so a newer/older file never breaks start-up. */
        fun parse(p: Preferences): AppSettings {
            val d = AppSettings()
            return AppSettings(
                theme = p.enumOf(THEME, d.theme),
                dynamicColor = p[DYNAMIC] ?: d.dynamicColor,
                textScale = p.enumOf(TEXT_SCALE, d.textScale),
                syncPaused = p[SYNC_PAUSED] ?: d.syncPaused,
                wifiOnlyAll = p[WIFI_ALL] ?: d.wifiOnlyAll,
                notifications = p[NOTIFICATIONS] ?: d.notifications,
                lockEnabled = p[LOCK] ?: d.lockEnabled,
                lockTimeout = p.enumOf(LOCK_TIMEOUT, d.lockTimeout),
                hideInRecents = p[HIDE_RECENTS] ?: d.hideInRecents,
                historyKeep = (p[HISTORY_KEEP] ?: d.historyKeep).let { if (it == AppSettings.HISTORY_NONE) it else it.coerceAtLeast(0) },
                startRoute = p[START],
            )
        }
    }
}

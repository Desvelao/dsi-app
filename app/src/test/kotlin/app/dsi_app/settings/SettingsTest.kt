package app.dsi_app.settings

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.dsi_app.data.AccountFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test fun emptyPreferencesGiveTheDefaults() {
        val s = SettingsRepository.parse(preferencesOf())
        assertEquals(AppSettings(), s)
        assertEquals(ThemeMode.SYSTEM, s.theme)
        assertNull(s.startRoute)
    }

    @Test fun unknownEnumValuesFallBackToDefaults() {
        val s = SettingsRepository.parse(preferencesOf(
            stringPreferencesKey("theme") to "NEON", stringPreferencesKey("text_scale") to "HUGE",
            intPreferencesKey("history_keep") to -3,
        ))
        assertEquals(ThemeMode.SYSTEM, s.theme)
        assertEquals(TextScale.SYSTEM, s.textScale)
        assertEquals(AppSettings.HISTORY_ALL, s.historyKeep)
    }

    @Test fun defaultsAreWifiOnlyAndNoCardHistory() {
        val s = SettingsRepository.parse(preferencesOf())
        assertTrue(s.wifiOnlyAll)
        assertEquals(AppSettings.HISTORY_NONE, s.historyKeep)
        assertEquals(AppSettings.HISTORY_NONE, SettingsRepository.parse(preferencesOf(intPreferencesKey("history_keep") to -1)).historyKeep)
        assertEquals(AppSettings.HISTORY_ALL, SettingsRepository.parse(preferencesOf(intPreferencesKey("history_keep") to 0)).historyKeep)
    }

    @Test fun storedValuesAreRead() {
        val s = SettingsRepository.parse(preferencesOf(stringPreferencesKey("theme") to "DARK", stringPreferencesKey("start_route") to "identity"))
        assertEquals(ThemeMode.DARK, s.theme)
        assertEquals("identity", s.startRoute)
    }

    @Test fun darkResolution() {
        assertTrue(resolveDark(ThemeMode.DARK, systemDark = false))
        assertFalse(resolveDark(ThemeMode.LIGHT, systemDark = true))
        assertTrue(resolveDark(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(resolveDark(ThemeMode.SYSTEM, systemDark = false))
    }

    @Test fun startRouteFallsBackWhenTheTabIsGone() {
        val routes = listOf("contacts", "identity")
        assertEquals("identity", resolveStart("identity", routes, "contacts"))
        assertEquals("contacts", resolveStart("timeline", routes, "contacts"))
        assertEquals("contacts", resolveStart(null, routes, "contacts"))
    }

    @Test fun lockDecision() {
        val t = LockTimeout.ONE_MINUTE
        assertFalse(shouldLock(false, null, 0, t))
        assertTrue(shouldLock(true, null, 0, t))
        assertFalse(shouldLock(true, 1_000, 30_000, t))
        assertTrue(shouldLock(true, 1_000, 61_000, t))
        assertTrue(shouldLock(true, 1_000, 1_000, LockTimeout.IMMEDIATE))
    }

    @Test fun globalWifiOnlyOverridesTheAccount() {
        assertTrue(wifiOnlyEffective(global = true, account = false))
        assertTrue(wifiOnlyEffective(global = false, account = true))
        assertFalse(wifiOnlyEffective(global = false, account = false))
    }

    @Test fun historyKeepsTheNewestVersions() {
        val names = listOf("2026-01-01T00-00-00Z.vcf", "2026-03-01T00-00-00Z.vcf", "2026-02-01T00-00-00Z.vcf")
        assertEquals(listOf("2026-01-01T00-00-00Z.vcf"), AccountFolder.historyToDelete(names, keep = 2))
        assertEquals(emptyList<String>(), AccountFolder.historyToDelete(names, keep = 0))
        assertEquals(emptyList<String>(), AccountFolder.historyToDelete(names, keep = 5))
    }
}

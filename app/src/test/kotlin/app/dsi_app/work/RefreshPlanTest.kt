package app.dsi_app.work

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import app.dsi_app.settings.wifiOnlyEffective
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshPlanTest {
    @Test fun noIntervalOrPausedSyncCancelsTheSchedule() {
        assertEquals(RefreshPlan.Cancel, refreshPlan(0, syncPaused = false, replace = false))
        assertEquals(RefreshPlan.Cancel, refreshPlan(-1, syncPaused = false, replace = true))
        assertEquals(RefreshPlan.Cancel, refreshPlan(6, syncPaused = true, replace = true))
    }

    @Test fun replaceDropsTheOldScheduleAndOtherwiseItIsUpdatedInPlace() {
        assertEquals(RefreshPlan.Periodic(6, ExistingPeriodicWorkPolicy.UPDATE), refreshPlan(6, syncPaused = false, replace = false))
        assertEquals(RefreshPlan.Periodic(24, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE), refreshPlan(24, syncPaused = false, replace = true))
    }

    @Test fun wifiOnlyMeansAnUnmeteredNetwork() {
        assertEquals(NetworkType.UNMETERED, networkTypeFor(wifiOnlyEffective(global = true, account = false)))
        assertEquals(NetworkType.UNMETERED, networkTypeFor(wifiOnlyEffective(global = false, account = true)))
        assertEquals(NetworkType.CONNECTED, networkTypeFor(wifiOnlyEffective(global = false, account = false)))
    }
}

package app.dsi_app.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.R
import app.dsi_app.data.ContactsService
import app.dsi_app.data.RefreshOutcome
import app.dsi_app.notify.AppNotice
import app.dsi_app.notify.Notifier
import app.dsi_app.settings.AppSettings
import app.dsi_app.settings.SettingsRepository
import app.dsi_app.settings.wifiOnlyEffective
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WorkEntryPoint {
    fun contacts(): ContactsService
    fun accounts(): AccountRegistry
    fun hooks(): Set<@JvmSuppressWildcards RefreshHook>
    fun notifier(): Notifier
    fun settings(): SettingsRepository
}

/** What the periodic refresh of an account should be: off, or every [hours] hours with the given enqueue [policy]. */
internal sealed interface RefreshPlan {
    data object Cancel : RefreshPlan
    data class Periodic(val hours: Long, val policy: ExistingPeriodicWorkPolicy) : RefreshPlan
}

/** Off when the interval is 0 or sync is paused; with [replace] the old schedule is dropped so new settings apply at once. */
internal fun refreshPlan(refreshHours: Int, syncPaused: Boolean, replace: Boolean): RefreshPlan =
    if (refreshHours <= 0 || syncPaused) RefreshPlan.Cancel
    else RefreshPlan.Periodic(refreshHours.toLong(), if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.UPDATE)

internal fun networkTypeFor(wifiOnly: Boolean) = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

/** Refreshes every subscribed card of one account. Tagged `account:<id>` so it can be cancelled with the account. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ACCOUNT) ?: return Result.failure()
        val ep = EntryPointAccessors.fromApplication(applicationContext, WorkEntryPoint::class.java)
        if (ep.settings().current().syncPaused) return Result.success()
        val account = ep.accounts().accounts.first().firstOrNull { it.id == id } ?: return Result.success()
        if (!ep.contacts().isFolderAccessible(account)) {
            // One notice per account: the same key replaces it on later runs instead of piling up.
            ep.notifier().show(account, AppNotice("folder-inaccessible", applicationContext.getString(R.string.notif_folder_inaccessible)))
            return Result.success()
        }
        val outcomes = ep.contacts().refreshAll(account)
        val notices = ArrayList<AppNotice>()
        for ((path, outcome) in outcomes) {
            if (outcome == RefreshOutcome.KEY_CHANGED) {
                notices += AppNotice("key:$path", applicationContext.getString(R.string.notif_key_changed, ep.contacts().nameOf(account, path)))
            }
        }
        ep.hooks().forEach { h ->
            try {
                notices += h.afterContactsRefreshed(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A failing hook must not stop the others or the notices already collected.
            }
        }
        notices.forEach { ep.notifier().show(account, it) }
        return Result.success()
    }

    companion object {
        const val KEY_ACCOUNT = "account"
        fun tag(id: String) = "account:$id"
        private fun periodicName(id: String) = "refresh-$id"

        /**
         * (Re)schedules the periodic refresh from the account's settings (interval, Wi-Fi only). With [replace] the old
         * schedule is dropped, so the new settings apply at once and a refresh runs right away.
         */
        fun schedule(context: Context, a: Account, replace: Boolean = false, settings: AppSettings = AppSettings()) {
            val wm = WorkManager.getInstance(context)
            when (val plan = refreshPlan(a.refreshHours, settings.syncPaused, replace)) {
                RefreshPlan.Cancel -> wm.cancelUniqueWork(periodicName(a.id))
                is RefreshPlan.Periodic -> {
                    val req = PeriodicWorkRequestBuilder<RefreshWorker>(plan.hours, TimeUnit.HOURS)
                        .setInputData(workDataOf(KEY_ACCOUNT to a.id)).addTag(tag(a.id))
                        .setConstraints(constraints(a, settings)).build()
                    wm.enqueueUniquePeriodicWork(periodicName(a.id), plan.policy, req)
                }
            }
        }

        fun cancel(context: Context, id: String) = WorkManager.getInstance(context).cancelAllWorkByTag(tag(id))

        private fun constraints(a: Account, s: AppSettings) = Constraints.Builder()
            .setRequiredNetworkType(networkTypeFor(wifiOnlyEffective(s.wifiOnlyAll, a.wifiOnly))).build()
    }
}

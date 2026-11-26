package app.dsi_app.social.publish

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.work.RefreshWorker
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OutboxEntryPoint {
    fun outbox(): OutboxService
    fun accounts(): AccountRegistry
}

private const val MAX_ATTEMPTS = 10

/** Failed pushes and builds still running are retried, but not forever; a conflict waits for the user instead of being resent. */
internal fun shouldRetry(r: OutboxResult, runAttemptCount: Int) = (r.failed - r.conflicted > 0 || r.stillPushed > 0) && runAttemptCount < MAX_ATTEMPTS

/** Pushes queued posts and waits for the provider's build; retries with backoff while something is pending. */
class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ACCOUNT) ?: return Result.failure()
        val ep = EntryPointAccessors.fromApplication(applicationContext, OutboxEntryPoint::class.java)
        val account = ep.accounts().accounts.first().firstOrNull { it.id == id } ?: return Result.success()
        val r = ep.outbox().run(account)
        return if (shouldRetry(r, runAttemptCount)) Result.retry() else Result.success()
    }

    companion object {
        const val KEY_ACCOUNT = "account"
        fun enqueue(context: Context, accountId: String) {
            val req = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setInputData(workDataOf(KEY_ACCOUNT to accountId)).addTag(RefreshWorker.tag(accountId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
            // APPEND_OR_REPLACE: a post queued mid-sync waits for the running pass instead of cancelling it half-way.
            WorkManager.getInstance(context).enqueueUniqueWork("outbox-$accountId", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}

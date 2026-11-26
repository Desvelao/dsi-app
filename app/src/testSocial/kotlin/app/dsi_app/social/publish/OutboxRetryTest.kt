package app.dsi_app.social.publish

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRetryTest {
    @Test fun failedPushesAndRunningBuildsAreRetriedButNotForever() {
        assertTrue(shouldRetry(OutboxResult(synced = 0, failed = 1, stillPushed = 0), runAttemptCount = 0))
        assertTrue(shouldRetry(OutboxResult(synced = 1, failed = 0, stillPushed = 2), runAttemptCount = 9))
        assertFalse(shouldRetry(OutboxResult(synced = 0, failed = 1, stillPushed = 0), runAttemptCount = 10))
        assertFalse(shouldRetry(OutboxResult(synced = 1, failed = 0, stillPushed = 0), runAttemptCount = 0))
        assertFalse(shouldRetry(OutboxResult(synced = 0, failed = 1, stillPushed = 0, conflicted = 1), runAttemptCount = 0))
        assertTrue(shouldRetry(OutboxResult(synced = 0, failed = 2, stillPushed = 0, conflicted = 1), runAttemptCount = 0))
    }
}

package app.dsi_app.social.publish

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRulesTest {
    @Test fun aPostIsPushedOnlyWhenAConnectionSyncedAndNoneFailed() {
        assertTrue(settlesAsPushed(ok = 1, failed = 0))
        assertTrue(settlesAsPushed(ok = 2, failed = 0))
        assertFalse(settlesAsPushed(ok = 0, failed = 0)) // nothing to sync to
        assertFalse(settlesAsPushed(ok = 0, failed = 1))
        assertFalse(settlesAsPushed(ok = 1, failed = 1)) // partial success stays queued
    }

    @Test fun aBuildPublishesThePostOnlyWhenItSucceededAtOrAfterThePush() {
        fun st(b: BuildState, at: Long?) = PublishStatus(b, at)
        assertTrue(buildPublishes(st(BuildState.SUCCESS, 100), pushedAt = 100)) // boundary: equal counts
        assertTrue(buildPublishes(st(BuildState.SUCCESS, 101), pushedAt = 100))
        assertFalse(buildPublishes(st(BuildState.SUCCESS, 99), pushedAt = 100)) // an older build says nothing about this push
        assertFalse(buildPublishes(st(BuildState.RUNNING, null), pushedAt = 100))
        assertFalse(buildPublishes(st(BuildState.FAILED, 200), pushedAt = 100))
        assertFalse(buildPublishes(null, pushedAt = 100))
    }

    @Test fun attemptCapturesFailuresButRethrowsCancellation() {
        assertTrue(attempt { error("boom") }.isFailure)
        assertTrue(attempt { 1 }.isSuccess)
        val thrown = runCatching { attempt<Unit> { throw kotlinx.coroutines.CancellationException("cancelled") } }.exceptionOrNull()
        assertTrue(thrown is kotlinx.coroutines.CancellationException)
    }
}

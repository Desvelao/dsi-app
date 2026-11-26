package app.dsi_app.social.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class RateLimitMessageTest {
    private fun msg(code: Int, vararg h: Pair<String, String>, now: Long = 0) = rateLimitMessage(code, { h.toMap()[it] }, now, ZoneOffset.UTC)

    @Test fun retryAfterGivesALocalClockTime() {
        assertEquals("GitHub rate limit reached; try again after 01:01", msg(429, "Retry-After" to "3660", now = 0))
    }

    @Test fun exhaustedQuotaUsesTheResetEpoch() {
        assertEquals("GitHub rate limit reached; try again after 00:10", msg(403, "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "600"))
    }

    @Test fun withoutAnyHintItStillSaysRateLimited() {
        assertEquals("GitHub rate limit reached; try again later", msg(429))
    }

    @Test fun plainPermissionErrorsAreNotRateLimits() {
        assertNull(msg(403, "X-RateLimit-Remaining" to "42"))
        assertNull(msg(404))
        assertNull(msg(500, "Retry-After" to "5"))
    }
}

package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CardRefreshTest {
    private val keyA = Ed25519Keys.spkiB64(ByteArray(32) { 1 })
    private val keyB = Ed25519Keys.spkiB64(ByteArray(32) { 2 })

    private fun text(source: String, vararg extra: String) =
        (listOf("BEGIN:VCARD", "VERSION:4.0", "FN:Alice", "SOURCE:$source") + extra + "END:VCARD").joinToString("\r\n") + "\r\n"

    private val https = "https://alice.example.org/a.vcf"

    @Test
    fun notAVCardIsInvalid() =
        assertEquals(RefreshDecision.Invalid, CardRefresh.decide(https, true, "<html>nope</html>", null))

    @Test
    fun aCardThatClaimsAnotherSourceIsAMismatchAndTheOldFileIsKept() {
        val d = CardRefresh.decide(https, true, text("https://evil.example/a.vcf"), text(https))
        assertEquals(RefreshDecision.Mismatch(downgrade = false), d)
        assertEquals(RefreshDecision.Mismatch(downgrade = false), CardRefresh.decide(https, false, "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:A\r\nEND:VCARD\r\n", text(https)))
    }

    @Test
    fun aVerifiedCardServedOverHttpIsADowngrade() {
        val http = "http://alice.example.org/a.vcf"
        assertEquals(RefreshDecision.Mismatch(downgrade = true), CardRefresh.decide(http, true, text(http), text(http)))
        // Never verified: plain http is only "unverified", not refused.
        assertEquals(RefreshDecision.Unchanged, CardRefresh.decide(http, false, text(http), text(http)))
    }

    @Test
    fun identicalOrReserialisedBodiesAreUnchanged() {
        val old = text(https, "X-FEED:https://alice.example.org/f.xml")
        assertEquals(RefreshDecision.Unchanged, CardRefresh.decide(https, true, old, old))
        // Same content with LF line endings serialises identically.
        assertEquals(RefreshDecision.Unchanged, CardRefresh.decide(https, true, old.replace("\r\n", "\n"), old))
    }

    @Test
    fun aChangedCardIsAnUpdateAndAKeySwapRaisesTheWarning() {
        val old = text(https, "KEY;ALG=ed25519;PREF=1:$keyA")
        val feed = CardRefresh.decide(https, true, text(https, "KEY;ALG=ed25519;PREF=1:$keyA", "X-FEED:https://alice.example.org/f.xml"), old)
        assertEquals(false, assertIs<RefreshDecision.Update>(feed).keysChanged)
        val rotated = CardRefresh.decide(https, true, text(https, "KEY;ALG=ed25519;PREF=1:$keyB"), old)
        assertTrue(assertIs<RefreshDecision.Update>(rotated).keysChanged)
    }

    @Test
    fun aMissingOldFileIsAnUpdateWithoutKeyWarning() {
        val d = CardRefresh.decide(https, true, text(https, "KEY;ALG=ed25519;PREF=1:$keyA"), null)
        assertEquals(false, assertIs<RefreshDecision.Update>(d).keysChanged)
    }
}

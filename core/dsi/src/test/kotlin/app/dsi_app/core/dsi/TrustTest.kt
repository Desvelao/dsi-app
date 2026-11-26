package app.dsi_app.core.dsi

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrustTest {
    private val kp = JdkEd25519.testKeyPair(1)
    private val key = JdkEd25519.publicB64(kp)
    private val other = JdkEd25519.testKeyPair(2)
    private val otherKey = JdkEd25519.publicB64(other)

    private fun card(vararg extra: String) = DsiCard.parse(
        (listOf("BEGIN:VCARD", "VERSION:4.0", "FN:Alice", "SOURCE:https://alice.example.org/a.vcf") + extra + "END:VCARD")
            .joinToString("\r\n"),
    )

    @Test
    fun readsDsiProperties() {
        val c = card(
            "KEY;TYPE=public;ALG=ed25519;PREF=1;ENCODING=b:$key",
            "X-FEED;LANGUAGE=en-US;TAGS=nature,art:https://alice.example.org/feed.xml",
            "X-SOCIAL;PLATFORM=github:alice",
            "X-DSI-VERSION;FEATURES=tags,endorse:01",
        )
        assertEquals(key, c.currentKey()?.b64)
        assertEquals(listOf("nature", "art"), c.feeds.single().tags)
        assertEquals("01", c.dsiRevision)
        assertEquals(listOf("tags", "endorse"), c.features)
        assertEquals("github", c.socials.single().platform)
    }

    @Test
    fun missingVersionIsRevisionZero() = assertEquals("00", card().dsiRevision)

    @Test
    fun feedItemSignatureVerifiesAndDetectsTampering() {
        val c = card("KEY;ALG=ed25519;PREF=1:$key")
        val msg = Trust.feedItemMessage("Tue, 18 Nov 2026 10:00:00 GMT", "Hello", "First post")
        val sig = JdkEd25519.sign(kp, msg)
        assertTrue(Trust.verifyFeedItem(c, key, "Tue, 18 Nov 2026 10:00:00 GMT", "Hello", "First post", sig, null, JdkEd25519))
        assertFalse(Trust.verifyFeedItem(c, key, "Tue, 18 Nov 2026 10:00:00 GMT", "Hello!", "First post", sig, null, JdkEd25519))
    }

    @Test
    fun compromisedKeyInvalidatesEverything() {
        val c = card("KEY;ALG=ed25519:$key", "REVKEY;REASON=compromised;DATE=\"2026-01-01T00:00:00Z\":$key")
        assertEquals(KeyUse.INVALID, Trust.keyUse(c, key, Instant.parse("2025-06-01T00:00:00Z")))
        assertEquals(KeyBadge.COMPROMISED, Trust.badge(c, key))
    }

    @Test
    fun rotatedKeyOnlyValidBeforeDate() {
        val c = card("KEY;ALG=ed25519;PREF=1:$otherKey", "REVKEY;REASON=rotated;DATE=\"2026-02-21T00:00:00Z\":$key")
        assertEquals(KeyUse.VALID, Trust.keyUse(c, key, Instant.parse("2026-01-01T00:00:00Z")))
        assertEquals(KeyUse.INVALID, Trust.keyUse(c, key, Instant.parse("2026-03-01T00:00:00Z")))
        assertEquals(KeyUse.INVALID, Trust.keyUse(c, key, null))
        assertEquals(otherKey, c.currentKey()?.b64)
    }

    @Test
    fun rotatedWithoutDateIsImmediate() {
        val c = card("REVKEY;REASON=rotated:$key")
        assertEquals(KeyUse.INVALID, Trust.keyUse(c, key, Instant.parse("2020-01-01T00:00:00Z")))
    }

    @Test
    fun deprecatedKeyWarns() {
        val c = card("KEY:$key", "REVKEY;REASON=deprecated:$key")
        assertEquals(KeyUse.VALID_WITH_WARNING, Trust.keyUse(c, key, null))
    }

    @Test
    fun endorsementVerifiesWithEndorserKey() {
        val endorser = card("KEY;ALG=ed25519;PREF=1:$key")
        val sig = JdkEd25519.sign(kp, Trust.endorsementMessage(otherKey))
        assertTrue(Trust.verifyEndorsement(endorser, DsiEndorsement(otherKey, sig, "2026-11-18", "high"), JdkEd25519))
        assertFalse(Trust.verifyEndorsement(endorser, DsiEndorsement(key, sig, null, null), JdkEd25519))
        assertFalse(Trust.verifyEndorsement(endorser, DsiEndorsement(otherKey, "zz", null, null), JdkEd25519))
    }

    @Test
    fun identityCheck() {
        val c = card()
        assertEquals(IdentityResult.MATCH, Identity.check("HTTPS://ALICE.example.org:443/a.vcf", c))
        assertEquals(IdentityResult.MISMATCH, Identity.check("https://evil.example/a.vcf", c))
        assertEquals(IdentityResult.MISSING_SOURCE, Identity.check("https://x/a.vcf", DsiCard.parse("BEGIN:VCARD\nVERSION:4.0\nFN:x\nEND:VCARD")))
    }

    @Test
    fun diffFlagsKeySwap() {
        val old = card("KEY;PREF=1:$key", "X-FEED:https://a/f.xml")
        val new = card("KEY;PREF=1:$otherKey", "REVKEY;REASON=rotated:$key", "X-FEED:https://a/f.xml", "X-FEED:https://a/g.xml")
        val d = CardDiff.between(old, new)
        assertTrue(d.keysChanged)
        assertEquals(listOf(otherKey), d.addedKeys)
        assertEquals(listOf("https://a/g.xml"), d.addedFeeds)
        assertTrue(CardDiff.between(old, old).isEmpty)
    }

    @Test
    fun validatorFlagsMissingFields() {
        val issues = DsiValidator.validate(DsiCard.parse("BEGIN:VCARD\nVERSION:4.0\nEND:VCARD"))
        assertTrue(issues.any { it.message.contains("FN") })
        assertTrue(issues.any { it.message.contains("SOURCE") })
        assertTrue(DsiValidator.validate(card()).none { it.severity == ValidationIssue.Severity.ERROR })
    }

    @Test
    fun validatorReportsInsecureSourceDuplicatePrefAndUnknownRevocationReason() {
        val card = DsiCard.parse(
            "BEGIN:VCARD\nVERSION:4.0\nFN:A\nSOURCE:http://a.example/a.vcf\n" +
                "KEY;ALG=ed25519;PREF=1:AAAA\nKEY;ALG=ed25519;PREF=1:BBBB\nREVKEY;REASON=oops:CCCC\nEND:VCARD",
        )
        val msgs = DsiValidator.validate(card).map { it.message }
        assertTrue(msgs.any { it.contains("SOURCE should use HTTPS") })
        assertTrue(msgs.any { it.contains("More than one KEY has PREF=1") })
        assertTrue(msgs.any { it.contains("Unknown REVKEY reason oops") })
    }

    @Test
    fun validatorChecksUrlSchemesAndKeyMaterial() {
        val good = Ed25519Keys.spkiB64(ByteArray(32) { it.toByte() })
        val card = DsiCard.parse(
            "BEGIN:VCARD\nVERSION:4.0\nFN:A\nSOURCE:httpfoo://x\nX-FEED:http:foo\n" +
                "KEY;ALG=ed25519:AAAA\nKEY;ALG=ed25519:$good\nREVKEY;REASON=rotated:$good\nREVKEY:AAAA\nEND:VCARD",
        )
        val msgs = DsiValidator.validate(card).map { it.message }
        assertTrue(msgs.any { it.contains("SOURCE must be an http(s) URL") })
        assertTrue(msgs.any { it.contains("X-FEED must be an http(s) URL") })
        assertTrue(msgs.any { it.contains("KEY is not a 32-byte Ed25519 public key") })
        assertTrue(msgs.any { it.contains("REVKEY is not a 32-byte Ed25519 public key") })
        assertTrue(msgs.any { it.contains("A KEY is also listed in REVKEY") })
        val ok = DsiCard.parse("BEGIN:VCARD\nVERSION:4.0\nFN:A\nSOURCE:HTTPS://a.example/a.vcf\nKEY;ALG=ed25519:$good\nEND:VCARD")
        assertTrue(DsiValidator.validate(ok).none { it.severity == ValidationIssue.Severity.ERROR })
    }

    // ---- negative and edge cases of the anti-spoofing checks ----

    private val pub = "Tue, 18 Nov 2026 10:00:00 GMT"
    private fun signedBy(pair: java.security.KeyPair) = JdkEd25519.sign(pair, Trust.feedItemMessage(pub, "T", "D"))
    private fun verify(c: DsiCard, keyId: String, sig: String, at: Instant?) = Trust.verifyFeedItem(c, keyId, pub, "T", "D", sig, at, JdkEd25519)

    @Test
    fun feedItemSignedByAKeyTheCardDoesNotDeclareIsRejected() {
        val c = card("KEY;ALG=ed25519;PREF=1:$otherKey") // the card declares only key B
        assertFalse(verify(c, key, signedBy(kp), null)) // key A signed and claims to be A: unknown to the card
        assertFalse(verify(c, otherKey, signedBy(kp), null)) // key A signed but claims to be B: signature does not verify
        assertTrue(verify(c, otherKey, signedBy(other), null))
    }

    @Test
    fun feedItemAfterTheRotationDateOrWithACompromisedKeyIsRejected() {
        val rotated = card("KEY;ALG=ed25519;PREF=1:$otherKey", "REVKEY;REASON=rotated;DATE=\"2026-11-19T00:00:00Z\":$key")
        val sig = signedBy(kp)
        assertTrue(verify(rotated, key, sig, Instant.parse("2026-11-18T10:00:00Z")))
        assertFalse(verify(rotated, key, sig, Instant.parse("2026-11-19T00:00:00Z"))) // at the rotation instant: no longer valid
        assertFalse(verify(rotated, key, sig, null)) // unknown signing time: fail closed
        val compromised = card("KEY;ALG=ed25519:$key", "REVKEY;REASON=compromised:$key")
        assertFalse(verify(compromised, key, sig, Instant.parse("2020-01-01T00:00:00Z")))
    }

    @Test
    fun hexToBytesRejectsMalformedInput() {
        assertEquals(null, Trust.hexToBytes(""))
        assertEquals(null, Trust.hexToBytes("abc")) // odd length
        assertEquals(null, Trust.hexToBytes("zz"))
        assertEquals(null, Trust.hexToBytes("ab cd")) // inner whitespace
        assertEquals(listOf<Byte>(-85, -51), Trust.hexToBytes("ABCD")?.toList()) // uppercase
        assertEquals(listOf<Byte>(-85, -51), Trust.hexToBytes("  abcd\n")?.toList()) // surrounding whitespace
    }

    @Test
    fun parseDateHandlesOffsetsWrongWeekdaysAndGarbage() {
        val utc = Instant.parse("2026-11-18T10:00:00Z")
        assertEquals(utc, Trust.parseDate("Wed, 18 Nov 2026 10:00:00 GMT"))
        assertEquals(utc, Trust.parseDate("Wed, 18 Nov 2026 11:00:00 +0100"))
        assertEquals(utc, Trust.parseDate("Mon, 18 Nov 2026 10:00:00 GMT")) // wrong weekday is ignored
        assertEquals(utc, Trust.parseDate("18 Nov 2026 10:00:00 GMT")) // no weekday
        assertEquals(utc, Trust.parseDate("Wed, 18 Nov 2026 10:00 GMT")) // no seconds
        assertEquals(Instant.parse("2026-11-18T00:00:00Z"), Trust.parseDate("2026-11-18"))
        assertEquals(null, Trust.parseDate("garbage"))
        assertEquals(null, Trust.parseDate("Wed, 32 Nov 2026 10:00:00 GMT"))
        assertEquals(null, Trust.parseDate(null))
    }

    @Test
    fun endorsementsFromRotatedOrForeignKeysAreChecked() {
        val endorsee = "ENDORSEE-KEY"
        val sig = JdkEd25519.sign(other, Trust.endorsementMessage(endorsee))
        // The endorser rotated key B away on 2026-06-01: an endorsement dated before that still counts, one after does not.
        val endorser = card("KEY;ALG=ed25519;PREF=1:$key", "REVKEY;REASON=rotated;DATE=\"2026-06-01T00:00:00Z\":$otherKey")
        assertTrue(Trust.verifyEndorsement(endorser, DsiEndorsement(endorsee, sig, "2026-03-01", null), JdkEd25519))
        assertFalse(Trust.verifyEndorsement(endorser, DsiEndorsement(endorsee, sig, "2026-07-01", null), JdkEd25519))
        assertFalse(Trust.verifyEndorsement(endorser, DsiEndorsement(endorsee, sig, null, null), JdkEd25519))
        // A signature by a key that is not among the endorser's keys never counts.
        val stranger = card("KEY;ALG=ed25519;PREF=1:$key")
        assertFalse(Trust.verifyEndorsement(stranger, DsiEndorsement(endorsee, sig, "2026-03-01", null), JdkEd25519))
    }

    @Test
    fun parseDateHandlesNamedZonesAndOffsetsAcrossFormats() {
        assertEquals(Instant.parse("2026-11-18T15:00:00Z"), Trust.parseDate("Wed, 18 Nov 2026 10:00:00 EST"))
        assertEquals(Instant.parse("2026-11-18T09:00:00Z"), Trust.parseDate("Wed, 18 Nov 2026 10:00:00 +0100"))
        assertEquals(Instant.parse("2026-11-18T10:00:00Z"), Trust.parseDate("2026-11-18T11:00:00+01:00"))
        assertEquals(Instant.parse("2026-11-05T10:00:00Z"), Trust.parseDate("Thu, 5 Nov 2026 10:00:00 GMT"))
    }

    @Test
    fun rotatedKeyBoundaryIsExclusiveAndDateOnlyDatesStartAtMidnightUtc() {
        val exact = card("KEY;ALG=ed25519;PREF=1:$otherKey", "REVKEY;REASON=rotated;DATE=\"2026-02-21T00:00:00Z\":$key")
        assertEquals(KeyUse.INVALID, Trust.keyUse(exact, key, Instant.parse("2026-02-21T00:00:00Z")))
        assertEquals(KeyUse.VALID, Trust.keyUse(exact, key, Instant.parse("2026-02-20T23:59:59Z")))
        val dateOnly = card("KEY;ALG=ed25519;PREF=1:$otherKey", "REVKEY;REASON=rotated;DATE=2026-02-21:$key")
        assertEquals(KeyUse.INVALID, Trust.keyUse(dateOnly, key, Trust.parseDate("2026-02-21")))
        assertEquals(KeyUse.VALID, Trust.keyUse(dateOnly, key, Trust.parseDate("2026-02-20")))
    }
}

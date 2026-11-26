package app.dsi_app.core.dsi

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Ed25519 provider. The JVM tests use the JDK; Android supplies a BouncyCastle implementation. */
interface Ed25519 {
    /** [publicKeyB64] is the base64 `KEY` value (SubjectPublicKeyInfo DER, or a raw 32-byte key). */
    fun verify(publicKeyB64: String, message: ByteArray, signature: ByteArray): Boolean
}

enum class KeyUse { VALID, VALID_WITH_WARNING, INVALID }

enum class KeyBadge { CURRENT, ROTATED, DEPRECATED, COMPROMISED, UNKNOWN }

object Trust {
    /**
     * Whether [keyB64] of [card] may count for something signed at [signedAt] (null = unknown date).
     * compromised: never; rotated: only before DATE (no DATE = immediate); deprecated: valid, with warning.
     */
    fun keyUse(card: DsiCard, keyB64: String, signedAt: Instant?): KeyUse {
        if (!card.knowsKey(keyB64)) return KeyUse.INVALID
        val rev = card.revokedKeys.firstOrNull { it.keyB64 == keyB64 } ?: return KeyUse.VALID
        return when (rev.reason) {
            "deprecated" -> KeyUse.VALID_WITH_WARNING
            "rotated" -> {
                val d = parseDate(rev.date)
                if (d == null || signedAt == null || !signedAt.isBefore(d)) KeyUse.INVALID else KeyUse.VALID
            }
            else -> KeyUse.INVALID // compromised and anything unknown: fail closed
        }
    }

    fun badge(card: DsiCard, keyB64: String): KeyBadge {
        val rev = card.revokedKeys.firstOrNull { it.keyB64 == keyB64 }
        return when {
            rev != null -> when (rev.reason) {
                "rotated" -> KeyBadge.ROTATED
                "deprecated" -> KeyBadge.DEPRECATED
                else -> KeyBadge.COMPROMISED
            }
            card.keys.any { it.b64 == keyB64 } -> KeyBadge.CURRENT
            else -> KeyBadge.UNKNOWN
        }
    }

    /** `endorse:<ENDORSEE_KEY_B64>` signed by the endorser; DATE and CONFIDENCE are not covered. */
    fun endorsementMessage(endorseeKeyB64: String): ByteArray = "endorse:$endorseeKeyB64".toByteArray(Charsets.UTF_8)

    /**
     * Valid when the signature verifies with one of the endorser's usable keys. The spec does not name the
     * endorser key, so the PREF=1 key is tried first and then every other non-compromised key.
     */
    fun verifyEndorsement(endorser: DsiCard, e: DsiEndorsement, crypto: Ed25519): Boolean {
        val sig = hexToBytes(e.sigHex) ?: return false
        val msg = endorsementMessage(e.endorseeKeyB64)
        val revoked = endorser.revokedKeys.map { it.keyB64 }.toSet()
        val preferred = endorser.keys.filter { it.pref && it.b64 !in revoked }.map { it.b64 }
        val candidates = (preferred + endorser.keys.map { it.b64 } + revoked).distinct()
        return candidates.any { k ->
            keyUse(endorser, k, parseDate(e.date)) != KeyUse.INVALID &&
                runCatching { crypto.verify(k, msg, sig) }.getOrDefault(false)
        }
    }

    /** Signed text of an RSS item: `pubDate\ntitle\ndescription_plain` (UTF-8). */
    fun feedItemMessage(pubDateRaw: String, title: String, descriptionPlain: String): ByteArray =
        "$pubDateRaw\n$title\n$descriptionPlain".toByteArray(Charsets.UTF_8)

    fun verifyFeedItem(
        card: DsiCard, keyId: String, pubDateRaw: String, title: String, descriptionPlain: String,
        signatureHex: String, signedAt: Instant?, crypto: Ed25519,
    ): Boolean {
        if (keyUse(card, keyId, signedAt) == KeyUse.INVALID) return false
        val sig = hexToBytes(signatureHex) ?: return false
        return runCatching { crypto.verify(keyId, feedItemMessage(pubDateRaw, title, descriptionPlain), sig) }
            .getOrDefault(false)
    }

    fun hexToBytes(hex: String): ByteArray? {
        val h = hex.trim()
        if (h.isEmpty() || h.length % 2 != 0) return null
        val out = ByteArray(h.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(h[2 * i], 16)
            val lo = Character.digit(h[2 * i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun bytesToHex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** RSS dates (`Wed, 18 Nov 2026 10:00:00 GMT` or `+0100`). The weekday is ignored: feeds often get it wrong. */
    private fun parseRfc822(s: String): Instant? {
        val body = s.trim().replace(Regex("^[A-Za-z]{3,9},\\s*"), "").replace(Regex("\\s+"), " ")
        for (pattern in listOf("d MMM uuuu HH:mm:ss z", "d MMM uuuu HH:mm:ss Z", "d MMM uuuu HH:mm z", "d MMM uuuu HH:mm Z")) {
            runCatching {
                return java.time.ZonedDateTime.parse(body, java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.ENGLISH)).toInstant()
            }
        }
        return null
    }

    fun parseDate(s: String?): Instant? {
        if (s.isNullOrBlank()) return null
        return runCatching { Instant.parse(s) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: parseRfc822(s)
            ?: runCatching { LocalDate.parse(s.take(10)).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
    }
}

/** Result of comparing two versions of a subscribed card. */
data class CardDiff(
    val addedKeys: List<String>,
    val removedKeys: List<String>,
    val newlyRevoked: List<String>,
    val addedFeeds: List<String>,
    val removedFeeds: List<String>,
    val nameChanged: Boolean,
    val sourceChanged: Boolean,
) {
    val keysChanged: Boolean get() = addedKeys.isNotEmpty() || removedKeys.isNotEmpty() || newlyRevoked.isNotEmpty()
    val isEmpty: Boolean
        get() = !keysChanged && addedFeeds.isEmpty() && removedFeeds.isEmpty() && !nameChanged && !sourceChanged

    companion object {
        fun between(old: DsiCard, new: DsiCard): CardDiff {
            val ok = old.keys.map { it.b64 }.toSet()
            val nk = new.keys.map { it.b64 }.toSet()
            val orv = old.revokedKeys.map { it.keyB64 }.toSet()
            val nrv = new.revokedKeys.map { it.keyB64 }.toSet()
            val of = old.feeds.map { it.url }.toSet()
            val nf = new.feeds.map { it.url }.toSet()
            return CardDiff(
                addedKeys = (nk - ok).toList(),
                removedKeys = (ok - nk).toList(),
                newlyRevoked = (nrv - orv).toList(),
                addedFeeds = (nf - of).toList(),
                removedFeeds = (of - nf).toList(),
                nameChanged = old.fn != new.fn,
                sourceChanged = old.source?.let(UrlNormalizer::normalize) != new.source?.let(UrlNormalizer::normalize),
            )
        }
    }
}

enum class IdentityResult { MATCH, MISMATCH, MISSING_SOURCE }

object Identity {
    /** The fetched card must declare the URL it was fetched from (after normalization). */
    fun check(requestedUrl: String, card: DsiCard): IdentityResult {
        val s = card.source ?: return IdentityResult.MISSING_SOURCE
        return if (UrlNormalizer.sameIdentity(requestedUrl, s)) IdentityResult.MATCH else IdentityResult.MISMATCH
    }
}

data class ValidationIssue(val severity: Severity, val message: String) {
    enum class Severity { ERROR, WARNING }
}

object DsiValidator {
    private val httpUrl = Regex("^https?://[^\\s/]+", RegexOption.IGNORE_CASE)

    fun validate(card: DsiCard): List<ValidationIssue> {
        val out = ArrayList<ValidationIssue>()
        fun err(m: String) = out.add(ValidationIssue(ValidationIssue.Severity.ERROR, m))
        fun warn(m: String) = out.add(ValidationIssue(ValidationIssue.Severity.WARNING, m))
        if (card.version != "4.0") err("VERSION must be 4.0")
        if (card.fn.isBlank()) err("FN is required")
        val src = card.source
        if (src == null) err("SOURCE is required") else if (!httpUrl.containsMatchIn(src)) err("SOURCE must be an http(s) URL")
        else if (!UrlNormalizer.isHttps(src)) warn("SOURCE should use HTTPS")
        if (card.vcard.all("SOURCE").size > 1) warn("More than one SOURCE")
        for (k in card.keys) {
            if (k.alg != "ed25519") warn("Unsupported key algorithm ${k.alg}")
            if (DsiCard.decodeB64(k.b64) == null) err("KEY is not valid base64")
            else if (k.alg == "ed25519" && Ed25519Keys.rawFromB64(k.b64) == null) err("KEY is not a 32-byte Ed25519 public key")
        }
        if (card.keys.count { it.pref } > 1) warn("More than one KEY has PREF=1")
        for (r in card.revokedKeys) {
            if (r.reason !in setOf("compromised", "rotated", "deprecated")) warn("Unknown REVKEY reason ${r.reason}")
            if (Ed25519Keys.rawFromB64(r.keyB64) == null) err("REVKEY is not a 32-byte Ed25519 public key")
            if (card.keys.any { it.b64 == r.keyB64 }) warn("A KEY is also listed in REVKEY")
        }
        for (f in card.feeds) if (!httpUrl.containsMatchIn(f.url)) err("X-FEED must be an http(s) URL: ${f.url}")
        if (card.vcard.all("X-DSI-VERSION").size > 1) err("X-DSI-VERSION may appear only once")
        return out
    }
}

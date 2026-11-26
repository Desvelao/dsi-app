package app.dsi_app.core.dsi

/** What a refreshed card body means for the stored card (pure: no I/O, so the trust rules are testable). */
sealed interface RefreshDecision {
    /** The body is not a vCard. */
    data object Invalid : RefreshDecision

    /** The card no longer claims this SOURCE, or an HTTPS-verified source is now served over HTTP ([downgrade]). Keep the old file. */
    data class Mismatch(val downgrade: Boolean) : RefreshDecision

    /** Same card as the one stored (byte-equal, or equal once serialised). */
    data object Unchanged : RefreshDecision

    /** Replace the stored card; [keysChanged] raises the key-change warning. */
    data class Update(val card: DsiCard, val keysChanged: Boolean) : RefreshDecision
}

object CardRefresh {
    /**
     * @param url the stored SOURCE the body was fetched from
     * @param previouslyVerified the card was earlier confirmed over HTTPS
     * @param oldText the stored card text, or null when the file is gone
     */
    fun decide(url: String, previouslyVerified: Boolean, body: String, oldText: String?): RefreshDecision {
        val card = runCatching { DsiCard.parse(body) }.getOrNull() ?: return RefreshDecision.Invalid
        if (Identity.check(url, card) != IdentityResult.MATCH) return RefreshDecision.Mismatch(downgrade = false)
        // A card seen over HTTPS must not be served over HTTP afterwards.
        if (!UrlNormalizer.isHttps(url) && previouslyVerified) return RefreshDecision.Mismatch(downgrade = true)
        val old = oldText?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
        val diff = old?.let { CardDiff.between(it, card) }
        if (oldText == body || (diff?.isEmpty == true && old != null && old.vcard.serialize() == card.vcard.serialize())) return RefreshDecision.Unchanged
        return RefreshDecision.Update(card, diff?.keysChanged == true)
    }
}

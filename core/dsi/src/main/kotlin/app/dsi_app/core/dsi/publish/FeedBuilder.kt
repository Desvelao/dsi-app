package app.dsi_app.core.dsi.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Trust
import app.dsi_app.core.dsi.rss.HtmlText
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Signs on the device. [keyId] is the exact base64 `KEY` value of the card. */
interface FeedSigner {
    val keyId: String
    fun signHex(message: ByteArray): String
}

data class SiteInfo(val title: String, val description: String, val link: String, val language: String? = null)

/** A post ready for the feed. [bodyHtml] is already rendered; the signed plain text is derived from it. */
data class BuildPost(
    val id: String,
    val title: String,
    val dateIso: String,
    val bodyHtml: String,
    val link: String? = null,
    val imageUrl: String? = null,
    val signatureHex: String? = null,
    val keyId: String? = null,
)

/**
 * Builds `feeds.rss` (RSS 2.0) the way dsi-cli does for the host: each item carries
 * `<signature alg="ed25519" key-id="KEY_ID">hex</signature>` over `pubDate\ntitle\ndescription_plain`.
 * Pure Kotlin so the same code runs on the phone and in the JVM tests, where [FeedParser] and [FeedVerifier] check it.
 */
object FeedBuilder {
    private val rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME

    /** `2026-11-18T10:00:00Z` -> `Wed, 18 Nov 2026 10:00:00 GMT`; deterministic, so a rebuild reproduces the signed string. */
    fun pubDate(dateIso: String): String = rfc1123.format(ZonedDateTime.ofInstant(Instant.parse(dateIso), ZoneOffset.UTC))

    fun payload(p: BuildPost): ByteArray = Trust.feedItemMessage(pubDate(p.dateIso), xmlSafe(p.title).trim(), xmlSafe(HtmlText.plain(p.bodyHtml)))

    fun sign(p: BuildPost, signer: FeedSigner): BuildPost = p.copy(signatureHex = signer.signHex(payload(p)), keyId = signer.keyId)

    /** True when the stored signature still matches the post's current content and a key of [card]. */
    fun hasValidSignature(p: BuildPost, card: DsiCard, crypto: Ed25519): Boolean {
        val hex = p.signatureHex ?: return false
        val key = p.keyId ?: return false
        return Trust.verifyFeedItem(card, key, pubDate(p.dateIso), xmlSafe(p.title).trim(), xmlSafe(HtmlText.plain(p.bodyHtml)), hex, Instant.parse(p.dateIso), crypto)
    }

    fun build(site: SiteInfo, posts: List<BuildPost>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rss version=\"2.0\"><channel>\n")
        append("<title>").append(esc(site.title)).append("</title>\n")
        append("<link>").append(esc(site.link)).append("</link>\n")
        append("<description>").append(esc(site.description)).append("</description>\n")
        site.language?.let { append("<language>").append(esc(it)).append("</language>\n") }
        for (p in posts.sortedByDescending { Instant.parse(it.dateIso) }) {
            append("<item>\n<title>").append(esc(p.title.trim())).append("</title>\n")
            p.link?.let { append("<link>").append(esc(it)).append("</link>\n") }
            append("<guid isPermaLink=\"false\">").append(esc(p.id)).append("</guid>\n")
            append("<pubDate>").append(pubDate(p.dateIso)).append("</pubDate>\n")
            append("<description>").append(cdata(p.bodyHtml)).append("</description>\n")
            p.imageUrl?.let { append("<enclosure url=\"").append(esc(it)).append("\" type=\"").append(DesiredFile.mimeOf(it)).append("\" length=\"0\"/>\n") }
            if (p.signatureHex != null && p.keyId != null) {
                append("<signature alg=\"ed25519\" key-id=\"").append(esc(p.keyId)).append("\">").append(p.signatureHex).append("</signature>\n")
            }
            append("</item>\n")
        }
        append("</channel></rss>\n")
    }

    private val illegalXml = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\uFFFE\\uFFFF]")

    /** Drops characters XML 1.0 forbids (control codes pasted from other apps); the signed text goes through this too, so verification still matches. */
    fun xmlSafe(s: String) = illegalXml.replace(s, "")

    private fun esc(s: String) = xmlSafe(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** CDATA cannot contain `]]>`; split it across two sections. */
    private fun cdata(s: String) = "<![CDATA[" + xmlSafe(s).replace("]]>", "]]]]><![CDATA[>") + "]]>"
}

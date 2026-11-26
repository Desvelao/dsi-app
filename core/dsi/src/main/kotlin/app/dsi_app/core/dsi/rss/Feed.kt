package app.dsi_app.core.dsi.rss

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.KeyUse
import app.dsi_app.core.dsi.Trust

enum class FeedFormat { RSS, ATOM }

/** `<signature alg="ed25519" key-id="KEY_ID">hex</signature>` of an RSS item. */
data class ItemSignature(val alg: String, val keyId: String, val hex: String)

data class FeedItem(
    val guid: String,
    /** Exactly as written in the feed; the signature covers this string, not a reformatted date. */
    val pubDateRaw: String,
    val title: String,
    val descriptionPlain: String,
    val link: String?,
    val image: String?,
    val signature: ItemSignature?,
    /** Sanitised HTML for display only (see [HtmlText.sanitize]); NOT covered by the signature, which signs [descriptionPlain]. */
    val contentHtml: String? = null,
)

data class ParsedFeed(val format: FeedFormat, val title: String, val items: List<FeedItem>)

enum class SigStatus { SIGNED, UNSIGNED, INVALID, REVOKED_KEY }

object FeedParser {
    fun parse(xml: String): ParsedFeed {
        val root = MiniXml.parse(xml)
        return when (root.name) {
            "rss" -> rss(root)
            "feed" -> atom(root)
            else -> throw XmlParseException("Not an RSS or Atom feed (root <${root.name}>)")
        }
    }

    private fun rss(root: XmlNode): ParsedFeed {
        val ch = root.child("channel") ?: throw XmlParseException("RSS without <channel>")
        val items = ch.all("item").map { n ->
            val title = n.childText("title").orEmpty().trim()
            val pub = n.childText("pubDate").orEmpty().trim()
            val desc = HtmlText.plain(n.childText("description").orEmpty())
            val link = n.childText("link")?.trim()?.ifEmpty { null }
            val sig = n.child("signature")?.let {
                ItemSignature(it.attrs["alg"].orEmpty().lowercase(), it.attrs["key-id"].orEmpty(), it.text.trim())
            }
            val image = n.all("enclosure").firstOrNull { it.attrs["type"]?.startsWith("image/") == true }?.attrs?.get("url")
                ?: n.all("content").firstOrNull { it.attrs["url"] != null }?.attrs?.get("url")
            val rich = HtmlText.sanitize(n.childText("encoded")?.takeIf { it.isNotBlank() } ?: n.childText("description").orEmpty())
            FeedItem(n.childText("guid")?.trim()?.ifEmpty { null } ?: link ?: "$pub|$title", pub, title, desc, link, image, sig, rich)
        }
        return ParsedFeed(FeedFormat.RSS, ch.childText("title").orEmpty().trim(), items)
    }

    /** Atom is read-only here: DSI signatures exist for RSS 2.0 only, so Atom items are never signed. */
    private fun atom(root: XmlNode): ParsedFeed {
        val items = root.all("entry").map { n ->
            val link = n.all("link").firstOrNull { it.attrs["rel"] == null || it.attrs["rel"] == "alternate" }?.attrs?.get("href")
            val pub = (n.childText("published") ?: n.childText("updated")).orEmpty().trim()
            val body = n.childText("summary") ?: n.childText("content").orEmpty()
            val rich = HtmlText.sanitize(n.childText("content")?.takeIf { it.isNotBlank() } ?: body)
            val title = n.childText("title").orEmpty().trim()
            FeedItem(n.childText("id")?.trim()?.ifEmpty { null } ?: link ?: "$pub|$title", pub, title, HtmlText.plain(body), link, null, null, rich)
        }
        return ParsedFeed(FeedFormat.ATOM, root.childText("title").orEmpty().trim(), items)
    }
}

sealed interface HtmlPart {
    data class Html(val html: String) : HtmlPart
    data class Image(val url: String, val alt: String) : HtmlPart
}

/** Reduces an HTML `description` to the plain text that gets signed. */
object HtmlText {
    fun plain(html: String): String {
        val noTags = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>|</h[1-6]>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        return MiniXml.decodeEntities(noTags).replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private const val MAX_HTML = 100_000
    private val ALLOWED = setOf(
        "p", "br", "b", "strong", "i", "em", "u", "a", "h1", "h2", "h3", "h4", "h5", "h6",
        "ul", "ol", "li", "blockquote", "pre", "code", "div", "img",
    )
    private val TAG = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>")
    private val HREF = attr("href")
    private val SRC = attr("src")
    private val ALT = attr("alt")
    private val IMG = Regex("<img src=\"([^\"]*)\"(?: alt=\"([^\"]*)\")?>")

    private fun attr(name: String) = Regex("(?is)\\b$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
    private fun Regex.value(s: String) = find(s)?.let { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }
    private fun isWeb(url: String, schemes: List<String>) = MiniXml.decodeEntities(url).trim().lowercase().let { u -> schemes.any { u.startsWith(it) } }

    /** Splits sanitised HTML into text runs and the images between them, so images can be drawn as their own blocks. */
    fun parts(html: String): List<HtmlPart> {
        val out = ArrayList<HtmlPart>()
        var last = 0
        for (m in IMG.findAll(html)) {
            html.substring(last, m.range.first).takeIf { it.isNotBlank() }?.let { out.add(HtmlPart.Html(it)) }
            out.add(HtmlPart.Image(MiniXml.decodeEntities(m.groupValues[1]).trim(), MiniXml.decodeEntities(m.groupValues[2])))
            last = m.range.last + 1
        }
        html.substring(last).takeIf { it.isNotBlank() }?.let { out.add(HtmlPart.Html(it)) }
        return out
    }

    /**
     * Display-only HTML: a small tag whitelist, no attributes except an http(s) `href`, no scripts, styles, frames or
     * images. Returns null when nothing is left. Escaped markup (`&lt;p&gt;`) is unescaped once first.
     */
    fun sanitize(raw: String): String? {
        var html = raw.take(MAX_HTML * 2)
        if (!html.contains('<')) html = MiniXml.decodeEntities(html)
        html = html.replace(Regex("(?is)<!--.*?-->"), "")
            .replace(Regex("(?is)<(script|style|iframe|object|embed|svg|head)\\b[^>]*>.*?</\\1\\s*>"), "")
        val out = StringBuilder()
        var last = 0
        for (m in TAG.findAll(html)) {
            out.append(html, last, m.range.first)
            last = m.range.last + 1
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2].lowercase()
            if (name !in ALLOWED) continue
            when {
                name == "img" -> {
                    val src = SRC.value(m.groupValues[3])
                    // https only: a post must not make the app fetch over cleartext.
                    if (!closing && src != null && isWeb(src, listOf("https://"))) {
                        out.append("<img src=\"").append(src.trim().replace("\"", "&quot;")).append('"')
                        ALT.value(m.groupValues[3])?.let { out.append(" alt=\"").append(it.replace("\"", "&quot;")).append('"') }
                        out.append('>')
                    }
                }
                closing -> if (name != "br") out.append("</").append(name).append('>')
                name == "a" -> {
                    val href = HREF.value(m.groupValues[3])
                    val ok = href != null && isWeb(href, listOf("http://", "https://"))
                    if (ok) out.append("<a href=\"").append(href!!.trim().replace("\"", "&quot;")).append("\">") else out.append("<a>")
                }
                else -> out.append('<').append(name).append('>')
            }
        }
        out.append(html, last, html.length)
        val result = out.toString().take(MAX_HTML).trim()
        return result.ifBlank { null }
    }
}

object FeedVerifier {
    /** Verdict for one item against the card that owns the feed (null when the card is unknown). */
    fun status(card: DsiCard?, item: FeedItem, crypto: Ed25519): SigStatus {
        val sig = item.signature ?: return SigStatus.UNSIGNED
        if (card == null || sig.alg != "ed25519") return SigStatus.INVALID
        val signedAt = Trust.parseDate(item.pubDateRaw)
        return when (Trust.keyUse(card, sig.keyId, signedAt)) {
            KeyUse.INVALID ->
                if (card.revokedKeys.any { it.keyB64 == sig.keyId }) SigStatus.REVOKED_KEY else SigStatus.INVALID
            else ->
                if (Trust.verifyFeedItem(card, sig.keyId, item.pubDateRaw, item.title, item.descriptionPlain, sig.hex, signedAt, crypto)) SigStatus.SIGNED
                else SigStatus.INVALID
        }
    }
}

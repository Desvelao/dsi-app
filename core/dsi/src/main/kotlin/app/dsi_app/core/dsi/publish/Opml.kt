package app.dsi_app.core.dsi.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.rss.MiniXml
import app.dsi_app.core.dsi.rss.XmlNode

/** One followed feed: the contact's name, the feed URL and the `X-FEED` language and tags. */
data class Outline(val text: String, val xmlUrl: String, val htmlUrl: String? = null, val language: String? = null, val tags: List<String> = emptyList())

/** `following.opml`: the feeds the user follows, as OPML 2.0 so any RSS reader can import it. */
object Opml {
    fun outlinesOf(cards: List<DsiCard>): List<Outline> =
        cards.flatMap { c -> c.feeds.map { Outline(c.fn.ifBlank { c.source.orEmpty() }, it.url, c.source, it.language, it.tags) } }

    fun build(title: String, outlines: List<Outline>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>").append(esc(title)).append("</title></head>\n<body>\n")
        for (o in outlines) {
            append("<outline type=\"rss\" text=\"").append(esc(o.text)).append("\" title=\"").append(esc(o.text)).append("\" xmlUrl=\"").append(esc(o.xmlUrl)).append('"')
            o.htmlUrl?.let { append(" htmlUrl=\"").append(esc(it)).append('"') }
            o.language?.takeIf { it.isNotBlank() }?.let { append(" language=\"").append(esc(it)).append('"') }
            if (o.tags.isNotEmpty()) append(" category=\"").append(esc(o.tags.joinToString(","))).append('"')
            append("/>\n")
        }
        append("</body>\n</opml>\n")
    }

    /** Reads feeds at any depth; a folder outline's name becomes a tag, and `xmlUrl` is matched case-insensitively. */
    fun parse(xml: String): List<Outline> {
        val root = MiniXml.parse(xml)
        val body = root.child("body") ?: return emptyList()
        val out = mutableListOf<Outline>()
        fun attr(n: XmlNode, name: String) = n.attrs.entries.firstOrNull { it.key.equals(name, true) }?.value
        fun walk(nodes: List<XmlNode>, folders: List<String>) {
            for (n in nodes) {
                if (n.name != "outline") continue
                val url = attr(n, "xmlUrl")
                if (url != null) {
                    val tags = (attr(n, "category")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty() + folders).distinct()
                    out += Outline(attr(n, "text") ?: attr(n, "title").orEmpty(), url, attr(n, "htmlUrl"), attr(n, "language"), tags)
                } else {
                    val name = (attr(n, "text") ?: attr(n, "title"))?.trim().orEmpty()
                    walk(n.children, if (name.isEmpty()) folders else folders + name)
                }
            }
        }
        walk(body.children, emptyList())
        return out
    }

    private fun esc(s: String) = FeedBuilder.xmlSafe(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

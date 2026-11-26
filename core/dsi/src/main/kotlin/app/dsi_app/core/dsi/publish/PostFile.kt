package app.dsi_app.core.dsi.publish

import app.dsi_app.core.dsi.UrlNormalizer

/** Where a post is in its life: written locally, pushed to the provider, or live after the build. */
enum class PostState { DRAFT, PUSHED, PUBLISHED }

/** Content of a post as the template repository stores it. */
data class PostContent(
    val title: String,
    /** ISO-8601 instant, e.g. `2026-11-18T10:00:00Z`. */
    val dateIso: String,
    val body: String,
    val image: String? = null,
    val useHtml: Boolean = false,
    /** Local-only: the on-device Ed25519 signature of the published item and the key that made it. */
    val signature: String? = null,
    val keyId: String? = null,
    /** Local-only: a draft is never published. */
    val draft: Boolean = false,
)

/**
 * The Markdown file the app writes into `feeds/` of a dsi-publish-template-github-pages repository
 * (PLAN.md, "Post file the app writes"): YAML front matter followed by the body.
 */
object PostFile {
    /** The template substitutes this itself when it builds the feed. */
    const val LINK_TEMPLATE = "{{ gh_repo_source_base_url }}/{{ file_path }}"

    /** `feeds/2026/11/18-hello-dsi.md` */
    fun path(dateIso: String, title: String): String {
        val d = dateIso.take(10)
        require(Regex("\\d{4}-\\d{2}-\\d{2}").matches(d)) { "Bad date: $dateIso" }
        return "feeds/${d.substring(0, 4)}/${d.substring(5, 7)}/${d.substring(8, 10)}-${slug(title)}.md"
    }

    fun slug(title: String): String =
        if (title.none { it.isLetterOrDigit() }) "post" else UrlNormalizer.nameSlug(title).take(50).trim('-').ifEmpty { "post" }

    /** Stable post id: the file name without folders and extension, with the year-month, e.g. `2026-11-18-hello`. */
    fun id(dateIso: String, title: String) = "${dateIso.take(10)}-${slug(title)}"

    /** `posts/2026/11/18-hello-dsi-ab12cd.md`: where the account folder keeps the post (unique through [shortId]). */
    fun localPath(dateIso: String, title: String, shortId: String): String {
        val d = dateIso.take(10)
        require(Regex("\\d{4}-\\d{2}-\\d{2}").matches(d)) { "Bad date: $dateIso" }
        return "posts/${d.substring(0, 4)}/${d.substring(5, 7)}/${d.substring(8, 10)}-${slug(title)}-$shortId.md"
    }

    /** `2026-11-18T10:00:00Z` for an epoch-millis instant (no fraction). */
    fun isoOf(ms: Long): String = java.time.Instant.ofEpochMilli(ms).toString().substringBefore('.').removeSuffix("Z") + "Z"

    /** Post date for an imported feed item: its `pubDate`, or [nowMillis] when that cannot be parsed. */
    fun dateFromFeed(pubDateRaw: String, nowMillis: Long): String =
        app.dsi_app.core.dsi.Trust.parseDate(pubDateRaw)?.let { isoOf(it.toEpochMilli()) } ?: isoOf(nowMillis)

    /** The short id used in a post's file name for a feed item guid: the guid itself when it is already short and simple. */
    fun shortIdOf(guid: String): String =
        if (Regex("[a-z0-9]{3,12}").matches(guid)) guid else Integer.toHexString(guid.hashCode()).takeLast(6)

    /** Files a sync tool (Syncthing, Nextcloud) kept as the losing copy of a conflict. */
    fun isSyncConflict(path: String): Boolean = Regex("sync-conflict|conflicted copy", RegexOption.IGNORE_CASE).containsMatchIn(path)

    /**
     * Renders the file. With [local] the on-device fields (`signature`, `key_id`, `draft`) are included for the account folder;
     * a copy sent to a host never carries them.
     */
    fun render(c: PostContent, local: Boolean = false): String = buildString {
        append("---\n")
        append("id: ").append(id(c.dateIso, c.title)).append('\n')
        append("title: ").append(yaml(c.title)).append('\n')
        append("date: ").append(c.dateIso).append('\n')
        append("link: ").append(LINK_TEMPLATE).append('\n')
        c.image?.takeIf { it.isNotBlank() }?.let { append("image: ").append(yaml(it)).append('\n') }
        append("use_html_content: ").append(c.useHtml).append('\n')
        if (local) {
            c.signature?.let { append("signature: ").append(it).append('\n') }
            c.keyId?.let { append("key_id: ").append(yaml(it)).append('\n') }
            if (c.draft) append("draft: true\n")
        }
        append("---\n")
        append(c.body.trimEnd()).append('\n')
    }

    /** Reads a file written by [render] (or by hand): null when there is no front matter. */
    fun parse(text: String): PostContent? {
        val t = text.replace("\r\n", "\n")
        if (!t.startsWith("---\n")) return null
        val end = t.indexOf("\n---\n", 3).let { if (it < 0 && t.endsWith("\n---")) t.length - 4 else it }
        if (end < 0) return null
        val front = t.substring(4, end).lines().mapNotNull { l ->
            val i = l.indexOf(':')
            if (i <= 0) null else l.substring(0, i).trim() to unyaml(l.substring(i + 1).trim())
        }.toMap()
        val body = t.substring(minOf(t.length, end + 5)).trim()
        // A missing or unreadable date would make path(), localPath() and the feed build throw later: treat the file as unreadable.
        val dateIso = app.dsi_app.core.dsi.Trust.parseDate(front["date"])?.let { isoOf(it.toEpochMilli()) } ?: return null
        return PostContent(
            title = front["title"].orEmpty(), dateIso = dateIso, body = body,
            image = front["image"]?.ifBlank { null }, useHtml = front["use_html_content"] == "true",
            signature = front["signature"]?.ifBlank { null }, keyId = front["key_id"]?.ifBlank { null }, draft = front["draft"] == "true",
        )
    }

    /** Words YAML 1.1 (Psych/Jekyll) reads as booleans or null when unquoted. */
    private val yamlWords = setOf("true", "false", "null", "yes", "no", "y", "n", "on", "off", "~")

    private fun yaml(s: String): String {
        // A leading digit covers numbers, dates, hex and underscore numbers; a leading '-', '?' or '=' can start a YAML indicator.
        val plain = s.isNotEmpty() && s.none { it in ":#{}[]&*!|>'\"%@`,\n\r\t\\" } && s.trim() == s &&
            !s[0].isDigit() && s[0] !in "-?=~." && s.lowercase() !in yamlWords
        return if (plain) s else "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
    }

    /** Single-pass decoder, so an escaped backslash followed by `n` is not read as a newline. */
    private fun unyaml(s: String): String {
        if (s.length < 2 || !s.startsWith("\"") || !s.endsWith("\"")) return s
        val inner = s.substring(1, s.length - 1)
        return buildString {
            var i = 0
            while (i < inner.length) {
                val c = inner[i]
                if (c == '\\' && i + 1 < inner.length) {
                    when (val n = inner[i + 1]) {
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(n)
                    }
                    i += 2
                } else {
                    append(c); i++
                }
            }
        }
    }
}

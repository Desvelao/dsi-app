package app.dsi_app.core.dsi

/**
 * One vCard content line. [raw] is the exact original text (with any folding) so an unmodified
 * property is written back byte for byte, which keeps unknown `X-` properties lossless.
 */
data class VProperty(
    val name: String,
    val params: List<Pair<String, String>> = emptyList(),
    val value: String,
    val group: String? = null,
    val raw: String? = null,
) {
    fun param(key: String): String? = params.firstOrNull { it.first.equals(key, ignoreCase = true) }?.second
    fun hasParam(key: String, v: String): Boolean =
        params.any { it.first.equals(key, true) && it.second.split(',').any { p -> p.equals(v, true) } }

    /** Value with vCard text escapes (`\n`, `\,`, `\;`, `\\`) resolved. */
    val text: String get() = VCardCodec.unescape(value)

    fun serialize(): String = raw ?: VCardCodec.fold(buildString {
        if (group != null) append(group).append('.')
        append(name)
        for ((k, v) in params) {
            append(';').append(k).append('=')
            append(if (v.any { it == ':' || it == ';' || it == ',' } && !v.startsWith("\"")) "\"$v\"" else v)
        }
        append(':').append(value)
    })
}

/** A vCard: the BEGIN/END envelope is implied; [properties] keep file order. */
data class VCard(val properties: List<VProperty>) {
    fun all(name: String): List<VProperty> = properties.filter { it.name.equals(name, true) }
    fun first(name: String): VProperty? = properties.firstOrNull { it.name.equals(name, true) }

    fun without(name: String): VCard = VCard(properties.filterNot { it.name.equals(name, true) })

    /** Replaces every [name] property by [replacement] (appended if none existed, before END). */
    fun with(name: String, replacement: List<VProperty>): VCard {
        val idx = properties.indexOfFirst { it.name.equals(name, true) }
        val rest = properties.filterNot { it.name.equals(name, true) }
        if (idx < 0) return VCard(rest + replacement)
        val insertAt = properties.take(idx).count { !it.name.equals(name, true) }
        return VCard(rest.take(insertAt) + replacement + rest.drop(insertAt))
    }

    fun serialize(): String = buildString {
        append("BEGIN:VCARD\r\n")
        for (p in properties) append(p.serialize()).append("\r\n")
        append("END:VCARD\r\n")
    }

    companion object {
        fun parse(text: String): VCard = VCardCodec.parse(text)
        fun parseAll(text: String): List<VCard> = VCardCodec.parseAll(text)
    }
}

class VCardParseException(message: String) : Exception(message)

object VCardCodec {
    fun unescape(s: String): String {
        if (!s.contains('\\')) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    fun escape(s: String): String = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    /** Folds at 75 octets (RFC 6350), on code point boundaries so a multi-byte character or surrogate pair is never split. */
    fun fold(line: String): String {
        if (line.length <= 75 && line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val sb = StringBuilder()
        var used = 0
        var limit = 75
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val n = Character.charCount(cp)
            val octets = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (used + octets > limit) {
                sb.append("\r\n ")
                used = 0
                limit = 74
            }
            sb.appendCodePoint(cp)
            used += octets
            i += n
        }
        return sb.toString()
    }

    /** Parses the first vCard in [text]. */
    fun parse(text: String): VCard = parseAll(text).first()

    /** Parses every vCard in [text] (a `connections.vcf` bundle holds several); throws when there is none or one is unterminated. */
    fun parseAll(text: String): List<VCard> {
        // Split into physical lines, then join folded ones while remembering the raw text.
        val physical = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val logical = ArrayList<Pair<String, String>>() // unfolded, raw
        for (line in physical) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && logical.isNotEmpty()) {
                val (u, r) = logical.removeAt(logical.lastIndex)
                logical.add((u + line.substring(1)) to (r + "\r\n" + line))
            } else if (line.isNotEmpty()) {
                logical.add(line to line)
            }
        }
        val cards = ArrayList<VCard>()
        var props: ArrayList<VProperty>? = null
        for ((line, raw) in logical) {
            when {
                props == null -> if (line.trim().equals("BEGIN:VCARD", true)) props = ArrayList()
                line.trim().equals("END:VCARD", true) -> { cards.add(VCard(props)); props = null }
                else -> props.add(parseLine(line, raw))
            }
        }
        if (props != null) throw VCardParseException("Missing END:VCARD")
        if (cards.isEmpty()) throw VCardParseException("Missing BEGIN:VCARD")
        return cards
    }

    private fun parseLine(line: String, raw: String): VProperty {
        // Find the first ':' that is not inside a quoted parameter value.
        var inQuote = false
        var colon = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ':' && !inQuote) { colon = i; break }
        }
        if (colon < 0) throw VCardParseException("Line without ':' -> $line")
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val parts = splitUnquoted(head, ';')
        var name = parts[0]
        var group: String? = null
        val dot = name.indexOf('.')
        if (dot > 0) { group = name.substring(0, dot); name = name.substring(dot + 1) }
        val params = parts.drop(1).map { p ->
            val eq = p.indexOf('=')
            if (eq < 0) "TYPE" to p else p.substring(0, eq) to p.substring(eq + 1).removeSurrounding("\"")
        }
        return VProperty(name = name.uppercase(), params = params, value = value, group = group, raw = raw)
    }

    private fun splitUnquoted(s: String, sep: Char): List<String> {
        val out = ArrayList<String>()
        var inQuote = false
        var start = 0
        for (i in s.indices) {
            val c = s[i]
            if (c == '"') inQuote = !inQuote
            else if (c == sep && !inQuote) { out.add(s.substring(start, i)); start = i + 1 }
        }
        out.add(s.substring(start))
        return out
    }
}

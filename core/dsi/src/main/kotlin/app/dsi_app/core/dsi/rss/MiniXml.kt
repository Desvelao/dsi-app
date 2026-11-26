package app.dsi_app.core.dsi.rss

/** One XML element. [text] is the concatenated character data directly inside it (CDATA included). */
class XmlNode(val name: String, val attrs: Map<String, String>, val children: List<XmlNode>, val text: String) {
    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }
    fun all(name: String): List<XmlNode> = children.filter { it.name == name }
    fun childText(name: String): String? = child(name)?.text
}

class XmlParseException(message: String) : Exception(message)

/**
 * Tiny dependency-free XML reader for RSS/Atom (pure Kotlin so it runs in JVM tests and on Android alike).
 * Namespace prefixes are dropped (`dc:creator` -> `creator`); DTDs are ignored, never fetched or expanded, so there
 * is no entity-expansion risk. Raw text is kept exactly as written, which matters for signed `pubDate` values.
 */
object MiniXml {
    private const val MAX_DEPTH = 64

    fun parse(xml: String): XmlNode {
        val p = Parser(xml)
        return p.parseDocument()
    }

    fun decodeEntities(s: String): String {
        if (!s.contains('&')) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val end = s.indexOf(';', i + 1)
                if (end in (i + 2)..(i + 10)) {
                    val e = s.substring(i + 1, end)
                    val rep = when {
                        e == "amp" -> "&"; e == "lt" -> "<"; e == "gt" -> ">"; e == "quot" -> "\""; e == "apos" -> "'"
                        e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { cp(it) }
                        e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { cp(it) }
                        else -> null
                    }
                    if (rep != null) { sb.append(rep); i = end + 1; continue }
                }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private fun cp(code: Int): String? = if (code in 1..0x10FFFF) String(Character.toChars(code)) else null

    private class Parser(val s: String) {
        var i = 0

        fun parseDocument(): XmlNode {
            skipMisc()
            if (i >= s.length || s[i] != '<') throw XmlParseException("No root element")
            val root = parseElement(0)
            return root
        }

        private fun skipMisc() {
            while (i < s.length) {
                when {
                    s[i].isWhitespace() -> i++
                    s.startsWith("<?", i) -> i = skipTo("?>")
                    s.startsWith("<!--", i) -> i = skipTo("-->")
                    s.startsWith("<!DOCTYPE", i) || s.startsWith("<!doctype", i) -> skipDoctype()
                    else -> return
                }
            }
        }

        private fun skipDoctype() {
            var depth = 0
            while (i < s.length) {
                val c = s[i++]
                if (c == '[') depth++ else if (c == ']') depth-- else if (c == '>' && depth <= 0) return
            }
        }

        private fun skipTo(end: String): Int {
            val idx = s.indexOf(end, i)
            if (idx < 0) throw XmlParseException("Unterminated $end")
            return idx + end.length
        }

        private fun parseElement(depth: Int): XmlNode {
            if (depth > MAX_DEPTH) throw XmlParseException("Too deeply nested")
            i++ // '<'
            val name = readName()
            val attrs = LinkedHashMap<String, String>()
            while (true) {
                skipWs()
                if (i >= s.length) throw XmlParseException("Unterminated tag <$name")
                if (s[i] == '/') { // self closing
                    i++; expect('>')
                    return XmlNode(local(name), attrs, emptyList(), "")
                }
                if (s[i] == '>') { i++; break }
                val an = readName()
                skipWs(); expect('='); skipWs()
                val q = s.getOrNull(i) ?: throw XmlParseException("Bad attribute")
                if (q != '"' && q != '\'') throw XmlParseException("Unquoted attribute")
                val end = s.indexOf(q, i + 1)
                if (end < 0) throw XmlParseException("Unterminated attribute")
                attrs[local(an)] = decodeEntities(s.substring(i + 1, end))
                i = end + 1
            }
            val children = ArrayList<XmlNode>()
            val text = StringBuilder()
            while (true) {
                if (i >= s.length) throw XmlParseException("Unterminated element <$name>")
                when {
                    s.startsWith("</", i) -> {
                        val end = s.indexOf('>', i)
                        if (end < 0) throw XmlParseException("Bad end tag")
                        val closing = s.substring(i + 2, end).trim()
                        if (closing != name) throw XmlParseException("Mismatched </$closing> for <$name>")
                        i = end + 1
                        return XmlNode(local(name), attrs, children, text.toString())
                    }
                    s.startsWith("<!--", i) -> i = skipTo("-->")
                    s.startsWith("<![CDATA[", i) -> {
                        val end = s.indexOf("]]>", i)
                        if (end < 0) throw XmlParseException("Unterminated CDATA")
                        text.append(s, i + 9, end); i = end + 3
                    }
                    s.startsWith("<?", i) -> i = skipTo("?>")
                    s[i] == '<' -> children.add(parseElement(depth + 1))
                    else -> {
                        val end = s.indexOf('<', i).let { if (it < 0) s.length else it }
                        text.append(decodeEntities(s.substring(i, end))); i = end
                    }
                }
            }
        }

        private fun local(n: String) = n.substringAfter(':')
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun expect(c: Char) { if (s.getOrNull(i) != c) throw XmlParseException("Expected '$c'"); i++ }
        private fun readName(): String {
            val st = i
            while (i < s.length && !s[i].isWhitespace() && s[i] != '=' && s[i] != '>' && s[i] != '/') i++
            if (i == st) throw XmlParseException("Empty name")
            return s.substring(st, i)
        }
    }
}

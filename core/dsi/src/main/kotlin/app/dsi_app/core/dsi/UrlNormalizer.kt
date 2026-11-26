package app.dsi_app.core.dsi

/**
 * SOURCE URL normalization from the DSI draft: case-insensitive scheme and host,
 * default port and trailing dot on the host removed. Path and query are kept as is.
 */
object UrlNormalizer {
    private val pattern = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#]*)([^?#]*)(\\?[^#]*)?(#.*)?$")

    fun normalize(url: String): String {
        val m = pattern.matchEntire(url.trim()) ?: return url.trim()
        val scheme = m.groupValues[1].lowercase()
        var authority = m.groupValues[2]
        val userInfo = authority.substringBeforeLast('@', "").let { if (it.isEmpty()) "" else "$it@" }
        authority = authority.substringAfterLast('@')
        var host = authority
        var port = ""
        val idx = portIndex(authority)
        if (idx >= 0) { host = authority.substring(0, idx); port = authority.substring(idx + 1) }
        host = host.lowercase().trimEnd('.')
        if ((scheme == "https" && port == "443") || (scheme == "http" && port == "80")) port = ""
        // `https://host` and `https://host/` are the same resource (RFC 3986, section 6.2.3).
        val path = m.groupValues[3].ifEmpty { if (scheme == "http" || scheme == "https") "/" else "" }
        val query = m.groupValues[4]
        return buildString {
            append(scheme).append("://").append(userInfo).append(host)
            if (port.isNotEmpty()) append(':').append(port)
            append(path).append(query)
        }
    }

    /** Index of the `:` that starts the port in `host[:port]`, or -1; an IPv6 literal's colons sit inside `[...]`. */
    private fun portIndex(authority: String): Int {
        val from = if (authority.startsWith("[")) authority.indexOf(']').let { if (it < 0) return -1 else it } else 0
        return authority.indexOf(':', from)
    }

    fun sameIdentity(requested: String, declared: String): Boolean = normalize(requested) == normalize(declared)

    fun isHttps(url: String): Boolean = normalize(url).startsWith("https://")

    /**
     * `https://alice.example.org/alice.vcf` -> `alice-example-org` (file name stem for contacts/).
     * Host only; the storage layer appends a counter when two sources share a host.
     */
    fun slug(url: String): String =
        normalize(url).substringAfter("://").substringBefore('/').let { a -> a.substring(0, portIndex(a).let { if (it < 0) a.length else it }) }
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "contact" }.take(80)

    /** File name stem for a hand-made contact: `Dani Okafor` -> `dani-okafor` (ASCII letters and digits only). */
    fun nameSlug(name: String): String =
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "contact" }.take(40)
}

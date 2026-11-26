package app.dsi_app.net

/** What went wrong in a failed fetch or sync, so the UI can say it in the user's language. */
enum class ErrorKind { UNREACHABLE, HOST_NOT_FOUND, TIMEOUT, TLS, DENIED, NOT_FOUND, SERVER, TOO_LARGE, NOT_A_CARD, OTHER }

/** Classifies the raw (English, technical) message stored with a failure. Unknown messages are [ErrorKind.OTHER]. */
fun classifyError(raw: String): ErrorKind {
    val m = raw.lowercase()
    val http = Regex("""http (\d{3})""").find(m)?.groupValues?.get(1)?.toIntOrNull()
    return when {
        http == 401 || http == 403 || "wrong user name" in m || "unauthorized" in m -> ErrorKind.DENIED
        http == 404 -> ErrorKind.NOT_FOUND
        http != null && http >= 500 -> ErrorKind.SERVER
        "unable to resolve host" in m || "unknownhost" in m -> ErrorKind.HOST_NOT_FOUND
        "timeout" in m || "timed out" in m -> ErrorKind.TIMEOUT
        "ssl" in m || "certificate" in m || "handshake" in m -> ErrorKind.TLS
        "failed to connect" in m || "connection refused" in m || "unreachable" in m || "connectexception" in m -> ErrorKind.UNREACHABLE
        "too large" in m -> ErrorKind.TOO_LARGE
        "not a valid vcard" in m || "no source" in m -> ErrorKind.NOT_A_CARD
        else -> ErrorKind.OTHER
    }
}

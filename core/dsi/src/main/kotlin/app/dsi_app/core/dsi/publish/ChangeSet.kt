package app.dsi_app.core.dsi.publish

import java.security.MessageDigest

/**
 * What the app can hand to a provider. A product built on the device is sent as its result (FEED, CONNECTIONS, FOLLOWING);
 * built by the receiver it is sent as raw inputs (SOURCES, ASSETS, SHARED_CARDS).
 */
enum class Artifact { SOURCES, FEED, ASSETS, PROFILE, CONNECTIONS, FOLLOWING, SHARED_CARDS }

/** A file the connection should hold. [path] is relative to the connection's root, e.g. `feeds.rss` or `assets/images/a.jpg`. */
class DesiredFile(val path: String, val bytes: ByteArray, val artifact: Artifact, val mime: String = mimeOf(path)) {
    val hash: String by lazy { sha256(bytes) }

    companion object {
        fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        fun mimeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "rss" -> "application/rss+xml"
            "xml" -> "text/xml"
            "opml" -> "text/x-opml"
            "vcf" -> "text/x-vcard"
            "md" -> "text/markdown"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> "application/octet-stream"
        }
    }
}

/** What the app last sent for a path: its content hash and the version token the provider returned. */
data class Sent(val hash: String, val version: String?)

/** What to do on one sync: files to write, paths to remove, and paths where the host changed under us. */
data class ChangeSet(val puts: List<DesiredFile>, val deletes: List<String>, val conflicts: List<String>) {
    val isEmpty: Boolean get() = puts.isEmpty() && deletes.isEmpty() && conflicts.isEmpty()
}

object Diff {
    /**
     * @param manifest what this app last sent, by path
     * @param remote path -> version token the provider reports now (null token: it cannot report versions)
     *
     * A file is skipped when it is unchanged and still at the version we wrote; it is a conflict when its remote version is not the
     * one we wrote (someone else changed it); otherwise it is sent. Only paths the app itself sent before are ever deleted, and only while unchanged on the host.
     */
    fun compute(desired: List<DesiredFile>, manifest: Map<String, Sent>, remote: Map<String, String?>): ChangeSet {
        val puts = ArrayList<DesiredFile>()
        val conflicts = ArrayList<String>()
        for (d in desired) {
            val rec = manifest[d.path]
            val onRemote = remote.containsKey(d.path)
            val remoteVersion = remote[d.path]
            when {
                rec == null || !onRemote -> puts.add(d)
                rec.version != null && remoteVersion != null && remoteVersion != rec.version -> conflicts.add(d.path)
                rec.hash == d.hash -> Unit
                else -> puts.add(d)
            }
        }
        val wanted = desired.map { it.path }.toSet()
        // A path we no longer want is deleted only while it is still at the version we wrote; otherwise someone edited it.
        val gone = manifest.keys.filter { it !in wanted && remote.containsKey(it) }.sorted()
        val (changed, deletes) = gone.partition { path ->
            val sent = manifest.getValue(path).version
            val now = remote[path]
            sent != null && now != null && now != sent
        }
        conflicts.addAll(changed)
        return ChangeSet(puts, deletes, conflicts)
    }
}

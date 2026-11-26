package app.dsi_app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The account's SAF folder, which is the source of truth:
 * `.dsi-account.json`, `me/me.vcf`, `contacts/<slug>.vcf`, `.history/<stem>/<timestamp>.vcf`.
 */
class AccountFolder(private val context: Context, treeUri: String) {
    private val root: DocumentFile? = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))

    /** False once the user revoked access or removed the folder: the UI then asks to pick it again. */
    fun isAccessible(): Boolean = root?.let { it.exists() && it.canRead() && it.canWrite() } == true

    fun ensureLayout() {
        for (d in listOf(CONTACTS, ME, HISTORY)) dir(d, create = true)
    }

    fun hasIdentity(): Boolean = dir(ME, false)?.findFile(ME_FILE) != null

    fun readMeta(): Pair<String, Int>? = readText(META)?.let {
        runCatching { JSONObject(it).let { j -> j.getString("name") to j.optInt("color", 0) } }.getOrNull()
    }

    /** Updates name and colour and keeps everything else in the file (the shared-contacts list). */
    fun writeMeta(name: String, colorIndex: Int) {
        val json = readText(META)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        writeText(null, META, json.put("name", name).put("color", colorIndex).toString(), "application/json")
    }

    /** Card files (`contacts/x.vcf`) the user chose to share in the published connections and following list. Default: none. */
    fun sharedContacts(): Set<String> = readText(META)?.let {
        runCatching { JSONObject(it).optJSONArray("shared")?.let { a -> (0 until a.length()).map { i -> a.getString(i) }.toSet() } }.getOrNull()
    }.orEmpty()

    fun setShared(path: String, shared: Boolean) {
        val json = readText(META)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val now = sharedContacts().toMutableSet().apply { if (shared) add(path) else remove(path) }
        writeText(null, META, json.put("shared", org.json.JSONArray(now.sorted())).toString(), "application/json")
    }

    // ---- generic nested files (posts/..., assets/images/...) ----

    private fun walk(path: String, create: Boolean): DocumentFile? {
        var cur = root ?: return null
        for (seg in path.split('/').filter { it.isNotEmpty() }) {
            cur = cur.findFile(seg) ?: if (create) (makeDir(cur, seg) ?: return null) else return null
        }
        return cur
    }

    fun fileExists(path: String): Boolean = walk(path, false)?.isFile == true

    fun readBytes(path: String): ByteArray? = walk(path, false)?.takeIf { it.isFile }?.let { f ->
        context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() }
    }

    fun writeBytes(path: String, bytes: ByteArray, mime: String) {
        val dir = walk(path.substringBeforeLast('/', ""), true) ?: error("Cannot create folder for $path")
        replaceFile(dir, path.substringAfterLast('/'), mime, bytes)
    }

    /**
     * Writes [bytes] to a sibling `<name>.tmp` first and only then swaps it in, so a crash or a provider error
     * mid-write never leaves an empty or partial file where a card (or the identity card) used to be.
     */
    private fun replaceFile(dir: DocumentFile, name: String, mime: String, bytes: ByteArray) {
        val tmpName = "$name.tmp"
        dir.findFile(tmpName)?.delete()
        // A neutral MIME type keeps providers from appending an extension to the temporary name.
        val tmp = dir.createFile("application/octet-stream", tmpName) ?: error("Cannot create $name")
        try {
            context.contentResolver.openOutputStream(tmp.uri, "wt")?.use { it.write(bytes) } ?: error("Cannot write $name")
            if (tmp.length() != bytes.size.toLong()) error("Cannot write $name")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        dir.findFile(name)?.delete()
        if (tmp.renameTo(name) && tmp.name == name) return
        // The provider cannot rename: create the final file and copy the verified bytes into it.
        val file = dir.createFile(mime, name) ?: error("Cannot create $name")
        if (file.name != name) file.renameTo(name)
        context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(bytes) } ?: error("Cannot write $name")
        dir.findFile(tmpName)?.delete()
    }

    fun deleteFile(path: String) { walk(path, false)?.takeIf { it.isFile }?.delete() }

    /** Relative paths of every file below [dir], recursively. */
    fun listTree(dir: String): List<String> {
        val out = ArrayList<String>()
        fun go(d: DocumentFile, prefix: String) {
            for (f in d.listFiles()) {
                val n = f.name ?: continue
                if (f.isDirectory) go(f, "$prefix$n/") else out.add("$prefix$n")
            }
        }
        walk(dir, false)?.takeIf { it.isDirectory }?.let { go(it, "$dir/") }
        return out
    }

    /** Relative paths (`contacts/x.vcf`, `me/me.vcf`) of every card in the folder. */
    fun listCards(): List<String> {
        val out = ArrayList<String>()
        for (d in listOf(ME, CONTACTS)) {
            dir(d, false)?.listFiles()?.filter { it.isFile && it.name?.endsWith(".vcf", true) == true }
                ?.forEach { out.add("$d/${it.name}") }
        }
        return out
    }

    fun read(path: String): String? = readText(path)

    fun write(path: String, text: String) {
        val d = path.substringBefore('/')
        writeText(d, path.substringAfter('/'), text, "text/x-vcard")
    }

    fun exists(path: String): Boolean = dir(path.substringBefore('/'), false)?.findFile(path.substringAfter('/')) != null

    fun delete(path: String) {
        dir(path.substringBefore('/'), false)?.findFile(path.substringAfter('/'))?.delete()
    }

    /** [keep] = versions to keep per card (0 keeps all); older ones are deleted. */
    fun saveHistory(path: String, timestamp: String, text: String, keep: Int = 0) {
        val stem = path.substringAfter('/').removeSuffix(".vcf")
        val h = dir(HISTORY, true) ?: return
        val sub = h.findFile(stem) ?: h.createDirectory(stem) ?: return
        sub.createFile("text/x-vcard", "$timestamp.vcf")?.let { f ->
            context.contentResolver.openOutputStream(f.uri)?.use { it.write(text.toByteArray()) }
        }
        val files = sub.listFiles().filter { it.isFile }.associateBy { it.name.orEmpty() }
        historyToDelete(files.keys.toList(), keep).forEach { files[it]?.delete() }
    }

    /** Deletes the stored versions of one card (when the card itself is deleted). */
    fun deleteHistory(path: String) {
        val stem = path.substringAfter('/').removeSuffix(".vcf")
        dir(HISTORY, false)?.findFile(stem)?.takeIf { it.isDirectory }?.delete()
    }

    /** Deletes every stored version of every card. */
    fun clearHistory() {
        dir(HISTORY, false)?.listFiles()?.forEach { it.delete() }
    }

    /** Previous versions of a card, newest first. */
    fun history(path: String): List<String> {
        val stem = path.substringAfter('/').removeSuffix(".vcf")
        val sub = dir(HISTORY, false)?.findFile(stem) ?: return emptyList()
        return sub.listFiles().filter { it.isFile }.sortedByDescending { it.name }
            .mapNotNull { f -> context.contentResolver.openInputStream(f.uri)?.use { String(it.readBytes()) } }
    }

    fun exportZip(out: OutputStream) {
        ZipOutputStream(out).use { zip -> root?.let { addTree(zip, it, "") } }
    }

    private fun addTree(zip: ZipOutputStream, dir: DocumentFile, prefix: String) {
        for (f in dir.listFiles()) {
            val name = prefix + (f.name ?: continue)
            if (f.isDirectory) addTree(zip, f, "$name/")
            else {
                zip.putNextEntry(ZipEntry(name))
                context.contentResolver.openInputStream(f.uri)?.use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun dir(name: String, create: Boolean): DocumentFile? {
        val r = root ?: return null
        return r.findFile(name)?.takeIf { it.isDirectory } ?: if (create) makeDir(r, name) else null
    }

    /**
     * Creates a folder, but never keeps a renamed one: when the provider could not see an existing folder it answers with
     * `name (1)` instead, which would silently fill the user's folder with duplicates. The stray copy is removed and the call fails.
     */
    private fun makeDir(parent: DocumentFile, name: String): DocumentFile? {
        val made = parent.createDirectory(name) ?: return null
        if (made.name == name) return made
        made.delete()
        return null
    }

    /** True when the standard folders can be found: a provider that lists nothing for an existing folder is not "empty". */
    fun layoutReadable(): Boolean = ensureLayoutOrNull() && dir(CONTACTS, false) != null && dir(ME, false) != null

    private fun ensureLayoutOrNull(): Boolean = try { ensureLayout(); true } catch (e: Exception) { false }

    private fun readText(path: String): String? {
        val parent = if (path.contains('/')) dir(path.substringBefore('/'), false) else root
        val file = parent?.findFile(path.substringAfter('/')) ?: return null
        return context.contentResolver.openInputStream(file.uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    private fun writeText(dirName: String?, name: String, text: String, mime: String) {
        val parent = (if (dirName == null) root else dir(dirName, true)) ?: error("Folder not accessible")
        replaceFile(parent, name, mime, text.toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val CONTACTS = "contacts"
        const val ME = "me"
        /** Names (timestamps, so they sort by age) to delete so only the newest [keep] stay; 0 keeps all. */
        fun historyToDelete(names: List<String>, keep: Int): List<String> =
            if (keep <= 0) emptyList() else names.sortedDescending().drop(keep)

        const val HISTORY = ".history"
        const val ME_FILE = "me.vcf"
        const val META = ".dsi-account.json"
        const val POSTS = "posts"
        /** Dedicated subdirectory for images; other asset types get their own sibling folder under `assets/`. */
        const val ASSETS_IMAGES = "assets/images"
        const val ME_PATH = "$ME/$ME_FILE"
    }
}

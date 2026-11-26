package app.dsi_app.social.publish

import android.content.Context
import android.net.Uri
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.publish.PostContent
import app.dsi_app.core.dsi.publish.PostFile
import app.dsi_app.core.dsi.publish.PostState
import app.dsi_app.data.AccountFolder
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.PostDraftEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts live as Markdown files in the account folder (`posts/YYYY/MM/DD-slug-<id>.md`, images in `assets/images/`), so whatever
 * syncs or backs up the folder covers them. The `post_draft` table is only a rebuildable index of those files.
 */
@Singleton
class PostsService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databases: DatabaseProvider,
    private val ids: IdSource,
) {
    private fun folder(a: Account) = AccountFolder(context, a.folderUri)
    private fun dao(a: Account) = databases.forAccount(a).drafts()
    private fun iso(ms: Long) = PostFile.isoOf(ms)

    /**
     * Writes the post file and its index row. [imageUri] is a picked `content://` image (copied into `assets/images/`), the local
     * asset path of an image already attached, or null. With [publish] the post leaves draft state and is queued for sync.
     */
    suspend fun save(a: Account, id: Long?, title: String, body: String, imageUri: String?, useHtml: Boolean, publish: Boolean): Long =
        withContext(Dispatchers.IO) {
            val f = folder(a)
            val old = id?.let { dao(a).byId(it) }
            val now = ids.nowMillis()
            val oldContent = old?.filePath?.let { p -> f.readBytes(p)?.let { PostFile.parse(String(it)) } }
            val shortId = old?.filePath?.substringAfterLast('-')?.removeSuffix(".md") ?: ids.next().take(6)
            val image = when {
                imageUri == null -> null
                imageUri.startsWith("content://") -> copyImage(f, Uri.parse(imageUri), shortId)
                else -> imageUri
            }
            // The first publish dates the post; later edits keep the date (and so the signed pubDate) unless the text changes.
            val date = if (publish && (oldContent == null || oldContent.draft)) iso(now) else oldContent?.dateIso?.takeIf { it.isNotBlank() } ?: iso(now)
            val unchangedSignature = oldContent != null && oldContent.title == title.trim() && oldContent.body.trim() == body.trim() && oldContent.dateIso == date
            val content = PostContent(
                title.trim(), date, body, image, useHtml,
                signature = oldContent?.signature.takeIf { unchangedSignature }, keyId = oldContent?.keyId.takeIf { unchangedSignature },
                draft = !publish && (oldContent?.draft ?: true),
            )
            val path = old?.filePath ?: PostFile.localPath(iso(now), title, shortId)
            f.writeBytes(path, PostFile.render(content, local = true).toByteArray(), "text/markdown")
            val row = (old ?: PostDraftEntity(
                providerAccountId = null, remotePath = null, remoteSha = null, title = "", dateIso = date, bodyMd = "", imageUri = null,
                imageUrl = null, useHtml = false, state = PostState.DRAFT, queued = false, lastError = null, updatedAt = now, pushedAt = 0,
            )).copy(
                filePath = path, title = content.title, dateIso = date, bodyMd = body, imageUri = image, useHtml = useHtml,
                state = PostState.DRAFT, queued = publish, lastError = null, updatedAt = now,
            )
            dao(a).upsert(row).let { if (row.id != 0L) row.id else it }
        }

    /** Every non-draft post, newest last; conflicting copies left by a sync tool are not published. */
    suspend fun published(a: Account): List<PostItem> = withContext(Dispatchers.IO) {
        val f = folder(a)
        f.listTree(AccountFolder.POSTS).filter { it.endsWith(".md") && !isConflict(it) }.mapNotNull { path ->
            val c = f.readBytes(path)?.let { PostFile.parse(String(it)) } ?: return@mapNotNull null
            if (c.draft) null else PostItem(path.substringAfterLast('-').removeSuffix(".md"), path, c)
        }.sortedBy { it.content.dateIso }
    }

    /** Files a sync tool kept as a losing copy (Syncthing, Nextcloud); the app lists them instead of dropping them silently. */
    suspend fun conflicts(a: Account): List<String> = withContext(Dispatchers.IO) { folder(a).listTree(AccountFolder.POSTS).filter(::isConflict) }

    /** Recreates the index rows from the files, e.g. after a reinstall or when another device added posts to the folder. */
    suspend fun rebuildIndex(a: Account) = withContext(Dispatchers.IO) {
        val f = folder(a)
        // A provider that cannot see the folder lists nothing, which would delete every row below: keep the index instead.
        if (!f.isAccessible() || !f.layoutReadable()) return@withContext
        val paths = f.listTree(AccountFolder.POSTS).filter { it.endsWith(".md") && !isConflict(it) }
        val now = ids.nowMillis()
        for (path in paths) {
            val c = f.readBytes(path)?.let { PostFile.parse(String(it)) } ?: continue
            val old = dao(a).byFile(path)
            val row = old ?: PostDraftEntity(
                providerAccountId = null, remotePath = null, remoteSha = null, title = c.title, dateIso = c.dateIso, bodyMd = c.body,
                imageUri = c.image, imageUrl = null, useHtml = c.useHtml, state = if (c.draft) PostState.DRAFT else PostState.PUBLISHED,
                queued = false, lastError = null, updatedAt = now, pushedAt = 0, filePath = path,
            )
            dao(a).upsert(row.copy(title = c.title, dateIso = c.dateIso, bodyMd = c.body, imageUri = c.image, useHtml = c.useHtml))
        }
        // Rows whose file is gone (deleted on another device) disappear too.
        dao(a).all().filter { it.filePath != null && it.filePath !in paths }.forEach { dao(a).delete(it.id) }
    }

    suspend fun delete(a: Account, id: Long) = withContext(Dispatchers.IO) {
        dao(a).byId(id)?.filePath?.let { folder(a).deleteFile(it) }
        dao(a).delete(id)
    }

    /** Stores a signature made on the device in the post file, so any later rebuild reuses it. */
    suspend fun saveSignature(a: Account, updates: List<SignatureUpdate>) = withContext(Dispatchers.IO) {
        val f = folder(a)
        for (u in updates) {
            val path = f.listTree(AccountFolder.POSTS).firstOrNull { it.endsWith("-${u.postId}.md") } ?: continue
            val c = f.readBytes(path)?.let { PostFile.parse(String(it)) } ?: continue
            f.writeBytes(path, PostFile.render(c.copy(signature = u.signatureHex, keyId = u.keyId), local = true).toByteArray(), "text/markdown")
        }
    }

    /**
     * Recreates posts from a published feed (lossy: the Markdown source is not in the feed, so the body comes back as plain text).
     * Signatures are kept verbatim; if one no longer matches after a rebuild the post is signed again when the key is on the device.
     * Posts already in the folder (same id) are left alone. Returns how many were added.
     */
    suspend fun restoreFromFeed(a: Account, items: List<app.dsi_app.core.dsi.rss.FeedItem>): Int = withContext(Dispatchers.IO) {
        val f = folder(a)
        val existing = f.listTree(AccountFolder.POSTS).map { it.substringAfterLast('-').removeSuffix(".md") }.toSet()
        var added = 0
        for (item in items) {
            val shortId = PostFile.shortIdOf(item.guid)
            if (shortId in existing) continue
            val date = PostFile.dateFromFeed(item.pubDateRaw, ids.nowMillis())
            val content = PostContent(
                item.title, date, item.descriptionPlain, item.image, useHtml = false,
                signature = item.signature?.hex, keyId = item.signature?.keyId, draft = false,
            )
            f.writeBytes(PostFile.localPath(date, item.title, shortId), PostFile.render(content, local = true).toByteArray(), "text/markdown")
            added++
        }
        if (added > 0) rebuildIndex(a)
        added
    }

    fun imageBytes(a: Account, path: String): ByteArray? = folder(a).readBytes(path)

    private fun copyImage(f: AccountFolder, uri: Uri, shortId: String): String {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val ext = when (mime) { "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> "jpg" }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read the image")
        val path = "${AccountFolder.ASSETS_IMAGES}/$shortId-${ids.next().take(4)}.$ext"
        f.writeBytes(path, bytes, mime)
        return path
    }

    private fun isConflict(path: String) = PostFile.isSyncConflict(path)
}

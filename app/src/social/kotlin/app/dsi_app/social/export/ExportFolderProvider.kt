package app.dsi_app.social.export

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.dsi_app.R
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.social.publish.BuildState
import app.dsi_app.social.publish.FieldKind
import app.dsi_app.social.publish.ProviderAccount
import app.dsi_app.social.publish.ProviderBlocks
import app.dsi_app.social.publish.PublishProvider
import app.dsi_app.social.publish.partialApply
import app.dsi_app.social.publish.PublishStatus
import app.dsi_app.social.publish.SetupField
import app.dsi_app.social.publish.SetupInput
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes whatever the app builds into a folder the user picked: the signed feed, assets, profile, connections and following list,
 * or the raw sources, depending on the connection's build options. There is no build, so a write is immediately "published";
 * sync the folder with any tool and serve or build it yourself.
 */
@Singleton
class ExportFolderProvider @Inject constructor(@ApplicationContext private val context: Context) : PublishProvider {
    override val id = "export-folder"
    override val kind = ProviderKind.LOCAL_FOLDER
    override val displayNameRes = R.string.provider_export
    override val setupFields =
        listOf(SetupField("folder", R.string.field_export_folder, FieldKind.FOLDER, noteRes = R.string.field_export_note)) +
            ProviderBlocks.site(baseUrl = true) + ProviderBlocks.options(kind)

    private fun root(acc: ProviderAccount): DocumentFile =
        DocumentFile.fromTreeUri(context, Uri.parse(acc.config.getValue("folder")))?.takeIf { it.canWrite() }
            ?: throw IllegalStateException("The folder is no longer accessible: connect again")

    override suspend fun setup(input: SetupInput): Result<ProviderAccount> = runCatching {
        val uri = input.values["folder"].orEmpty()
        require(uri.isNotEmpty()) { "Choose a folder" }
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(uri))
        check(tree != null && tree.canWrite()) { "The folder is not writable" }
        ProviderAccount(0, id, "Folder · ${tree.name.orEmpty()}", ProviderBlocks.config(kind, input.values, listOf("folder", "title", "description", "baseUrl")))
    }

    /** The modification time stands in for a version: enough to notice that another tool changed a file since we wrote it. */
    override suspend fun remote(acc: ProviderAccount): Map<String, String?> = withContext(Dispatchers.IO) {
        val out = HashMap<String, String?>()
        fun walk(dir: DocumentFile, prefix: String) {
            for (f in dir.listFiles()) {
                val n = f.name ?: continue
                if (n.startsWith(".")) continue
                check(out.size <= 5000) { "The folder holds too many files to compare (limit 5000)" }
                if (f.isDirectory) walk(f, "$prefix$n/") else out["$prefix$n"] = f.lastModified().toString()
            }
        }
        walk(root(acc), "")
        out
    }

    override suspend fun apply(acc: ProviderAccount, changes: ChangeSet, known: Map<String, String?>): Result<Map<String, String?>> = runCatching {
        withContext(Dispatchers.IO) {
            val r = root(acc)
            val out = HashMap<String, String?>()
            val gone = ArrayList<String>()
            partialApply(out, gone) {
                for (f in changes.puts) out[f.path] = write(r, f.path, f.bytes, f.mime).lastModified().toString()
                for (p in changes.deletes) {
                    // A missing file is already gone; a failed delete (read-only provider, revoked permission) must not be recorded as done.
                    find(r, p)?.let { check(it.delete() || !it.exists()) { "Cannot delete $p from the export folder" } }
                    gone.add(p)
                }
            }
            out
        }
    }

    /** Nothing builds: what was written is what is published. */
    override suspend fun status(acc: ProviderAccount) = PublishStatus(BuildState.SUCCESS, System.currentTimeMillis())

    override suspend fun rebuild(acc: ProviderAccount) = Result.success(Unit)

    override fun publicUrl(acc: ProviderAccount, path: String): String {
        val base = acc.config["baseUrl"]?.trimEnd('/')
        // Without a public address the links stay relative to the exported folder.
        return if (base.isNullOrBlank()) path else if (path.isEmpty()) base else "$base/$path"
    }

    private fun find(root: DocumentFile, path: String): DocumentFile? =
        path.split('/').fold<String, DocumentFile?>(root) { dir, seg -> dir?.findFile(seg) }

    private fun write(root: DocumentFile, path: String, bytes: ByteArray, mime: String): DocumentFile {
        val segs = path.split('/')
        var dir = root
        for (s in segs.dropLast(1)) dir = dir.findFile(s)?.takeIf { it.isDirectory } ?: dir.createDirectory(s) ?: error("Cannot create $s")
        val name = segs.last()
        var file = dir.findFile(name) ?: dir.createFile(mime, name) ?: error("Cannot create $name")
        // The system may append an extension for a known MIME type (following.opml became following.opml.xml): keep the exact name.
        if (file.name != name && file.renameTo(name)) file = dir.findFile(name) ?: file
        context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(bytes) } ?: error("Cannot write $name")
        return file
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ExportFolderModule {
    @Binds @IntoMap @StringKey("export-folder") abstract fun provider(p: ExportFolderProvider): PublishProvider
}

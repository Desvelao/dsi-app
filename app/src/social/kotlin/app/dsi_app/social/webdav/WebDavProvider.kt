package app.dsi_app.social.webdav

import app.dsi_app.R
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.core.dsi.rss.MiniXml
import app.dsi_app.crypto.SecretStore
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
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A static file host over WebDAV (Nextcloud, ownCloud, a plain WebDAV server): the app builds and signs the feed on the phone and
 * uploads the files. Changes are conditional (`If-Match` with the ETag the app last saw), so an edit made on the server by someone
 * else is reported instead of overwritten. There is no build, so a write is immediately "published".
 */
@Singleton
class WebDavProvider @Inject constructor(
    private val client: OkHttpClient,
    private val secrets: SecretStore,
    private val ids: IdSource,
) : PublishProvider {
    override val id = "webdav"
    override val kind = ProviderKind.FILE_HOST
    override val displayNameRes = R.string.provider_webdav
    override val setupFields = listOf(
        SetupField("url", R.string.field_webdav_url, hintRes = R.string.field_webdav_url_hint),
        SetupField("user", R.string.field_webdav_user),
        SetupField("password", R.string.field_webdav_password, FieldKind.SECRET, noteRes = R.string.field_webdav_password_note),
    ) + ProviderBlocks.site(baseUrl = true, baseUrlRequired = true) + ProviderBlocks.options(kind)

    private val xml = "application/xml; charset=utf-8".toMediaType()
    private val propfindBody = "<?xml version=\"1.0\"?><propfind xmlns=\"DAV:\"><prop><getetag/><resourcetype/></prop></propfind>"

    override suspend fun setup(input: SetupInput): Result<ProviderAccount> = runCatching {
        val v = input.values
        val url = v["url"].orEmpty().trim().let { if (it.endsWith("/")) it else "$it/" }
        val base = url.toHttpUrl() // throws on a malformed address
        // Basic credentials go with every request, so plain http is only accepted for the device itself (local testing).
        val loopback = base.host == "localhost" || base.host == "127.0.0.1" || base.host == "[::1]" || base.host == "::1"
        require(base.scheme == "https" || (base.scheme == "http" && loopback)) { "The address must start with https:// (your password is sent with every request)" }
        val auth = Credentials.basic(v["user"].orEmpty().trim(), v["password"].orEmpty())
        // Prove the address and the credentials before storing anything.
        val code = withContext(Dispatchers.IO) { client.newCall(propfind(base, "0", auth)).execute().use { it.code } }
        check(code in listOf(200, 207)) { if (code == 401) "Wrong user name or password" else "The server answered HTTP $code" }
        val ref = "webdav-${base.host}-${ids.next()}"
        secrets.put(ref, auth)
        ProviderAccount(0, id, "WebDAV · ${base.host}", ProviderBlocks.config(kind, v, listOf("title", "description", "baseUrl")) + mapOf("url" to url, "tokenRef" to ref))
    }

    private data class Entry(val path: String, val etag: String?, val collection: Boolean)

    /**
     * Servers disagree on how an ETag is written: `PROPFIND` may return it bare and `PUT` quoted (or weak, `W/"..."`). The version
     * token kept by the app is the bare value, so the two can be compared; it is quoted again only when sent in `If-Match`.
     */
    private fun bare(etag: String): String? = etag.trim().removePrefix("W/").trim('"').ifEmpty { null }
    private fun quoted(bare: String) = "\"$bare\""

    private fun baseUrl(acc: ProviderAccount) = acc.config.getValue("url").toHttpUrl()
    private fun auth(acc: ProviderAccount) = secrets.get(acc.config.getValue("tokenRef")) ?: throw IllegalStateException("The WebDAV password is missing: connect again")

    private fun propfind(url: HttpUrl, depth: String, auth: String) = Request.Builder().url(url).header("Authorization", auth).header("Depth", depth)
        .method("PROPFIND", propfindBody.toRequestBody(xml)).build()

    /** Lists a collection (Depth 1); paths are relative to the connection's root. */
    private fun list(acc: ProviderAccount, dir: String): List<Entry> {
        val base = baseUrl(acc)
        val url = if (dir.isEmpty()) base else base.newBuilder().addPathSegments(dir).build()
        client.newCall(propfind(url, "1", auth(acc))).execute().use { r ->
            if (r.code == 404) return emptyList()
            check(r.code == 207 || r.code == 200) { "PROPFIND $dir answered HTTP ${r.code}" }
            val root = MiniXml.parse(r.body?.string().orEmpty())
            val basePath = base.encodedPath.let { URI(it).path }
            return root.all("response").mapNotNull { resp ->
                val hrefPath = runCatching { URI(resp.childText("href").orEmpty().trim()).path }.getOrNull() ?: return@mapNotNull null
                val rel = hrefPath.removePrefix(basePath).trim('/')
                val prop = resp.all("propstat").firstNotNullOfOrNull { it.child("prop") }
                val isDir = prop?.child("resourcetype")?.child("collection") != null || hrefPath.endsWith("/")
                // The listing includes the collection itself first; skip it.
                if (rel == dir.trim('/')) null else Entry(rel, prop?.childText("getetag")?.let(::bare), isDir)
            }
        }
    }

    override suspend fun remote(acc: ProviderAccount): Map<String, String?> = withContext(Dispatchers.IO) {
        val out = HashMap<String, String?>()
        fun crawl(dir: String, depth: Int) {
            for (e in list(acc, dir)) {
                // Files missing from the listing would be re-created and fail as "changed on the server": refuse instead.
                check(out.size <= 5000) { "The server folder holds too many files to compare (limit 5000)" }
                // Folders nested deeper than the ones the app writes to are not ours, so they are skipped.
                if (e.collection) { if (depth < 5) crawl(e.path, depth + 1) } else out[e.path] = e.etag
            }
        }
        crawl("", 0)
        out
    }

    override suspend fun apply(acc: ProviderAccount, changes: ChangeSet, known: Map<String, String?>): Result<Map<String, String?>> = runCatching {
        withContext(Dispatchers.IO) {
            val base = baseUrl(acc)
            val auth = auth(acc)
            val made = HashSet<String>()
            val out = HashMap<String, String?>()
            val gone = ArrayList<String>()
            partialApply(out, gone) {
                for (f in changes.puts) {
                    // Create parent collections first (405 means it already exists).
                    var dir = ""
                    for (seg in f.path.split('/').dropLast(1)) {
                        dir = if (dir.isEmpty()) seg else "$dir/$seg"
                        if (made.add(dir)) {
                            val code = client.newCall(Request.Builder().url(base.newBuilder().addPathSegments(dir).build()).header("Authorization", auth).method("MKCOL", null).build()).execute().use { it.code }
                            check(code in listOf(201, 405, 301, 200)) { "Cannot create folder $dir (HTTP $code)" }
                        }
                    }
                    val b = Request.Builder().url(base.newBuilder().addPathSegments(f.path).build()).header("Authorization", auth)
                        .put(f.bytes.toRequestBody(f.mime.toMediaType()) as RequestBody)
                    // Only replace the version we last saw; only create where nothing is.
                    val etag = known[f.path]
                    if (known.containsKey(f.path)) { if (etag != null) b.header("If-Match", quoted(etag)) } else b.header("If-None-Match", "*")
                    client.newCall(b.build()).execute().use { r ->
                        check(r.code != 412) { "${f.path} changed on the server since it was last read" }
                        check(r.isSuccessful) { "Upload of ${f.path} failed (HTTP ${r.code})" }
                        out[f.path] = r.header("ETag")?.let(::bare)
                    }
                }
                for (p in changes.deletes) {
                    val b = Request.Builder().url(base.newBuilder().addPathSegments(p).build()).header("Authorization", auth).delete()
                    known[p]?.let { b.header("If-Match", quoted(it)) }
                    client.newCall(b.build()).execute().use { r -> check(r.isSuccessful || r.code == 404) { "Delete of $p failed (HTTP ${r.code})" } }
                    gone.add(p)
                }
            }
            out
        }
    }

    /** Nothing builds: what was uploaded is what is published. */
    override suspend fun status(acc: ProviderAccount) = PublishStatus(BuildState.SUCCESS, System.currentTimeMillis())

    override suspend fun rebuild(acc: ProviderAccount) = Result.success(Unit)

    override fun publicUrl(acc: ProviderAccount, path: String): String {
        val base = acc.config["baseUrl"].orEmpty().trimEnd('/')
        return if (path.isEmpty()) base else "$base/$path"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WebDavModule {
    @Binds @IntoMap @StringKey("webdav") abstract fun provider(p: WebDavProvider): PublishProvider
}

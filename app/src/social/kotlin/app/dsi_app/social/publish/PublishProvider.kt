package app.dsi_app.social.publish

import app.dsi_app.R
import app.dsi_app.core.dsi.publish.Build
import app.dsi_app.core.dsi.publish.BuildMatrix
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.Product
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.core.dsi.publish.PublishOptions
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import org.json.JSONObject

enum class FieldKind { TEXT, SECRET, BOOL, FOLDER, CHOICE }

/** One input of a provider's setup form; the setup screen is generated from these, so it is provider-agnostic. */
data class SetupField(
    val id: String,
    val labelRes: Int,
    val kind: FieldKind = FieldKind.TEXT,
    val required: Boolean = true,
    val hintRes: Int? = null,
    /** Plain-language note shown under the field (for example the risk of storing a signing key in a repository). */
    val noteRes: Int? = null,
    /** For [FieldKind.CHOICE]: value to label. The first entry is the default. */
    val choices: List<Pair<String, Int>> = emptyList(),
)

/** Values typed in the setup form, by [SetupField.id]. */
data class SetupInput(val values: Map<String, String>)

/**
 * A connection as the provider sees it. [config] holds non-secret settings only: the generic publish options
 * (`kind`, `build.*`, `sourceCopy`, `sign`) plus whatever the provider needs (repository, URL, site details, a `tokenRef`).
 */
data class ProviderAccount(val id: Long, val providerId: String, val displayName: String, val config: Map<String, String>) {
    fun configJson(): String = JSONObject(config).toString()

    val options: PublishOptions
        get() = PublishOptions.fromMap(config["kind"]?.let { k -> ProviderKind.values().firstOrNull { it.name == k } } ?: ProviderKind.LOCAL_FOLDER, config)

    companion object {
        fun parseConfig(json: String): Map<String, String> =
            JSONObject(json).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
    }
}

enum class BuildState { NONE, RUNNING, SUCCESS, FAILED }

data class PublishStatus(
    val build: BuildState,
    /** Epoch millis when the last build ended (successfully or not); null while running or unknown. */
    val buildFinishedAt: Long? = null,
    val message: String? = null,
)

/**
 * A place the app publishes to. The app builds what the connection asks for (sources, the signed feed, assets, the profile,
 * the shared connections and followed feeds, each on the device or on the host, see [PublishOptions]) and sends only what
 * changed as a [ChangeSet]; the provider decides how to store it (commit to a repository, write files, upload over WebDAV).
 */
/**
 * Thrown by [PublishProvider.apply] when it fails midway: [written] (path -> new version) and [deleted] are what already changed on the
 * receiver. The outbox records them before rethrowing [cause], so the next sync does not mistake our own writes for conflicts.
 */
class PartialApplyException(val written: Map<String, String?>, val deleted: List<String>, cause: Throwable) : Exception(cause.message, cause)

/** Runs [block]; any failure (including cancellation) is rethrown as a [PartialApplyException] carrying the progress so far. */
inline fun <T> partialApply(written: Map<String, String?>, deleted: List<String>, block: () -> T): T =
    try { block() } catch (e: Exception) { throw PartialApplyException(written, deleted, e) }

interface PublishProvider {
    val id: String
    val kind: ProviderKind
    val displayNameRes: Int
    val setupFields: List<SetupField>

    /** Validates the input, creates or connects whatever the provider needs and returns the connection to store. */
    suspend fun setup(input: SetupInput): Result<ProviderAccount>

    /** path -> version token (sha, ETag, modification time) of what is on the receiver now; a null token means it cannot tell. */
    suspend fun remote(acc: ProviderAccount): Map<String, String?>

    /** Applies the changes and returns the new version token of every written path. [known] is the map from [remote]. */
    suspend fun apply(acc: ProviderAccount, changes: ChangeSet, known: Map<String, String?>): Result<Map<String, String?>>

    suspend fun status(acc: ProviderAccount): PublishStatus

    /** The public address of [path] on the receiver (used for image and feed links); "" is the site root. */
    fun publicUrl(acc: ProviderAccount, path: String): String

    suspend fun rebuild(acc: ProviderAccount): Result<Unit>
}

/** Reusable pieces of a setup form (Site and Options blocks) that every provider composes. */
object ProviderBlocks {
    private val buildLabels = mapOf(
        Build.DEVICE to R.string.build_on_device, Build.HOST to R.string.build_on_host, Build.NONE to R.string.build_none_choice,
    )

    /** Feed title, description and the public base address (used for links in a feed built on the device). */
    fun site(baseUrl: Boolean, baseUrlRequired: Boolean = false) = buildList {
        add(SetupField("title", R.string.field_site_title))
        add(SetupField("description", R.string.field_site_description, required = false))
        if (baseUrl) add(SetupField("baseUrl", R.string.field_site_base_url, required = baseUrlRequired, noteRes = R.string.field_site_base_url_note))
    }

    /** The three build locations, the opt-in source copy and signing, limited to what [kind] supports. */
    fun options(kind: ProviderKind): List<SetupField> = listOf(
        choice("build.feed", R.string.opt_build_feed, kind, Product.FEED),
        choice("build.connections", R.string.opt_build_connections, kind, Product.CONNECTIONS, R.string.opt_connections_note),
        choice("build.following", R.string.opt_build_following, kind, Product.FOLLOWING, R.string.opt_connections_note),
        SetupField("sourceCopy", R.string.opt_source_copy, FieldKind.BOOL, required = false, noteRes = R.string.opt_source_copy_note),
        SetupField("sign", R.string.opt_sign, FieldKind.BOOL, required = false, noteRes = R.string.opt_sign_note),
    )

    private fun choice(id: String, label: Int, kind: ProviderKind, product: Product, note: Int? = null): SetupField {
        val default = BuildMatrix.default(kind, product)
        val ordered = listOf(default) + BuildMatrix.allowed(kind, product).filter { it != default }
        return SetupField(id, label, FieldKind.CHOICE, required = false, noteRes = note, choices = ordered.map { it.name to buildLabels.getValue(it) })
    }

    /** Provider values to keep in the stored config: the generic options plus [keep] (never a secret). */
    fun config(kind: ProviderKind, values: Map<String, String>, keep: Collection<String>): Map<String, String> =
        keep.mapNotNull { k -> values[k]?.takeIf { it.isNotBlank() }?.let { k to it.trim() } }.toMap() + PublishOptions.fromMap(kind, values).toMap()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ProviderMapModule {
    /** Declares the map so a build with no provider still compiles. */
    @Multibinds abstract fun providers(): Map<String, @JvmSuppressWildcards PublishProvider>
}

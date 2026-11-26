package app.dsi_app.core.dsi.publish

/** The few cases a connection can be (PLAN: generalized provider configuration). */
enum class ProviderKind { GIT_HOST, FILE_HOST, LOCAL_FOLDER }

/** Where a product is built: on this device, on the receiving host, or not published. */
enum class Build { DEVICE, HOST, NONE }

enum class Product { FEED, CONNECTIONS, FOLLOWING }

/** Which build locations each kind of provider supports, and what it starts with. */
object BuildMatrix {
    fun allowed(kind: ProviderKind, product: Product): List<Build> = when (kind) {
        ProviderKind.GIT_HOST -> if (product == Product.FEED) listOf(Build.HOST, Build.DEVICE, Build.NONE) else listOf(Build.DEVICE, Build.NONE)
        ProviderKind.FILE_HOST -> listOf(Build.DEVICE, Build.NONE)
        ProviderKind.LOCAL_FOLDER -> listOf(Build.DEVICE, Build.HOST, Build.NONE)
    }

    fun default(kind: ProviderKind, product: Product): Build = when {
        product != Product.FEED -> Build.NONE
        kind == ProviderKind.GIT_HOST -> Build.HOST
        else -> Build.DEVICE
    }
}

/**
 * The generic part of a connection's configuration: kind, the three build choices, the opt-in source copy and signing.
 * Provider-specific values (token reference, repository, URL, folder, site details) stay in the same string map.
 */
data class PublishOptions(
    val kind: ProviderKind,
    val feed: Build,
    val connections: Build,
    val following: Build,
    val sourceCopy: Boolean = false,
    val sign: Boolean = feed == Build.DEVICE,
) {
    fun build(p: Product) = when (p) { Product.FEED -> feed; Product.CONNECTIONS -> connections; Product.FOLLOWING -> following }

    /** Where the signature is made: on the device, in the host's build (CI), or nowhere. */
    val signing: Signing get() = when {
        !sign || feed == Build.NONE -> Signing.NONE
        feed == Build.DEVICE -> Signing.DEVICE
        else -> Signing.HOST
    }

    /** What the app must send to this connection: a device-built product as its result, a host-built one as raw inputs. */
    fun accepted(): Set<Artifact> = buildSet {
        when (feed) {
            Build.DEVICE -> { add(Artifact.FEED); add(Artifact.ASSETS); add(Artifact.PROFILE) }
            Build.HOST -> { add(Artifact.SOURCES); add(Artifact.ASSETS); add(Artifact.PROFILE) }
            Build.NONE -> Unit
        }
        if (sourceCopy) add(Artifact.SOURCES)
        for (b in listOf(connections, following)) when (b) { Build.HOST -> add(Artifact.SHARED_CARDS); else -> Unit }
        if (connections == Build.DEVICE) add(Artifact.CONNECTIONS)
        if (following == Build.DEVICE) add(Artifact.FOLLOWING)
    }

    fun toMap(): Map<String, String> = mapOf(
        "kind" to kind.name, "build.feed" to feed.name, "build.connections" to connections.name, "build.following" to following.name,
        "sourceCopy" to sourceCopy.toString(), "sign" to sign.toString(),
    )

    enum class Signing { DEVICE, HOST, NONE }

    companion object {
        /** Reads a stored config; anything missing or not allowed for [kind] falls back to the default. */
        fun fromMap(kind: ProviderKind, m: Map<String, String>): PublishOptions {
            fun pick(p: Product, key: String): Build {
                val b = m[key]?.let { v -> Build.values().firstOrNull { it.name == v } }
                return if (b != null && b in BuildMatrix.allowed(kind, p)) b else BuildMatrix.default(kind, p)
            }
            val feed = pick(Product.FEED, "build.feed")
            return PublishOptions(
                kind, feed, pick(Product.CONNECTIONS, "build.connections"), pick(Product.FOLLOWING, "build.following"),
                sourceCopy = m["sourceCopy"] == "true", sign = m["sign"]?.let { it == "true" } ?: (feed == Build.DEVICE),
            )
        }

        fun defaults(kind: ProviderKind) = fromMap(kind, emptyMap())
    }
}

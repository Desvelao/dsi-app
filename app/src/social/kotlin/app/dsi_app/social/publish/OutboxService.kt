package app.dsi_app.social.publish

import android.content.Context
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Trust
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.Diff
import app.dsi_app.core.dsi.publish.PostState
import app.dsi_app.core.dsi.publish.Sent
import app.dsi_app.core.dsi.publish.SiteInfo
import app.dsi_app.crypto.KeyVault
import app.dsi_app.data.AccountFolder
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.ProviderAccountEntity
import app.dsi_app.data.PublishStateEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import javax.inject.Inject
import javax.inject.Singleton

/** What one sync of one connection did. */
data class SyncReport(val sent: Int, val deleted: Int, val conflicts: List<String>, val warnings: List<String>)

/** What the last sync of a connection did: an error, or counts of files sent and removed. */
data class SyncOutcome(val error: String? = null, val sent: Int = 0, val deleted: Int = 0, val upToDate: Boolean = false)

/** Result of an outbox pass: what is still waiting, so the worker knows whether to retry. */
/** [failed] includes the [conflicted] connections (they need the user, so they are not retried automatically). */
data class OutboxResult(val synced: Int, val failed: Int, val stillPushed: Int, val conflicted: Int = 0)

/** Like runCatching, but a cancelled worker is rethrown instead of being counted as a failed connection. */
internal inline fun <T> attempt(block: () -> T): Result<T> =
    try { Result.success(block()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

/** Queued posts count as pushed only when at least one connection synced and none failed (a failure must not be hidden). */
internal fun settlesAsPushed(ok: Int, failed: Int) = ok > 0 && failed == 0

/** A pushed post becomes published when a successful build finished at or after the push. */
internal fun buildPublishes(status: PublishStatus?, pushedAt: Long) =
    status?.build == BuildState.SUCCESS && (status.buildFinishedAt ?: 0) >= pushedAt

/**
 * The one publish pipeline: build what each connection accepts from the account folder, diff it against what the receiver holds,
 * send only the changes, remember what was sent. Every provider goes through the same steps.
 */
@Singleton
class OutboxService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databases: DatabaseProvider,
    private val providers: Map<String, @JvmSuppressWildcards PublishProvider>,
    private val posts: PostsService,
    private val vault: KeyVault,
    private val crypto: Ed25519,
    private val ids: IdSource,
    private val client: okhttp3.OkHttpClient,
) {
    fun provider(entity: ProviderAccountEntity): PublishProvider? = providers[entity.providerId]

    fun toAccount(e: ProviderAccountEntity) = ProviderAccount(e.id, e.providerId, e.displayName, ProviderAccount.parseConfig(e.configJson))

    private val _outcomes = MutableStateFlow<Map<Long, SyncOutcome>>(emptyMap())

    /** Last sync result per connection (in memory; shown in My feed so a failure is never silent). */
    val outcomes: StateFlow<Map<Long, SyncOutcome>> = _outcomes

    private fun record(id: Long, o: SyncOutcome) { _outcomes.value = _outcomes.value + (id to o) }

    private val markdown = Parser.builder().build()
    private val html = HtmlRenderer.builder().escapeHtml(true).build()

    /** Marks a post ready to publish; the worker does the rest. */
    suspend fun queue(a: Account, id: Long) = withContext(Dispatchers.IO) {
        val d = databases.forAccount(a).drafts().byId(id) ?: return@withContext
        databases.forAccount(a).drafts().upsert(d.copy(queued = true, state = PostState.DRAFT, lastError = null, updatedAt = ids.nowMillis()))
    }

    /** Syncs every connection, then settles the posts that were waiting. */
    suspend fun run(a: Account): OutboxResult = withContext(Dispatchers.IO) {
        val db = databases.forAccount(a)
        val connections = db.providerAccounts().all()
        val waiting = db.drafts().queued()
        var ok = 0
        var failed = 0
        var conflicted = 0
        var firstError: String? = null
        if (connections.isEmpty() && waiting.isNotEmpty()) firstError = "No publishing connection"
        for (c in connections) {
            val r = attempt { sync(a, c) }
            r.onSuccess {
                if (it.conflicts.isEmpty()) {
                    ok++; record(c.id, SyncOutcome(sent = it.sent, deleted = it.deleted, upToDate = it.sent == 0 && it.deleted == 0))
                } else {
                    failed++; conflicted++
                    firstError = context.getString(app.dsi_app.R.string.sync_conflict, it.conflicts.first())
                    record(c.id, SyncOutcome(error = firstError))
                }
            }
            r.onFailure { failed++; firstError = it.message ?: it.javaClass.simpleName; record(c.id, SyncOutcome(error = firstError)) }
        }
        val now = ids.nowMillis()
        for (d in waiting) {
            // PUSHED only once every connection has the post; otherwise it stays queued with the error, so a destination that
            // never received it is not hidden (the worker retries, and connections that already synced are no-ops).
            // Targeted updates: a post edited while the sync ran is a different row version and must stay queued, not be marked pushed.
            if (settlesAsPushed(ok, failed)) db.drafts().settlePushed(d.id, d.updatedAt, now)
            else db.drafts().failQueued(d.id, d.updatedAt, firstError, now)
        }
        OutboxResult(ok, failed, syncBuilds(a), conflicted)
    }

    suspend fun sync(a: Account, connection: ProviderAccountEntity): SyncReport {
        val db = databases.forAccount(a)
        val provider = provider(connection) ?: error("Unknown provider ${connection.providerId}")
        val acc = toAccount(connection)
        val folder = AccountFolder(context, a.folderUri)
        val me = folder.read(AccountFolder.ME_PATH)
        val meCard = me?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
        val signer = meCard?.currentKey()?.takeIf { vault.isUsable(a.id) }?.let { key ->
            object : app.dsi_app.core.dsi.publish.FeedSigner {
                override val keyId = key.b64
                override fun signHex(message: ByteArray) = Trust.bytesToHex(vault.sign(a.id, message))
            }
        }
        val base = provider.publicUrl(acc, "").trimEnd('/')
        val out = ArtifactBuilder.build(
            BuildInput(
                options = acc.options,
                site = SiteInfo(acc.config["title"].orEmpty().ifBlank { a.name }, acc.config["description"].orEmpty().ifBlank { acc.config["title"].orEmpty() }, base),
                posts = posts.published(a), publicUrl = { p -> provider.publicUrl(acc, p) }, imageBytes = { p -> posts.imageBytes(a, p) },
                meVcf = me, shared = folder.sharedContacts().mapNotNull { p -> folder.read(p)?.let { SharedCard(p, it) } },
                signer = signer, crypto = crypto, renderMarkdown = { html.render(markdown.parse(it)) },
            ),
        )
        posts.saveSignature(a, out.signatures)

        val manifest = db.publishState().forConnection(connection.id).associate { it.path to Sent(it.hash, it.version) }
        val remote = provider.remote(acc)
        val changes: ChangeSet = Diff.compute(out.files, manifest, remote)
        if (changes.conflicts.isNotEmpty()) return SyncReport(0, 0, changes.conflicts, out.warnings)
        if (changes.isEmpty) return SyncReport(0, 0, emptyList(), out.warnings)

        val applied = provider.apply(acc, changes, remote)
        applied.exceptionOrNull()?.let { e ->
            if (e is PartialApplyException) {
                // Record what did reach the receiver, so the next sync does not report our own writes as conflicts.
                withContext(NonCancellable) {
                    val hashes = changes.puts.associate { it.path to it.hash }
                    val done = e.written.keys.mapNotNull { path -> hashes[path]?.let { PublishStateEntity(connection.id, path, it, e.written[path]) } }
                    if (done.isNotEmpty()) db.publishState().upsert(done)
                    if (e.deleted.isNotEmpty()) db.publishState().delete(connection.id, e.deleted)
                }
                throw e.cause ?: e
            }
        }
        val versions = applied.getOrThrow()
        db.publishState().upsert(changes.puts.map { PublishStateEntity(connection.id, it.path, it.hash, versions[it.path]) })
        if (changes.deletes.isNotEmpty()) db.publishState().delete(connection.id, changes.deletes)
        return SyncReport(changes.puts.size, changes.deletes.size, emptyList(), out.warnings)
    }

    /**
     * Fetches the published profile and feed back from their public addresses and checks them the way a follower would: the card
     * must declare the address it is served from as its `SOURCE`, and every post signature must verify against the card's keys.
     */
    suspend fun selfCheck(connection: ProviderAccountEntity): Result<String> = runCatching {
        val provider = provider(connection) ?: error("Unknown provider")
        val acc = toAccount(connection)
        val cardUrl = provider.publicUrl(acc, "me.vcf")
        val feedUrl = provider.publicUrl(acc, "feeds.rss")
        check(cardUrl.startsWith("http")) { "This connection has no public web address to check" }
        val card = DsiCard.parse(fetch(cardUrl))
        check(app.dsi_app.core.dsi.Identity.check(cardUrl, card) == app.dsi_app.core.dsi.IdentityResult.MATCH) {
            "The published card says its SOURCE is ${card.source}, but it is served from $cardUrl. Followers would reject it: edit My identity."
        }
        val feed = app.dsi_app.core.dsi.rss.FeedParser.parse(fetch(feedUrl))
        val statuses = feed.items.map { app.dsi_app.core.dsi.rss.FeedVerifier.status(card, it, crypto) }
        val signed = statuses.count { it == app.dsi_app.core.dsi.rss.SigStatus.SIGNED }
        val bad = statuses.count { it == app.dsi_app.core.dsi.rss.SigStatus.INVALID || it == app.dsi_app.core.dsi.rss.SigStatus.REVOKED_KEY }
        context.getString(app.dsi_app.R.string.self_check_ok, feed.items.size, signed, bad)
    }

    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "$url answered HTTP ${r.code}" }
            r.body?.string().orEmpty()
        }
    }

    /** PUSHED posts become PUBLISHED when the default connection's build that started after the push has succeeded. */
    suspend fun syncBuilds(a: Account): Int = withContext(Dispatchers.IO) {
        val db = databases.forAccount(a)
        val waiting = db.drafts().pushed()
        if (waiting.isEmpty()) return@withContext 0
        val acc = db.providerAccounts().defaultAccount()
        val provider = acc?.let(::provider)
        val st = if (acc != null && provider != null) attempt { provider.status(toAccount(acc)) }.getOrNull() else null
        // A provider that cannot even read the build status (revoked token, missing repo) must show up in My feed.
        if (acc != null && st?.build == BuildState.FAILED && st.buildFinishedAt == null && st.message != null) record(acc.id, SyncOutcome(error = st.message))
        var left = 0
        for (d in waiting) {
            if (buildPublishes(st, d.pushedAt)) {
                db.drafts().upsert(d.copy(state = PostState.PUBLISHED, updatedAt = ids.nowMillis()))
            } else left++
        }
        left
    }
}

package app.dsi_app.social.publish

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.R
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.core.dsi.publish.PublishOptions
import app.dsi_app.core.dsi.rss.FeedParser
import app.dsi_app.data.AccountFolder
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.PostDraftEntity
import app.dsi_app.data.ProviderAccountEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PublishViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: AccountRegistry,
    private val databases: DatabaseProvider,
    private val outbox: OutboxService,
    private val posts: PostsService,
    private val providerMap: Map<String, @JvmSuppressWildcards PublishProvider>,
    private val client: OkHttpClient,
) : ViewModel() {
    val active: StateFlow<Account?> = registry.active.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val providers: List<PublishProvider> get() = providerMap.values.toList()
    fun provider(id: String) = providerMap[id]

    val connections: StateFlow<List<ProviderAccountEntity>> = active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).providerAccounts().observeAll() } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val drafts: StateFlow<List<PostDraftEntity>> = active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).drafts().observeAll() } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val outcomes: StateFlow<Map<Long, SyncOutcome>> = outbox.outcomes

    val status = MutableStateFlow<PublishStatus?>(null)
    val message = MutableStateFlow<String?>(null)
    val conflicts = MutableStateFlow<List<String>>(emptyList())

    /** Re-reads the posts folder (another device may have added posts) and the build state of the default connection. */
    fun refresh() {
        val a = active.value ?: return
        viewModelScope.launch {
            runCatching { posts.rebuildIndex(a) }
            conflicts.value = runCatching { posts.conflicts(a) }.getOrDefault(emptyList())
            val acc = databases.forAccount(a).providerAccounts().defaultAccount() ?: run { status.value = null; return@launch }
            val p = outbox.provider(acc) ?: return@launch
            status.value = runCatching { p.status(outbox.toAccount(acc)) }.getOrNull()
            outbox.syncBuilds(a)
        }
    }

    fun rebuild() {
        val a = active.value ?: return
        viewModelScope.launch {
            val acc = databases.forAccount(a).providerAccounts().defaultAccount() ?: return@launch
            outbox.provider(acc)?.rebuild(outbox.toAccount(acc))?.onFailure { message.value = it.message }
            refresh()
        }
    }

    /** Sends everything that changed to every connection (also after changing options or the shared contacts). */
    fun syncNow() { active.value?.let { OutboxWorker.enqueue(context, it.id) } }

    fun canSelfCheck(): Boolean = connections.value.firstOrNull()?.let { c ->
        outbox.provider(c)?.publicUrl(outbox.toAccount(c), "feeds.rss")?.startsWith("http") == true
    } == true

    /** End-to-end check of the default connection: fetch what is published and verify it like a follower would. */
    fun selfCheck() {
        val a = active.value ?: return
        viewModelScope.launch {
            val c = databases.forAccount(a).providerAccounts().defaultAccount() ?: return@launch
            message.value = outbox.selfCheck(c).fold({ it }, { it.message ?: "?" })
        }
    }

    suspend fun draft(id: Long): PostDraftEntity? = active.value?.let { databases.forAccount(it).drafts().byId(id) }

    /** Writes the post file; with [publish] it is queued and the outbox worker syncs every connection. */
    fun saveDraft(id: Long?, title: String, body: String, imageUri: String?, useHtml: Boolean, publish: Boolean, onDone: () -> Unit) {
        val a = active.value ?: return
        viewModelScope.launch {
            runCatching { posts.save(a, id, title, body, imageUri, useHtml, publish) }.onFailure { message.value = it.message }
            if (publish) OutboxWorker.enqueue(context, a.id)
            onDone()
        }
    }

    fun deleteDraft(id: Long) {
        val a = active.value ?: return
        viewModelScope.launch { posts.delete(a, id); OutboxWorker.enqueue(context, a.id) }
    }

    fun connect(providerId: String, values: Map<String, String>, onDone: (Result<Unit>) -> Unit) {
        val a = active.value ?: return
        val p = providerMap[providerId] ?: return
        viewModelScope.launch {
            val r = p.setup(SetupInput(values + ("_account" to a.id)))
            r.onSuccess { acc ->
                val dao = databases.forAccount(a).providerAccounts()
                val first = dao.defaultAccount() == null
                val rowId = dao.upsert(ProviderAccountEntity(providerId = providerId, displayName = acc.displayName, configJson = acc.configJson()))
                if (first) dao.setDefault(rowId)
                OutboxWorker.enqueue(context, a.id)
            }
            onDone(r.map { })
        }
    }

    /** Changes where each product is built (and the source copy and signing) for an existing connection, then syncs. */
    fun updateOptions(connectionId: Long, values: Map<String, String>) {
        val a = active.value ?: return
        viewModelScope.launch {
            val dao = databases.forAccount(a).providerAccounts()
            val c = dao.byId(connectionId) ?: return@launch
            val p = providerMap[c.providerId] ?: return@launch
            val cfg = ProviderAccount.parseConfig(c.configJson)
            val kind = ProviderKind.valueOf(cfg["kind"] ?: p.kind.name)
            // Starting from the stored options means a value the form did not touch keeps its current setting.
            val merged = PublishOptions.fromMap(kind, cfg + values).toMap()
            dao.upsert(c.copy(configJson = org.json.JSONObject(cfg + merged).toString()))
            // A new build location changes what is sent: forget what was recorded so the next sync compares with the receiver afresh.
            databases.forAccount(a).publishState().clear(connectionId)
            OutboxWorker.enqueue(context, a.id)
        }
    }

    fun optionsOf(c: ProviderAccountEntity): PublishOptions = toAccount(c).options
    fun toAccount(c: ProviderAccountEntity) = outbox.toAccount(c)

    /** Recreates posts from the connection's published feed (lossy: plain text bodies), e.g. after losing the phone. */
    fun restoreFromFeed(connectionId: Long) {
        val a = active.value ?: return
        viewModelScope.launch {
            val c = databases.forAccount(a).providerAccounts().byId(connectionId) ?: return@launch
            val p = outbox.provider(c) ?: return@launch
            val url = p.publicUrl(outbox.toAccount(c), "feeds.rss")
            message.value = runCatching {
                val xml = withContext(Dispatchers.IO) {
                    client.newCall(Request.Builder().url(url).build()).execute().use { r -> check(r.isSuccessful) { "HTTP ${r.code}" }; r.body?.string().orEmpty() }
                }
                context.getString(R.string.restore_done, posts.restoreFromFeed(a, FeedParser.parse(xml).items))
            }.getOrElse { context.getString(R.string.restore_failed, it.message ?: "?") }
        }
    }

    fun setDefault(id: Long) { active.value?.let { a -> viewModelScope.launch { databases.forAccount(a).providerAccounts().setDefault(id) } } }

    fun removeConnection(id: Long) {
        active.value?.let { a ->
            viewModelScope.launch {
                databases.forAccount(a).providerAccounts().delete(id)
                databases.forAccount(a).publishState().clear(id)
            }
        }
    }

    fun feedUrl(c: ProviderAccountEntity): String = providerMap[c.providerId]?.publicUrl(outbox.toAccount(c), "feeds.rss").orEmpty()

    // ---- sharing contacts in the published connections and following list ----
    fun isShared(path: String): Boolean = active.value?.let { AccountFolder(context, it.folderUri).sharedContacts().contains(path) } == true

    fun setShared(path: String, shared: Boolean) {
        val a = active.value ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { AccountFolder(context, a.folderUri).setShared(path, shared) } }
            OutboxWorker.enqueue(context, a.id)
        }
    }
}

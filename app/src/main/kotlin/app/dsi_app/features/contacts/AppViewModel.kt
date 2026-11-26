package app.dsi_app.features.contacts

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.R
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.core.dsi.CardDiff
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.EditorForm
import app.dsi_app.data.AccountFolder
import app.dsi_app.data.ContactEntity
import app.dsi_app.data.ContactsService
import app.dsi_app.data.CardPreview
import app.dsi_app.data.PreviewResult
import app.dsi_app.work.RefreshWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.OutputStream
import javax.inject.Inject

enum class ContactFilter { ALL, SUBSCRIBED, OWN }

sealed interface AddState {
    data object Idle : AddState
    data object Loading : AddState
    data class Ready(val preview: CardPreview) : AddState
    data class Error(val reason: String) : AddState
}

/** Detail of one contact for the profile screen: the parsed card plus what the key check says. */
data class ProfileData(
    val entity: ContactEntity,
    val card: DsiCard?,
    val change: CardDiff?,
    val endorsedBy: List<app.dsi_app.data.EndorsementInfo> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: AccountRegistry,
    private val settings: app.dsi_app.settings.SettingsRepository,
    private val service: ContactsService,
    val plugins: Set<@JvmSuppressWildcards app.dsi_app.plugin.DsiPlugin>,
    private val hooks: Set<@JvmSuppressWildcards app.dsi_app.work.RefreshHook>,
) : ViewModel() {
    /** `null` while the account list is loading. */
    val accounts: StateFlow<List<Account>?> = registry.accounts.map<List<Account>, List<Account>?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val active: StateFlow<Account?> = registry.active.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val all: StateFlow<List<ContactEntity>> = active
        .flatMapLatest { a -> a?.let { service.observe(it) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val query = MutableStateFlow("")
    val filter = MutableStateFlow(ContactFilter.ALL)

    val allContacts: StateFlow<List<ContactEntity>> = all
    val visible: StateFlow<List<ContactEntity>> = combine(all, query, filter) { list, q, f ->
        list.filter { it.kind != app.dsi_app.data.ContactKind.ME }
            .filter {
                when (f) {
                    ContactFilter.ALL -> true
                    ContactFilter.SUBSCRIBED -> it.kind == app.dsi_app.data.ContactKind.SUBSCRIBED
                    ContactFilter.OWN -> it.kind == app.dsi_app.data.ContactKind.OWN
                }
            }
            .filter { q.isBlank() || it.fn.contains(q, true) || it.sourceUrl?.contains(q, true) == true }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val refreshing = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    // ---- accounts ----
    /** Adds an account for [treeUri]; an existing folder keeps its `.dsi-account.json` name and colour. */
    fun addAccount(name: String, colorIndex: Int, treeUri: Uri) {
        viewModelScope.launch {
            val uri = treeUri.toString()
            val folder = AccountFolder(context, uri)
            val meta = folder.readMeta()
            val account = registry.add(meta?.first ?: name, meta?.second ?: colorIndex, uri)
            if (meta == null) runCatching { folder.writeMeta(account.name, account.colorIndex) }
            service.rebuildIndex(account)
            RefreshWorker.schedule(context, account, settings = settings.current())
        }
    }

    fun switchTo(id: String) = viewModelScope.launch { registry.setActive(id) }

    fun updateAccount(a: Account) = viewModelScope.launch {
        val old = registry.current()?.takeIf { it.id == a.id } ?: accounts.value?.firstOrNull { it.id == a.id }
        registry.update(a)
        // Only a changed schedule is re-enqueued; renaming or recolouring must not trigger a refresh.
        val scheduleChanged = old == null || old.refreshHours != a.refreshHours || old.wifiOnly != a.wifiOnly
        RefreshWorker.schedule(context, a, replace = scheduleChanged, settings = settings.current())
        runCatching { AccountFolder(context, a.folderUri).writeMeta(a.name, a.colorIndex) }
    }

    fun removeAccount(a: Account, deleteFolder: Boolean) = viewModelScope.launch {
        RefreshWorker.cancel(context, a.id)
        registry.remove(a.id)
        service.removeAccountData(a, deleteFolder)
    }

    fun rebuildIndex() = withActive { service.rebuildIndex(it) }

    fun clearHistory() = withActive { service.clearHistory(it) }

    fun folderAccessible(a: Account) = service.isFolderAccessible(a)

    // ---- refresh ----
    fun refreshAll() = withActive { a ->
        refreshing.value = true
        try {
            val res = service.refreshAll(a)
            hooks.forEach { runCatching { it.afterContactsRefreshed(a) } }
            val updated = res.count { it.value == app.dsi_app.data.RefreshOutcome.UPDATED || it.value == app.dsi_app.data.RefreshOutcome.KEY_CHANGED }
            val failed = res.count { it.value == app.dsi_app.data.RefreshOutcome.UNREACHABLE || it.value == app.dsi_app.data.RefreshOutcome.INVALID || it.value == app.dsi_app.data.RefreshOutcome.IDENTITY_MISMATCH }
            // Failures are part of the summary, so a refresh that mostly failed does not read as a success.
            message.value = if (failed > 0) context.getString(R.string.refresh_done_problems, updated, res.size, failed)
            else context.getString(R.string.refresh_done, updated, res.size)
        } finally { refreshing.value = false }
    }

    fun refresh(path: String) = withActive { a ->
        refreshing.value = true
        try {
            service.refresh(a, path)
            hooks.forEach { runCatching { it.afterContactRefreshed(a, path) } }
        } finally { refreshing.value = false }
    }

    // ---- profile ----
    fun profile(path: String): StateFlow<ProfileData?> = active.flatMapLatest { a ->
        if (a == null) flowOf(null) else service.observeOne(a, path).map { e ->
            e?.let {
                val card = service.readCard(a, path)
                ProfileData(it, card, service.lastChange(a, path), card?.let { c -> service.endorsementsFor(a, c, path) }.orEmpty())
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun acknowledge(path: String) = withActive { service.acknowledgeChange(it, path) }

    fun delete(path: String) = withActive { service.delete(it, path) }

    fun deleteMany(paths: Collection<String>) = withActive { a ->
        paths.forEach { service.delete(a, it) }
        message.value = context.resources.getQuantityString(R.plurals.contacts_removed, paths.size, paths.size)
    }

    /** Refreshes the subscribed contacts among [paths] (own cards have nothing to fetch). */
    fun refreshMany(paths: Collection<String>) = withActive { a ->
        refreshing.value = true
        try {
            val res = paths.mapNotNull { p -> p.takeIf { it.startsWith("contacts/") }?.let { it to service.refresh(a, it) } }
            hooks.forEach { runCatching { it.afterContactsRefreshed(a) } }
            message.value = context.getString(
                R.string.refresh_done,
                res.count { it.second == app.dsi_app.data.RefreshOutcome.UPDATED || it.second == app.dsi_app.data.RefreshOutcome.KEY_CHANGED }, res.size,
            )
        } finally { refreshing.value = false }
    }

    fun endorse(endorseeKey: String, confidence: String) = withActive { a ->
        message.value = context.getString(if (service.endorse(a, endorseeKey, confidence)) R.string.endorse_done else R.string.endorse_failed)
    }

    // ---- add from URL ----
    val addUrl = MutableStateFlow("")
    val addState = MutableStateFlow<AddState>(AddState.Idle)

    fun prefillUrl(url: String) { addUrl.value = url; addState.value = AddState.Idle }

    fun fetch() {
        val url = addUrl.value
        addState.value = AddState.Loading
        viewModelScope.launch {
            addState.value = when (val r = service.preview(url)) {
                is PreviewResult.Ok -> AddState.Ready(r.preview)
                is PreviewResult.Failed -> AddState.Error(r.reason)
            }
        }
    }

    fun saveFetched(onSaved: (String) -> Unit) {
        val st = addState.value as? AddState.Ready ?: return
        withActive { a ->
            val path = service.save(a, st.preview)
            addUrl.value = ""; addState.value = AddState.Idle
            onSaved(path)
            hooks.forEach { runCatching { it.afterContactRefreshed(a, path) } }
        }
    }

    fun openVcf(uri: Uri) {
        addState.value = AddState.Loading
        viewModelScope.launch {
            val text = runCatching { context.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.getOrNull()
            val card = text?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
            val src = card?.source
            if (src == null) { addState.value = AddState.Error("No SOURCE"); return@launch }
            addUrl.value = src
            fetch()
        }
    }

    /** A scanned QR code (live camera): fetch the contact it points to. */
    fun handleScannedQr(text: String) {
        val url = contactUrlFromQrText(text.trim())
        if (url == null) { addState.value = AddState.Error(context.getString(R.string.qr_not_found)); return }
        addUrl.value = url
        fetch()
    }

    /** Reads a QR code from a picked image: either a vCard URL or the card text itself. */
    fun scanQrImage(uri: Uri) {
        addState.value = AddState.Loading
        viewModelScope.launch {
            val text = withContext(Dispatchers.Default) {
                runCatching {
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                }.getOrNull()?.let { app.dsi_app.ui.components.decodeQr(it) }
            }?.trim()
            val url = text?.let(::contactUrlFromQrText)
            if (url == null) { addState.value = AddState.Error(context.getString(R.string.qr_not_found)); return@launch }
            addUrl.value = url
            fetch()
        }
    }

    // ---- editor ----
    fun loadForm(path: String?, onLoaded: (EditorForm, Boolean, String) -> Unit) {
        if (path == null) return
        withActive { a ->
            val card = service.readCard(a, path)
            // A missing me.vcf is the "create my identity" case: start with an empty form in identity mode.
            if (card == null) {
                if (path == AccountFolder.ME_PATH) onLoaded(EditorForm(fn = ""), true, "")
                return@withActive
            }
            onLoaded(app.dsi_app.core.dsi.CardEditor.formOf(card), path == AccountFolder.ME_PATH, card.source.orEmpty())
        }
    }

    fun saveOwn(path: String?, form: EditorForm, asIdentity: Boolean, source: String, onSaved: (String) -> Unit) = withActive { a ->
        onSaved(service.saveOwn(a, path, form, asIdentity, source))
    }

    fun hasIdentityKey(): Boolean = active.value?.let { service.hasIdentityKey(it) } == true

    suspend fun exportKeyBackup(passphrase: CharArray): String? = active.value?.let { service.exportKeyBackup(it, passphrase) }

    suspend fun importKeyBackup(blob: ByteArray, passphrase: CharArray) =
        active.value?.let { service.importKeyBackup(it, blob, passphrase) } ?: app.dsi_app.data.KeyRestore.WRONG_PASSPHRASE_OR_CORRUPT

    // ---- identity section ----
    /** Key status of my identity; refreshed by [refreshIdentity]. */
    val identityKeyStatus = MutableStateFlow(app.dsi_app.data.IdentityKeyStatus.NO_CARD)

    fun refreshIdentity() = withActive { identityKeyStatus.value = service.identityKeyStatus(it) }

    /** Loads my card from a SAF file and reports the key status through [onDone]. */
    fun loadIdentityFromUri(uri: Uri) = withActive { a ->
        val text = context.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) }
        finishIdentityLoad(a, text?.let { service.loadIdentityCard(a, it) } ?: app.dsi_app.data.IdentityLoad.Failed(app.dsi_app.data.IdentityLoad.Failed.Kind.CANNOT_READ))
    }

    fun loadIdentityFromUrl(url: String) = withActive { a ->
        val r = service.fetchText(url)
        finishIdentityLoad(a, r.fold({ service.loadIdentityCard(a, it) }, { app.dsi_app.data.IdentityLoad.Failed(app.dsi_app.data.IdentityLoad.Failed.Kind.DOWNLOAD_FAILED, it.message) }))
    }

    private suspend fun finishIdentityLoad(a: Account, r: app.dsi_app.data.IdentityLoad) {
        when (r) {
            is app.dsi_app.data.IdentityLoad.Loaded -> { identityKeyStatus.value = r.keyStatus; message.value = context.getString(R.string.identity_loaded) }
            is app.dsi_app.data.IdentityLoad.Failed -> message.value = when (r.kind) {
                app.dsi_app.data.IdentityLoad.Failed.Kind.NOT_A_VCARD -> context.getString(R.string.identity_err_invalid, r.detail.orEmpty())
                app.dsi_app.data.IdentityLoad.Failed.Kind.NO_NAME -> context.getString(R.string.identity_err_no_name)
                app.dsi_app.data.IdentityLoad.Failed.Kind.CANNOT_READ -> context.getString(R.string.identity_err_read)
                app.dsi_app.data.IdentityLoad.Failed.Kind.DOWNLOAD_FAILED -> context.getString(R.string.identity_err_download, r.detail.orEmpty())
            }
        }
    }

    fun removeIdentity(deleteKey: Boolean) = withActive { a ->
        service.removeIdentity(a, deleteKey)
        identityKeyStatus.value = service.identityKeyStatus(a)
        message.value = context.getString(R.string.identity_removed)
    }

    /** Text of a stored card (contact or me.vcf) for the share dialog. */
    suspend fun cardText(path: String): String? = active.value?.let { service.cardText(it, path) }

    /** Downloads a key backup text from [url]; null on failure (the reason goes to [message]). */
    suspend fun fetchKeyBackupText(url: String): String? = service.fetchText(url).fold({ it }, { message.value = it.message; null })

    fun exportTo(uri: Uri) = withActive { a ->
        context.contentResolver.openOutputStream(uri)?.use { out: OutputStream -> service.exportZip(a, out) }
    }

    private fun withActive(block: suspend (Account) -> Unit) = viewModelScope.launch {
        registry.current()?.let { runCatching { block(it) }.onFailure { e -> message.value = e.message } }
    }

    fun clearMessage() { message.value = null }

    fun accountUpdate(transform: (Account) -> Account) = withActive { updateAccount(transform(it)) }

    fun ensureIndexed() = update()
    private fun update() = withActive { service.rebuildIndex(it) }
}

/** The vCard address a scanned QR text stands for: a web link as it is, or the SOURCE of a card; null otherwise. */
internal fun contactUrlFromQrText(text: String): String? = when {
    text.startsWith("http://") || text.startsWith("https://") -> text
    else -> runCatching { DsiCard.parse(text).source }.getOrNull()
}

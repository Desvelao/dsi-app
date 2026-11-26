package app.dsi_app.data

import app.dsi_app.settings.AppSettings
import android.content.Context
import android.net.Uri
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.CardDiff
import app.dsi_app.core.dsi.CardEditor
import app.dsi_app.core.dsi.CardRefresh
import app.dsi_app.core.dsi.RefreshDecision
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.DsiValidator
import app.dsi_app.core.dsi.EditorForm
import app.dsi_app.core.dsi.Identity
import app.dsi_app.core.dsi.IdentityResult
import app.dsi_app.core.dsi.Trust
import app.dsi_app.core.dsi.UrlNormalizer
import app.dsi_app.core.dsi.ValidationIssue
import app.dsi_app.core.dsi.VCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Ed25519Keys
import app.dsi_app.crypto.KeyVault
import app.dsi_app.net.CardFetcher
import app.dsi_app.net.FetchResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** What "Fetch" found, shown on the add screen before anything is saved. */
data class CardPreview(
    val url: String,
    val text: String,
    val card: DsiCard,
    val etag: String?,
    val lastModified: String?,
    val https: Boolean,
    val identity: IdentityResult,
    val issues: List<ValidationIssue>,
) {
    val canSave: Boolean get() = identity == IdentityResult.MATCH && issues.none { it.severity == ValidationIssue.Severity.ERROR }
}

sealed interface PreviewResult {
    data class Ok(val preview: CardPreview) : PreviewResult
    data class Failed(val reason: String) : PreviewResult
}

/** An endorsement of a contact by another contact whose signature verified. DATE and CONFIDENCE are not signed. */
data class EndorsementInfo(val endorserName: String, val confidence: String?, val date: String?)

enum class KeyRestore { RESTORED_MATCHES_CARD, RESTORED_DIFFERENT_FROM_CARD, WRONG_PASSPHRASE_OR_CORRUPT }

/** Whether this device holds the private key for the card in `me.vcf`. */
enum class IdentityKeyStatus { NO_CARD, NO_KEY_ON_DEVICE, MATCHES_CARD, DIFFERENT_FROM_CARD }

sealed interface IdentityLoad {
    data class Loaded(val keyStatus: IdentityKeyStatus) : IdentityLoad
    /** [detail] is technical text (a parser or network message); the UI supplies the localised sentence for [kind]. */
    data class Failed(val kind: Kind, val detail: String? = null) : IdentityLoad {
        enum class Kind { NOT_A_VCARD, NO_NAME, CANNOT_READ, DOWNLOAD_FAILED }
    }
}

enum class RefreshOutcome { UNCHANGED, UPDATED, KEY_CHANGED, IDENTITY_MISMATCH, UNREACHABLE, INVALID }

/** Everything a screen or worker does with an account's contacts. The folder is truth; Room is a rebuildable index. */
@Singleton
class ContactsService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databases: DatabaseProvider,
    private val fetcher: CardFetcher,
    private val ids: IdSource,
    private val vault: KeyVault,
    private val crypto: Ed25519,
    private val settings: app.dsi_app.settings.SettingsRepository,
) {
    private fun folder(a: Account) = AccountFolder(context, a.folderUri)
    private fun dao(a: Account) = databases.forAccount(a).contacts()

    fun observe(a: Account): Flow<List<ContactEntity>> = dao(a).observeAll()
    fun observeOne(a: Account, path: String): Flow<ContactEntity?> = dao(a).observeByFile(path)

    suspend fun nameOf(a: Account, path: String): String = dao(a).byFile(path)?.fn ?: path

    fun isFolderAccessible(a: Account) = folder(a).isAccessible()

    suspend fun readCard(a: Account, path: String): DsiCard? = withContext(Dispatchers.IO) {
        folder(a).read(path)?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
    }

    /** Rescans the folder and recreates the index rows (keeps cache fields of rows that still exist). */
    suspend fun rebuildIndex(a: Account) = withContext(Dispatchers.IO) {
        val f = folder(a)
        // If the folders cannot be found, the listing below would be empty and every index row would be deleted. Keep the index.
        if (!f.isAccessible() || !f.layoutReadable()) return@withContext
        val existing = dao(a).all().associateBy { it.fileName }
        val paths = f.listCards()
        for (path in paths) {
            val card = f.read(path)?.let { runCatching { DsiCard.parse(it) }.getOrNull() } ?: continue
            dao(a).upsert(entityFor(path, card, existing[path]))
        }
        existing.keys.filterNot { it in paths }.forEach { dao(a).delete(it) }
    }

    suspend fun preview(rawUrl: String): PreviewResult {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return PreviewResult.Failed("URL must start with http:// or https://")
        return when (val r = fetcher.fetch(url)) {
            is FetchResult.Failed -> PreviewResult.Failed(r.reason)
            FetchResult.NotModified -> PreviewResult.Failed("Unexpected 304")
            is FetchResult.Ok -> {
                val card = runCatching { DsiCard.parse(r.body) }.getOrElse { return PreviewResult.Failed("Not a valid vCard: ${it.message}") }
                PreviewResult.Ok(
                    CardPreview(url, r.body, card, r.etag, r.lastModified, UrlNormalizer.isHttps(url),
                        Identity.check(url, card), DsiValidator.validate(card)),
                )
            }
        }
    }

    /** Saves a verified preview as a subscribed card in the account's `contacts/` folder. */
    suspend fun save(a: Account, p: CardPreview): String = withContext(Dispatchers.IO) {
        require(p.canSave) { "Card did not pass the identity check" }
        val f = folder(a).also { it.ensureLayout() }
        val source = UrlNormalizer.normalize(p.card.source ?: p.url)
        val sameSource = dao(a).all().firstOrNull { it.kind != ContactKind.ME && it.sourceUrl?.let(UrlNormalizer::normalize) == source }
        val path = sameSource?.fileName ?: uniquePath(f, "contacts/${UrlNormalizer.slug(source)}")
        f.write(path, p.text)
        dao(a).upsert(
            entityFor(path, p.card, sameSource).copy(
                etag = p.etag, lastModified = p.lastModified, lastChecked = ids.nowMillis(),
                identityStatus = if (p.https) IdentityStatus.VERIFIED else IdentityStatus.UNVERIFIED, lastError = null,
            ),
        )
        path
    }

    /** One contact failing (a read-only file, a folder revoked mid-run) must not stop the others from refreshing. */
    suspend fun refreshAll(a: Account): Map<String, RefreshOutcome> =
        dao(a).all().filter { it.kind == ContactKind.SUBSCRIBED }.associate { row ->
            row.fileName to try {
                refresh(a, row.fileName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { dao(a).byFile(row.fileName)?.let { dao(a).upsert(it.copy(lastError = e.message ?: e.javaClass.simpleName)) } }
                RefreshOutcome.UNREACHABLE
            }
        }

    /** Conditional GET, identity check, key diff, history copy, write and reindex (PLAN.md refresh flow). */
    suspend fun refresh(a: Account, path: String): RefreshOutcome = withContext(Dispatchers.IO) {
        val row = dao(a).byFile(path) ?: return@withContext RefreshOutcome.UNREACHABLE
        val url = row.sourceUrl ?: return@withContext RefreshOutcome.UNCHANGED
        val now = ids.nowMillis()
        when (val r = fetcher.fetch(url, row.etag, row.lastModified)) {
            FetchResult.NotModified -> {
                dao(a).upsert(row.copy(lastChecked = now, lastError = null))
                RefreshOutcome.UNCHANGED
            }
            is FetchResult.Failed -> {
                // Keep the identity status: a transient failure must not erase an earlier HTTPS-verified state.
                dao(a).upsert(row.copy(lastChecked = now, lastError = r.reason))
                RefreshOutcome.UNREACHABLE
            }
            is FetchResult.Ok -> {
                val f = folder(a)
                val oldText = f.read(path)
                val status = if (UrlNormalizer.isHttps(url)) IdentityStatus.VERIFIED else IdentityStatus.UNVERIFIED
                when (val d = CardRefresh.decide(url, row.identityStatus == IdentityStatus.VERIFIED, r.body, oldText)) {
                    RefreshDecision.Invalid -> {
                        dao(a).upsert(row.copy(lastChecked = now, lastError = "Not a valid vCard"))
                        RefreshOutcome.INVALID
                    }
                    is RefreshDecision.Mismatch -> {
                        // Keep the old file: a card that no longer claims this SOURCE is not this identity.
                        val why = if (d.downgrade) "HTTPS downgrade refused" else "SOURCE does not match"
                        dao(a).upsert(row.copy(lastChecked = now, lastError = why, identityStatus = IdentityStatus.MISMATCH))
                        RefreshOutcome.IDENTITY_MISMATCH
                    }
                    RefreshDecision.Unchanged -> {
                        dao(a).upsert(row.copy(etag = r.etag, lastModified = r.lastModified, lastChecked = now, lastError = null, identityStatus = status))
                        RefreshOutcome.UNCHANGED
                    }
                    is RefreshDecision.Update -> {
                        val keep = settings.current().historyKeep
                        if (oldText != null && keep != AppSettings.HISTORY_NONE) f.saveHistory(path, stamp(now), oldText, keep)
                        f.write(path, r.body)
                        dao(a).upsert(
                            entityFor(path, d.card, row).copy(
                                etag = r.etag, lastModified = r.lastModified, lastChecked = now, lastError = null, identityStatus = status,
                                // Sticky: only acknowledgeChange() clears an unreviewed warning, never a later ordinary update.
                                keyChanged = row.keyChanged || d.keysChanged, changedAt = now,
                            ),
                        )
                        if (d.keysChanged) RefreshOutcome.KEY_CHANGED else RefreshOutcome.UPDATED
                    }
                }
            }
        }
    }

    /**
     * Endorsements of [subject] found on the other cards of the account, keeping only those whose Ed25519
     * signature verifies with a key of the endorser (invalid ones are ignored, as the DSI draft says).
     */
    suspend fun endorsementsFor(a: Account, subject: DsiCard, subjectPath: String): List<EndorsementInfo> = withContext(Dispatchers.IO) {
        val subjectKeys = subject.keys.map { it.b64 }.toSet()
        if (subjectKeys.isEmpty()) return@withContext emptyList()
        dao(a).all().filter { it.fileName != subjectPath }.flatMap { row ->
            val card = readCard(a, row.fileName) ?: return@flatMap emptyList()
            card.endorsements.filter { it.endorseeKeyB64 in subjectKeys && Trust.verifyEndorsement(card, it, crypto) }
                .map { EndorsementInfo(row.fn, it.confidence, it.date) }
        }
    }

    /** The user reviewed the warning on a contact. */
    suspend fun acknowledgeChange(a: Account, path: String) = withContext(Dispatchers.IO) {
        dao(a).byFile(path)?.let { dao(a).upsert(it.copy(keyChanged = false)) }
    }

    /** Diff between the newest history version and the current card, or null when there is no history. */
    suspend fun lastChange(a: Account, path: String): CardDiff? = withContext(Dispatchers.IO) {
        val f = folder(a)
        val prev = f.history(path).firstOrNull()?.let { runCatching { DsiCard.parse(it) }.getOrNull() } ?: return@withContext null
        val cur = f.read(path)?.let { runCatching { DsiCard.parse(it) }.getOrNull() } ?: return@withContext null
        CardDiff.between(prev, cur)
    }

    /**
     * Saves an own card (or the account identity when [asIdentity]). With an existing [path] the file's other
     * properties are kept; a new card gets a file name from [IdSource].
     */
    suspend fun saveOwn(a: Account, path: String?, form: EditorForm, asIdentity: Boolean, sourceUrl: String): String =
        withContext(Dispatchers.IO) {
            val f = folder(a).also { it.ensureLayout() }
            val target = when {
                asIdentity -> AccountFolder.ME_PATH
                path != null -> path
                else -> "contacts/own-${UrlNormalizer.nameSlug(form.fn)}-${ids.next()}.vcf"
            }
            val base = (path ?: target).takeIf { f.exists(it) }?.let { f.read(it) }?.let { runCatching { VCard.parse(it) }.getOrNull() }
            var card = CardEditor.apply(base, form)
            if (asIdentity) {
                val pub = if (vault.hasKey(a.id) && DsiCard(card).keys.isNotEmpty()) null else vault.generate(a.id)
                card = if (pub != null) CardEditor.withIdentity(card, sourceUrl, pub)
                else card.with("SOURCE", listOf(app.dsi_app.core.dsi.VProperty("SOURCE", value = sourceUrl.trim())))
            }
            f.write(target, card.serialize())
            dao(a).upsert(entityFor(target, DsiCard(card), dao(a).byFile(target)))
            target
        }

    suspend fun delete(a: Account, path: String) = withContext(Dispatchers.IO) {
        folder(a).delete(path)
        folder(a).deleteHistory(path)
        dao(a).delete(path)
    }

    /** Signs the endorsement for [endorseeKeyB64] with the account's key and adds `X-ENDORSE` to me.vcf. */
    suspend fun endorse(a: Account, endorseeKeyB64: String, confidence: String): Boolean = withContext(Dispatchers.IO) {
        val f = folder(a)
        val me = f.read(AccountFolder.ME_PATH)?.let { runCatching { VCard.parse(it) }.getOrNull() } ?: return@withContext false
        val mine = DsiCard(me)
        val key = mine.currentKey()?.b64 ?: return@withContext false
        if (!vault.isUsable(a.id) || key == endorseeKeyB64) return@withContext false
        val sig = Trust.bytesToHex(vault.sign(a.id, Trust.endorsementMessage(endorseeKeyB64)))
        // Sanity check with our own public key before publishing a signature.
        if (!crypto.verify(key, Trust.endorsementMessage(endorseeKeyB64), Trust.hexToBytes(sig)!!)) return@withContext false
        val prop = app.dsi_app.core.dsi.VProperty(
            "X-ENDORSE", listOf("SIG" to sig, "DATE" to Instant.ofEpochMilli(ids.nowMillis()).toString(), "CONFIDENCE" to confidence), endorseeKeyB64,
        )
        f.write(AccountFolder.ME_PATH, VCard(me.properties + prop).serialize())
        rebuildIndex(a)
        true
    }

    fun hasIdentityKey(a: Account) = vault.hasKey(a.id)

    /** Raw vCard text of a stored card (a contact or `me/me.vcf`), as shared through QR. */
    suspend fun cardText(a: Account, path: String): String? = withContext(Dispatchers.IO) { folder(a).read(path) }

    /** Compares the key on this device with the key `me.vcf` publishes. */
    suspend fun identityKeyStatus(a: Account): IdentityKeyStatus = withContext(Dispatchers.IO) {
        val card = folder(a).read(AccountFolder.ME_PATH)?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
            ?: return@withContext IdentityKeyStatus.NO_CARD
        val mine = vault.takeIf { it.hasKey(a.id) }?.publicKey(a.id)
            ?: return@withContext IdentityKeyStatus.NO_KEY_ON_DEVICE
        if (card.keys.any { it.b64 == mine }) IdentityKeyStatus.MATCHES_CARD else IdentityKeyStatus.DIFFERENT_FROM_CARD
    }

    /** Replaces `me/me.vcf` with [rawVcf] (from a file or URL). The private key is untouched; see [identityKeyStatus]. */
    suspend fun loadIdentityCard(a: Account, rawVcf: String): IdentityLoad {
        val card = runCatching { DsiCard.parse(rawVcf) }.getOrElse { return IdentityLoad.Failed(IdentityLoad.Failed.Kind.NOT_A_VCARD, it.message) }
        if (card.fn.isNullOrBlank()) return IdentityLoad.Failed(IdentityLoad.Failed.Kind.NO_NAME)
        withContext(Dispatchers.IO) {
            folder(a).also { it.ensureLayout() }.write(AccountFolder.ME_PATH, rawVcf)
            rebuildIndex(a)
        }
        return IdentityLoad.Loaded(identityKeyStatus(a))
    }

    /** Removes `me/me.vcf`; the private key is only deleted when [deleteKey] (it cannot be recreated without a backup). */
    suspend fun removeIdentity(a: Account, deleteKey: Boolean) {
        delete(a, AccountFolder.ME_PATH)
        if (deleteKey) vault.delete(a.id)
    }

    /** Downloads text from [url] with the shared fetcher (size-limited, no https-to-http redirects). */
    suspend fun fetchText(url: String): Result<String> {
        val u = url.trim()
        if (!u.startsWith("https://", true) && !u.startsWith("http://", true)) return Result.failure(IllegalArgumentException("URL must start with http:// or https://"))
        return when (val r = fetcher.fetch(u)) {
            is FetchResult.Ok -> Result.success(r.body)
            is FetchResult.Failed -> Result.failure(IllegalStateException(r.reason))
            FetchResult.NotModified -> Result.failure(IllegalStateException("Unexpected 304"))
        }
    }

    /** Passphrase-encrypted backup of the identity key as text (the QR code carries it too), or null when this device has no key. */
    suspend fun exportKeyBackup(a: Account, passphrase: CharArray): String? = withContext(Dispatchers.Default) {
        val seed = vault.exportSeed(a.id) ?: return@withContext null
        try {
            app.dsi_app.core.dsi.publish.KeyBackup.toText(app.dsi_app.core.dsi.publish.KeyBackup.encrypt(seed, passphrase))
        } finally { seed.fill(0) }
    }

    /** Restores the key from a backup; says whether it is the key the account's `me.vcf` card publishes. */
    suspend fun importKeyBackup(a: Account, blob: ByteArray, passphrase: CharArray): KeyRestore = withContext(Dispatchers.Default) {
        val seed = app.dsi_app.core.dsi.publish.KeyBackup.decrypt(blob, passphrase) ?: return@withContext KeyRestore.WRONG_PASSPHRASE_OR_CORRUPT
        try {
            val pub = vault.importSeed(a.id, seed)
            val card = folder(a).read(AccountFolder.ME_PATH)?.let { runCatching { DsiCard.parse(it) }.getOrNull() }
            if (card?.keys?.any { it.b64 == pub } == true) KeyRestore.RESTORED_MATCHES_CARD else KeyRestore.RESTORED_DIFFERENT_FROM_CARD
        } finally { seed.fill(0) }
    }

    suspend fun exportZip(a: Account, out: OutputStream) = withContext(Dispatchers.IO) { folder(a).exportZip(out) }

    suspend fun clearHistory(a: Account) = withContext(Dispatchers.IO) { folder(a).clearHistory() }

    suspend fun removeAccountData(a: Account, deleteFolder: Boolean) = withContext(Dispatchers.IO) {
        databases.delete(a)
        vault.delete(a.id)
        if (deleteFolder) androidx.documentfile.provider.DocumentFile.fromTreeUri(context, Uri.parse(a.folderUri))?.delete()
    }

    private fun entityFor(path: String, card: DsiCard, old: ContactEntity?): ContactEntity {
        val kind = when {
            path == AccountFolder.ME_PATH -> ContactKind.ME
            path.substringAfter('/').startsWith("own-") || card.source == null -> ContactKind.OWN
            else -> ContactKind.SUBSCRIBED
        }
        val sub = listOfNotNull(card.title, card.org).joinToString(" · ").ifEmpty { null }
        return (old ?: ContactEntity(fileName = path, kind = kind, sourceUrl = null, fn = "", subtitle = null)).copy(
            kind = kind, sourceUrl = card.source, fn = card.fn.ifBlank { path.substringAfter('/').removeSuffix(".vcf") }, subtitle = sub,
        )
    }

    private fun uniquePath(f: AccountFolder, stem: String): String {
        var n = 1
        var p = "$stem.vcf"
        while (f.exists(p)) { n++; p = "$stem-$n.vcf" }
        return p
    }

    private fun stamp(millis: Long) = Instant.ofEpochMilli(millis).toString().replace(':', '-').substringBefore('.').removeSuffix("Z") + "Z"
}

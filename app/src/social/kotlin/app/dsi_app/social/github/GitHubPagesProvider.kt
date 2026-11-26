package app.dsi_app.social.github

import app.dsi_app.R
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Identity
import app.dsi_app.core.dsi.IdentityResult
import app.dsi_app.core.dsi.rss.FeedParser
import app.dsi_app.core.dsi.rss.FeedVerifier
import app.dsi_app.core.dsi.rss.SigStatus
import app.dsi_app.crypto.SecretStore
import app.dsi_app.crypto.SigningKeys
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.ProviderKind
import app.dsi_app.core.dsi.publish.PublishOptions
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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Publishes to a repository made from dsi-publish-template-github-pages: posts are Markdown files in `feeds/` on
 * `main`; the template's workflow builds and signs `feeds.rss` into `gh-pages`. Only the GitHub REST API is used.
 */
@Singleton
class GitHubPagesProvider @Inject constructor(
    private val client: OkHttpClient,
    private val secrets: SecretStore,
    private val keys: SigningKeys,
    private val crypto: Ed25519,
    private val ids: IdSource,
) : PublishProvider {
    override val id = "github-pages"
    override val kind = ProviderKind.GIT_HOST
    override val displayNameRes = R.string.provider_github
    override val setupFields =
        listOf(
            SetupField("token", R.string.field_gh_token, FieldKind.SECRET, noteRes = R.string.field_gh_token_note),
            SetupField("repo", R.string.field_gh_repo),
            SetupField("create", R.string.field_gh_create, FieldKind.BOOL),
        ) + ProviderBlocks.site(baseUrl = false) + listOf(
            SetupField("author", R.string.field_gh_author),
            SetupField("email", R.string.field_gh_email),
            SetupField("domain", R.string.field_gh_domain, required = false),
        ) + ProviderBlocks.options(kind)

    /** Overridable so tests can point at a MockWebServer. */
    internal var apiBase = "https://api.github.com"
    internal var templateOwner = "Desvelao"
    internal var templateRepo = "dsi-publish-template-github-pages"
    private val pagesTried = HashSet<String>()

    private fun api(token: String) = GitHubApi(client, token, apiBase)
    private fun api(acc: ProviderAccount) = api(secrets.get(acc.config.getValue("tokenRef")) ?: throw IllegalStateException("The GitHub token is missing: connect again"))

    override suspend fun setup(input: SetupInput): Result<ProviderAccount> = runCatching {
        val v = input.values
        val token = v["token"].orEmpty().trim()
        val gh = api(token)
        val login = gh.user()
        val (owner, repo) = v["repo"].orEmpty().trim().let { if ('/' in it) it.substringBefore('/') to it.substringAfter('/') else login to it }
        require(repo.isNotEmpty()) { "Repository name required" }
        if (v["create"] == "true") {
            check(!gh.repoExists(owner, repo)) { "$owner/$repo already exists: untick \"create\" to connect to it" }
            try {
                gh.generateFromTemplate(templateOwner, templateRepo, owner, repo)
            } catch (e: GitHubException) {
                // The template is not marked as a template repository: create an empty repo and copy its files.
                if (e.code != 404 && e.code != 422) throw e
                gh.createRepo(repo)
                gh.copyRepoFiles(templateOwner, templateRepo, owner, repo)
            }
        } else {
            check(gh.getFile(owner, repo, WORKFLOW_PATH, "main") != null) { "$owner/$repo has no $WORKFLOW_PATH: it is not a DSI publish repository" }
        }
        val domain = v["domain"].orEmpty().trim()
        val base = baseUrl(owner, repo, domain)
        gh.setSecret(owner, repo, "FEEDS_TITLE", v["title"].orEmpty())
        gh.setSecret(owner, repo, "FEEDS_DESCRIPTION", v["description"].orEmpty().ifBlank { v["title"].orEmpty() })
        gh.setSecret(owner, repo, "FEEDS_AUTHOR", v["author"].orEmpty())
        gh.setSecret(owner, repo, "FEEDS_EMAIL", v["email"].orEmpty())
        gh.setSecret(owner, repo, "FEEDS_LINK", base)
        if (domain.isNotEmpty()) gh.setVariable(owner, repo, "PAGES_CNAME", domain)
        // Signing in CI (the template workflow) needs the key as a repository secret; a feed signed on the device never does.
        val opts = PublishOptions.fromMap(kind, v)
        if (opts.signing == PublishOptions.Signing.HOST) {
            val accountId = v["_account"].orEmpty()
            val seed = keys.exportSeed(accountId) ?: error("Create your identity first (Account settings, My identity): signing needs your key")
            try {
                val pub = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
                gh.setSecret(owner, repo, "FEEDS_SIGN_PRIVATE_KEY", pem("PRIVATE KEY", PKCS8_PREFIX + seed))
                gh.setSecret(owner, repo, "FEEDS_SIGN_PUBLIC_KEY", pem("PUBLIC KEY", SPKI_PREFIX + pub))
            } finally {
                seed.fill(0) // also when a secret upload fails
            }
        }
        val tokenRef = "github-$owner-$repo-${ids.next()}"
        secrets.put(tokenRef, token)
        // The first build creates the gh-pages branch; failing to start it is not fatal, "Rebuild" can do it later.
        runCatching { gh.dispatch(owner, repo, WORKFLOW, "main") }
        ProviderAccount(
            0, id, "GitHub · $owner/$repo",
            mapOf("owner" to owner, "repo" to repo, "domain" to domain, "tokenRef" to tokenRef, "title" to v["title"].orEmpty(), "description" to v["description"].orEmpty()) +
                opts.toMap(),
        )
    }

    override suspend fun status(acc: ProviderAccount): PublishStatus = try {
        val run = api(acc).latestRun(owner(acc), repo(acc), WORKFLOW)
        when {
            run == null -> PublishStatus(BuildState.NONE)
            run.running -> PublishStatus(BuildState.RUNNING)
            run.success -> {
                // The branch exists after the first successful build: turn Pages on once per process.
                if (pagesTried.add("${owner(acc)}/${repo(acc)}")) runCatching { api(acc).enablePages(owner(acc), repo(acc)) }
                PublishStatus(BuildState.SUCCESS, run.finishedAt)
            }
            else -> PublishStatus(BuildState.FAILED, run.finishedAt)
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: GitHubException) {
        // A revoked token (401/403), a deleted repo (404) or a rate limit is a problem to show, not "not built yet".
        if (e.code in listOf(401, 403, 404, 429)) PublishStatus(BuildState.FAILED, message = e.message) else PublishStatus(BuildState.NONE, message = e.message)
    } catch (e: Exception) { PublishStatus(BuildState.NONE, message = e.message) }

    /** Everything on `main` under `feeds/` and `sources/` plus the whole `gh-pages` branch, by path, with the git blob sha as version. */
    override suspend fun remote(acc: ProviderAccount): Map<String, String?> {
        val gh = api(acc)
        val main = gh.tree(owner(acc), repo(acc), "main").filterKeys { branchFor(it) == "main" }
        // The branch only exists after the first build.
        val pages = try { gh.tree(owner(acc), repo(acc), "gh-pages").filterKeys { branchFor(it) == "gh-pages" } } catch (e: GitHubException) { if (e.code == 404) emptyMap() else throw e }
        return main + pages
    }

    override suspend fun apply(acc: ProviderAccount, changes: ChangeSet, known: Map<String, String?>): Result<Map<String, String?>> = runCatching {
        val gh = api(acc)
        val out = HashMap<String, String?>()
        val gone = ArrayList<String>()
        partialApply(out, gone) {
            for (f in changes.puts) {
                val branch = branchFor(f.path)
                // A known version is the current blob sha; without one the file may still exist (another device), so ask.
                val sha = known[f.path] ?: gh.getFile(owner(acc), repo(acc), f.path, branch)?.sha
                out[f.path] = try {
                    gh.putFile(owner(acc), repo(acc), f.path, f.bytes, "Update ${f.path}", branch, sha)
                } catch (e: GitHubException) {
                    if (branch == "gh-pages" && e.code in listOf(404, 422)) {
                        throw IllegalStateException("The gh-pages branch does not exist yet: wait for the first build, then try again (${e.message})")
                    }
                    throw e
                }
            }
            for (p in changes.deletes) {
                val branch = branchFor(p)
                val sha = known[p] ?: gh.getFile(owner(acc), repo(acc), p, branch)?.sha
                if (sha == null) { gone.add(p); continue }
                gh.deleteFile(owner(acc), repo(acc), p, "Delete $p", branch, sha)
                gone.add(p)
            }
        }
        out
    }

    override suspend fun rebuild(acc: ProviderAccount): Result<Unit> = runCatching { api(acc).dispatch(owner(acc), repo(acc), WORKFLOW, "main") }

    override fun publicUrl(acc: ProviderAccount, path: String) = baseUrl(acc) + if (path.isEmpty()) "" else "/$path"

    /** Posts and the raw inputs live on `main` (the template builds from them); everything the app builds goes to `gh-pages`. */
    private fun branchFor(path: String) = if (path.startsWith("feeds/") || path.startsWith("sources/")) "main" else "gh-pages"

    private fun owner(acc: ProviderAccount) = acc.config.getValue("owner")
    private fun repo(acc: ProviderAccount) = acc.config.getValue("repo")
    private fun baseUrl(acc: ProviderAccount) = baseUrl(owner(acc), repo(acc), acc.config["domain"].orEmpty())
    private fun baseUrl(owner: String, repo: String, domain: String) = if (domain.isNotBlank()) "https://$domain" else "https://$owner.github.io/$repo"

    private fun pem(label: String, der: ByteArray): String =
        "-----BEGIN $label-----\n" + Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n") + "\n-----END $label-----\n"

    private companion object {
        const val WORKFLOW = "publish-feeds.yml"
        const val WORKFLOW_PATH = ".github/workflows/$WORKFLOW"
        const val PROFILE_FILE = "me.vcf"
        // DER headers of an Ed25519 PrivateKeyInfo (PKCS#8) and SubjectPublicKeyInfo.
        val PKCS8_PREFIX = byteArrayOf(0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20)
        val SPKI_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class GitHubModule {
    @Binds @IntoMap @StringKey("github-pages") abstract fun provider(p: GitHubPagesProvider): PublishProvider
}

package app.dsi_app.social.github

import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.crypto.SecretStore
import app.dsi_app.crypto.SigningKeys
import app.dsi_app.core.dsi.publish.Artifact
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.DesiredFile
import app.dsi_app.social.publish.BuildState
import app.dsi_app.social.publish.ProviderAccount
import app.dsi_app.social.publish.SetupInput
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class GitHubPagesProviderTest {
    private lateinit var server: MockWebServer
    private val seen = mutableListOf<RecordedRequest>()
    private val routes = mutableMapOf<String, (RecordedRequest) -> MockResponse>()

    private val store = object : SecretStore {
        val map = mutableMapOf<String, String>()
        override fun put(name: String, value: String) { map[name] = value }
        override fun get(name: String) = map[name]
        override fun delete(name: String) { map.remove(name) }
    }
    private val keys = object : SigningKeys {
        override fun hasKey(accountId: String) = accountId == "acc"
        override fun exportSeed(accountId: String) = if (accountId == "acc") ByteArray(32) { (it + 1).toByte() } else null
    }
    private val noCrypto = object : Ed25519 { override fun verify(publicKeyB64: String, message: ByteArray, signature: ByteArray) = false }
    private val ids = object : IdSource { override fun next() = "r1"; override fun nowMillis() = 0L }

    private lateinit var provider: GitHubPagesProvider

    @Before fun start() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen += request
                    val key = request.method + " " + request.path!!.substringBefore('?')
                    return routes[key]?.invoke(request) ?: MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}""")
                }
            }
            start()
        }
        provider = GitHubPagesProvider(OkHttpClient(), store, keys, noCrypto, ids).also { it.apiBase = server.url("/").toString().trimEnd('/') }
    }

    @After fun stop() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setBody(body)
    private val publicKey = Base64.getEncoder().encodeToString(ByteArray(32) { (it * 3).toByte() })

    private fun routeSecrets() {
        routes["GET /repos/dani/site/actions/secrets/public-key"] = { json(200, """{"key_id":"k1","key":"$publicKey"}""") }
        for (n in listOf("FEEDS_TITLE", "FEEDS_DESCRIPTION", "FEEDS_AUTHOR", "FEEDS_EMAIL", "FEEDS_LINK", "FEEDS_SIGN_PRIVATE_KEY", "FEEDS_SIGN_PUBLIC_KEY")) {
            routes["PUT /repos/dani/site/actions/secrets/$n"] = { json(201, "") }
        }
        routes["POST /repos/dani/site/actions/variables"] = { json(201, "") }
        routes["POST /repos/dani/site/actions/workflows/publish-feeds.yml/dispatches"] = { json(204, "") }
    }

    private fun input(create: Boolean, sign: Boolean = true) = SetupInput(
        mapOf(
            "token" to "tok", "repo" to "site", "create" to create.toString(), "title" to "Dani", "author" to "Dani", "email" to "d@example.com",
            "domain" to "me.example.org", "sign" to sign.toString(), "_account" to "acc",
        ),
    )

    @Test fun createUsesTemplateSetsSecretsAndKeepsTokenEncryptedAway() = runTest {
        routes["GET /user"] = { json(200, """{"login":"dani"}""") }
        routes["GET /repos/dani/site"] = { json(404, """{"message":"Not Found"}""") }
        routes["POST /repos/Desvelao/dsi-publish-template-github-pages/generate"] = { json(201, """{"full_name":"dani/site"}""") }
        routeSecrets()
        provider.templateOwner = "Desvelao"

        val acc = provider.setup(input(create = true)).getOrThrow()

        assertEquals("GitHub · dani/site", acc.displayName)
        assertEquals("https://me.example.org/feeds.rss", provider.publicUrl(acc, "feeds.rss"))
        assertEquals("tok", store.map[acc.config.getValue("tokenRef")])
        assertFalse("the token must not be in the stored config", acc.configJson().contains("tok\""))
        assertTrue(seen.all { it.getHeader("Authorization") == "Bearer tok" })
        val put = seen.filter { it.method == "PUT" && "/secrets/" in it.path!! }
        assertEquals(7, put.size)
        val sealedLen = Base64.getDecoder().decode(JSONObject(put.first { it.path!!.endsWith("FEEDS_TITLE") }.body.readUtf8()).getString("encrypted_value")).size
        assertEquals(32 + 16 + "Dani".length, sealedLen) // ephemeral key + tag + message
        assertEquals("me.example.org", JSONObject(seen.first { it.path!!.endsWith("/variables") }.body.readUtf8()).getString("value"))
    }

    @Test fun signingNeedsAnIdentityKey() = runTest {
        routes["GET /user"] = { json(200, """{"login":"dani"}""") }
        routes["GET /repos/dani/site"] = { json(404, "{}") }
        routes["POST /repos/Desvelao/dsi-publish-template-github-pages/generate"] = { json(201, """{"full_name":"dani/site"}""") }
        routeSecrets()
        val r = provider.setup(SetupInput(input(true).values + ("_account" to "nobody")))
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("identity"))
    }

    @Test fun unsignedSetupSendsNoPrivateKey() = runTest {
        routes["GET /user"] = { json(200, """{"login":"dani"}""") }
        routes["GET /repos/dani/site"] = { json(404, "{}") }
        routes["POST /repos/Desvelao/dsi-publish-template-github-pages/generate"] = { json(201, """{"full_name":"dani/site"}""") }
        routeSecrets()
        provider.setup(input(create = true, sign = false)).getOrThrow()
        assertTrue(seen.none { "FEEDS_SIGN" in it.path!! })
    }

    @Test fun templateThatIsNotATemplateIsCopiedFile() = runTest {
        routes["GET /user"] = { json(200, """{"login":"dani"}""") }
        routes["GET /repos/dani/site"] = { json(404, "{}") }
        routes["POST /repos/Desvelao/dsi-publish-template-github-pages/generate"] = { json(404, """{"message":"Not Found"}""") }
        routes["POST /user/repos"] = { json(201, """{"full_name":"dani/site"}""") }
        routes["GET /repos/Desvelao/dsi-publish-template-github-pages/git/trees/main"] =
            { json(200, """{"tree":[{"path":".github/workflows/publish-feeds.yml","type":"blob","sha":"s1"},{"path":"feeds","type":"tree","sha":"s2"}]}""") }
        routes["GET /repos/Desvelao/dsi-publish-template-github-pages/contents/.github/workflows/publish-feeds.yml"] =
            { json(200, """{"sha":"s1","content":"${Base64.getEncoder().encodeToString("name: x".toByteArray())}"}""") }
        routes["PUT /repos/dani/site/contents/.github/workflows/publish-feeds.yml"] = { json(201, """{"content":{"sha":"n1"}}""") }
        routeSecrets()
        provider.setup(input(create = true, sign = false)).getOrThrow()
        val copied = seen.first { it.method == "PUT" && "/contents/" in it.path!! }
        assertEquals("name: x", String(Base64.getDecoder().decode(JSONObject(copied.body.readUtf8()).getString("content"))))
    }

    private val account = ProviderAccount(1, "github-pages", "GitHub", mapOf("owner" to "dani", "repo" to "site", "domain" to "", "tokenRef" to "t"))

    private fun put(path: String, text: String, artifact: Artifact) = DesiredFile(path, text.toByteArray(), artifact)
    private fun changes(vararg f: DesiredFile, deletes: List<String> = emptyList()) = ChangeSet(f.toList(), deletes, emptyList())

    @Test fun sourcesGoToMainAndBuiltFilesToGhPagesWithTheKnownSha() = runTest {
        store.put("t", "tok")
        routes["GET /repos/dani/site/contents/feeds/2026/11/18-hello.md"] = { json(404, "{}") }
        routes["PUT /repos/dani/site/contents/feeds/2026/11/18-hello.md"] = { json(201, """{"content":{"sha":"new1"}}""") }
        routes["PUT /repos/dani/site/contents/feeds.rss"] = { json(200, """{"content":{"sha":"new2"}}""") }
        val v = provider.apply(
            account, changes(put("feeds/2026/11/18-hello.md", "---\ntitle: Hello\n---\nbody\n", Artifact.SOURCES), put("feeds.rss", "<rss/>", Artifact.FEED)),
            mapOf("feeds.rss" to "old2"),
        ).getOrThrow()
        assertEquals(mapOf("feeds/2026/11/18-hello.md" to "new1", "feeds.rss" to "new2"), v)
        val source = JSONObject(seen.first { it.method == "PUT" && it.path!!.endsWith("hello.md") }.body.readUtf8())
        assertFalse(source.has("sha")) // new file: created without a sha
        assertEquals("main", source.getString("branch"))
        assertEquals("Update feeds/2026/11/18-hello.md", source.getString("message"))
        val feed = JSONObject(seen.first { it.method == "PUT" && it.path!!.endsWith("feeds.rss") }.body.readUtf8())
        assertEquals("old2", feed.getString("sha")) // edit: the known sha, no extra lookup
        assertEquals("gh-pages", feed.getString("branch"))
        assertTrue(seen.none { it.method == "GET" && it.path!!.contains("contents/feeds.rss") })
    }

    @Test fun aFailureMidwayReportsWhatWasAlreadyWritten() = runTest {
        store.put("t", "tok")
        routes["GET /repos/dani/site/contents/feeds/a.md"] = { json(404, "{}") }
        routes["PUT /repos/dani/site/contents/feeds/a.md"] = { json(201, """{"content":{"sha":"n1"}}""") }
        routes["GET /repos/dani/site/contents/feeds/b.md"] = { json(404, "{}") }
        routes["PUT /repos/dani/site/contents/feeds/b.md"] = { json(500, """{"message":"boom"}""") }
        val r = provider.apply(account, changes(put("feeds/a.md", "a", Artifact.SOURCES), put("feeds/b.md", "b", Artifact.SOURCES)), emptyMap())
        val e = r.exceptionOrNull() as app.dsi_app.social.publish.PartialApplyException
        assertEquals(mapOf("feeds/a.md" to "n1"), e.written)
        assertEquals("boom", e.message)
    }

    @Test fun conflictIsReportedNotSwallowed() = runTest {
        store.put("t", "tok")
        routes["PUT /repos/dani/site/contents/feeds/a.md"] = { json(409, """{"message":"feeds/a.md does not match abc"}""") }
        val r = provider.apply(account, changes(put("feeds/a.md", "x", Artifact.SOURCES)), mapOf("feeds/a.md" to "abc"))
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("does not match"))
    }

    @Test fun missingGhPagesBranchGivesAFriendlyMessage() = runTest {
        store.put("t", "tok")
        routes["GET /repos/dani/site/contents/me.vcf"] = { json(404, "{}") }
        routes["PUT /repos/dani/site/contents/me.vcf"] = { json(404, """{"message":"Branch gh-pages not found"}""") }
        val r = provider.apply(account, changes(put("me.vcf", "x", Artifact.PROFILE)), emptyMap())
        assertTrue(r.exceptionOrNull()!!.message!!.contains("gh-pages branch does not exist yet"))
    }

    @Test fun remoteMergesBothBranchesByPathAndToleratesAMissingGhPages() = runTest {
        store.put("t", "tok")
        routes["GET /repos/dani/site/git/trees/main"] = { json(200, """{"tree":[{"path":"README.md","type":"blob","sha":"r"},{"path":"feeds/a.md","type":"blob","sha":"s1"},{"path":"feeds","type":"tree","sha":"t"}]}""") }
        routes["GET /repos/dani/site/git/trees/gh-pages"] = { json(200, """{"tree":[{"path":"feeds.rss","type":"blob","sha":"s2"},{"path":"feeds/leak.md","type":"blob","sha":"x"}]}""") }
        assertEquals(mapOf("feeds/a.md" to "s1", "feeds.rss" to "s2"), provider.remote(account))
        routes.remove("GET /repos/dani/site/git/trees/gh-pages")
        assertEquals(mapOf("feeds/a.md" to "s1"), provider.remote(account))
    }

    @Test fun deletesUseTheKnownShaAndTheRightBranch() = runTest {
        store.put("t", "tok")
        routes["DELETE /repos/dani/site/contents/feeds/old.md"] = { json(200, "{}") }
        provider.apply(account, changes(deletes = listOf("feeds/old.md")), mapOf("feeds/old.md" to "s9")).getOrThrow()
        val body = JSONObject(seen.last().body.readUtf8())
        assertEquals("s9", body.getString("sha"))
        assertEquals("main", body.getString("branch"))
    }

    @Test fun buildStatusMapsWorkflowRuns() = runTest {
        store.put("t", "tok")
        fun run(status: String, conclusion: String?) = json(200, """{"workflow_runs":[{"status":"$status","conclusion":${conclusion?.let { "\"$it\"" } ?: "null"},"updated_at":"2026-11-18T10:00:00Z"}]}""")
        val path = "GET /repos/dani/site/actions/workflows/publish-feeds.yml/runs"
        routes[path] = { run("in_progress", null) }
        assertEquals(BuildState.RUNNING, provider.status(account).build)
        routes[path] = { run("completed", "failure") }
        assertEquals(BuildState.FAILED, provider.status(account).build)
        routes["POST /repos/dani/site/pages"] = { json(201, "{}") }
        routes[path] = { run("completed", "success") }
        val ok = provider.status(account)
        assertEquals(BuildState.SUCCESS, ok.build)
        assertEquals(java.time.Instant.parse("2026-11-18T10:00:00Z").toEpochMilli(), ok.buildFinishedAt)
        routes[path] = { json(200, """{"workflow_runs":[]}""") }
        assertEquals(BuildState.NONE, provider.status(account).build)
    }

    @Test fun unreadableBuildStatusIsReportedNotHiddenAsNotBuiltYet() = runTest {
        store.put("t", "tok")
        val path = "GET /repos/dani/site/actions/workflows/publish-feeds.yml/runs"
        routes[path] = { json(401, """{"message":"Bad credentials"}""") }
        val st = provider.status(account)
        assertEquals(BuildState.FAILED, st.build)
        assertEquals("Bad credentials", st.message)
        routes[path] = { json(500, """{"message":"oops"}""") }
        assertEquals(BuildState.NONE, provider.status(account).build)
    }

    @Test fun missingTokenIsAClearError() = runTest {
        val r = provider.apply(account, changes(put("feeds/a.md", "x", Artifact.SOURCES)), emptyMap())
        assertTrue(r.isFailure)
        assertNull(store.get("t"))
    }
}

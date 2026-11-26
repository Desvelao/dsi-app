package app.dsi_app.social.webdav

import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.publish.Artifact
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.DesiredFile
import app.dsi_app.crypto.SecretStore
import app.dsi_app.social.publish.ProviderAccount
import app.dsi_app.social.publish.SetupInput
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.Credentials
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebDavProviderTest {
    private lateinit var server: MockWebServer
    private val seen = mutableListOf<RecordedRequest>()
    private val routes = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    private val store = object : SecretStore {
        val map = mutableMapOf<String, String>()
        override fun put(name: String, value: String) { map[name] = value }
        override fun get(name: String) = map[name]
        override fun delete(name: String) { map.remove(name) }
    }
    private val ids = object : IdSource { override fun next() = "x1"; override fun nowMillis() = 0L }
    private lateinit var provider: WebDavProvider

    @Before fun start() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen += request
                    return routes[request.method + " " + request.path]?.invoke(request) ?: MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        provider = WebDavProvider(OkHttpClient(), store, ids)
    }

    @After fun stop() = server.shutdown()

    private fun root() = server.url("/dav/").toString()
    private fun multistatus(vararg entries: String) = MockResponse().setResponseCode(207).setBody("""<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">${entries.joinToString("")}</d:multistatus>""")
    private fun dir(href: String) = "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>"
    private fun file(href: String, etag: String) = "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:getetag>$etag</d:getetag><d:resourcetype/></d:prop></d:propstat></d:response>"

    private val account get() = ProviderAccount(1, "webdav", "WebDAV", mapOf("url" to root(), "baseUrl" to "https://site.example", "tokenRef" to "t"))

    @Test fun setupChecksTheAddressAndKeepsThePasswordOutOfTheConfig() = runTest {
        routes["PROPFIND /dav/"] = { multistatus(dir("/dav/")) }
        val acc = provider.setup(SetupInput(mapOf("url" to root().trimEnd('/'), "user" to "dani", "password" to "s3cret", "baseUrl" to "https://site.example", "title" to "Dani"))).getOrThrow()
        assertEquals(Credentials.basic("dani", "s3cret"), store.map[acc.config.getValue("tokenRef")])
        assertTrue(!acc.configJson().contains("s3cret"))
        assertEquals("0", seen.first().getHeader("Depth"))
        assertEquals("https://site.example/feeds.rss", provider.publicUrl(acc, "feeds.rss"))
    }

    @Test fun wrongCredentialsAreReportedClearly() = runTest {
        routes["PROPFIND /dav/"] = { MockResponse().setResponseCode(401) }
        val r = provider.setup(SetupInput(mapOf("url" to root(), "user" to "dani", "password" to "bad", "baseUrl" to "https://s.example", "title" to "D")))
        assertTrue(r.exceptionOrNull()!!.message!!.contains("Wrong user name"))
        assertTrue(store.map.isEmpty())
    }

    @Test fun remoteCrawlsCollectionsAndReportsEtags() = runTest {
        store.put("t", Credentials.basic("u", "p"))
        routes["PROPFIND /dav/"] = { multistatus(dir("/dav/"), file("/dav/feeds.rss", "\"e1\""), dir("/dav/assets/")) }
        routes["PROPFIND /dav/assets"] = { multistatus(dir("/dav/assets/"), file("/dav/assets/a%20b.jpg", "\"e2\"")) }
        val remote = provider.remote(account)
        assertEquals(mapOf("feeds.rss" to "e1", "assets/a b.jpg" to "e2"), remote) // bare tokens: quotes and W/ are stripped
        assertEquals(Credentials.basic("u", "p"), seen.first().getHeader("Authorization"))
    }

    @Test fun newFilesCreateFoldersFirstAndUseIfNoneMatch() = runTest {
        store.put("t", Credentials.basic("u", "p"))
        routes["MKCOL /dav/assets"] = { MockResponse().setResponseCode(201) }
        routes["MKCOL /dav/assets/images"] = { MockResponse().setResponseCode(201) }
        routes["PUT /dav/assets/images/a.jpg"] = { MockResponse().setResponseCode(201).setHeader("ETag", "\"n1\"") }
        val cs = ChangeSet(listOf(DesiredFile("assets/images/a.jpg", byteArrayOf(1), Artifact.ASSETS)), emptyList(), emptyList())
        val v = provider.apply(account, cs, emptyMap()).getOrThrow()
        assertEquals(mapOf("assets/images/a.jpg" to "n1"), v)
        assertEquals(listOf("MKCOL /dav/assets", "MKCOL /dav/assets/images", "PUT /dav/assets/images/a.jpg"), seen.map { it.method + " " + it.path })
        assertEquals("*", seen.last().getHeader("If-None-Match"))
    }

    @Test fun editsSendTheEtagAndAChangedServerFileIsAnErrorNotAnOverwrite() = runTest {
        store.put("t", Credentials.basic("u", "p"))
        routes["PUT /dav/feeds.rss"] = { MockResponse().setResponseCode(412) }
        val cs = ChangeSet(listOf(DesiredFile("feeds.rss", byteArrayOf(1), Artifact.FEED)), emptyList(), emptyList())
        val r = provider.apply(account, cs, mapOf("feeds.rss" to "e1"))
        assertEquals("\"e1\"", seen.last().getHeader("If-Match"))
        assertNull(seen.last().getHeader("If-None-Match"))
        assertTrue(r.exceptionOrNull()!!.message!!.contains("changed on the server"))
    }

    @Test fun etagsFromPropfindAndPutCompareEqualWhateverTheQuoting() = runTest {
        // wsgidav: PROPFIND returns the ETag bare, PUT returns it quoted. Both must become the same token.
        store.put("t", Credentials.basic("u", "p"))
        routes["PROPFIND /dav/"] = { multistatus(dir("/dav/"), file("/dav/feeds.rss", "44-9")) }
        routes["PUT /dav/feeds.rss"] = { MockResponse().setResponseCode(204).setHeader("ETag", "\"44-9\"") }
        val listed = provider.remote(account)["feeds.rss"]
        val written = provider.apply(account, ChangeSet(listOf(DesiredFile("feeds.rss", byteArrayOf(1), Artifact.FEED)), emptyList(), emptyList()), mapOf("feeds.rss" to listed))
            .getOrThrow()["feeds.rss"]
        assertEquals(listed, written)
        assertEquals("\"44-9\"", seen.last().getHeader("If-Match"))
        routes["PROPFIND /dav/"] = { multistatus(dir("/dav/"), file("/dav/feeds.rss", "W/\"44-9\"")) }
        assertEquals(listed, provider.remote(account)["feeds.rss"])
    }

    @Test fun deletesAreConditionalToo() = runTest {
        store.put("t", Credentials.basic("u", "p"))
        routes["DELETE /dav/old.md"] = { MockResponse().setResponseCode(204) }
        provider.apply(account, ChangeSet(emptyList(), listOf("old.md"), emptyList()), mapOf("old.md" to "e9")).getOrThrow()
        assertEquals("\"e9\"", seen.last().getHeader("If-Match"))
    }

    @Test fun plainHttpToARemoteHostIsRefused() = runTest {
        val r = provider.setup(SetupInput(mapOf("url" to "http://cloud.example.org/dav", "user" to "u", "password" to "p", "baseUrl" to "https://s.example", "title" to "D")))
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("must start with https://"))
        assertNull(store.get("t"))
    }
}

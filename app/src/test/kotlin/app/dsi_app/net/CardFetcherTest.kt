package app.dsi_app.net

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CardFetcherTest {
    private lateinit var server: MockWebServer
    private val fetcher = CardFetcher(OkHttpClient())

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() = server.shutdown()

    @Test fun shortBodyIsReturnedWithValidators() = runTest {
        server.enqueue(MockResponse().setBody("BEGIN:VCARD\r\nEND:VCARD\r\n").setHeader("ETag", "\"v1\""))
        val r = fetcher.fetch(server.url("/a.vcf").toString()) as FetchResult.Ok
        assertEquals("BEGIN:VCARD\r\nEND:VCARD\r\n", r.body)
        assertEquals("\"v1\"", r.etag)
    }

    @Test fun declaredLatin1CharsetIsUsedWhenBytesAreNotUtf8() = runTest {
        val latin = okio.Buffer().writeString("FN:Jos\u00e9", Charsets.ISO_8859_1)
        server.enqueue(MockResponse().setBody(latin).setHeader("Content-Type", "text/vcard; charset=ISO-8859-1"))
        assertEquals("FN:Jos\u00e9", (fetcher.fetch(server.url("/a.vcf").toString()) as FetchResult.Ok).body)
    }

    @Test fun validUtf8StaysUtf8EvenWithoutACharset() = runTest {
        server.enqueue(MockResponse().setBody("FN:Jos\u00e9"))
        assertEquals("FN:Jos\u00e9", (fetcher.fetch(server.url("/a.vcf").toString()) as FetchResult.Ok).body)
    }

    @Test fun conditionalRequestSendsEtagAndHandles304() = runTest {
        server.enqueue(MockResponse().setResponseCode(304))
        val r = fetcher.fetch(server.url("/a.vcf").toString(), etag = "\"v1\"")
        assertEquals(FetchResult.NotModified, r)
        assertEquals("\"v1\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test fun oversizedBodyIsRejected() = runTest {
        server.enqueue(MockResponse().setBody("x".repeat((CardFetcher.MAX_BYTES + 10).toInt())))
        assertTrue(fetcher.fetch(server.url("/a.vcf").toString()) is FetchResult.Failed)
    }

    @Test fun httpErrorIsReported() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(FetchResult.Failed("HTTP 404"), fetcher.fetch(server.url("/a.vcf").toString()))
    }
}

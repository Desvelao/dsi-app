package app.dsi_app.net

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FetchResult {
    data class Ok(val body: String, val etag: String?, val lastModified: String?) : FetchResult
    data object NotModified : FetchResult
    data class Failed(val reason: String) : FetchResult
}

/** Downloads cards with conditional GET. Certificates are validated by OkHttp's defaults. */
@Singleton
class CardFetcher @Inject constructor(private val client: OkHttpClient) {
    suspend fun fetch(url: String, etag: String? = null, lastModified: String? = null): FetchResult =
        withContext(Dispatchers.IO) {
            val req = try {
                Request.Builder().url(url).header("Accept", "text/vcard, text/x-vcard, text/plain, */*")
                    .apply {
                        etag?.let { header("If-None-Match", it) }
                        lastModified?.let { header("If-Modified-Since", it) }
                    }.build()
            } catch (e: IllegalArgumentException) {
                return@withContext FetchResult.Failed("Not a valid URL")
            }
            try {
                client.newCall(req).execute().use { r ->
                    when {
                        r.code == 304 -> FetchResult.NotModified
                        !r.isSuccessful -> FetchResult.Failed("HTTP ${r.code}")
                        else -> {
                            val body = r.body ?: return@use FetchResult.Failed("Empty response")
                            if (body.contentLength() > MAX_BYTES) return@use FetchResult.Failed("Card is too large")
                            // Read at most MAX_BYTES + 1 so an oversized body is detected without buffering all of it.
                            val bytes = body.source().use { src -> src.request(MAX_BYTES + 1); src.buffer.readByteArray(minOf(src.buffer.size, MAX_BYTES + 1)) }
                            if (bytes.size > MAX_BYTES) FetchResult.Failed("Card is too large")
                            else FetchResult.Ok(decode(bytes, body.contentType()?.charset()), r.header("ETag"), r.header("Last-Modified"))
                        }
                    }
                }
            } catch (e: Exception) {
                FetchResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }

    /** UTF-8 unless the server declares another charset and the bytes are not valid UTF-8 (the card text is what gets signed and checked). */
    private fun decode(bytes: ByteArray, declared: java.nio.charset.Charset?): String {
        val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        return runCatching { utf8.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrElse { String(bytes, declared ?: Charsets.UTF_8) }
    }

    companion object { const val MAX_BYTES = 1_000_000L }
}

@Module
@InstallIn(SingletonComponent::class)
object NetModule {
    @Provides @Singleton
    fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .followSslRedirects(false) // never follow an https -> http downgrade
        .build()
}

package com.nuvio.app.features.addons

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class AddonHttpTextLimitTest {
    private val server = MockWebServer()
    private val url get() = server.url("/manifest.json").toString()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    @Test
    fun `a response under the limit is unchanged`() {
        server.enqueue(MockResponse().setBody("""{"name":"Démo 🎬"}"""))

        assertEquals("""{"name":"Démo 🎬"}""", get())
    }

    @Test
    fun `a response exactly at the limit is complete`() {
        server.enqueue(MockResponse().setBody(text(TextResponseMaxBytes)))
        server.enqueue(MockResponse().setChunkedBody(text(TextResponseMaxBytes), 64 * 1024))

        repeat(2) { assertEquals(TextResponseMaxBytes, get().length) }
    }

    @Test
    fun `a response announced as too large is refused without downloading it`() {
        // Only the headers are ever sent, so reading the body would fail with an IOException.
        server.enqueue(MockResponse().setHeader("Content-Length", TextResponseMaxBytes + 1L))

        assertNull(read(::readResponseBody))
    }

    @Test
    fun `a response with no length is refused once it passes the limit`() {
        server.enqueue(MockResponse().setChunkedBody(text(TextResponseMaxBytes + 1), 64 * 1024))

        assertNull(read(::readResponseBody))
    }

    @Test
    fun `a small compressed response that unpacks past the limit is refused`() {
        val packed = Buffer()
        GzipSink(packed).buffer().use { it.write(text(TextResponseMaxBytes + 1), TextResponseMaxBytes + 1L) }
        check(packed.size < 100_000)
        server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(packed))

        assertNull(read(::readResponseBody))
    }

    @Test
    fun `only the start of an error page is read`() {
        server.enqueue(MockResponse().setResponseCode(503).setChunkedBody(text(TextResponseMaxBytes + 1), 64 * 1024))

        assertEquals(DefaultRawHttpResponseMaxBytes, read(::readErrorBody).length)
    }

    // The messages are Android resources, which don't exist here, so these check only that it fails.
    @Test
    fun `every kind of text request fails over the limit and the next one works`() {
        val requests = listOf<suspend () -> String>(
            { httpGetText(url) },
            { httpPostJson(url, "{}") },
            { httpGetTextWithHeaders(url, mapOf("X-Test" to "1")) },
            { httpPostJsonWithHeaders(url, "{}", mapOf("X-Test" to "1")) },
        )
        requests.forEach { request ->
            server.enqueue(MockResponse().setChunkedBody(text(TextResponseMaxBytes + 1), 64 * 1024))
            server.enqueue(MockResponse().setBody("ok"))

            assertFails { runBlocking { request() } }
            assertEquals("ok", get())
        }
    }

    @Test
    fun `the declared charset is used`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain; charset=ISO-8859-1")
                .setBody(Buffer().write(byteArrayOf(0xe9.toByte()))),
        )

        assertEquals("é", get())
    }

    private fun get(): String = runBlocking { httpGetText(url) }

    private fun <T> read(reader: (ResponseBody?) -> T): T =
        AddonHttpClientProvider.get().newCall(Request.Builder().url(url).build()).execute().use { reader(it.body) }

    private fun text(size: Int): Buffer = Buffer().write(ByteArray(size) { 'a'.code.toByte() })
}

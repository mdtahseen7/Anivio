package com.nuvio.app.features.addons

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Before
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HttpRequestRawTest {
    private val server = MockWebServer()
    private val url get() = server.url("/").toString()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    @Test
    fun `binary bodies are exact and text bodies carry no copy`(): Unit = runBlocking {
        val bytes = byteArrayOf(0, 1, 0x7f, 0x80.toByte(), 0xff.toByte())
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        server.enqueue(MockResponse().setBody("é"))

        assertContentEquals(bytes, httpRequestRaw("POST", url, emptyMap(), "ignored", bodyBytes = bytes).rawBodyBytes)
        assertContentEquals(bytes, server.takeRequest().body.readByteArray())
        assertNull(httpRequestRaw("GET", url, emptyMap(), "").rawBodyBytes)
    }

    @Test
    fun `a truncated body still has its limit applied to the bytes`() = runBlocking {
        server.enqueue(MockResponse().setBody("abcdef"))

        val response = httpRequestRaw("GET", url, emptyMap(), "", maxResponseBodyBytes = 4)

        assertEquals("abcd\n...[truncated]", response.body)
        assertContentEquals("abcd".encodeToByteArray(), response.rawBodyBytes)
    }

    @Test
    fun `cancelling aborts a request waiting for an answer`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val request = launch(Dispatchers.Default) { httpRequestRaw("GET", url, emptyMap(), "", abortOnCancel = true) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

        assertTrue(measureTimeMillis { request.cancelAndJoin() } < 1_000)
    }

    @Test
    fun `cancelling aborts a request in the middle of its body`() = runBlocking {
        server.enqueue(MockResponse().setBody("x".repeat(1_000)).throttleBody(10, 1, TimeUnit.SECONDS))
        val request = launch(Dispatchers.Default) { httpRequestRaw("GET", url, emptyMap(), "", abortOnCancel = true) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        delay(200)

        assertTrue(measureTimeMillis { request.cancelAndJoin() } < 1_000)
    }

    @Test
    fun `a timeout is reported as a timeout and a broken connection as an error`(): Unit = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertFailsWith<TimeoutCancellationException> { withTimeout(300) { httpRequestRaw("GET", url, emptyMap(), "", abortOnCancel = true) } }

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY).setBody("x".repeat(1_000)))
        assertFailsWith<IOException> { httpRequestRaw("GET", url, emptyMap(), "", abortOnCancel = true) }
    }

    @Test
    fun `other requests still finish when their caller goes away`() = runBlocking {
        server.enqueue(MockResponse().setBody("x".repeat(100)).throttleBody(25, 100, TimeUnit.MILLISECONDS))
        val request = launch(Dispatchers.Default) { httpRequestRaw("POST", url, emptyMap(), "progress") }
        assertEquals("progress", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).body.readUtf8())

        // The response takes about 300 ms, and the call is left to read all of it.
        assertTrue(measureTimeMillis { request.cancelAndJoin() } >= 100)
    }
}

package com.nuvio.app.core.network

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class NetworkErrorInterceptorTest {
    private val sslError = SSLException("Failed to create SSL_CTX")

    @Test
    fun aWrappedSslErrorBecomesAFailedRequest() {
        assertSame(sslError, assertFailsWith<SSLException> { execute(RuntimeException(sslError)) })
    }

    @Test
    fun aDeeplyWrappedSslErrorBecomesAFailedRequest() {
        val error = RuntimeException(IllegalStateException(sslError))
        assertSame(sslError, assertFailsWith<SSLException> { execute(error) })
    }

    @Test
    fun otherRuntimeErrorsAreNotHidden() {
        val error = IllegalStateException("bug")
        assertSame(error, assertFailsWith<IllegalStateException> { execute(error) })
    }

    @Test
    fun anAsynchronousRequestReportsTheErrorInsteadOfCrashingItsThread() {
        val uncaught = CompletableFuture<Throwable>()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught.complete(error) }
        try {
            val result = CompletableFuture<Response>()
            client(RuntimeException(sslError)).newCall(request).enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        result.completeExceptionally(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        result.complete(response)
                    }
                },
            )
            val error = assertFailsWith<ExecutionException> { result.get(5, TimeUnit.SECONDS) }
            assertIs<SSLException>(error.cause)
            assertFailsWith<java.util.concurrent.TimeoutException> { uncaught.get(200, TimeUnit.MILLISECONDS) }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    private val request = Request.Builder().url("https://example.invalid/").build()

    private fun execute(error: RuntimeException): Response = client(error).newCall(request).execute()

    /** The second interceptor stands in for Android's TLS code failing while it sets up the connection. */
    private fun client(error: RuntimeException) = OkHttpClient.Builder()
        .addInterceptor(NetworkErrorInterceptor())
        .addInterceptor { throw error }
        .build()
}

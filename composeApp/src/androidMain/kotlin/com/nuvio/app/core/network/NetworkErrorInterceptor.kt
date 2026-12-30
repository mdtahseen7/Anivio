package com.nuvio.app.core.network

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Turns runtime exceptions that wrap a network error into that network error.
 *
 * Android's TLS code can throw a RuntimeException around an SSLException while a connection is being
 * set up. OkHttp only treats an IOException as a failed request; on an asynchronous call it rethrows
 * anything else on its own thread, which closes the app.
 */
internal class NetworkErrorInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        try {
            chain.proceed(chain.request())
        } catch (error: RuntimeException) {
            throw error.networkCause() ?: error
        }

    private fun Throwable.networkCause(): IOException? =
        generateSequence(cause) { it.cause }.take(MAX_CAUSE_DEPTH).filterIsInstance<IOException>().firstOrNull()

    private companion object {
        const val MAX_CAUSE_DEPTH = 8
    }
}

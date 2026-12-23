package com.nuvio.app.features.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.app.core.diagnostics.SentryNetworkBreadcrumbInterceptor
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.core.network.NetworkErrorInterceptor
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

internal object PlayerPlaybackNetworking {
    private val DEFAULT_STREAM_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36",
    )

    internal const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** Sent once in place of a browser User-Agent that a host turned away. */
    internal const val FALLBACK_USER_AGENT = "Anivio"
    internal val UA_REJECTION_CODES = setOf(403, 428)
    private const val FALLBACK_UA_HOSTS_MAX = 64

    /**
     * Hosts that turned a browser User-Agent away and accepted [FALLBACK_USER_AGENT], so the next
     * range or segment request doesn't fail first. In memory only, and bounded.
     */
    private val fallbackUaHosts: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    internal val userAgentFallbackInterceptor: Interceptor = UserAgentFallbackInterceptor()

    private val trustAllManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val playbackHostnameVerifier = HostnameVerifier { _, _ -> true }

    private val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAllManager), SecureRandom())
        }
    }

    private val playbackHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .addInterceptor(userAgentFallbackInterceptor)
            .sslSocketFactory(sslContext.socketFactory, trustAllManager)
            .hostnameVerifier(playbackHostnameVerifier)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(NetworkErrorInterceptor())
            .addInterceptor(SentryNetworkBreadcrumbInterceptor())
            .build()
    }

    private val loopbackPlaybackHttpClient: OkHttpClient by lazy {
        playbackHttpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val requestChain = if (isLoopbackHost(request.url.host)) {
                    chain.withReadTimeout(65, TimeUnit.SECONDS)
                } else {
                    chain
                }
                requestChain.proceed(request)
            }
            .build()
    }

    fun createHttpDataSourceFactory(
        defaultHeaders: Map<String, String> = emptyMap(),
        useLongReadTimeout: Boolean = false,
    ): DataSource.Factory {
        val requestHeaders = sanitizeHeaders(defaultHeaders)
        val baseClient = if (useLongReadTimeout) loopbackPlaybackHttpClient else playbackHttpClient
        val client = requestHeaders.headerValue("Authorization")?.let { authorization ->
            baseClient.newBuilder()
                .addNetworkInterceptor { chain ->
                    val request = chain.request()
                    if (request.header("Authorization") == null) {
                        chain.proceed(
                            request.newBuilder()
                                .header("Authorization", authorization)
                                .build()
                        )
                    } else {
                        chain.proceed(request)
                    }
                }
                .build()
        } ?: baseClient

        return OkHttpDataSource.Factory(client).apply {
            setDefaultRequestProperties(requestHeaders)
            if (requestHeaders.headerValue("User-Agent") == null) {
                setUserAgent(DEFAULT_USER_AGENT)
            }
        }
    }

    fun createDataSourceFactory(
        context: Context,
        defaultHeaders: Map<String, String> = emptyMap(),
        useLongReadTimeout: Boolean = false,
    ): DataSource.Factory {
        return DefaultDataSource.Factory(
            context,
            createHttpDataSourceFactory(defaultHeaders, useLongReadTimeout),
        )
    }

    fun openConnection(
        url: String,
        headers: Map<String, String>,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        range: String? = null,
    ): HttpURLConnection {
        val mergedHeaders = withDefaultUserAgent(headers)
        return (URL(url).openConnection() as HttpURLConnection).apply {
            if (this is HttpsURLConnection) {
                sslSocketFactory = sslContext.socketFactory
                hostnameVerifier = playbackHostnameVerifier
            }
            instanceFollowRedirects = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            requestMethod = method
            setRequestProperty("User-Agent", mergedHeaders.headerValue("User-Agent") ?: DEFAULT_USER_AGENT)
            mergedHeaders.forEach { (key, value) ->
                if (key.equals("Range", ignoreCase = true)) return@forEach
                if (key.equals("User-Agent", ignoreCase = true)) return@forEach
                setRequestProperty(key, value)
            }
            range?.let { setRequestProperty("Range", it) }
        }
    }

    internal fun isBrowserUserAgent(userAgent: String?): Boolean =
        userAgent?.trim()?.startsWith("Mozilla/", ignoreCase = true) == true

    internal fun effectiveUserAgent(headers: Map<String, String>): String =
        headers.headerValue("User-Agent")?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_USER_AGENT

    /** A solved Cloudflare check is tied to the browser User-Agent that solved it, so that one stays. */
    private fun canReplaceUserAgent(userAgent: String?, cookie: String?): Boolean =
        isBrowserUserAgent(userAgent) && cookie?.contains("cf_clearance=") != true

    private fun canReplaceUserAgent(headers: Map<String, String>): Boolean =
        canReplaceUserAgent(effectiveUserAgent(headers), headers.headerValue("Cookie"))

    internal fun withFallbackUserAgent(headers: Map<String, String>): Map<String, String> =
        headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) } + ("User-Agent" to FALLBACK_USER_AGENT)

    internal fun shouldRetryWithFallbackUserAgent(
        httpStatus: Int?,
        headers: Map<String, String>,
        alreadyRetried: Boolean,
    ): Boolean = !alreadyRetried && httpStatus in UA_REJECTION_CODES && canReplaceUserAgent(headers)

    /** [headers], with the User-Agent that [url]'s host is known to accept. */
    internal fun resolvePlaybackHeadersForUrl(url: String, headers: Map<String, String>): Map<String, String> =
        if (isFallbackUserAgentHost(url) && canReplaceUserAgent(headers)) withFallbackUserAgent(headers) else headers

    // A downloaded file has no host, and the set throws when it is asked for null.
    internal fun isFallbackUserAgentHost(url: String): Boolean = url.httpHost()?.let(fallbackUaHosts::contains) ?: false

    internal fun rememberFallbackUserAgentHost(url: String) {
        url.httpHost()?.let(::rememberFallbackHostName)
    }

    internal fun forgetFallbackUserAgentHost(url: String) {
        url.httpHost()?.let(fallbackUaHosts::remove)
    }

    internal fun clearFallbackUserAgentHostsForTest() = fallbackUaHosts.clear()

    private fun rememberFallbackHostName(rawHost: String) {
        val host = rawHost.lowercase(Locale.ROOT)
        if (isLoopbackHost(host)) return
        if (fallbackUaHosts.size >= FALLBACK_UA_HOSTS_MAX) fallbackUaHosts.clear()
        fallbackUaHosts.add(host)
    }

    private fun String.httpHost(): String? = toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT)

    /** Retries once with [FALLBACK_USER_AGENT] when a host answers 403/428 to a browser User-Agent. */
    internal class UserAgentFallbackInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (!canReplaceUserAgent(request.header("User-Agent"), request.header("Cookie"))) {
                return chain.proceed(request)
            }
            val host = request.url.host.lowercase(Locale.ROOT)
            if (host in fallbackUaHosts) {
                val response = chain.proceed(request.withFallbackUserAgent())
                if (response.code !in UA_REJECTION_CODES) return response
                fallbackUaHosts.remove(host)
                response.close()
                return chain.proceed(request)
            }

            val response = chain.proceed(request)
            if (response.code !in UA_REJECTION_CODES) return response
            // The host that answered, which a redirect may have changed.
            val rejectedHost = response.request.url.host
            response.close()
            val retry = chain.proceed(request.withFallbackUserAgent())
            if (retry.isSuccessful) rememberFallbackHostName(rejectedHost)
            return retry
        }

        private fun Request.withFallbackUserAgent(): Request =
            newBuilder().header("User-Agent", FALLBACK_USER_AGENT).build()
    }

    private fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapNotNull { (rawKey, rawValue) ->
            val key = rawKey.trim()
            val value = rawValue.trim()
            if (key.isBlank() || value.isBlank() || key.equals("Range", ignoreCase = true)) {
                null
            } else {
                key to value
            }
        }.toMap()

    private fun isLoopbackHost(host: String): Boolean = when (host.lowercase(Locale.ROOT)) {
        "127.0.0.1", "localhost", "::1", "[::1]" -> true
        else -> false
    }

    private fun withDefaultUserAgent(headers: Map<String, String>): Map<String, String> {
        val sanitized = sanitizeHeaders(headers)
        if (sanitized.headerValue("User-Agent") != null) return sanitized
        return DEFAULT_STREAM_HEADERS + sanitized
    }

    private fun Map<String, String>.headerValue(name: String): String? =
        entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }?.value
}

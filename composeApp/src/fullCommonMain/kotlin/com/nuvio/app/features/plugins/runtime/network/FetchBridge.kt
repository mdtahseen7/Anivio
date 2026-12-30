package com.nuvio.app.features.plugins.runtime.network

import co.touchlab.kermit.Logger
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListRateLimitedException
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.plugins.runtime.host.HostModule
import com.nuvio.app.features.plugins.runtime.host.PluginEventLoop
import io.ktor.http.Url
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val MAX_FETCH_HEADER_VALUE_CHARS = 8 * 1024
private const val FETCH_TRUNCATION_SUFFIX = "\n...[truncated]"

internal class FetchBridge(private val eventLoop: PluginEventLoop) : HostModule {
    private val log = Logger.withTag("PluginRuntime")
    private val json = Json { ignoreUnknownKeys = true }

    override fun register(runtime: QuickJs) {
        runtime.function("__native_fetch") { args ->
            val url = args.getOrNull(0)?.toString() ?: ""
            val method = args.getOrNull(1)?.toString() ?: "GET"
            val headersJson = args.getOrNull(2)?.toString() ?: "{}"
            val bodyKind = args.getOrNull(3)?.toString() ?: "text"
            val body = args.getOrNull(4)?.toString() ?: ""
            val followRedirects = args.getOrNull(5) as? Boolean ?: true
            eventLoop.startRequest {
                try {
                    performNativeFetch(url, method, headersJson, bodyKind, body, followRedirects)
                } catch (t: Throwable) {
                    currentCoroutineContext().ensureActive()
                    log.e(t) { "Fetch bridge error for $method $url" }
                    JsonObject(
                        mapOf(
                            "ok" to JsonPrimitive(false),
                            "status" to JsonPrimitive(0),
                            "statusText" to JsonPrimitive(t.message ?: "Fetch failed"),
                            "url" to JsonPrimitive(url),
                            "body" to JsonPrimitive(""),
                            "bodyBase64" to JsonNull,
                            "headers" to JsonObject(emptyMap()),
                        ),
                    ).toString()
                }
            }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun performNativeFetch(
        url: String,
        method: String,
        headersJson: String,
        bodyKind: String,
        body: String,
        followRedirects: Boolean,
    ): String {
        val headers = parseHeaders(headersJson).toMutableMap()
        if (!headers.containsKey("User-Agent")) {
            headers["User-Agent"] = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        }

        val requestBytes = if (bodyKind == "base64") Base64.decode(body) else null
        val send: suspend () -> RawHttpResponse = {
            httpRequestRaw(
                method = method,
                url = url,
                headers = headers,
                body = if (requestBytes == null) body else "",
                followRedirects = followRedirects,
                bodyBytes = requestBytes,
                abortOnCancel = true,
            )
        }
        val host = runCatching { Url(url).host }.getOrNull()
        val response = if (host.equals("graphql.anilist.co", ignoreCase = true)) {
            try {
                AniListClient.sendThrottled(send)
            } catch (_: AniListRateLimitedException) {
                RawHttpResponse(429, "Too Many Requests", url, "", emptyMap())
            }
        } else {
            send()
        }

        val responseHeaders = response.headers.mapKeys { (key, _) -> key.lowercase() }
            .mapValues { (_, value) -> truncateString(value, MAX_FETCH_HEADER_VALUE_CHARS) }
        val result = JsonObject(
            mapOf(
                "ok" to JsonPrimitive(response.status in 200..299),
                "status" to JsonPrimitive(response.status),
                "statusText" to JsonPrimitive(response.statusText),
                "url" to JsonPrimitive(response.url),
                "body" to JsonPrimitive(response.body),
                "bodyBase64" to (response.rawBodyBytes?.let { JsonPrimitive(Base64.encode(it)) } ?: JsonNull),
                "headers" to JsonObject(responseHeaders.mapValues { JsonPrimitive(it.value) }),
            ),
        )
        return result.toString()
    }

    private fun parseHeaders(headersJson: String): Map<String, String> {
        return runCatching {
            val obj = json.parseToJsonElement(headersJson) as? JsonObject ?: JsonObject(emptyMap())
            obj.entries
                .mapNotNull { (key, value) ->
                    value.jsonPrimitive.contentOrNull?.let { key to it }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun truncateString(value: String, maxChars: Int): String {
        if (value.length <= maxChars) return value
        val end = maxChars - FETCH_TRUNCATION_SUFFIX.length
        if (end <= 0) return FETCH_TRUNCATION_SUFFIX.take(maxChars)
        return value.substring(0, end) + FETCH_TRUNCATION_SUFFIX
    }
}

package com.nuvio.app.features.addons

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.diagnostics.SentryNetworkBreadcrumbInterceptor
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.core.network.NetworkErrorInterceptor
import com.nuvio.app.features.cloudflare.CfClearanceRepository
import com.nuvio.app.features.cloudflare.isCloudflareChallenge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.network_empty_response_body
import nuvio.composeapp.generated.resources.network_request_failed_http
import nuvio.composeapp.generated.resources.network_response_too_large
import org.jetbrains.compose.resources.getString
import okhttp3.Cache
import okhttp3.Call
import okhttp3.ResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.Proxy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.text.Charsets
import java.util.concurrent.TimeUnit

actual object AddonStorage {
    private const val preferencesName = "nuvio_addons"
    private const val addonUrlsKey = "installed_manifest_urls"
    private const val addonEnabledStatesKey = "installed_manifest_enabled_states"
    private const val addonFailureReasonsKey = "installed_manifest_failure_reasons"
    private const val preferredAddonUrlsKey = "preferred_addon_urls"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadInstalledAddonUrls(profileId: Int): List<String> =
        preferences
            ?.getString("${addonUrlsKey}_$profileId", null)
            .orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

    actual fun saveInstalledAddonUrls(profileId: Int, urls: List<String>) {
        preferences
            ?.edit()
            ?.putString("${addonUrlsKey}_$profileId", urls.joinToString(separator = "\n"))
            ?.apply()
    }

    actual fun loadAddonEnabledStates(profileId: Int): Map<String, Boolean> =
        preferences
            ?.getString("${addonEnabledStatesKey}_$profileId", null)
            .orEmpty()
            .lineSequence()
            .mapNotNull(::parseEnabledStateLine)
            .toMap()

    actual fun saveAddonEnabledStates(profileId: Int, states: Map<String, Boolean>) {
        val payload = states.entries.joinToString(separator = "\n") { (url, enabled) ->
            "$url\t$enabled"
        }
        preferences
            ?.edit()
            ?.putString("${addonEnabledStatesKey}_$profileId", payload)
            ?.apply()
    }

    actual fun loadAddonFailureReasons(profileId: Int): Map<String, String> =
        preferences
            ?.getString("${addonFailureReasonsKey}_$profileId", null)
            .orEmpty()
            .lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('\t')
                if (separator <= 0) null else {
                    val url = line.substring(0, separator).trim()
                    val reason = line.substring(separator + 1).trim()
                    url.takeIf { it.isNotEmpty() }?.let { it to reason }
                }
            }
            .toMap()

    actual fun saveAddonFailureReasons(profileId: Int, reasons: Map<String, String>) {
        val payload = reasons.entries.joinToString(separator = "\n") { (url, reason) ->
            "$url\t${reason.replace("\n", " ")}"
        }
        preferences
            ?.edit()
            ?.putString("${addonFailureReasonsKey}_$profileId", payload)
            ?.apply()
    }

    actual fun loadPreferredAddonUrls(profileId: Int): Map<String, List<String>> =
        preferences
            ?.getString("${preferredAddonUrlsKey}_$profileId", null)
            .orEmpty()
            .lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('\t')
                if (separator <= 0) null else {
                    val type = line.substring(0, separator).trim()
                    val urls = line.substring(separator + 1)
                        .split('|')
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                    type.takeIf { it.isNotEmpty() }?.let { it to urls }
                }
            }
            .toMap()

    actual fun savePreferredAddonUrls(profileId: Int, preferences: Map<String, List<String>>) {
        val payload = preferences.entries.joinToString(separator = "\n") { (type, urls) ->
            "$type\t${urls.joinToString("|")}"
        }
        this.preferences
            ?.edit()
            ?.putString("${preferredAddonUrlsKey}_$profileId", payload)
            ?.apply()
    }
}

internal actual fun clearAddonHttpCache() {
    AddonHttpClientProvider.clearCache()
}

private fun parseEnabledStateLine(line: String): Pair<String, Boolean>? {
    val url = line.substringBefore("\t").trim().takeIf { it.isNotEmpty() } ?: return null
    val rawEnabled = line.substringAfter("\t", "true").trim().lowercase()
    val enabled = when (rawEnabled) {
        "false" -> false
        else -> true
    }
    return url to enabled
}

internal object AddonHttpClientProvider {
    private const val cacheSizeBytes = 50L * 1024L * 1024L
    private var client = buildAddonHttpClient()

    fun initialize(context: Context) {
        if (client.cache != null) return
        client = buildAddonHttpClient(
            cache = Cache(
                directory = File(context.cacheDir, "addon_http"),
                maxSize = cacheSizeBytes,
            ),
        )
    }

    fun get(): OkHttpClient = client

    fun clearCache() {
        client.cache?.evictAll()
    }
}

private fun buildAddonHttpClient(cache: Cache? = null): OkHttpClient =
    OkHttpClient.Builder()
        .dns(IPv4FirstDns())
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(NetworkErrorInterceptor())
        .addInterceptor(SentryNetworkBreadcrumbInterceptor())
        .proxy(Proxy.NO_PROXY)
        .apply {
            if (cache != null) {
                cache(cache)
            }
        }
        .build()

private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

private data class LimitedReadResult(
    val bytes: ByteArray,
    val truncated: Boolean,
)

private fun requestAllowsBody(method: String): Boolean =
    when (method.uppercase()) {
        "POST", "PUT", "PATCH", "DELETE" -> true
        else -> false
    }

private fun Map<String, String>.withoutAcceptEncoding(): Map<String, String> =
    entries
        .filterNot { (key, _) -> key.equals("Accept-Encoding", ignoreCase = true) }
        .associate { (key, value) -> key to value }

private fun Map<String, String>.getHeaderIgnoreCase(name: String): String? =
    entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }?.value

private fun readAtMostBytes(stream: InputStream, maxBytes: Int): LimitedReadResult {
    val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
    val buffer = ByteArray(8 * 1024)
    var remaining = maxBytes
    var truncated = false

    while (remaining > 0) {
        val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
        if (read <= 0) break
        out.write(buffer, 0, read)
        remaining -= read
    }

    if (remaining == 0) {
        truncated = stream.read() != -1
    }

    return LimitedReadResult(out.toByteArray(), truncated)
}

/** [rawBytes] is null when [text] already carries the same information. */
private class LimitedBody(val text: String, val rawBytes: ByteArray?)

private fun readResponseBodyLimited(body: ResponseBody?, maxBytes: Int): LimitedBody {
    if (body == null) return LimitedBody("", null)
    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    val readResult = body.byteStream().use { stream ->
        readAtMostBytes(stream, maxBytes.coerceAtLeast(0))
    }

    val decoded = try {
        String(readResult.bytes, charset)
    } catch (_: Exception) {
        String(readResult.bytes, Charsets.UTF_8)
    }

    val lossless = isLosslessUtf8(decoded, isUtf8 = charset == Charsets.UTF_8, truncated = readResult.truncated)
    return LimitedBody(
        text = if (readResult.truncated) "$decoded\n...[truncated]" else decoded,
        rawBytes = if (lossless) null else readResult.bytes,
    )
}

/**
 * The most a manifest, catalog, plugin file or other text response may hold once decompressed. The
 * largest one the app is known to load, Fribb's anime list, is about 6 MB.
 */
internal const val TextResponseMaxBytes = 16 * 1024 * 1024

private fun decodeText(body: ResponseBody, bytes: ByteArray): String =
    runCatching {
        val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        String(bytes, charset)
    }.getOrElse {
        String(bytes, Charsets.UTF_8)
    }

/**
 * Reads a whole text body, or returns null if it's over [TextResponseMaxBytes]. It isn't cut off,
 * because callers parse the text or save it as plugin code, and half of either is worse than none.
 */
internal fun readResponseBody(body: ResponseBody?): String? {
    if (body == null) return ""
    // The announced length saves a pointless download. It can be missing or wrong, so count as well.
    if (body.contentLength() > TextResponseMaxBytes) return null
    val result = readAtMostBytes(body.byteStream(), TextResponseMaxBytes)
    return if (result.truncated) null else decodeText(body, result.bytes)
}

/** Reads the start of an error page, which is all that's needed to recognise it. */
internal fun readErrorBody(body: ResponseBody?): String =
    if (body == null) "" else decodeText(body, readAtMostBytes(body.byteStream(), DefaultRawHttpResponseMaxBytes).bytes)

/**
 * Runs this call on the current (IO) thread and aborts it if the coroutine is cancelled, even while
 * the thread is blocked waiting for the server or reading the body.
 */
private suspend fun <T> Call.executeCancellable(block: (Response) -> T): T = coroutineScope {
    val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            // Also runs once the call has finished, when there is nothing left to abort.
            if (this@coroutineScope.coroutineContext[Job]?.isCancelled == true) cancel()
        }
    }
    try {
        execute().use(block)
    } catch (error: IOException) {
        // An aborted call fails like a broken connection. Report it as the cancellation it was.
        currentCoroutineContext().ensureActive()
        throw error
    } finally {
        watcher.cancel()
    }
}

/**
 * Merges a stored Cloudflare clearance (cookie + its matching User-Agent) into [headers] when the
 * setting is on and a fresh token exists for [url]'s host. The clearance values override any
 * Cookie/User-Agent the caller supplied, since cf_clearance is bound to that exact UA.
 */
private fun applyCfClearance(url: String, headers: Map<String, String>): Map<String, String> {
    val cf = CfClearanceRepository.freshClearanceHeadersFor(url) ?: return headers
    val base = headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Cookie", true) }
    return base + mapOf("User-Agent" to cf.userAgent, "Cookie" to cf.cookie)
}

private suspend fun executeTextRequest(
    method: String,
    url: String,
    headers: Map<String, String> = emptyMap(),
    body: String = "",
): String = withContext(Dispatchers.IO) {
    val normalizedMethod = method.uppercase()
    val sanitizedHeaders = applyCfClearance(url, headers.withoutAcceptEncoding())
    val builder = Request.Builder().url(url)
    sanitizedHeaders.forEach { (key, value) ->
        builder.header(key, value)
    }

    val request = if (requestAllowsBody(normalizedMethod)) {
        val contentType = sanitizedHeaders.getHeaderIgnoreCase("Content-Type")
            ?: if (normalizedMethod == "POST") "application/x-www-form-urlencoded" else "application/json"
        // Preserve exact media type and avoid implicit charset rewriting used in signed APIs like MovieBox.
        val requestBody = body.toByteArray(Charsets.UTF_8).toRequestBody(contentType.toMediaType())
        builder.method(normalizedMethod, requestBody)
    } else {
        builder.method(normalizedMethod, null)
    }.build()

    AddonHttpClientProvider.get().newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            if (isCloudflareChallenge(response.code, readErrorBody(response.body))) {
                CfClearanceRepository.noteChallengeHost(url)
            }
            error(runBlocking { getString(Res.string.network_request_failed_http, response.code) })
        }
        val payload = readResponseBody(response.body)
            ?: error(runBlocking { getString(Res.string.network_response_too_large, TextResponseMaxBytes / (1024 * 1024)) })
        if (payload.isBlank()) {
            throw IllegalStateException(runBlocking { getString(Res.string.network_empty_response_body) })
        }
        payload
    }
}

actual suspend fun httpGetText(url: String): String =
    executeTextRequest(
        method = "GET",
        url = url,
        headers = mapOf("Accept" to "application/json"),
    )

actual suspend fun httpPostJson(url: String, body: String): String =
    executeTextRequest(
        method = "POST",
        url = url,
        headers = mapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/json",
        ),
        body = body,
    )

actual suspend fun httpGetTextWithHeaders(
    url: String,
    headers: Map<String, String>,
): String =
    executeTextRequest(
        method = "GET",
        url = url,
        headers = mapOf("Accept" to "application/json") + headers,
    )

actual suspend fun httpPostJsonWithHeaders(
    url: String,
    body: String,
    headers: Map<String, String>,
): String =
    executeTextRequest(
        method = "POST",
        url = url,
        headers = mapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/json",
        ) + headers,
        body = body,
    )

actual suspend fun httpRequestRaw(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String,
    followRedirects: Boolean,
    maxResponseBodyBytes: Int,
    bodyBytes: ByteArray?,
    abortOnCancel: Boolean,
): RawHttpResponse =
    withContext(Dispatchers.IO) {
        val normalizedMethod = method.uppercase()
        val sanitizedHeaders = applyCfClearance(url, headers.withoutAcceptEncoding())
        val builder = Request.Builder().url(url)
        sanitizedHeaders.forEach { (key, value) ->
            builder.header(key, value)
        }

        val request = if (requestAllowsBody(normalizedMethod)) {
            val contentType = sanitizedHeaders.getHeaderIgnoreCase("Content-Type")
                ?: if (normalizedMethod == "POST") "application/x-www-form-urlencoded" else "application/json"
            val requestBody = (bodyBytes ?: body.toByteArray(Charsets.UTF_8)).toRequestBody(contentType.toMediaType())
            builder.method(normalizedMethod, requestBody)
        } else {
            builder.method(normalizedMethod, null)
        }.build()

        val client = if (followRedirects) {
            AddonHttpClientProvider.get()
        } else {
            AddonHttpClientProvider.get().newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }

        val readResponse = { response: Response ->
            val limitedBody = readResponseBodyLimited(response.body, maxResponseBodyBytes)
            val responseBody = limitedBody.text
            if (isCloudflareChallenge(response.code, responseBody)) {
                CfClearanceRepository.noteChallengeHost(url)
            }
            RawHttpResponse(
                status = response.code,
                statusText = response.message,
                url = response.request.url.toString(),
                body = responseBody,
                headers = response.headers.toMultimap().mapValues { (_, values) ->
                    values.joinToString(",")
                }.mapKeys { (name, _) ->
                    name.lowercase()
                },
                rawBodyBytes = limitedBody.rawBytes,
            )
        }
        val call = client.newCall(request)
        if (abortOnCancel) call.executeCancellable(readResponse) else call.execute().use(readResponse)
    }

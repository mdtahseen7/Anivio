package com.nuvio.app.features.addons

internal expect object AddonStorage {
    fun loadInstalledAddonUrls(profileId: Int): List<String>
    fun saveInstalledAddonUrls(profileId: Int, urls: List<String>)
    fun loadAddonEnabledStates(profileId: Int): Map<String, Boolean>
    fun saveAddonEnabledStates(profileId: Int, states: Map<String, Boolean>)
    fun loadAddonFailureReasons(profileId: Int): Map<String, String>
    fun saveAddonFailureReasons(profileId: Int, reasons: Map<String, String>)
    fun loadPreferredAddonUrls(profileId: Int): Map<String, List<String>>
    fun savePreferredAddonUrls(profileId: Int, preferences: Map<String, List<String>>)
}

internal expect fun clearAddonHttpCache()

data class RawHttpResponse(
    val status: Int,
    val statusText: String,
    val url: String,
    val body: String,
    val headers: Map<String, String>,
    /** The bytes as received. Set only when they can't be recovered from [body], as with images or keys. */
    val rawBodyBytes: ByteArray? = null,
)

/** Whether encoding [text] as UTF-8 gives back exactly the bytes it was decoded from. */
internal fun isLosslessUtf8(text: String, isUtf8: Boolean, truncated: Boolean = false): Boolean =
    isUtf8 && !truncated && '\uFFFD' !in text

/** Default safety limit for generic and plugin-provided HTTP responses. */
internal const val DefaultRawHttpResponseMaxBytes = 1024 * 1024

expect suspend fun httpGetText(url: String): String

expect suspend fun httpPostJson(url: String, body: String): String

expect suspend fun httpGetTextWithHeaders(
    url: String,
    headers: Map<String, String>,
): String

expect suspend fun httpPostJsonWithHeaders(
    url: String,
    body: String,
    headers: Map<String, String>,
): String

expect suspend fun httpRequestRaw(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String,
    followRedirects: Boolean = true,
    maxResponseBodyBytes: Int = DefaultRawHttpResponseMaxBytes,
    /** Sent exactly as given, in place of [body]. */
    bodyBytes: ByteArray? = null,
    /**
     * Drops the connection as soon as the caller is cancelled. Off by default, so that a write such as
     * a progress update still reaches the server when the screen that sent it closes.
     */
    abortOnCancel: Boolean = false,
): RawHttpResponse

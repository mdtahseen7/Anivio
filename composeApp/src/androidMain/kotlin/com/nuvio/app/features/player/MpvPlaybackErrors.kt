package com.nuvio.app.features.player

import java.util.Locale

private val MPV_HTTP_ERROR_REGEX = Regex("HTTP error (\\d{3})", RegexOption.IGNORE_CASE)

/** The HTTP status in mpv's log ("https: HTTP error 403 Forbidden"); its end-file event has none. */
internal class MpvErrorLog {
    @Volatile
    private var status: Int? = null

    fun clear() {
        status = null
    }

    fun onLog(text: String) {
        MPV_HTTP_ERROR_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { status = it }
    }

    fun httpStatus(): Int? = status
}

private const val EARLY_END_MIN_REMAINING_MS = 60_000L
private const val EARLY_END_MAX_FRACTION = 0.9

/**
 * libmpv ends the file when a stream's connection is gone for good. More than a minute and a tenth
 * of the running time away from the end, that is a broken stream, not a finished episode.
 */
internal fun isEarlyMpvEnd(sourceUrl: String?, positionMs: Long, durationMs: Long): Boolean =
    sourceUrl?.startsWith("http", ignoreCase = true) == true &&
        durationMs > 0L &&
        durationMs - positionMs > EARLY_END_MIN_REMAINING_MS &&
        positionMs < durationMs * EARLY_END_MAX_FRACTION

/** The loadfile option that opens a file at [positionMs], or else at [fraction] of its length. */
internal fun mpvStartOption(positionMs: Long, fraction: Float?): String? = when {
    positionMs > 0L -> String.format(Locale.US, "start=%.3f", positionMs / 1000.0)
    fraction != null -> String.format(Locale.US, "start=%.4f%%", fraction * 100f)
    else -> null
}

/** [headers] for mpv's http-header-fields list, whose separator and escape have to be escaped. */
internal fun mpvHeaderFields(headers: Map<String, String>): String =
    headers
        .filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        .map { (key, value) -> "$key: $value".replace("\\", "\\\\").replace(",", "\\,") }
        .joinToString(",")

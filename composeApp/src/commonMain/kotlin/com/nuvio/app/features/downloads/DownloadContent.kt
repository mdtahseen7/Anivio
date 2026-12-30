package com.nuvio.app.features.downloads

import kotlinx.coroutines.CancellationException

/** How much of a file is enough to tell what it is. */
internal const val DOWNLOAD_START_LENGTH = 512

/** No playlist or error page is larger, so a larger file is never mistaken for one. */
internal const val MAX_TEXT_DOWNLOAD_BYTES = 4L * 1024L * 1024L

internal enum class DownloadContent { Video, HlsPlaylist, NotVideo }

/**
 * Tells what a server sent from the [start] of it, because a link often doesn't say: one that goes
 * through a proxy can end in anything. Every video format has bytes near its start that no text has.
 */
internal fun downloadContentOf(start: ByteArray): DownloadContent {
    val isText = start.none { byte -> byte in 0..31 && byte.toInt().toChar() !in "\t\n\r\u000C" }
    if (!isText) return DownloadContent.Video
    val text = start.decodeToString().trimStart('\uFEFF', ' ', '\t', '\n', '\r')
    return if (text.startsWith("#EXTM3U")) DownloadContent.HlsPlaylist else DownloadContent.NotVideo
}

/** True for a link to a playlist file. A link can lead to a playlist without showing it. */
internal fun String.isHlsPlaylistUrl(): Boolean = pathExtension() == "m3u8"

/** Also true when the playlist is named further on, as in `/proxy?url=https%3A%2F%2Fhost%2Fmaster.m3u8`. */
internal fun String.mentionsHlsPlaylist(): Boolean = playlistName.containsMatchIn(this)

private val playlistName = Regex("\\.m3u8(?![a-z0-9])", RegexOption.IGNORE_CASE)

/** Asks the server for the start of the file where the link doesn't tell. */
internal suspend fun String.leadsToHlsPlaylist(headers: Map<String, String>): Boolean {
    if (isHlsPlaylistUrl()) return true
    if (videoFileExtension() != null) return false
    return try {
        val start = httpDownloadRange(this, headers, HlsByteRange(0L, DOWNLOAD_START_LENGTH.toLong()))
        downloadContentOf(start) == DownloadContent.HlsPlaylist
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        mentionsHlsPlaylist()
    }
}

/** The extension of the file that a link names, if it is one of a video. */
internal fun String.videoFileExtension(): String? = pathExtension().takeIf { it in videoFileExtensions }

private val videoFileExtensions = setOf(
    "mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "mts", "m2ts", "flv", "wmv", "mpg", "mpeg", "ogv", "3gp",
)

private fun String.pathExtension(): String =
    substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").trim().lowercase()

/** Finds the address of [link] in a playlist that came from [playlistUrl], the way a browser does. */
internal fun resolvePlaylistLink(playlistUrl: String, link: String): String {
    val raw = link.trim()
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) return raw

    val base = playlistUrl.substringBefore('#').substringBefore('?')
    val schemeEnd = base.indexOf("://")
    if (schemeEnd <= 0) error("Cannot resolve segment URI '$raw' against playlist '$playlistUrl'")
    val pathStart = base.indexOf('/', schemeEnd + 3).takeIf { it > 0 } ?: base.length
    return when {
        raw.startsWith("//") -> base.substring(0, schemeEnd + 1) + raw
        raw.startsWith("/") -> base.substring(0, pathStart) + raw
        raw.startsWith("?") -> base + raw
        else -> base.substring(0, pathStart) + base.substring(pathStart).substringBeforeLast('/', "") + "/" + raw
    }
}

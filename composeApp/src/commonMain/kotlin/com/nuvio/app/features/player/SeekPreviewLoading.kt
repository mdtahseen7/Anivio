package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.nuvio.app.core.network.createPlatformHttpEngine
import com.nuvio.app.features.streams.StreamSubtitle
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.headers
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.Url
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray

internal data class SeekPreviewImage(val bitmap: ImageBitmap, val tile: SeekPreviewTile? = null)

private const val MAX_INDEX_BYTES = 512 * 1024L
private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024L
private const val PREVIEW_INTERVAL_MS = 3_000L
internal const val SeekPreviewMaxSpritePixels = 9_000_000L
internal const val SeekPreviewLocalWidth = 256
private val localFramePermit = Semaphore(1)

internal expect suspend fun readLocalSeekPreview(uri: String, positionMs: Long): ImageBitmap?
internal expect fun decodeSeekPreviewImage(bytes: ByteArray): ImageBitmap?

/** [image] as a data URL for the PC player's controls. Null where Compose draws the preview itself. */
internal expect fun encodeSeekPreview(image: SeekPreviewImage): String?

private val previewHttp by lazy {
    HttpClient(createPlatformHttpEngine()) {
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = 6_000
            connectTimeoutMillis = 3_000
        }
    }
}

@Composable
internal fun rememberSeekPreview(
    url: String,
    headers: Map<String, String>,
    streamType: String?,
    subtitles: List<StreamSubtitle>,
    allowNetwork: Boolean,
    positionMs: Long?,
): SeekPreviewImage? {
    val session = remember(url, headers, streamType, subtitles, allowNetwork) {
        SeekPreviewSession(url, headers, streamType, subtitles, allowNetwork)
    }
    var hasScrubbed by remember(session) { mutableStateOf(false) }
    var frame by remember(session) { mutableStateOf<SeekPreviewImage?>(null) }
    val isScrubbing = positionMs != null
    LaunchedEffect(session, isScrubbing) {
        if (isScrubbing) hasScrubbed = true else frame = null
    }
    var index by remember(session) { mutableStateOf<SeekPreviewIndex?>(null) }
    LaunchedEffect(session, hasScrubbed) {
        if (hasScrubbed) index = previewOrNull { session.loadIndex() }
    }
    val localPosition = positionMs?.let { it / PREVIEW_INTERVAL_MS * PREVIEW_INTERVAL_MS }.takeIf { session.isLocal }
    val remoteFrame = positionMs?.let { index?.cues?.frameAt(it) }
    LaunchedEffect(session, localPosition, remoteFrame) {
        if (localPosition != null) {
            frame = session.localFrames[localPosition]
            if (frame == null) {
                delay(75)
                frame = previewOrNull { session.localFrame(localPosition) }
            }
        } else if (remoteFrame != null) {
            frame = session.cachedRemoteFrame(remoteFrame)
            if (frame == null) {
                delay(75)
                frame = previewOrNull { session.remoteFrame(remoteFrame, checkNotNull(index)) }
            }
        } else {
            frame = null
        }
    }
    return frame.takeIf { isScrubbing }
}

private data class SeekPreviewIndex(val cues: List<SeekPreviewCue>, val url: String, val headers: Map<String, String>)

private class SeekPreviewSession(
    private val url: String,
    private val headers: Map<String, String>,
    private val streamType: String?,
    private val subtitles: List<StreamSubtitle>,
    private val allowNetwork: Boolean,
) {
    val isLocal = url.startsWith("file:", ignoreCase = true)
    val localFrames = linkedMapOf<Long, SeekPreviewImage?>()
    private val remoteImages = linkedMapOf<String, ImageBitmap?>()

    suspend fun loadIndex(): SeekPreviewIndex? {
        if (isLocal || !allowNetwork) return null
        for (track in subtitles.filter(StreamSubtitle::isSeekPreviewTrack).take(2)) {
            val trackUrl = resolveSeekPreviewUrl(url, track.url) ?: continue
            val trackHeaders = headersFor(url, trackUrl, headers) + track.headers.orEmpty()
            val text = previewOrNull { fetchPreviewBytes(trackUrl, trackHeaders, MAX_INDEX_BYTES)?.decodeToString() } ?: continue
            val cues = parseSeekPreviewVtt(text, trackUrl)
            if (cues.isNotEmpty()) return SeekPreviewIndex(cues, trackUrl, trackHeaders)
        }
        val isHls = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
            streamType?.lowercase() in setOf("hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl")
        if (!isHls) return null
        val master = fetchPreviewBytes(url, headers, MAX_INDEX_BYTES)?.decodeToString() ?: return null
        val playlist = hlsSeekPreviewPlaylist(master, url) ?: return null
        val playlistHeaders = headersFor(url, playlist, headers)
        val text = fetchPreviewBytes(playlist, playlistHeaders, MAX_INDEX_BYTES)?.decodeToString() ?: return null
        return SeekPreviewIndex(parseHlsSeekPreviewPlaylist(text, playlist), playlist, playlistHeaders)
    }

    suspend fun localFrame(positionMs: Long): SeekPreviewImage? {
        if (positionMs in localFrames) return localFrames[positionMs]
        val result = localFramePermit.withPermit {
            readLocalSeekPreview(url, positionMs)?.let { SeekPreviewImage(it) }
        }
        localFrames[positionMs] = result
        if (localFrames.size > 20) localFrames.remove(localFrames.keys.first())
        return result
    }

    fun cachedRemoteFrame(frame: SeekPreviewFrame): SeekPreviewImage? =
        remoteImages[frame.url]?.withValidatedTile(frame.tile)

    suspend fun remoteFrame(frame: SeekPreviewFrame, index: SeekPreviewIndex): SeekPreviewImage? {
        if (frame.url in remoteImages) return cachedRemoteFrame(frame)
        val result = previewOrNull {
            val imageHeaders = headersFor(index.url, frame.url, index.headers)
            val data = fetchPreviewBytes(frame.url, imageHeaders, MAX_IMAGE_BYTES) ?: return@previewOrNull null
            withContext(Dispatchers.Default) {
                decodeSeekPreviewImage(data)
            }
        }
        remoteImages[frame.url] = result
        if (remoteImages.size > 2) remoteImages.remove(remoteImages.keys.first())
        return result?.withValidatedTile(frame.tile)
    }
}

private fun ImageBitmap.withValidatedTile(tile: SeekPreviewTile?): SeekPreviewImage? {
    if (tile != null && (tile.x >= width || tile.y >= height || tile.width > width - tile.x || tile.height > height - tile.y)) return null
    return SeekPreviewImage(this, tile)
}

private fun headersFor(base: String, target: String, headers: Map<String, String>): Map<String, String> {
    val from = Url(base)
    val to = Url(target)
    if (from.host.equals(to.host, ignoreCase = true) && from.protocol == to.protocol && from.port == to.port) return headers
    return headers.filterKeys { it.equals("User-Agent", ignoreCase = true) }
}

private suspend fun fetchPreviewBytes(url: String, requestHeaders: Map<String, String>, limit: Long): ByteArray? {
    if (resolveSeekPreviewUrl(url, url) == null) return null
    return previewHttp.prepareGet(url) {
        headers {
            requestHeaders.forEach { (name, value) ->
                if (name.lowercase() !in setOf("range", "host", "accept-encoding", "content-length")) append(name, value)
            }
        }
    }.execute { response ->
        if (response.status.value !in 200..299) return@execute null
        response.bodyAsChannel().readRemaining(limit + 1).readByteArray().takeIf { it.size <= limit }
    }
}

private suspend inline fun <T> previewOrNull(crossinline block: suspend () -> T?): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

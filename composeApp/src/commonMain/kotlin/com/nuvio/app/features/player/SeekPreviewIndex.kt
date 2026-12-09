package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamSubtitle
import io.ktor.http.Url

internal data class SeekPreviewTile(val x: Int, val y: Int, val width: Int, val height: Int)

internal data class SeekPreviewFrame(val url: String, val tile: SeekPreviewTile? = null)

internal data class SeekPreviewCue(
    val startMs: Long,
    val endMs: Long,
    val frame: SeekPreviewFrame,
)

internal fun List<SeekPreviewCue>.frameAt(positionMs: Long): SeekPreviewFrame? {
    val index = binarySearchBy(positionMs, selector = SeekPreviewCue::startMs)
    val cue = getOrNull(if (index >= 0) index else -index - 2)
    return cue?.takeIf { positionMs < it.endMs }?.frame
        ?: lastOrNull()?.takeIf { positionMs == it.endMs }?.frame
}

internal fun StreamSubtitle.isSeekPreviewTrack(): Boolean {
    val path = url.substringBefore('?').substringBefore('#')
    return name?.contains("thumbnail", ignoreCase = true) == true ||
        language.equals("thumbnails", ignoreCase = true) ||
        (path.endsWith(".vtt", ignoreCase = true) &&
            listOf("thumb", "sprite", "storyboard", "trickplay").any { path.substringAfterLast('/').contains(it, true) })
}

private val timestampLine = Regex("""^(\S+)\s+-->\s+(\S+)""")
private val tilePattern = Regex("""^xywh=(?:pixel:)?(\d+),(\d+),(\d+),(\d+)$""")
private val encodedImageExtensions = setOf("jpg", "jpeg", "png", "webp", "avif", "gif")

internal fun parseSeekPreviewVtt(text: String, baseUrl: String): List<SeekPreviewCue> {
    val lines = text.trimStart('\uFEFF').lineSequence().map(String::trim).toList()
    if (lines.firstOrNull()?.startsWith("WEBVTT") != true) return emptyList()
    return lines.indices.asSequence().mapNotNull { index ->
        val time = timestampLine.find(lines[index]) ?: return@mapNotNull null
        val start = time.groupValues[1].vttTimeMs() ?: return@mapNotNull null
        val end = time.groupValues[2].vttTimeMs()?.takeIf { it > start } ?: return@mapNotNull null
        val reference = lines.getOrNull(index + 1)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val path = reference.substringBefore('#').substringBefore('?')
        val tile = reference.substringAfter('#', "").takeIf(String::isNotBlank)?.let { fragment ->
            val crop = tilePattern.matchEntire(fragment) ?: return@mapNotNull null
            val (x, y, width, height) = crop.groupValues.drop(1).map { it.toIntOrNull() ?: return@mapNotNull null }
            if (width <= 0 || height <= 0) return@mapNotNull null
            SeekPreviewTile(x, y, width, height)
        }
        if (tile == null && path.substringAfterLast('.').lowercase() !in encodedImageExtensions) return@mapNotNull null
        val url = resolveSeekPreviewUrl(baseUrl, reference.substringBefore('#')) ?: return@mapNotNull null
        SeekPreviewCue(start, end, SeekPreviewFrame(url, tile))
    }.take(12_000).sortedBy(SeekPreviewCue::startMs).distinctBy(SeekPreviewCue::startMs).toList()
}

private fun String.vttTimeMs(): Long? {
    val parts = split(':')
    if (parts.size !in 2..3) return null
    val seconds = parts.last().decimalSecondsMs()?.takeIf { it < 60_000L } ?: return null
    val minutes = parts[parts.lastIndex - 1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    val hours = if (parts.size == 3) parts.first().toIntOrNull()?.takeIf { it in 0..999 } ?: return null else 0
    return hours * 3_600_000L + minutes * 60_000L + seconds
}

private fun String.decimalSecondsMs(): Long? =
    toDoubleOrNull()?.takeIf { it in 0.0..3_600_000.0 }?.let { (it * 1_000).toLong() }

private val hlsAttribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]+)""")
private fun String.hlsAttributes(): Map<String, String> = hlsAttribute.findAll(substringAfter(':'))
    .associate { it.groupValues[1] to it.groupValues[2].trim().removeSurrounding("\"") }

internal fun hlsSeekPreviewPlaylist(master: String, baseUrl: String): String? = master.lineSequence()
    .map(String::trim)
    .filter { it.startsWith("#EXT-X-IMAGE-STREAM-INF:") }
    .mapNotNull { it.hlsAttributes()["URI"]?.let { uri -> resolveSeekPreviewUrl(baseUrl, uri) } }
    .firstOrNull()

internal fun parseHlsSeekPreviewPlaylist(text: String, baseUrl: String): List<SeekPreviewCue> {
    val lines = text.lineSequence().map(String::trim).toList()
    if ("#EXT-X-IMAGES-ONLY" !in lines || "#EXT-X-ENDLIST" !in lines) return emptyList()
    var start = 0L
    var segmentDuration = 0L
    var tiles: ImagePlaylistTiles? = null
    val result = mutableListOf<SeekPreviewCue>()
    for (line in lines) {
        when {
            line.startsWith("#EXTINF:") -> {
                segmentDuration = line.substringAfter(':').substringBefore(',').decimalSecondsMs() ?: return emptyList()
                tiles = null
            }
            line.startsWith("#EXT-X-TILES:") -> tiles = parseImagePlaylistTiles(line) ?: return emptyList()
            line.isNotEmpty() && !line.startsWith('#') && segmentDuration > 0 -> {
                val url = resolveSeekPreviewUrl(baseUrl, line) ?: return emptyList()
                val end = start + segmentDuration
                val grid = tiles
                if (grid == null) {
                    result += SeekPreviewCue(start, end, SeekPreviewFrame(url))
                } else {
                    for (index in 0 until grid.columns * grid.rows) {
                        val from = start + grid.durationMs * index
                        if (from >= end) break
                        val tile = SeekPreviewTile(index % grid.columns * grid.width, index / grid.columns * grid.height, grid.width, grid.height)
                        result += SeekPreviewCue(from, minOf(from + grid.durationMs, end), SeekPreviewFrame(url, tile))
                    }
                }
                if (result.size >= 12_000) break
                start = end
                segmentDuration = 0
            }
        }
    }
    return result
}

private data class ImagePlaylistTiles(val width: Int, val height: Int, val columns: Int, val rows: Int, val durationMs: Long)

private fun parseImagePlaylistTiles(line: String): ImagePlaylistTiles? {
    val attributes = line.hlsAttributes()
    fun dimension(key: String) = attributes[key]?.split('x')?.takeIf { it.size == 2 }
    val (width, height) = dimension("RESOLUTION") ?: return null
    val (columns, rows) = dimension("LAYOUT") ?: return null
    return ImagePlaylistTiles(
        width.toIntOrNull()?.takeIf { it in 1..2_048 } ?: return null,
        height.toIntOrNull()?.takeIf { it in 1..2_048 } ?: return null,
        columns.toIntOrNull()?.takeIf { it in 1..64 } ?: return null,
        rows.toIntOrNull()?.takeIf { it in 1..64 } ?: return null,
        attributes["DURATION"]?.decimalSecondsMs()?.takeIf { it > 0L } ?: return null,
    )
}

internal fun resolveSeekPreviewUrl(baseUrl: String, reference: String): String? {
    if (reference.isBlank() || reference.any { it.isWhitespace() || it == '\\' }) return null
    val base = baseUrl.substringBefore('#').substringBefore('?')
    val origin = base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/')
    val absolute = when {
        reference.startsWith("//") -> base.substringBefore(':') + ":" + reference
        ':' in reference.substringBefore('/') -> reference
        reference.startsWith('/') -> origin + reference
        else -> base.substringAfter("://").indexOf('/').let {
            (if (it < 0) "$origin/" else base.substringBeforeLast('/') + "/") + reference
        }
    }
    return runCatching { Url(absolute) }.getOrNull()
        ?.takeIf { it.host.isNotBlank() && it.protocol.name in setOf("http", "https") && it.user == null }
        ?.toString()
}

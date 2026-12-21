package com.nuvio.app.features.player

/**
 * One fixed video quality of an adaptive (HLS/DASH) stream, modelled like [AudioTrack].
 * [isSelected] means the user pinned it; when no entry is selected the engine is on Auto.
 */
data class VideoQuality(
    val id: String,
    val label: String,
    val height: Int,
    val bitrate: Int? = null,
    val isSelected: Boolean = false,
)

/** A video rendition as an engine reports it, before [buildVideoQualityOptions] tidies the list. */
internal data class VideoVariant(
    val id: String,
    val width: Int,
    val height: Int,
    val bitrate: Int? = null,
    val isSelected: Boolean = false,
)

/** Largest frame an engine may play, e.g. Data saver's 720p limit. */
internal data class VideoSizeCap(
    val maxWidth: Int,
    val maxHeight: Int,
)

/**
 * Turns raw variants into picker rows: drops unknown sizes and anything over [cap] (the engine
 * would never pick those on Auto, so offering them would quietly bypass the cap), sorts best
 * first, and merges rows a viewer could not tell apart. Bitrate joins the label only when one
 * resolution comes in several bitrates.
 */
internal fun buildVideoQualityOptions(
    variants: List<VideoVariant>,
    cap: VideoSizeCap? = null,
): List<VideoQuality> {
    val playable = variants
        .filter { it.height > 0 && it.fitsWithin(cap) }
        .sortedWith(
            compareByDescending<VideoVariant> { videoQualityHeight(it.width, it.height) }
                .thenByDescending { it.bitrate ?: 0 },
        )
    val heightsWithSeveralBitrates = playable
        .groupBy { videoQualityHeight(it.width, it.height) }
        .filterValues { sameHeight -> sameHeight.mapTo(HashSet()) { it.bitrate }.size > 1 }
        .keys
    return playable
        .map { variant ->
            val height = videoQualityHeight(variant.width, variant.height)
            val bitrate = variant.bitrate
            VideoQuality(
                id = variant.id,
                label = if (height in heightsWithSeveralBitrates && bitrate != null) {
                    "${videoQualityLabel(height)} · ${formatVideoBitrate(bitrate)}"
                } else {
                    videoQualityLabel(height)
                },
                height = height,
                bitrate = bitrate,
                isSelected = variant.isSelected,
            )
        }
        // groupBy keeps first-seen order, so the best-first sort survives the merge.
        .groupBy { it.label }
        .values
        .map { sameLabel -> sameLabel.firstOrNull { it.isSelected } ?: sameLabel.first() }
}

/**
 * The "p" number viewers know: the short side, lifted for frames wider than 16:9 so a
 * 1920×800 film reads 1080p rather than 800p, and a portrait 1080×1920 clip reads 1080p.
 */
internal fun videoQualityHeight(width: Int, height: Int): Int {
    if (width <= 0 || height <= 0) return height.coerceAtLeast(0)
    val shortSide = minOf(width, height)
    val longSide = maxOf(width, height)
    return maxOf(shortSide, longSide * 9 / 16)
}

internal fun videoQualityLabel(height: Int): String = "${height}p"

/** Compact bitrate for telling same-resolution variants apart, e.g. "800 kbps" or "5.2 Mbps". */
internal fun formatVideoBitrate(bitsPerSecond: Int): String {
    val kbps = (bitsPerSecond.toLong() + 500L) / 1_000L
    if (kbps < 1_000L) return "$kbps kbps"
    val tenthsOfMbps = (bitsPerSecond.toLong() + 50_000L) / 100_000L
    val whole = tenthsOfMbps / 10L
    val fraction = tenthsOfMbps % 10L
    return if (fraction == 0L) "$whole Mbps" else "$whole.$fraction Mbps"
}

private fun VideoVariant.fitsWithin(cap: VideoSizeCap?): Boolean =
    cap == null || (height <= cap.maxHeight && width <= cap.maxWidth)

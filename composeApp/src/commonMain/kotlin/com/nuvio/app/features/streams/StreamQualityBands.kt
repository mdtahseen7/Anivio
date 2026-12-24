package com.nuvio.app.features.streams

import com.nuvio.app.features.player.streamResolution

/** The sources that say they have the same picture height. [height] is null for those that don't say. */
internal data class StreamQualityBand(val height: Int?, val streams: List<StreamItem>)

/** The height a source gives for itself, from what its add-on parsed or else from its own text. */
internal fun StreamItem.statedHeight(): Int? =
    clientResolve?.stream?.raw?.parsed?.resolution?.let(::streamResolution)
        ?: streamResolution(listOfNotNull(name, title, description, behaviorHints.filename).joinToString("\n"))

/** Where a source comes from: the site inside a provider set, or else the add-on. */
internal val StreamItem.originName: String
    get() = sourceName?.takeIf { it.isNotBlank() } ?: addonName

/** Every source in [groups], best picture first. Inside a band they keep the order of their add-ons. */
internal fun streamQualityBands(groups: List<AddonStreamGroup>): List<StreamQualityBand> =
    groups
        .flatMap { group -> group.streams.sortedBy { it.originName.lowercase() } }
        .groupBy { it.statedHeight() }
        .map { (height, streams) -> StreamQualityBand(height, streams) }
        .sortedByDescending { it.height ?: 0 }

/** How clearly a band shows the episode's picture. [blocks] is how many squares it is wide. */
internal enum class PictureSharpness(val blocks: Int?) {
    Sharp(null),
    Fine(80),
    Coarse(33),
    Rough(20),
    Searching(16),
    Fog(null),
}

/** One picture for each band, or a single one for a page without bands. */
internal fun pictureSharpness(bands: List<StreamQualityBand>, searching: Boolean): List<PictureSharpness> = when {
    bands.isEmpty() -> listOf(if (searching) PictureSharpness.Searching else PictureSharpness.Sharp)
    // With nothing to compare, a blurred page would only look broken.
    bands.size == 1 && bands.single().height == null -> listOf(PictureSharpness.Sharp)
    else -> bands.map { band ->
        val height = band.height
        when {
            height == null -> PictureSharpness.Fog
            height >= 1080 -> PictureSharpness.Sharp
            height >= 720 -> PictureSharpness.Fine
            height >= 480 -> PictureSharpness.Coarse
            else -> PictureSharpness.Rough
        }
    }
}

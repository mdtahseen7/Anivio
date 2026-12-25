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

package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import com.nuvio.app.features.player.streamResolution
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.picker_quality_4k
import nuvio.composeapp.generated.resources.picker_quality_height
import org.jetbrains.compose.resources.stringResource

/**
 * Everything about a source but its name, on one line: "AniZone, 1080p, Sub, 1.4 GB". What its name or the
 * [selectedFilter] says already is left out, and so is a quality that its own text gives.
 */
@Composable
internal fun streamDetails(stream: StreamItem, height: Int?, selectedFilter: String?, showSize: Boolean): String =
    listOfNotNull(
        stream.originName.takeIf { origin ->
            val alreadyShown = selectedFilter != null && origin == stream.addonName
            !alreadyShown && !stream.streamLabel.contains(origin, ignoreCase = true)
        },
        height?.takeIf { stream.showsNoQuality() }?.let { qualityLabel(it) },
        stream.streamSubtitle?.lines()?.map(String::trim)?.filter(String::isNotEmpty)?.joinToString(", ")?.ifEmpty { null },
        stream.behaviorHints.videoSize?.takeIf { showSize }?.let(::streamFileSizeLabel),
    ).joinToString(", ")

/** Whether the quality is known only from what a row doesn't show, like the file name. */
private fun StreamItem.showsNoQuality(): Boolean =
    streamResolution(listOfNotNull(streamLabel, streamSubtitle).joinToString("\n")) == null

@Composable
private fun qualityLabel(height: Int): String =
    if (height >= 2160) stringResource(Res.string.picker_quality_4k) else stringResource(Res.string.picker_quality_height, height)

package com.nuvio.app.features.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBadgeImage
import com.nuvio.app.features.streams.StreamBadgePlacement
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamNameWithInstantService
import com.nuvio.app.features.streams.StreamsUiState
import com.nuvio.app.features.streams.isSelectableForPlayback
import com.nuvio.app.features.streams.originName
import com.nuvio.app.features.streams.streamFileSizeLabel
import com.nuvio.app.features.streams.streamQualityBands
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_no_streams_found
import nuvio.composeapp.generated.resources.compose_player_playing
import nuvio.composeapp.generated.resources.picker_quality_4k
import nuvio.composeapp.generated.resources.picker_quality_height
import nuvio.composeapp.generated.resources.picker_quality_unknown
import org.jetbrains.compose.resources.stringResource

private class SourceEntry(val stream: StreamItem, val key: String, val height: Int?, val startsBand: Boolean)

/** The rows in the source picker's order: the best picture first, and the ones that don't say last. */
private fun List<AddonStreamGroup>.toSourceEntries(): List<SourceEntry> {
    val bands = streamQualityBands(this)
    val keys = bands.flatMap { it.streams }.stablePlayerKeys().iterator()
    return bands.flatMap { band ->
        band.streams.mapIndexed { index, stream -> SourceEntry(stream, keys.next(), band.height, index == 0) }
    }
}

@Composable
internal fun PlayerStreamList(
    streamsUiState: StreamsUiState,
    onStreamSelected: (StreamItem) -> Unit,
    modifier: Modifier = Modifier,
    currentStreamUrl: String? = null,
    currentStreamName: String? = null,
    currentStreamIdentityKey: String? = null,
) {
    val debridSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val streamBadgeSettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val groups = streamsUiState.filteredGroups
    val entries = remember(groups) { groups.toSourceEntries() }

    when {
        entries.isEmpty() && streamsUiState.isAnyLoading -> {
            PlayerModalLoading(modifier = Modifier.padding(vertical = 24.dp))
        }

        entries.isEmpty() -> {
            val error = groups.firstOrNull { it.error != null }?.error
            Text(
                text = error ?: stringResource(Res.string.compose_player_no_streams_found),
                modifier = Modifier.padding(vertical = 24.dp),
                color = openPageDetailColor,
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        else -> {
            val anyQuality = entries.any { it.height != null }
            val listState = rememberLazyListState()
            // Sharper sources can arrive above the first row. Until the list is scrolled, stay at its top.
            val atTop = Snapshot.withoutReadObservation { !listState.canScrollBackward }
            remember(entries) { ScrollToTopOnce(atTop) }.let { pending ->
                SideEffect { if (pending.take()) listState.requestScrollToItem(0) }
            }
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxWidth().fadeUnderHeader(listState),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            ) {
                itemsIndexed(entries, key = { _, entry -> entry.key }) { index, entry ->
                    val stream = entry.stream
                    PlayerSourceRow(
                        stream = stream,
                        qualityLabel = if (entry.startsBand) qualityLabel(entry.height) else null,
                        showQuality = anyQuality,
                        enabled = stream.isSelectableForPlayback(debridSettings.canResolvePlayableLinks),
                        isCurrent = stream.isCurrentPlayerStream(currentStreamUrl, currentStreamName, currentStreamIdentityKey),
                        appendInstantService = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                        details = listOfNotNull(
                            stream.originName.takeIf { origin ->
                                val alreadyShown = streamsUiState.selectedFilter != null && origin == stream.addonName
                                !alreadyShown && !stream.streamLabel.contains(origin, ignoreCase = true)
                            },
                            stream.behaviorHints.videoSize?.takeIf { streamBadgeSettings.showFileSizeBadges }?.let(::streamFileSizeLabel),
                        ).joinToString(", "),
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        onClick = { onStreamSelected(stream) },
                        modifier = Modifier.padding(top = if (entry.startsBand && index > 0) 14.dp else 0.dp),
                    )
                }
                if (streamsUiState.isAnyLoading) {
                    item {
                        PlayerModalLoading(modifier = Modifier.padding(vertical = 16.dp))
                    }
                }
            }
        }
    }
}

private class ScrollToTopOnce(private var pending: Boolean) {
    fun take(): Boolean = pending.also { pending = false }
}

@Composable
private fun qualityLabel(height: Int?): String = when {
    height == null -> stringResource(Res.string.picker_quality_unknown)
    height >= 2160 -> stringResource(Res.string.picker_quality_4k)
    else -> stringResource(Res.string.picker_quality_height, height)
}

/** A source with no box and no pictures of its add-on: how sharp it is, its name and its details. */
@Composable
private fun PlayerSourceRow(
    stream: StreamItem,
    qualityLabel: String?,
    showQuality: Boolean,
    enabled: Boolean,
    isCurrent: Boolean,
    appendInstantService: Boolean,
    details: String,
    badgePlacement: StreamBadgePlacement,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    val type = MaterialTheme.nuvioTypeScale
    val playing = stringResource(Res.string.compose_player_playing)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .semantics { if (isCurrent) stateDescription = playing }
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(vertical = 7.dp),
    ) {
        if (showQuality) {
            Box(Modifier.width(108.dp).padding(end = 8.dp)) {
                if (qualityLabel != null) {
                    Text(qualityLabel, color = colors.textPrimary, style = type.titleMd.copy(fontSize = 24.sp, lineHeight = 26.sp))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (badgePlacement == StreamBadgePlacement.TOP) SourceBadges(stream)
            StreamNameWithInstantService(
                stream = stream,
                appendInstantServiceToDefaultName = appendInstantService,
                nameStyle = type.bodyLg.copy(fontWeight = FontWeight.SemiBold),
            )
            if (details.isNotEmpty()) Text(details, color = openPageDetailColor, style = type.bodySm)
            stream.streamSubtitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = openPageDetailColor, style = type.bodySm) }
            if (badgePlacement == StreamBadgePlacement.BOTTOM) SourceBadges(stream)
        }
        if (isCurrent) {
            Text(
                text = playing,
                modifier = Modifier.align(Alignment.CenterVertically).padding(start = 12.dp),
                color = ClockLight,
                style = type.bodySm,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** The badges the user has set up themselves. */
@Composable
private fun SourceBadges(stream: StreamItem) {
    val badges = stream.badges.filter { it.imageURL.isNotBlank() }
    if (badges.isEmpty()) return
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        badges.forEach { StreamBadgeImage(it) }
    }
}

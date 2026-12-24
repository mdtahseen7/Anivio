package com.nuvio.app.features.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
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
import org.jetbrains.compose.resources.stringResource

private class SourceEntry(val stream: StreamItem, val key: String, val height: Int?)

/** The rows in the source picker's order: the best picture first, and the ones that don't say last. */
private fun List<AddonStreamGroup>.toSourceEntries(): List<SourceEntry> {
    val bands = streamQualityBands(this)
    val keys = bands.flatMap { it.streams }.stablePlayerKeys().iterator()
    return bands.flatMap { band ->
        band.streams.map { stream -> SourceEntry(stream, keys.next(), band.height) }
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
                items(entries, key = { it.key }) { entry ->
                    val stream = entry.stream
                    PlayerSourceRow(
                        stream = stream,
                        enabled = stream.isSelectableForPlayback(debridSettings.canResolvePlayableLinks),
                        isCurrent = stream.isCurrentPlayerStream(currentStreamUrl, currentStreamName, currentStreamIdentityKey),
                        appendInstantService = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                        details = listOfNotNull(
                            stream.originName.takeIf { origin ->
                                val alreadyShown = streamsUiState.selectedFilter != null && origin == stream.addonName
                                !alreadyShown && !stream.streamLabel.contains(origin, ignoreCase = true)
                            },
                            entry.height?.takeIf { stream.showsNoQuality() }?.let { qualityLabel(it) },
                            stream.streamSubtitle?.lines()?.map(String::trim)?.filter(String::isNotEmpty)
                                ?.joinToString(", ")?.ifEmpty { null },
                            stream.behaviorHints.videoSize?.takeIf { streamBadgeSettings.showFileSizeBadges }?.let(::streamFileSizeLabel),
                        ).joinToString(", "),
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        onClick = { onStreamSelected(stream) },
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

/** Whether the quality is known only from what the row doesn't show, like the file name. */
private fun StreamItem.showsNoQuality(): Boolean =
    streamResolution(listOfNotNull(streamLabel, streamSubtitle).joinToString("\n")) == null

@Composable
private fun qualityLabel(height: Int): String =
    if (height >= 2160) stringResource(Res.string.picker_quality_4k) else stringResource(Res.string.picker_quality_height, height)

/** A source like a row of the episode list: no box, its name over its details, and gold when it is the one playing. */
@Composable
private fun PlayerSourceRow(
    stream: StreamItem,
    enabled: Boolean,
    isCurrent: Boolean,
    appendInstantService: Boolean,
    details: String,
    badgePlacement: StreamBadgePlacement,
    onClick: () -> Unit,
) {
    val type = MaterialTheme.nuvioTypeScale
    val playing = stringResource(Res.string.compose_player_playing)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (badgePlacement == StreamBadgePlacement.TOP) SourceBadges(stream)
        StreamNameWithInstantService(
            stream = stream,
            appendInstantServiceToDefaultName = appendInstantService,
            nameStyle = type.bodyLg.copy(fontWeight = FontWeight.SemiBold),
            nameColor = if (isCurrent) ClockLight else MaterialTheme.nuvio.colors.textPrimary,
        )
        if (isCurrent || details.isNotEmpty()) {
            Text(
                text = buildAnnotatedString {
                    if (isCurrent) {
                        withStyle(SpanStyle(color = ClockLight, fontWeight = FontWeight.SemiBold)) { append(playing) }
                        append("  ")
                    }
                    append(details)
                },
                color = openPageDetailColor,
                style = type.bodySm,
            )
        }
        if (badgePlacement == StreamBadgePlacement.BOTTOM) SourceBadges(stream)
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

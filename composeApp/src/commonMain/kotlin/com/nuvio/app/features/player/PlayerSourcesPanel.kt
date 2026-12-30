package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.compose_action_reload
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.compose_player_panel_sources
import org.jetbrains.compose.resources.stringResource

@Composable
fun PlayerSourcesPanel(
    visible: Boolean,
    streamsUiState: StreamsUiState,
    contentTitle: String,
    currentSeason: Int?,
    currentEpisode: Int?,
    currentEpisodeTitle: String?,
    currentStreamUrl: String?,
    currentStreamName: String?,
    currentStreamIdentityKey: String? = null,
    onFilterSelected: (String?) -> Unit,
    onStreamSelected: (StreamItem) -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val panelTitle = stringResource(Res.string.compose_player_panel_sources)
    PlayerSidePanel(
        visible = visible,
        onDismiss = onDismiss,
        dark = true,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize().playerListPanelPadding().semantics { paneTitle = panelTitle }) {
            PlayerSourcesHeader(
                label = playerEpisodeLabel(currentSeason, currentEpisode, currentEpisodeTitle) ?: contentTitle,
                streamsUiState = streamsUiState,
                onFilterSelected = onFilterSelected,
                onReload = onReload,
                onDismiss = onDismiss,
            )
            PlayerStreamList(
                streamsUiState = streamsUiState,
                onStreamSelected = onStreamSelected,
                modifier = Modifier.weight(1f),
                currentStreamUrl = currentStreamUrl,
                currentStreamName = currentStreamName,
                currentStreamIdentityKey = currentStreamIdentityKey,
            )
        }
    }
}

/** Room around the lists of episodes and sources. They run on to the bottom of the screen. */
internal fun Modifier.playerListPanelPadding(): Modifier = padding(start = 20.dp, top = 12.dp, end = 20.dp)

/** "S1E9 • The Unlit Road", or null when it isn't an episode. */
@Composable
internal fun playerEpisodeLabel(season: Int?, episode: Int?, title: String?): String? {
    if (season == null || episode == null) return null
    val code = stringResource(Res.string.compose_player_episode_code_full, season, episode)
    return if (title.isNullOrBlank()) code else "$code • $title"
}

/** What the sources are for, over the add-ons they come from. */
@Composable
internal fun PlayerSourcesHeader(
    label: String,
    streamsUiState: StreamsUiState,
    onFilterSelected: (String?) -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val groups = streamsUiState.groups
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            PlayerPanelIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), onBack)
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(start = if (onBack != null) 8.dp else 0.dp, end = 12.dp),
            color = MaterialTheme.nuvio.colors.textPrimary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PlayerPanelIconButton(Icons.Rounded.Refresh, stringResource(Res.string.compose_action_reload), onReload)
        PlayerPanelIconButton(Icons.Rounded.Close, stringResource(Res.string.action_close), onDismiss)
    }
    if (groups.isNotEmpty()) {
        ProviderPills(
            groups = groups,
            selectedIndex = groups.indexOfFirst { it.addonId == streamsUiState.selectedFilter } + 1,
            onSelected = { index -> onFilterSelected(groups.getOrNull(index - 1)?.addonId) },
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** "All" and then every provider, with the chosen one filled. */
@Composable
private fun ProviderPills(
    groups: List<AddonStreamGroup>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberListStateAt(selectedIndex)
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth().selectableGroup().fadeAtSides(listState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            ProviderPill(stringResource(Res.string.collections_tab_all), selectedIndex == 0, onClick = { onSelected(0) })
        }
        itemsIndexed(groups) { index, group ->
            ProviderPill(
                label = group.addonName,
                selected = selectedIndex == index + 1,
                isLoading = group.isLoading,
                hasError = group.error != null,
                onClick = { onSelected(index + 1) },
            )
        }
    }
}

/** Keeps the chosen item in view, with the one before it, so that the fade at the row's side never covers the choice. */
@Composable
private fun rememberListStateAt(selectedIndex: Int): LazyListState {
    val listState = rememberLazyListState()
    var positioned by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex) {
        val first = (selectedIndex - 1).coerceAtLeast(0)
        if (positioned) listState.animateScrollToItem(first) else listState.scrollToItem(first)
        positioned = true
    }
    return listState
}

@Composable
private fun ProviderPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    isLoading: Boolean = false,
    hasError: Boolean = false,
) {
    val colors = MaterialTheme.nuvio.colors
    val color = when {
        selected -> colors.background
        hasError -> colors.danger
        else -> colors.textPrimary
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.textPrimary else openPageFrosted)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isLoading) NuvioLoadingIndicator(color = color, modifier = Modifier.size(12.dp))
        Text(
            text = label,
            modifier = Modifier.widthIn(max = 150.dp),
            color = color,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun List<StreamItem>.stablePlayerKeys(): List<String> {
    val occurrences = mutableMapOf<String, Int>()
    return map { stream ->
        val base = listOf(
            stream.addonId,
            stream.infoHash ?: stream.clientResolve?.infoHash ?: stream.url ?: stream.externalUrl ?: stream.streamLabel,
            stream.fileIdx ?: stream.clientResolve?.fileIdx ?: -1,
        ).joinToString("::")
        val count = occurrences[base] ?: 0
        occurrences[base] = count + 1
        "$base::$count"
    }
}

internal fun StreamItem.isCurrentPlayerStream(
    currentUrl: String?,
    currentName: String?,
    currentIdentityKey: String? = null,
): Boolean {
    val identityKey = playerSourceIdentityKey()
    if (!currentIdentityKey.isNullOrBlank() && !identityKey.isNullOrBlank() && identityKey == currentIdentityKey) return true
    if (!currentUrl.isNullOrBlank() && playableDirectUrl == currentUrl) {
        // Direct URL match is only definitive when we don't have identity keys (fallback).
        // If identity keys exist for both, require identity match above.
        if (currentIdentityKey.isNullOrBlank() || identityKey.isNullOrBlank()) return true
    }
    return false
}

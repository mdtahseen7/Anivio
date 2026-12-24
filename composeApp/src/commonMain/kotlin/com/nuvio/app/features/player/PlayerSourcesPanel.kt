package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.collections_tab_all
import nuvio.composeapp.generated.resources.compose_action_reload
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.compose_player_panel_sources
import nuvio.composeapp.generated.resources.compose_player_panel_streams
import nuvio.composeapp.generated.resources.compose_player_playing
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
    PlayerSolidPanel(
        title = stringResource(Res.string.compose_player_panel_sources),
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        actions = { SolidPanelButton(stringResource(Res.string.compose_action_reload), onReload) },
    ) {
        SolidPanelLabel(playerEpisodeLabel(currentSeason, currentEpisode, currentEpisodeTitle) ?: contentTitle)
        Spacer(Modifier.height(16.dp))
        AddonFilterChips(streamsUiState, onFilterSelected)
        Spacer(Modifier.height(16.dp))
        PlayerStreamList(
            streamsUiState = streamsUiState,
            onStreamSelected = onStreamSelected,
            modifier = Modifier.weight(1f),
            currentStreamUrl = currentStreamUrl,
            currentStreamName = currentStreamName,
            currentStreamIdentityKey = currentStreamIdentityKey,
            currentLabel = stringResource(Res.string.compose_player_playing),
        )
    }
}

/** The sources of an episode picked in the episodes panel. */
@Composable
internal fun PlayerEpisodeSourcesPanel(
    visible: Boolean,
    streamsUiState: StreamsUiState,
    episodeLabel: String,
    onFilterSelected: (String?) -> Unit,
    onStreamSelected: (StreamItem) -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerSolidPanel(
        title = stringResource(Res.string.compose_player_panel_streams),
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SolidPanelButton(stringResource(Res.string.action_back), onBack)
            SolidPanelButton(stringResource(Res.string.compose_action_reload), onReload)
            SolidPanelLabel(episodeLabel, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        AddonFilterChips(streamsUiState, onFilterSelected)
        Spacer(Modifier.height(16.dp))
        PlayerStreamList(
            streamsUiState = streamsUiState,
            onStreamSelected = onStreamSelected,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
        )
    }
}

/** The grey panel that sources are listed on. The other side panels fade the video instead: see [PlayerSidePanel]. */
@Composable
private fun PlayerSolidPanel(
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1

    PlatformBackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(200)),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .animateEnterExit(
                        enter = slideInHorizontally(tween(250)) { it * direction },
                        exit = slideOutHorizontally(tween(200)) { it * direction },
                    )
                    .width(minOf(maxWidth, 520.dp))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                    .background(colors.surfaceElevated)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(24.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        actions()
                        SolidPanelButton(stringResource(Res.string.action_close), onDismiss)
                    }
                }
                Spacer(Modifier.height(16.dp))
                content()
            }
        }
    }
}

@Composable
private fun SolidPanelLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.nuvio.colors.textSecondary,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SolidPanelButton(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Text(
        text = label,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        color = colors.textSecondary,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun AddonFilterChips(streamsUiState: StreamsUiState, onFilterSelected: (String?) -> Unit) {
    if (streamsUiState.groups.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AddonFilterChip(
            label = stringResource(Res.string.collections_tab_all),
            isSelected = streamsUiState.selectedFilter == null,
            onClick = { onFilterSelected(null) },
        )
        streamsUiState.groups.forEach { group ->
            AddonFilterChip(
                label = group.addonName,
                isSelected = streamsUiState.selectedFilter == group.addonId,
                isLoading = group.isLoading,
                hasError = group.error != null,
                onClick = { onFilterSelected(group.addonId) },
            )
        }
    }
}

@Composable
private fun AddonFilterChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    isLoading: Boolean = false,
    hasError: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    val containerColor = when {
        hasError -> tokens.colors.danger.copy(alpha = 0.06f)
        isSelected -> tokens.colors.accent
        else -> tokens.colors.surfaceCard
    }
    val contentColor = when {
        hasError -> tokens.colors.danger
        isSelected -> tokens.colors.onAccent
        else -> tokens.colors.textSecondary
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .border(
                1.dp,
                if (hasError) tokens.colors.danger.copy(alpha = 0.7f) else tokens.colors.borderDefault,
                RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isLoading) {
                NuvioLoadingIndicator(
                    color = contentColor,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = label,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

/** "S1E9 • The Unlit Road", or null when it isn't an episode. */
@Composable
internal fun playerEpisodeLabel(season: Int?, episode: Int?, title: String?): String? {
    if (season == null || episode == null) return null
    val code = stringResource(Res.string.compose_player_episode_code_full, season, episode)
    return if (title.isNullOrBlank()) code else "$code • $title"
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

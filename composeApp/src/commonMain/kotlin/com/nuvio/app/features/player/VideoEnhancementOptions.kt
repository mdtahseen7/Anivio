package com.nuvio.app.features.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalOnBackdrop
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageFrosted
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun VideoEnhancementOptions(selected: VideoEnhancement, enabled: Boolean = true) {
    val colors = MaterialTheme.nuvio.colors
    val onBackdrop = LocalOnBackdrop.current
    val settings by PlayerSettingsRepository.uiState.collectAsState()
    var showOutputMenu by remember { mutableStateOf(false) }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.enhancement_description), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        Text(stringResource(Res.string.enhancement_output_title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
        Box {
            OutlinedButton(onClick = { showOutputMenu = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(settings.enhancementResolution.label))
            }
            DropdownMenu(expanded = showOutputMenu, onDismissRequest = { showOutputMenu = false }) {
                EnhancementResolution.entries.forEach { resolution ->
                    DropdownMenuItem(
                        text = { Text(stringResource(resolution.label)) },
                        onClick = { PlayerSettingsRepository.setEnhancementResolution(resolution); showOutputMenu = false },
                    )
                }
            }
        }
        Text(stringResource(settings.enhancementResolution.description), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        VideoEnhancement.entries.forEach { mode ->
            val checked = mode == selected
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = when {
                    onBackdrop -> if (checked) openPageFrosted else Color.Transparent
                    checked -> colors.accent.copy(alpha = 0.12f)
                    else -> colors.surface
                },
                border = if (onBackdrop) null else BorderStroke(1.dp, if (checked) colors.accent.copy(alpha = 0.45f) else colors.textSecondary.copy(alpha = 0.12f)),
            ) {
                Row(Modifier.fillMaxWidth().selectable(selected = checked, role = Role.RadioButton, enabled = enabled || mode == VideoEnhancement.Off,
                    onClick = { PlayerSettingsRepository.setVideoEnhancement(mode) })
                    .padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = checked, onClick = null, enabled = enabled || mode == VideoEnhancement.Off)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(mode.label), style = MaterialTheme.typography.titleSmall, color = if (enabled || mode == VideoEnhancement.Off) colors.textPrimary else colors.textSecondary)
                        Text(stringResource(mode.description), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
            }
        }
        Text(stringResource(Res.string.enhancement_limits), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
    }
}

/**
 * Android video settings panel. Without a quality choice (plain files, or an engine that can't
 * switch) it is the video enhancement panel as before. When the stream offers qualities, it is
 * titled "Video" like the iOS panel and holds two headed sections: Quality and video enhancement.
 */
@Composable
internal fun AndroidVideoSettingsModal(
    visible: Boolean,
    settings: PlayerSettingsUiState,
    available: Boolean,
    videoQualities: List<VideoQuality>,
    currentVideoWidth: Int,
    currentVideoHeight: Int,
    onVideoQualitySelected: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val status by VideoEnhancementRuntime.status.collectAsState()
    val frameInfo by VideoEnhancementRuntime.frameInfo.collectAsState()
    val colors = MaterialTheme.nuvio.colors
    // One rendition leaves nothing to pick, and the panel stays as it was.
    val showQuality = videoQualities.size > 1
    PlayerSidePanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            PlayerPanelHeader(title = stringResource(if (showQuality) Res.string.player_video_settings_title else Res.string.enhancement_title)) {
                PlayerPanelIconButton(Icons.Rounded.Close, stringResource(Res.string.action_close), onDismiss)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (showQuality) {
                    VideoQualityOptions(
                        qualities = videoQualities,
                        currentVideoWidth = currentVideoWidth,
                        currentVideoHeight = currentVideoHeight,
                        dataSaverEnabled = settings.dataSaverEnabled,
                        onQualitySelected = onVideoQualitySelected,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showQuality) {
                        Text(stringResource(Res.string.enhancement_title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = colors.accent)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(if (available) status.message else Res.string.enhancement_unavailable), style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                            frameInfo?.takeIf { available && status == EnhancementStatus.Active }?.let { info ->
                                Text(stringResource(Res.string.enhancement_active_dimensions, info.inputWidth, info.inputHeight, info.outputWidth, info.outputHeight),
                                    style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            }
                        }
                    }
                }
                VideoEnhancementOptions(settings.videoEnhancement, enabled = available)
            }
        }
    }
}

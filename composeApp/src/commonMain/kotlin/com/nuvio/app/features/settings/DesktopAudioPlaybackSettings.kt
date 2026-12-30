package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.NightMode
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.settings_playback_night_mode
import nuvio.composeapp.generated.resources.settings_playback_night_mode_light
import nuvio.composeapp.generated.resources.settings_playback_night_mode_medium
import nuvio.composeapp.generated.resources.settings_playback_night_mode_off
import nuvio.composeapp.generated.resources.settings_playback_night_mode_strong
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopAudioPlaybackSettings(isTablet: Boolean, settings: PlayerSettingsUiState) {
    var showNightMode by remember { mutableStateOf(false) }
    if (showNightMode) AlertDialog(
        onDismissRequest = { showNightMode = false },
        title = { Text(stringResource(Res.string.settings_playback_night_mode)) },
        text = {
            Column {
                Text("Lifts dialogue and quiet sounds, so you can keep the volume low.")
                NightMode.entries.forEach { mode ->
                    TextButton(onClick = {
                        PlayerSettingsRepository.setNightMode(mode)
                        showNightMode = false
                    }) { Text(nightModeLabel(mode)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { showNightMode = false }) { Text(stringResource(Res.string.action_close)) }
        },
    )
    SettingsSection(title = "Audio adjustments", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            AudioTuningSlider("Audio delay", settings.audioDelayMs.toFloat(), -2000f..2000f, "ms") {
                PlayerSettingsRepository.setAudioDelayMs((it / 50).toInt() * 50)
            }
            SettingsGroupDivider(isTablet = isTablet)
            AudioTuningSlider("Audio boost", settings.audioAmplificationDb, 0f..12f, "dB") {
                PlayerSettingsRepository.setAudioAmplificationDb(it.toInt().toFloat())
            }
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_playback_night_mode),
                description = nightModeLabel(settings.nightMode),
                isTablet = isTablet,
                onClick = { showNightMode = true },
            )
        }
    }
}

@Composable
private fun nightModeLabel(mode: NightMode): String = stringResource(
    when (mode) {
        NightMode.OFF -> Res.string.settings_playback_night_mode_off
        NightMode.LIGHT -> Res.string.settings_playback_night_mode_light
        NightMode.MEDIUM -> Res.string.settings_playback_night_mode_medium
        NightMode.STRONG -> Res.string.settings_playback_night_mode_strong
    },
)

@Composable
private fun AudioTuningSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    onChanged: (Float) -> Unit,
) {
    var draft by remember(value) { mutableFloatStateOf(value) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("$title · ${draft.toInt()} $unit", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onChanged(draft) },
            valueRange = range,
        )
    }
}

package com.nuvio.app.features.settings

import androidx.compose.runtime.*
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.player.rememberAudioOutputKey
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.NightMode
import com.nuvio.app.isIos
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AudioPlaybackSettings(isTablet: Boolean, settings: PlayerSettingsUiState) {
    var showChannels by remember { mutableStateOf(false) }
    var showNightMode by remember { mutableStateOf(false) }
    if (showNightMode) DialogSurface(
        onDismissRequest = { showNightMode = false },
        title = stringResource(Res.string.settings_playback_night_mode),
        message = stringResource(Res.string.settings_playback_night_mode_exoplayer),
    ) {
        DialogOptions {
            NightMode.entries.forEach { mode ->
                DialogOption(
                    text = nightModeLabel(mode),
                    selected = mode == settings.nightMode,
                    onClick = {
                        PlayerSettingsRepository.setNightMode(mode)
                        showNightMode = false
                    },
                )
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_close), onClick = { showNightMode = false })
        }
    }
    val outputKey = rememberAudioOutputKey(settings.rememberAudioDelay)
    LaunchedEffect(outputKey, settings.rememberAudioDelay) { PlayerSettingsRepository.setActiveAudioDevice(outputKey) }
    if (showChannels) DialogSurface(onDismissRequest = { showChannels = false }, title = "Output channels") {
        val selectedChannels = settings.audioChannels.let { if (it == "auto") "stereo" else it }
        DialogOptions {
            listOf("mono" to "Mono", "stereo" to "Stereo", "5.1" to "5.1 surround", "7.1" to "7.1 surround").forEach { (value, label) ->
                DialogOption(
                    text = label,
                    selected = value == selectedChannels,
                    onClick = { PlayerSettingsRepository.setAudioChannels(value); showChannels = false },
                )
            }
        }
        DialogButtons { DialogButton(text = "Close", onClick = { showChannels = false }) }
    }
    SettingsSection(title = "Audio processing", isTablet = isTablet) {
        SettingsGroup {
            if (!isIos) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_night_mode),
                    description = nightModeLabel(settings.nightMode),
                    isTablet = isTablet,
                    onClick = { showNightMode = true },
                )
            }
            SettingsSwitchRow(title = "Remember audio delay", description = "Save audio sync separately for each output device. Temporary adjustments are available in the player’s audio menu.", checked = settings.rememberAudioDelay, isTablet = isTablet, onCheckedChange = PlayerSettingsRepository::setRememberAudioDelay)
            if (settings.rememberAudioDelay) AudioValueSlider(isTablet, "Audio delay", settings.audioDelayMs.toFloat(), -2000f..2000f, "${settings.audioDelayMs} ms") { PlayerSettingsRepository.setAudioDelayMs(it.toInt()) }
            SettingsSwitchRow(title = "Remember amplification", description = "Restore amplification for new playback sessions. Temporary adjustments are available in the player’s audio menu.", checked = settings.persistAudioAmplification, isTablet = isTablet, onCheckedChange = PlayerSettingsRepository::setPersistAudioAmplification)
            if (settings.persistAudioAmplification) AudioValueSlider(isTablet, "Amplification", settings.audioAmplificationDb, 0f..20f, "${settings.audioAmplificationDb.toInt()} dB", PlayerSettingsRepository::setAudioAmplificationDb)
            SettingsSwitchRow(title = "Downmix audio", description = "Mix surround audio to the selected speaker layout. Applies when starting playback.", checked = settings.audioDownmix, isTablet = isTablet, onCheckedChange = PlayerSettingsRepository::setAudioDownmix)
            if (settings.audioDownmix) {
                SettingsNavigationRow(title = "Output channels", description = settings.audioChannels.let { if (it == "auto") "Stereo" else it }, isTablet = isTablet, onClick = { showChannels = true })
                SettingsSwitchRow(title = "Maintain original volume", description = "Keep the original mix level instead of reducing it to prevent clipping.", checked = settings.audioMaintainVolume, isTablet = isTablet, onCheckedChange = PlayerSettingsRepository::setAudioMaintainVolume)
                AudioValueSlider(isTablet, "Center mix level", settings.audioCenterMixLevel, 0f..1.5f, "${(settings.audioCenterMixLevel * 100).toInt()}%", PlayerSettingsRepository::setAudioCenterMixLevel)
            }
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
private fun AudioValueSlider(isTablet: Boolean, title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit) {
    SettingsSliderBlock(title = title, valueText = label, isTablet = isTablet) {
        SettingsSlider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}

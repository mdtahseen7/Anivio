package com.nuvio.app.features.settings

import androidx.compose.runtime.*
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.player.VideoEnhancement
import com.nuvio.app.features.player.VideoEnhancementOptions
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun VideoEnhancementSettings(isTablet: Boolean, selected: VideoEnhancement, enabled: Boolean) {
    var show by remember { mutableStateOf(false) }
    SettingsSection(title = stringResource(Res.string.enhancement_title), isTablet = isTablet) {
        SettingsGroup {
            SettingsNavigationRow(title = stringResource(Res.string.enhancement_mode),
                description = stringResource(if (enabled) selected.label else Res.string.enhancement_unavailable),
                isTablet = isTablet, enabled = enabled, onClick = { show = true })
        }
    }
    if (show) DialogSurface(onDismissRequest = { show = false }, title = stringResource(Res.string.enhancement_title)) {
        DialogOptions { VideoEnhancementOptions(selected, enabled) }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_close), onClick = { show = false }) }
    }
}

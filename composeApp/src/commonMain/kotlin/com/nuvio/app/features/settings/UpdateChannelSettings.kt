package com.nuvio.app.features.settings

import androidx.compose.runtime.*
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.updater.UpdateChannel
import com.nuvio.app.features.updater.UpdatePreferences

@Composable
internal fun UpdateChannelSettingsRow(isTablet: Boolean) {
    val channel by UpdatePreferences.channel.collectAsState()
    var show by remember { mutableStateOf(false) }
    SettingsNavigationRow(title = "Update channel", icon = SettingsIcons.Star, description = if (channel == UpdateChannel.STABLE) "Stable · released updates" else "Beta · includes preview releases", isTablet = isTablet, onClick = { show = true })
    if (show) DialogSurface(
        onDismissRequest = { show = false },
        title = "Update channel",
        message = "Stable receives released versions. Beta also receives preview releases, which may contain unfinished features.",
    ) {
        DialogOptions {
            listOf(UpdateChannel.STABLE to "Stable", UpdateChannel.BETA to "Beta").forEach { (option, label) ->
                DialogOption(
                    text = label,
                    selected = option == channel,
                    onClick = { UpdatePreferences.setChannel(option); show = false },
                )
            }
        }
    }
}

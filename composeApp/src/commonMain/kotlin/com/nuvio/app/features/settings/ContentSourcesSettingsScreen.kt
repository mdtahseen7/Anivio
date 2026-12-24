package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.plugins.PluginRepository

private enum class ContentSourceTab { PLUGINS, ADDONS }

@Composable
fun ContentSourcesSettingsScreen(onBack: () -> Unit, startOnAddons: Boolean = false) {
    LaunchedEffect(Unit) {
        AddonRepository.initialize()
        if (AppFeaturePolicy.pluginsEnabled) PluginRepository.initialize()
    }

    var tab by rememberSaveable {
        mutableStateOf(
            if (startOnAddons || !AppFeaturePolicy.pluginsEnabled) ContentSourceTab.ADDONS
            else ContentSourceTab.PLUGINS,
        )
    }

    SettingsFullScreenPage(title = "Content sources", onBack = onBack) {
        if (AppFeaturePolicy.pluginsEnabled) {
            item {
                OpenPageTabs(
                    labels = ContentSourceTab.entries.map { tab ->
                        when (tab) {
                            ContentSourceTab.PLUGINS -> "Providers"
                            ContentSourceTab.ADDONS -> "Add-ons"
                        }
                    },
                    selectedIndex = tab.ordinal,
                    onSelected = { tab = ContentSourceTab.entries[it] },
                    sidePadding = settingsRowPadding(isTablet = false),
                )
            }
        }
        if (tab == ContentSourceTab.PLUGINS && AppFeaturePolicy.pluginsEnabled) {
            pluginsSettingsContent()
        } else {
            addonsSettingsContent()
        }
    }
}

package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.settings_mdb_add_api_key_first
import nuvio.composeapp.generated.resources.settings_mdb_api_key_description
import nuvio.composeapp.generated.resources.settings_mdb_api_key_label
import nuvio.composeapp.generated.resources.settings_mdb_enable_ratings
import nuvio.composeapp.generated.resources.settings_mdb_enable_ratings_description
import nuvio.composeapp.generated.resources.settings_mdb_section_api_key
import nuvio.composeapp.generated.resources.settings_mdb_section_rating_providers
import nuvio.composeapp.generated.resources.settings_mdb_show_on_hero
import nuvio.composeapp.generated.resources.settings_mdb_show_on_hero_description
import nuvio.composeapp.generated.resources.source_audience_score
import nuvio.composeapp.generated.resources.source_imdb
import nuvio.composeapp.generated.resources.source_letterboxd
import nuvio.composeapp.generated.resources.source_mal
import nuvio.composeapp.generated.resources.source_metacritic
import nuvio.composeapp.generated.resources.source_rotten_tomatoes
import nuvio.composeapp.generated.resources.source_tmdb
import nuvio.composeapp.generated.resources.source_trakt
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.mdbListSettingsContent(
    isTablet: Boolean,
    settings: MdbListSettings,
) {
    val providerControlsEnabled = settings.enabled && settings.hasApiKey

    item {
        SettingsGroup {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_mdb_enable_ratings),
                description = stringResource(Res.string.settings_mdb_enable_ratings_description),
                checked = settings.enabled,
                enabled = settings.hasApiKey,
                isTablet = isTablet,
                onCheckedChange = MdbListSettingsRepository::setEnabled,
            )
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_mdb_show_on_hero),
                description = stringResource(Res.string.settings_mdb_show_on_hero_description),
                checked = settings.showOnHero,
                enabled = providerControlsEnabled,
                isTablet = isTablet,
                onCheckedChange = MdbListSettingsRepository::setShowOnHero,
            )
            if (!settings.hasApiKey) {
                SettingsNote(
                    isTablet = isTablet,
                    text = stringResource(Res.string.settings_mdb_add_api_key_first),
                )
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_mdb_section_api_key),
            isTablet = isTablet,
        ) {
            SettingsApiKeyBlock(
                isTablet = isTablet,
                title = null,
                description = stringResource(Res.string.settings_mdb_api_key_description),
                label = stringResource(Res.string.settings_mdb_api_key_label),
                saveLabel = stringResource(Res.string.action_save),
                value = settings.apiKey,
                onSave = MdbListSettingsRepository::setApiKey,
            )
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_mdb_section_rating_providers),
            isTablet = isTablet,
        ) {
            SettingsGroup {
                ProviderRows(
                    isTablet = isTablet,
                    settings = settings,
                    controlsEnabled = providerControlsEnabled,
                )
            }
        }
    }
}

@Composable
private fun ProviderRows(
    isTablet: Boolean,
    settings: MdbListSettings,
    controlsEnabled: Boolean,
) {
    val providers = listOf(
        MdbListMetadataService.PROVIDER_IMDB to Res.string.source_imdb,
        MdbListMetadataService.PROVIDER_TMDB to Res.string.source_tmdb,
        MdbListMetadataService.PROVIDER_TOMATOES to Res.string.source_rotten_tomatoes,
        MdbListMetadataService.PROVIDER_METACRITIC to Res.string.source_metacritic,
        MdbListMetadataService.PROVIDER_TRAKT to Res.string.source_trakt,
        MdbListMetadataService.PROVIDER_LETTERBOXD to Res.string.source_letterboxd,
        MdbListMetadataService.PROVIDER_AUDIENCE to Res.string.source_audience_score,
        MdbListMetadataService.PROVIDER_MAL to Res.string.source_mal,
    )

    providers.forEach { (providerId, providerLabelRes) ->
        SettingsSwitchRow(
            title = stringResource(providerLabelRes),
            checked = settings.isProviderEnabled(providerId),
            enabled = controlsEnabled,
            isTablet = isTablet,
            onCheckedChange = { checked ->
                MdbListSettingsRepository.setProviderEnabled(providerId, checked)
            },
        )
    }
}

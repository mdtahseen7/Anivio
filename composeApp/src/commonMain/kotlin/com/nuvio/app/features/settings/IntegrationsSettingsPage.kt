package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.anilist.TvdbSettingsRepository
import com.nuvio.app.features.discord.discordRichPresenceSupported
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_page_debrid
import nuvio.composeapp.generated.resources.compose_settings_page_mdblist_ratings
import nuvio.composeapp.generated.resources.compose_settings_page_tmdb_enrichment
import nuvio.composeapp.generated.resources.settings_integrations_debrid_description
import nuvio.composeapp.generated.resources.settings_integrations_discord_section
import nuvio.composeapp.generated.resources.settings_integrations_mdblist_description
import nuvio.composeapp.generated.resources.settings_integrations_tmdb_description
import nuvio.composeapp.generated.resources.settings_tvdb_api_key_label
import nuvio.composeapp.generated.resources.settings_tvdb_bundled_key_note
import nuvio.composeapp.generated.resources.settings_tvdb_description
import nuvio.composeapp.generated.resources.settings_tvdb_save
import nuvio.composeapp.generated.resources.settings_tvdb_title
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.integrationsContent(
    isTablet: Boolean,
    onTmdbClick: () -> Unit,
    onMdbListClick: () -> Unit,
    onDebridClick: () -> Unit,
) {
    item {
        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(Res.string.compose_settings_page_tmdb_enrichment),
                description = stringResource(Res.string.settings_integrations_tmdb_description),
                icon = SettingsIcons.Film,
                isTablet = isTablet,
                onClick = onTmdbClick,
            )
            SettingsNavigationRow(
                title = stringResource(Res.string.compose_settings_page_mdblist_ratings),
                description = stringResource(Res.string.settings_integrations_mdblist_description),
                icon = SettingsIcons.Star,
                isTablet = isTablet,
                onClick = onMdbListClick,
            )
            SettingsNavigationRow(
                title = stringResource(Res.string.compose_settings_page_debrid),
                description = stringResource(Res.string.settings_integrations_debrid_description),
                icon = SettingsIcons.Link,
                isTablet = isTablet,
                onClick = onDebridClick,
            )
        }
    }

    // Inline rather than its own page: a single key is the whole TVDB configuration.
    item {
        SettingsSection(
            title = stringResource(Res.string.settings_tvdb_title),
            isTablet = isTablet,
        ) {
            TvdbApiKey(isTablet = isTablet)
        }
    }

    if (discordRichPresenceSupported) {
        item {
            SettingsSection(
                title = stringResource(Res.string.settings_integrations_discord_section),
                isTablet = isTablet,
            ) {
                DiscordConnectionCard(isTablet = isTablet)
            }
        }
    }
}

@Composable
private fun TvdbApiKey(isTablet: Boolean) {
    val settings by remember {
        TvdbSettingsRepository.ensureLoaded()
        TvdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()

    SettingsApiKeyBlock(
        isTablet = isTablet,
        title = null,
        description = stringResource(Res.string.settings_tvdb_description),
        note = stringResource(Res.string.settings_tvdb_bundled_key_note).takeIf { !settings.hasUserApiKey },
        label = stringResource(Res.string.settings_tvdb_api_key_label),
        saveLabel = stringResource(Res.string.settings_tvdb_save),
        value = settings.apiKey,
        onSave = TvdbSettingsRepository::setApiKey,
    )
}

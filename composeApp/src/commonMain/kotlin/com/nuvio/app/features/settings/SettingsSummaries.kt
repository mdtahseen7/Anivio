package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.labelRes
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.MangaDownloadsRepository
import com.nuvio.app.features.downloads.formatBytes
import com.nuvio.app.features.downloads.storageSummary
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.SubtitleLanguageOption
import com.nuvio.app.features.player.languageLabelForCode
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.effectiveLibrarySourceMode
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// What each row of the main Settings page is set to, in a few words.

@Composable
internal fun appearanceSummary(): String {
    val theme by ThemeSettingsRepository.selectedTheme.collectAsStateWithLifecycle()
    return stringResource(Res.string.settings_summary_theme, stringResource(theme.labelRes))
}

@Composable
internal fun layoutSummary(): String {
    val style by PosterCardStyleRepository.uiState.collectAsStateWithLifecycle()
    return stringResource(
        if (style.catalogLandscapeModeEnabled) Res.string.settings_summary_wide_covers else Res.string.settings_summary_tall_covers,
    )
}

@Composable
internal fun contentSummary(): String {
    val addons = AddonRepository.uiState.collectAsStateWithLifecycle().value.addons.enabledAddons().size
    val plugins by PluginRepository.uiState.collectAsStateWithLifecycle()
    val providers = if (AppFeaturePolicy.pluginsEnabled && plugins.pluginsEnabled) plugins.scrapers.count { it.enabled } else 0
    return listOfNotNull(
        if (providers > 0) pluralStringResource(Res.plurals.settings_summary_providers, providers, providers) else null,
        if (addons > 0) pluralStringResource(Res.plurals.settings_summary_addons, addons, addons) else null,
    ).joinToString().ifEmpty { stringResource(Res.string.compose_settings_root_content_discovery_description) }
}

@Composable
internal fun playbackSummary(): String {
    val settings by PlayerSettingsRepository.uiState.collectAsStateWithLifecycle()
    if (settings.externalPlayerEnabled) return stringResource(Res.string.settings_summary_external_player)
    val language = settings.preferredSubtitleLanguage
    val subtitles = if (language == SubtitleLanguageOption.NONE) {
        stringResource(Res.string.settings_summary_no_subtitles)
    } else {
        stringResource(Res.string.settings_summary_subtitles, subtitleLanguageLabel(language))
    }
    return if (settings.streamAutoPlayNextEpisodeEnabled) "$subtitles, ${stringResource(Res.string.settings_summary_plays_next)}" else subtitles
}

@Composable
internal fun subtitleLanguageLabel(language: String): String = when (language) {
    SubtitleLanguageOption.NONE -> stringResource(Res.string.settings_playback_option_none)
    SubtitleLanguageOption.DEVICE -> stringResource(Res.string.settings_playback_option_device_language)
    SubtitleLanguageOption.FORCED -> stringResource(Res.string.settings_playback_option_forced)
    else -> languageLabelForCode(language)
}

@Composable
internal fun downloadsSummary(): String {
    val anime by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val manga by remember {
        MangaDownloadsRepository.ensureLoaded()
        MangaDownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val summaries = remember(anime, manga) { listOf(anime.storageSummary(), manga.storageSummary()) }
    val count = summaries.sumOf { it.completedCount }
    if (count == 0) return stringResource(Res.string.settings_summary_no_downloads)
    val label = pluralStringResource(Res.plurals.settings_summary_downloads, count, count)
    val bytes = summaries.sumOf { it.bytes }
    return if (bytes > 0) "$label, ${formatBytes(bytes)}" else label
}

@Composable
internal fun trackingSummary(): String {
    val settings by TrackingSettingsRepository.uiState.collectAsStateWithLifecycle()
    return when (val source = effectiveLibrarySourceMode(settings.librarySourceMode, ::canPowerLibrary)) {
        LibrarySourceMode.LOCAL -> stringResource(Res.string.settings_summary_library_local)
        else -> stringResource(Res.string.settings_summary_library_source, librarySourceModeLabel(source))
    }
}

@Composable
internal fun integrationsSummary(): String {
    val tmdb by TmdbSettingsRepository.uiState.collectAsStateWithLifecycle()
    val mdbList by MdbListSettingsRepository.uiState.collectAsStateWithLifecycle()
    val debrid by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    val connected = DebridProviders.configuredServices(debrid).size +
        (if (tmdb.enabled && tmdb.hasApiKey) 1 else 0) +
        (if (mdbList.enabled && mdbList.hasApiKey) 1 else 0)
    if (connected == 0) return stringResource(Res.string.compose_settings_root_integrations_description)
    return pluralStringResource(Res.plurals.settings_summary_connected, connected, connected)
}

@Composable
internal fun notificationsSummary(): String {
    val alerts by EpisodeReleaseNotificationsRepository.uiState.collectAsStateWithLifecycle()
    return stringResource(if (alerts.isEnabled) Res.string.settings_summary_alerts_on else Res.string.settings_summary_alerts_off)
}

@Composable
internal fun accountSummary(): String {
    val state by AuthRepository.state.collectAsStateWithLifecycle()
    return stringResource(
        when ((state as? AuthState.Authenticated)?.isAnonymous) {
            null -> Res.string.settings_account_not_signed_in
            true -> Res.string.settings_account_status_anonymous
            false -> Res.string.settings_account_status_signed_in
        },
    )
}

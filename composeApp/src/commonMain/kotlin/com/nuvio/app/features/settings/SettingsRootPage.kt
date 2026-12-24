package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.updater.AppUpdaterPlatform
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.settingsRootContent(
    isTablet: Boolean,
    sectionPage: SettingsPage = SettingsPage.Root,
    onSectionClick: (SettingsPage) -> Unit,
    incognitoModeEnabled: Boolean = false,
    onIncognitoModeChanged: (Boolean) -> Unit = {},
    dataSaverEnabled: Boolean = false,
    onDataSaverChanged: (Boolean) -> Unit = {},
    onAboutClick: () -> Unit,
    onPrivacyPolicyClick: () -> Unit,
    onLicensesAttributionsClick: () -> Unit,
    onCheckForUpdatesClick: (() -> Unit)? = null,
    onTestUpdateBannerClick: (() -> Unit)? = null,
    onDownloadsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSwitchProfileClick: (() -> Unit)? = null,
    onWatchPartyClick: (() -> Unit)? = null,
    showAccountSection: Boolean = true,
    showGeneralSection: Boolean = true,
    showAboutSection: Boolean = true,
    showAdvancedSection: Boolean = true,
    showAboutPage: Boolean = true,
) {
    if (sectionPage != SettingsPage.Root) {
        settingsHubContent(
            isTablet, sectionPage, onSectionClick,
            incognitoModeEnabled, onIncognitoModeChanged, dataSaverEnabled, onDataSaverChanged,
            onAboutClick, onPrivacyPolicyClick, onLicensesAttributionsClick, onCheckForUpdatesClick, onTestUpdateBannerClick,
            onDownloadsClick, onAccountClick, onSwitchProfileClick, onWatchPartyClick, showAboutPage,
        )
        return
    }

    // On a tablet the profile stands in the sidebar.
    if (!isTablet) item(key = "settings-profile") { SettingsProfileHeader(onSwitchProfileClick) }
    if (showGeneralSection) {
        item(key = "settings-look") {
            SettingsSection(stringResource(Res.string.settings_section_personalize), isTablet) {
                SettingsPageRow(SettingsPage.Appearance, appearanceSummary(), SettingsIcons.Appearance, isTablet, onSectionClick)
                SettingsPageRow(SettingsPage.Layout, layoutSummary(), SettingsIcons.Layout, isTablet, onSectionClick)
            }
        }
        item(key = "settings-watching") {
            SettingsSection(stringResource(Res.string.settings_group_watching), isTablet) {
                SettingsPageRow(SettingsPage.ContentDiscovery, contentSummary(), SettingsIcons.Compass, isTablet, onSectionClick)
                SettingsPageRow(SettingsPage.Playback, playbackSummary(), SettingsIcons.Play, isTablet, onSectionClick)
                SettingsNavigationRow(
                    title = stringResource(Res.string.compose_settings_root_downloads_title),
                    description = downloadsSummary(),
                    icon = SettingsIcons.Download,
                    isTablet = isTablet,
                    onClick = onDownloadsClick,
                )
            }
        }
    }
    if (showGeneralSection || showAccountSection || showAdvancedSection) {
        item(key = "settings-connections") {
            SettingsSection(stringResource(Res.string.settings_group_connections), isTablet) {
                if (showAccountSection) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.compose_settings_page_account),
                        description = accountSummary(),
                        icon = SettingsIcons.Account,
                        isTablet = isTablet,
                        onClick = onAccountClick,
                    )
                }
                if (showGeneralSection) {
                    SettingsPageRow(SettingsPage.TraktAuthentication, trackingSummary(), SettingsIcons.Tracking, isTablet, onSectionClick)
                    SettingsPageRow(SettingsPage.Integrations, integrationsSummary(), SettingsIcons.Link, isTablet, onSectionClick)
                }
                if (showAdvancedSection) {
                    SettingsPageRow(SettingsPage.Notifications, notificationsSummary(), SettingsIcons.Bell, isTablet, onSectionClick)
                }
            }
        }
    }
    if (showGeneralSection || showAdvancedSection || showAboutSection) {
        item(key = "settings-device") {
            SettingsSection(
                stringResource(if (isTablet) Res.string.settings_group_this_tablet else Res.string.settings_group_this_phone),
                isTablet,
            ) {
                if (showGeneralSection) {
                    IncognitoRow(incognitoModeEnabled, isTablet, onIncognitoModeChanged)
                    DataSaverRow(dataSaverEnabled, isTablet, onDataSaverChanged)
                }
                if (showAdvancedSection) {
                    SettingsPageRow(
                        SettingsPage.Advanced, stringResource(Res.string.compose_settings_root_advanced_description),
                        SettingsIcons.Advanced, isTablet, onSectionClick,
                    )
                }
                if (showAboutSection) {
                    SettingsPageRow(
                        SettingsPage.AboutSettings, stringResource(Res.string.settings_root_about_summary),
                        SettingsIcons.Info, isTablet, onSectionClick,
                    )
                }
            }
        }
    }
    item(key = "settings-footer") {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppBrandMark(Modifier.padding(bottom = 8.dp).height(46.dp), contentDescription = "Anivio")
            Text(
                stringResource(Res.string.compose_about_made_with),
                style = MaterialTheme.typography.bodySmall, color = openPageDetailColor, textAlign = TextAlign.Center,
            )
            Text(
                stringResource(Res.string.compose_about_version_format, AppVersionConfig.VERSION_NAME, AppVersionConfig.VERSION_CODE.toString()),
                style = MaterialTheme.typography.bodySmall, color = openPageDetailColor,
            )
        }
    }
}

/** The pages that only lead on to other pages. */
private fun LazyListScope.settingsHubContent(
    isTablet: Boolean,
    page: SettingsPage,
    onPageClick: (SettingsPage) -> Unit,
    incognitoModeEnabled: Boolean,
    onIncognitoModeChanged: (Boolean) -> Unit,
    dataSaverEnabled: Boolean,
    onDataSaverChanged: (Boolean) -> Unit,
    onAboutClick: () -> Unit,
    onPrivacyPolicyClick: () -> Unit,
    onLicensesAttributionsClick: () -> Unit,
    onCheckForUpdatesClick: (() -> Unit)?,
    onTestUpdateBannerClick: (() -> Unit)?,
    onDownloadsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSwitchProfileClick: (() -> Unit)?,
    onWatchPartyClick: (() -> Unit)?,
    showAboutPage: Boolean,
) {
    val rows = mutableListOf<SettingsHubRow>()
    fun row(title: StringResource, description: StringResource, icon: ImageVector, action: () -> Unit) {
        rows += SettingsHubRow(title, description, icon, action)
    }
    fun page(target: SettingsPage, description: StringResource, icon: ImageVector) {
        row(target.titleRes, description, icon) { onPageClick(target) }
    }
    when (page) {
        SettingsPage.YourSpace -> {
            row(Res.string.compose_settings_page_account, Res.string.compose_settings_root_account_description, SettingsIcons.Account, onAccountClick)
            onSwitchProfileClick?.let { row(Res.string.compose_settings_root_switch_profile_title, Res.string.compose_settings_root_switch_profile_description, SettingsIcons.Swap, it) }
            onWatchPartyClick?.let { row(Res.string.party_title, Res.string.party_settings_description, SettingsIcons.Party, it) }
        }
        SettingsPage.Personalize -> {
            page(SettingsPage.Appearance, Res.string.settings_root_appearance_summary, SettingsIcons.Appearance)
            page(SettingsPage.Layout, Res.string.settings_layout_description, SettingsIcons.Layout)
        }
        SettingsPage.WatchSettings -> {
            page(SettingsPage.ContentDiscovery, Res.string.compose_settings_root_content_discovery_description, SettingsIcons.Compass)
            page(SettingsPage.Playback, Res.string.settings_playback_subtitle, SettingsIcons.Play)
        }
        SettingsPage.Services -> {
            page(SettingsPage.Integrations, Res.string.compose_settings_root_integrations_description, SettingsIcons.Link)
            page(SettingsPage.TraktAuthentication, Res.string.compose_settings_root_tracking_description, SettingsIcons.Tracking)
        }
        SettingsPage.Anivio -> {
            row(Res.string.compose_settings_root_downloads_title, Res.string.compose_settings_root_downloads_description, SettingsIcons.Download, onDownloadsClick)
        }
        SettingsPage.SystemSettings -> {
            page(SettingsPage.Notifications, Res.string.compose_settings_root_notifications_description, SettingsIcons.Bell)
            page(SettingsPage.Advanced, Res.string.compose_settings_root_advanced_description, SettingsIcons.Advanced)
        }
        SettingsPage.AboutSettings -> {
            page(SettingsPage.SupportersContributors, Res.string.settings_community_description, SettingsIcons.Heart)
            if (showAboutPage) row(Res.string.compose_settings_page_about, Res.string.about_page_subtitle, SettingsIcons.Info, onAboutClick)
            row(Res.string.compose_settings_page_privacy_policy, Res.string.compose_settings_root_privacy_policy_description, SettingsIcons.Shield, onPrivacyPolicyClick)
            row(Res.string.compose_settings_page_licenses_attributions, Res.string.about_licenses_attributions_subtitle, SettingsIcons.File, onLicensesAttributionsClick)
            onCheckForUpdatesClick?.let { row(Res.string.compose_settings_root_check_updates_title, Res.string.compose_settings_root_check_updates_description, SettingsIcons.Update, it) }
            onTestUpdateBannerClick?.let { row(Res.string.updates_debug_test_title, Res.string.updates_debug_test_description, SettingsIcons.Bug, it) }
        }
        else -> Unit
    }
    item {
        SettingsGroup {
            rows.forEach { row ->
                SettingsNavigationRow(
                    title = stringResource(row.title),
                    description = stringResource(row.description),
                    icon = row.icon,
                    isTablet = isTablet,
                    onClick = row.onClick,
                )
            }
            if (page == SettingsPage.AboutSettings && AppUpdaterPlatform.isSupported) UpdateChannelSettingsRow(isTablet)
            if (page == SettingsPage.SystemSettings) {
                IncognitoRow(incognitoModeEnabled, isTablet, onIncognitoModeChanged)
                DataSaverRow(dataSaverEnabled, isTablet, onDataSaverChanged)
            }
        }
    }
}

private data class SettingsHubRow(
    val title: StringResource,
    val description: StringResource,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
private fun SettingsPageRow(
    page: SettingsPage,
    description: String,
    icon: ImageVector,
    isTablet: Boolean,
    onPageClick: (SettingsPage) -> Unit,
) {
    SettingsNavigationRow(
        title = stringResource(page.titleRes),
        description = description,
        icon = icon,
        isTablet = isTablet,
        onClick = { onPageClick(page) },
    )
}

@Composable
private fun IncognitoRow(enabled: Boolean, isTablet: Boolean, onChange: (Boolean) -> Unit) {
    SettingsSwitchRow(
        title = stringResource(Res.string.settings_incognito_mode_title),
        description = stringResource(Res.string.settings_summary_incognito),
        icon = SettingsIcons.Incognito,
        checked = enabled,
        isTablet = isTablet,
        onCheckedChange = { on ->
            onChange(on)
            NuvioToastController.show(if (on) "Incognito mode is on" else "Incognito mode is off")
        },
    )
}

@Composable
private fun DataSaverRow(enabled: Boolean, isTablet: Boolean, onChange: (Boolean) -> Unit) {
    SettingsSwitchRow(
        title = "Data saver",
        description = stringResource(Res.string.settings_summary_data_saver),
        icon = SettingsIcons.DataSaver,
        checked = enabled,
        isTablet = isTablet,
        onCheckedChange = onChange,
    )
}

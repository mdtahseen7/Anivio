package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_notifications_disabled_in_app
import nuvio.composeapp.generated.resources.settings_notifications_episode_release_alerts
import nuvio.composeapp.generated.resources.settings_notifications_episode_release_alerts_description
import nuvio.composeapp.generated.resources.settings_notifications_exact_alarm_action
import nuvio.composeapp.generated.resources.settings_notifications_exact_alarm_description
import nuvio.composeapp.generated.resources.settings_notifications_exact_alarm_title
import nuvio.composeapp.generated.resources.settings_notifications_permission_disabled
import nuvio.composeapp.generated.resources.settings_notifications_scheduled_count
import nuvio.composeapp.generated.resources.settings_notifications_section_alerts
import nuvio.composeapp.generated.resources.settings_notifications_subscribed_count
import nuvio.composeapp.generated.resources.settings_notifications_section_test
import nuvio.composeapp.generated.resources.settings_notifications_send_test
import nuvio.composeapp.generated.resources.settings_notifications_sending_test
import nuvio.composeapp.generated.resources.settings_notifications_test_for_title
import nuvio.composeapp.generated.resources.settings_notifications_test_requires_saved_show
import nuvio.composeapp.generated.resources.settings_notifications_test_title
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.notificationsSettingsContent(
    isTablet: Boolean,
    uiState: EpisodeReleaseNotificationsUiState,
) {
    item {
        SettingsSection(
            title = stringResource(Res.string.settings_notifications_section_alerts),
            isTablet = isTablet,
        ) {
            SettingsGroup {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_notifications_episode_release_alerts),
                    description = stringResource(Res.string.settings_notifications_episode_release_alerts_description),
                    checked = uiState.isEnabled,
                    enabled = !uiState.isLoading,
                    isTablet = isTablet,
                    onCheckedChange = EpisodeReleaseNotificationsRepository::setEnabled,
                )
                // Android 12+: without "Alarms & reminders" the alerts fall back to inexact
                // WorkManager and may arrive late. iOS never needs this.
                if (uiState.isEnabled && !uiState.exactAlarmGranted) {
                    ExactAlarmRow(isTablet = isTablet)
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_notifications_section_test),
            isTablet = isTablet,
        ) {
            NotificationTest(
                isTablet = isTablet,
                uiState = uiState,
            )
        }
    }
}

@Composable
private fun ExactAlarmRow(isTablet: Boolean) {
    // The grant happens in system settings; refresh (and re-schedule as exact alarms)
    // as soon as the user comes back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                EpisodeReleaseNotificationsRepository.onReturnedFromSystemSettings()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsNavigationRow(
        title = stringResource(Res.string.settings_notifications_exact_alarm_title),
        description = stringResource(Res.string.settings_notifications_exact_alarm_description),
        isTablet = isTablet,
        trailingContent = { SettingsRowValue(stringResource(Res.string.settings_notifications_exact_alarm_action)) },
        onClick = { EpisodeReleaseNotificationPlatform.openExactAlarmSettings() },
    )
}

@Composable
private fun NotificationTest(
    isTablet: Boolean,
    uiState: EpisodeReleaseNotificationsUiState,
) {
    SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsBlockText(
            stringResource(Res.string.settings_notifications_test_title),
            uiState.testTargetTitle?.let { title ->
                stringResource(Res.string.settings_notifications_test_for_title, title)
            } ?: stringResource(Res.string.settings_notifications_test_requires_saved_show),
            if (uiState.isEnabled) {
                stringResource(Res.string.settings_notifications_scheduled_count, uiState.scheduledCount)
            } else {
                stringResource(Res.string.settings_notifications_disabled_in_app)
            },
            // Without this the switch is opaque: nothing else on this page reveals that alerts
            // are per-show now, so "0 scheduled" would read as broken rather than "none picked".
            stringResource(
                Res.string.settings_notifications_subscribed_count,
                uiState.subscribedShowCount,
            ),
        )

        EntryButton(
            text = if (uiState.isSendingTest) {
                stringResource(Res.string.settings_notifications_sending_test)
            } else {
                stringResource(Res.string.settings_notifications_send_test)
            },
            filled = false,
            enabled = !uiState.isSendingTest && !uiState.isLoading && uiState.testTargetTitle != null,
            onClick = EpisodeReleaseNotificationsRepository::sendTestNotification,
        )

        uiState.statusMessage?.let { message ->
            NotificationMessage(message, MaterialTheme.nuvio.colors.textPrimary)
        }
        uiState.errorMessage?.let { message ->
            NotificationMessage(message, MaterialTheme.colorScheme.error)
        }
        if (!uiState.permissionGranted) {
            NotificationMessage(
                stringResource(Res.string.settings_notifications_permission_disabled),
                MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun NotificationMessage(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

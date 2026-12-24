package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.anilist.AniListAuthError
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListAuthUiState
import com.nuvio.app.features.anilist.AniListConnectionMode
import com.nuvio.app.features.mal.MalAuthError
import com.nuvio.app.features.mal.MalAuthSettings
import com.nuvio.app.features.mal.MalAuthUiState
import com.nuvio.app.features.mal.MalConnectionMode
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.settings_anilist_approval_redirect
import nuvio.composeapp.generated.resources.settings_anilist_authorization_expired
import nuvio.composeapp.generated.resources.settings_anilist_authorization_revoked
import nuvio.composeapp.generated.resources.settings_anilist_connect
import nuvio.composeapp.generated.resources.settings_anilist_connected_as
import nuvio.composeapp.generated.resources.settings_anilist_connected_description
import nuvio.composeapp.generated.resources.settings_anilist_default_user
import nuvio.composeapp.generated.resources.settings_anilist_disconnect
import nuvio.composeapp.generated.resources.settings_anilist_finish_sign_in
import nuvio.composeapp.generated.resources.settings_anilist_invalid_callback
import nuvio.composeapp.generated.resources.settings_anilist_missing_credentials
import nuvio.composeapp.generated.resources.settings_anilist_open_login
import nuvio.composeapp.generated.resources.settings_anilist_sign_in_description
import nuvio.composeapp.generated.resources.settings_anilist_sign_in_failed
import nuvio.composeapp.generated.resources.settings_anilist_website
import nuvio.composeapp.generated.resources.settings_mal_connect
import nuvio.composeapp.generated.resources.settings_mal_sign_in_description
import nuvio.composeapp.generated.resources.settings_mal_website
import nuvio.composeapp.generated.resources.settings_tracking_disconnect_description
import nuvio.composeapp.generated.resources.settings_tracking_disconnect_title
import nuvio.composeapp.generated.resources.settings_tracking_failed_open_browser
import org.jetbrains.compose.resources.stringResource

internal enum class TrackingBrand(val displayName: String) {
    /** The app itself: on-device library and progress. */
    LOCAL("Anivio"),
    ANILIST("AniList"),
    MAL("MyAnimeList"),
    TMDB("TMDB"),
}

internal enum class TrackingConnectionCardMode {
    DISCONNECTED,
    AWAITING_APPROVAL,
    CONNECTED,
}

/**
 * Whether a brand can currently back the library or watch-progress source. Local is always
 * available; connected tracker availability is supplied by the provider registry.
 */
internal fun isTrackingBrandAvailable(
    brand: TrackingBrand,
    aniListConnected: Boolean,
    malConnected: Boolean,
): Boolean = when (brand) {
    TrackingBrand.LOCAL,
    TrackingBrand.TMDB,
    -> true
    TrackingBrand.ANILIST -> aniListConnected
    TrackingBrand.MAL -> malConnected
}

internal fun AniListConnectionMode.toTrackingConnectionCardMode(): TrackingConnectionCardMode = when (this) {
    AniListConnectionMode.DISCONNECTED -> TrackingConnectionCardMode.DISCONNECTED
    AniListConnectionMode.AWAITING_APPROVAL -> TrackingConnectionCardMode.AWAITING_APPROVAL
    AniListConnectionMode.CONNECTED -> TrackingConnectionCardMode.CONNECTED
}

internal fun MalConnectionMode.toTrackingConnectionCardMode(): TrackingConnectionCardMode = when (this) {
    MalConnectionMode.DISCONNECTED -> TrackingConnectionCardMode.DISCONNECTED
    MalConnectionMode.AWAITING_APPROVAL -> TrackingConnectionCardMode.AWAITING_APPROVAL
    MalConnectionMode.CONNECTED -> TrackingConnectionCardMode.CONNECTED
}

@Composable
internal fun TrackingProviderCards(
    isTablet: Boolean,
    aniListUiState: AniListAuthUiState,
    malUiState: MalAuthUiState,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            Row(modifier = Modifier.fillMaxWidth()) {
                AniListProviderCard(uiState = aniListUiState, isTablet = isTablet, modifier = Modifier.weight(1f))
                MalProviderCard(uiState = malUiState, isTablet = isTablet, modifier = Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AniListProviderCard(uiState = aniListUiState, isTablet = isTablet)
                MalProviderCard(uiState = malUiState, isTablet = isTablet)
            }
        }
    }
}

@Composable
private fun AniListProviderCard(
    uiState: AniListAuthUiState,
    isTablet: Boolean,
    modifier: Modifier = Modifier,
) {
    TrackingProviderCard(
        brand = TrackingBrand.ANILIST,
        mode = uiState.mode.toTrackingConnectionCardMode(),
        credentialsConfigured = uiState.credentialsConfigured,
        isLoading = uiState.isLoading,
        connectedLabel = stringResource(
            Res.string.settings_anilist_connected_as,
            uiState.username ?: stringResource(Res.string.settings_anilist_default_user),
        ),
        connectedDescription = stringResource(Res.string.settings_anilist_connected_description),
        avatarUrl = uiState.avatarUrl,
        signInDescription = stringResource(Res.string.settings_anilist_sign_in_description),
        finishSignInLabel = stringResource(Res.string.settings_anilist_finish_sign_in),
        approvalDescription = stringResource(Res.string.settings_anilist_approval_redirect),
        connectLabel = stringResource(Res.string.settings_anilist_connect),
        openLoginLabel = stringResource(Res.string.settings_anilist_open_login),
        disconnectLabel = stringResource(Res.string.settings_anilist_disconnect),
        missingCredentialsMessage = stringResource(Res.string.settings_anilist_missing_credentials),
        errorMessage = aniListErrorMessage(uiState.error),
        websiteLabel = stringResource(Res.string.settings_anilist_website),
        websiteUrl = ANILIST_WEBSITE_URL,
        onConnectRequested = AniListAuthRepository::onConnectRequested,
        onResumeAuthorization = {
            AniListAuthRepository.pendingAuthorizationUrl()
                ?: AniListAuthRepository.onConnectRequested()
        },
        onCancelAuthorization = AniListAuthRepository::onCancelAuthorization,
        onDisconnect = AniListAuthRepository::onDisconnectRequested,
        isTablet = isTablet,
        modifier = modifier,
    )
}

@Composable
private fun MalProviderCard(
    uiState: MalAuthUiState,
    isTablet: Boolean,
    modifier: Modifier = Modifier,
) {
    val username = uiState.username?.takeIf(String::isNotBlank) ?: "MyAnimeList user"
    TrackingProviderCard(
        brand = TrackingBrand.MAL,
        mode = uiState.mode.toTrackingConnectionCardMode(),
        credentialsConfigured = uiState.credentialsConfigured,
        isLoading = uiState.isLoading,
        connectedLabel = "Connected as $username",
        connectedDescription = "Your MyAnimeList library and completed-episode progress are linked.",
        avatarUrl = uiState.avatarUrl,
        signInDescription = stringResource(Res.string.settings_mal_sign_in_description),
        finishSignInLabel = "Finish MyAnimeList sign in",
        approvalDescription = "Approve Anivio in your browser, then return to the app.",
        connectLabel = stringResource(Res.string.settings_mal_connect),
        openLoginLabel = "Open MyAnimeList login",
        disconnectLabel = "Disconnect MyAnimeList",
        missingCredentialsMessage = "MyAnimeList client ID is not configured.",
        errorMessage = malErrorMessage(uiState.error),
        websiteLabel = stringResource(Res.string.settings_mal_website),
        websiteUrl = MAL_WEBSITE_URL,
        onConnectRequested = MalAuthSettings::onConnectRequested,
        onResumeAuthorization = {
            MalAuthSettings.pendingAuthorizationUrl() ?: MalAuthSettings.onConnectRequested()
        },
        onCancelAuthorization = MalAuthSettings::onCancelAuthorization,
        onDisconnect = MalAuthSettings::onDisconnectRequested,
        isTablet = isTablet,
        modifier = modifier,
    )
}

@Composable
private fun TrackingProviderCard(
    brand: TrackingBrand,
    mode: TrackingConnectionCardMode,
    credentialsConfigured: Boolean,
    isLoading: Boolean,
    connectedLabel: String,
    connectedDescription: String,
    signInDescription: String,
    finishSignInLabel: String,
    approvalDescription: String,
    connectLabel: String,
    openLoginLabel: String,
    disconnectLabel: String,
    missingCredentialsMessage: String,
    isTablet: Boolean,
    modifier: Modifier = Modifier,
    avatarUrl: String? = null,
    statusMessage: String? = null,
    errorMessage: String? = null,
    websiteLabel: String? = null,
    websiteUrl: String? = null,
    onConnectRequested: () -> String?,
    onResumeAuthorization: () -> String?,
    onCancelAuthorization: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val failedOpenBrowserMessage = stringResource(Res.string.settings_tracking_failed_open_browser)
    var browserError by rememberSaveable { mutableStateOf(false) }
    var showDisconnectDialog by rememberSaveable { mutableStateOf(false) }

    fun openUrl(url: String?) {
        if (url.isNullOrBlank()) return
        browserError = false
        runCatching { uriHandler.openUri(url) }
            .onFailure { browserError = true }
    }

    SettingsBlock(isTablet, modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (mode) {
            TrackingConnectionCardMode.CONNECTED -> SettingsAccountIdentity(
                brand.displayName,
                avatarUrl,
                connectedLabel,
                connectedDescription,
            )

            TrackingConnectionCardMode.AWAITING_APPROVAL -> {
                SettingsBlockText(brand.displayName, finishSignInLabel, approvalDescription)
                EntryButton(
                    text = openLoginLabel,
                    busy = isLoading,
                    onClick = { openUrl(onResumeAuthorization()) },
                )
                EntryButton(
                    text = stringResource(Res.string.action_cancel),
                    filled = false,
                    enabled = !isLoading,
                    onClick = onCancelAuthorization,
                )
            }

            TrackingConnectionCardMode.DISCONNECTED -> {
                SettingsBlockText(brand.displayName, signInDescription)
                EntryButton(
                    text = connectLabel,
                    busy = isLoading,
                    enabled = credentialsConfigured,
                    onClick = { openUrl(onConnectRequested()) },
                )
                if (!credentialsConfigured) {
                    TrackingMessage(
                        text = missingCredentialsMessage,
                        isError = brand != TrackingBrand.MAL,
                    )
                }
            }
        }

        statusMessage?.takeIf(String::isNotBlank)?.let { message ->
            TrackingMessage(text = message, isError = false)
        }
        errorMessage?.takeIf(String::isNotBlank)?.let { message ->
            TrackingMessage(text = message, isError = true)
        }
        if (browserError) {
            TrackingMessage(text = failedOpenBrowserMessage, isError = true)
        }

        val hasWebsiteAction = !websiteLabel.isNullOrBlank() && !websiteUrl.isNullOrBlank()
        val hasDisconnectAction = mode == TrackingConnectionCardMode.CONNECTED
        if (hasWebsiteAction || hasDisconnectAction) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasWebsiteAction) {
                    SettingsPill(label = websiteLabel.orEmpty(), onClick = { openUrl(websiteUrl) })
                }
                if (hasDisconnectAction) {
                    SettingsPill(
                        label = disconnectLabel,
                        enabled = !isLoading,
                        onClick = { showDisconnectDialog = true },
                    )
                }
            }
        }
    }

    if (showDisconnectDialog) {
        TrackingDisconnectDialog(
            brand = brand,
            disconnectLabel = disconnectLabel,
            onConfirm = {
                showDisconnectDialog = false
                onDisconnect()
            },
            onDismiss = { showDisconnectDialog = false },
        )
    }
}

@Composable
private fun TrackingMessage(
    text: String,
    isError: Boolean,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) MaterialTheme.nuvio.colors.danger else openPageDetailColor,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackingDisconnectDialog(
    brand: TrackingBrand,
    disconnectLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = tokens.components.dialogMaxWidth),
            shape = tokens.shapes.dialog,
            color = tokens.colors.surfaceDialog,
        ) {
            Column(
                modifier = Modifier.padding(tokens.spacing.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(Res.string.settings_tracking_disconnect_title, brand.displayName),
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(
                        Res.string.settings_tracking_disconnect_description,
                        brand.displayName,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(Res.string.action_cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text(disconnectLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun aniListErrorMessage(error: AniListAuthError?): String? = when (error) {
    null, AniListAuthError.MISSING_CLIENT_ID -> null
    AniListAuthError.INVALID_CALLBACK,
    AniListAuthError.INVALID_CALLBACK_STATE,
    -> stringResource(Res.string.settings_anilist_invalid_callback)
    AniListAuthError.AUTHORIZATION_EXPIRED ->
        stringResource(Res.string.settings_anilist_authorization_expired)
    AniListAuthError.VIEWER_LOOKUP_FAILED ->
        stringResource(Res.string.settings_anilist_sign_in_failed)
    AniListAuthError.AUTHORIZATION_REVOKED ->
        stringResource(Res.string.settings_anilist_authorization_revoked)
}

@Composable
private fun malErrorMessage(error: MalAuthError?): String? = when (error) {
    null, MalAuthError.MISSING_CLIENT_ID -> null
    MalAuthError.INVALID_CALLBACK,
    MalAuthError.INVALID_CALLBACK_STATE,
    -> "The MyAnimeList sign-in callback was invalid. Please try again."
    MalAuthError.AUTHORIZATION_EXPIRED -> "The MyAnimeList sign-in request expired."
    MalAuthError.AUTHORIZATION_REVOKED -> "MyAnimeList authorization was cancelled or revoked."
    MalAuthError.TOKEN_EXCHANGE_FAILED -> "MyAnimeList sign-in failed while exchanging the authorization code."
    MalAuthError.TOKEN_REFRESH_FAILED -> "The MyAnimeList session expired. Please reconnect."
    MalAuthError.VIEWER_LOOKUP_FAILED -> "MyAnimeList connected, but the account profile could not be loaded."
}

private const val ANILIST_WEBSITE_URL = "https://anilist.co"
private const val MAL_WEBSITE_URL = "https://myanimelist.net"

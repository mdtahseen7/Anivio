package com.nuvio.app.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.discord.DiscordAuth
import com.nuvio.app.features.discord.DiscordAuthError
import com.nuvio.app.features.discord.DiscordConnectionMode
import com.nuvio.app.features.discord.DiscordGatewayStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.discord_connect_action
import nuvio.composeapp.generated.resources.discord_connect_description
import nuvio.composeapp.generated.resources.discord_connected_as
import nuvio.composeapp.generated.resources.discord_connected_description
import nuvio.composeapp.generated.resources.discord_disconnect
import nuvio.composeapp.generated.resources.discord_disconnect_description
import nuvio.composeapp.generated.resources.discord_disconnect_title
import nuvio.composeapp.generated.resources.discord_gateway_error
import nuvio.composeapp.generated.resources.discord_gateway_offline
import nuvio.composeapp.generated.resources.discord_gateway_online
import nuvio.composeapp.generated.resources.discord_gateway_status_label
import nuvio.composeapp.generated.resources.discord_rich_presence_title
import nuvio.composeapp.generated.resources.discord_rich_presence_description
import nuvio.composeapp.generated.resources.discord_token_dialog_description
import nuvio.composeapp.generated.resources.discord_token_dialog_failed
import nuvio.composeapp.generated.resources.discord_token_dialog_title
import nuvio.composeapp.generated.resources.discord_token_dialog_verifying
import nuvio.composeapp.generated.resources.discord_website
import org.jetbrains.compose.resources.stringResource

/**
 * Discord Rich Presence connection, rendered inside the Integrations settings page. Mirrors the
 * tracking providers: connected identity with avatar, and a disconnect confirmation dialog.
 */
@Composable
internal fun DiscordConnectionCard(
    isTablet: Boolean,
) {
    val uiState by remember {
        DiscordAuth.ensureLoaded()
        DiscordAuth.uiState
    }.collectAsStateWithLifecycle()

    var showTokenDialog by rememberSaveable { mutableStateOf(false) }
    var showDisconnectDialog by rememberSaveable { mutableStateOf(false) }

    // Close the token dialog once the session lands (login succeeded).
    LaunchedEffect(uiState.mode) {
        if (uiState.mode == DiscordConnectionMode.CONNECTED) {
            showTokenDialog = false
            while (true) {
                DiscordAuth.refreshUser()
                delay(5 * 60 * 1_000L)
            }
        }
    }

    when (uiState.mode) {
        DiscordConnectionMode.CONNECTED -> {
            SettingsBlock(isTablet) {
                SettingsAccountIdentity(
                    "Discord",
                    uiState.user?.avatarUrl,
                    uiState.user?.globalName?.takeIf { it.isNotBlank() }
                        ?: uiState.user?.username
                        ?: stringResource(Res.string.discord_connected_as),
                    stringResource(Res.string.discord_connected_description),
                    trailing = { DiscordStatus(gatewayStatus = uiState.gatewayStatus) },
                )
            }
            SettingsSwitchRow(
                title = stringResource(Res.string.discord_rich_presence_title),
                description = stringResource(Res.string.discord_rich_presence_description),
                icon = SettingsIcons.Screen,
                checked = uiState.rpcEnabled,
                isTablet = isTablet,
                onCheckedChange = { DiscordAuth.setRpcEnabled(it) },
            )
            SettingsBlock(isTablet) {
                SettingsPill(
                    label = stringResource(Res.string.discord_disconnect),
                    onClick = { showDisconnectDialog = true },
                )
            }
        }

        DiscordConnectionMode.DISCONNECTED -> {
            val uriHandler = LocalUriHandler.current
            SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsBlockText("Discord", stringResource(Res.string.discord_connect_description))
                EntryButton(
                    text = "Sign in with Discord",
                    busy = uiState.isVerifying,
                    onClick = {
                        val url = DiscordAuth.oAuthAuthorizeUrl()
                        if (url != null) {
                            runCatching { uriHandler.openUri(url) }
                        }
                    },
                )
                EntryButton(
                    text = "Enter token manually",
                    filled = false,
                    enabled = !uiState.isVerifying,
                    onClick = { showTokenDialog = true },
                )
                uiState.error?.let {
                    Text(
                        text = when (it) {
                            DiscordAuthError.MISSING_CLIENT_ID -> "Discord client not configured"
                            else -> stringResource(Res.string.discord_token_dialog_failed)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.nuvio.colors.danger,
                    )
                }
            }
        }
    }

    if (showTokenDialog) {
        DiscordTokenDialog(
            isVerifying = uiState.isVerifying,
            errorMessage = uiState.error?.let {
                stringResource(Res.string.discord_token_dialog_failed)
            },
            onDismiss = { showTokenDialog = false },
        )
    }

    if (showDisconnectDialog) {
        DiscordDisconnectDialog(
            onConfirm = {
                showDisconnectDialog = false
                DiscordAuth.disconnect()
            },
            onDismiss = { showDisconnectDialog = false },
        )
    }
}

@Composable
private fun DiscordStatus(gatewayStatus: DiscordGatewayStatus) {
    val label = stringResource(
        when (gatewayStatus) {
            DiscordGatewayStatus.ONLINE -> Res.string.discord_gateway_online
            DiscordGatewayStatus.CONNECTING -> Res.string.discord_gateway_status_label
            DiscordGatewayStatus.ERROR -> Res.string.discord_gateway_error
            DiscordGatewayStatus.OFFLINE -> Res.string.discord_gateway_offline
        },
    )
    val dotColor = when (gatewayStatus) {
        DiscordGatewayStatus.ONLINE -> Color(0xFF3BA55D)
        DiscordGatewayStatus.CONNECTING -> Color(0xFFFAA61A)
        DiscordGatewayStatus.ERROR -> Color(0xFFED4245)
        DiscordGatewayStatus.OFFLINE -> Color(0xFF747F8D)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(text = label, style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor)
    }
}

@Composable
private fun DiscordTokenDialog(
    isVerifying: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    val isBusy = isVerifying

    DialogSurface(onDismissRequest = { if (!isBusy) onDismiss() }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painter = discordLogoPainter(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = stringResource(Res.string.discord_token_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.nuvio.colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stringResource(Res.string.discord_token_dialog_description),
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
        )
        TextButton(
            onClick = {
                runCatching { uriHandler.openUri(DISCORD_LOGIN_URL) }
            },
            contentPadding = PaddingValues(),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.nuvio.colors.textPrimary),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(Res.string.discord_website))
        }

        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isBusy,
            singleLine = true,
            label = { Text("Token") },
            colors = settingsTextFieldColors(),
        )

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.danger,
            )
        }
        if (isBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioLoadingIndicator(modifier = Modifier.size(16.dp))
                Text(
                    text = stringResource(Res.string.discord_token_dialog_verifying),
                    style = MaterialTheme.typography.bodySmall,
                    color = openPageDetailColor,
                )
            }
        }

        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss, enabled = !isBusy)
            DialogButton(
                text = stringResource(Res.string.discord_connect_action),
                onClick = {
                    scope.launch { DiscordAuth.connectWithToken(draft) }
                },
                style = DialogButtonStyle.Primary,
                enabled = !isBusy && draft.isNotBlank(),
            )
        }
    }
}

@Composable
private fun DiscordDisconnectDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.discord_disconnect_title),
        message = stringResource(Res.string.discord_disconnect_description),
    ) {
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.discord_disconnect),
                onClick = onConfirm,
                style = DialogButtonStyle.Destructive,
            )
        }
    }
}

private const val DISCORD_LOGIN_URL = "https://discord.com/login"

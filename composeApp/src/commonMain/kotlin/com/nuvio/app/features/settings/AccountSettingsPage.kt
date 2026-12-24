package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.openPageDetailColor
import nuvio.composeapp.generated.resources.settings_profile_customization
import nuvio.composeapp.generated.resources.settings_profile_customization_description
import nuvio.composeapp.generated.resources.settings_profile_sharing
import nuvio.composeapp.generated.resources.settings_profile_sharing_description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListConnectionMode
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.mal.MalAuthSettings
import com.nuvio.app.features.mal.MalConnectionMode
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.auth_account_deletion_failed
import nuvio.composeapp.generated.resources.settings_account_delete_account
import nuvio.composeapp.generated.resources.settings_account_delete_account_description
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_message
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_title
import nuvio.composeapp.generated.resources.settings_account_email
import nuvio.composeapp.generated.resources.settings_account_linked_services
import nuvio.composeapp.generated.resources.settings_account_not_signed_in
import nuvio.composeapp.generated.resources.settings_account_profile
import nuvio.composeapp.generated.resources.settings_account_sign_out
import nuvio.composeapp.generated.resources.settings_account_sign_out_confirm_message
import nuvio.composeapp.generated.resources.settings_account_sign_out_confirm_title
import nuvio.composeapp.generated.resources.settings_account_status
import nuvio.composeapp.generated.resources.settings_account_status_anonymous
import nuvio.composeapp.generated.resources.settings_account_status_signed_in
import nuvio.composeapp.generated.resources.settings_account_sync
import nuvio.composeapp.generated.resources.settings_account_sync_in_progress
import nuvio.composeapp.generated.resources.settings_account_sync_incomplete
import nuvio.composeapp.generated.resources.settings_account_sync_last
import nuvio.composeapp.generated.resources.settings_account_sync_last_value
import nuvio.composeapp.generated.resources.settings_account_sync_no_completion
import nuvio.composeapp.generated.resources.settings_account_sync_pending
import nuvio.composeapp.generated.resources.settings_account_sync_pending_loading
import nuvio.composeapp.generated.resources.settings_account_sync_profile_loading
import nuvio.composeapp.generated.resources.settings_account_sync_sign_in
import nuvio.composeapp.generated.resources.settings_account_sync_waiting_for_connection
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.accountSettingsContent(
    isTablet: Boolean,
    onPageClick: (SettingsPage) -> Unit,
) {
    item {
        AccountSettingsBody(isTablet = isTablet, onPageClick = onPageClick)
    }
}

@Composable
private fun AccountSettingsBody(
    isTablet: Boolean,
    onPageClick: (SettingsPage) -> Unit,
) {
    val authState by AuthRepository.state.collectAsStateWithLifecycle()
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val aniListAuth by remember {
        AniListAuthRepository.ensureLoaded()
        AniListAuthRepository.uiState
    }.collectAsStateWithLifecycle()
    val malAuth by remember {
        MalAuthSettings.ensureLoaded()
        MalAuthSettings.uiState
    }.collectAsStateWithLifecycle()
    val debridSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    val deleteAccountFallbackMessage = stringResource(Res.string.auth_account_deletion_failed)
    val canDeleteAccount = AppFeaturePolicy.accountDeletionEnabled && authState is AuthState.Authenticated

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (val state = authState) {
                is AuthState.Authenticated -> {
                    AccountInfoRow(
                        label = stringResource(Res.string.settings_account_status),
                        value = if (state.isAnonymous) {
                            stringResource(Res.string.settings_account_status_anonymous)
                        } else {
                            stringResource(Res.string.settings_account_status_signed_in)
                        },
                    )
                    state.email?.takeUnless { state.isAnonymous }?.let { email ->
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_email),
                            value = email,
                        )
                    }
                    profileState.activeProfile?.takeIf { state.isAnonymous && it.name.isNotBlank() }?.let { profile ->
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_profile),
                            value = profile.name,
                        )
                    }
                    AccountInfoRow(
                        label = stringResource(Res.string.settings_account_linked_services),
                        value = linkedServicesSummary(
                            aniListConnected = aniListAuth.mode == AniListConnectionMode.CONNECTED,
                            aniListUsername = aniListAuth.username,
                            malConnected = malAuth.mode == MalConnectionMode.CONNECTED,
                            malUsername = malAuth.username,
                            debridProviders = debridSettings.providerApiKeys.keys
                                .mapNotNull(DebridProviders::byId)
                                .filter { it.visibleInUi }
                                .map { it.shortName }
                                .sorted(),
                        ),
                    )
                }
                else -> {
                    Text(
                        text = stringResource(Res.string.settings_account_not_signed_in),
                        style = MaterialTheme.typography.bodyLarge,
                        color = openPageDetailColor,
                    )
                }
            }
        }

        SettingsSection(title = stringResource(Res.string.settings_account_sync), isTablet = isTablet) {
            SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AccountSyncInfo(
                    userId = (authState as? AuthState.Authenticated)?.takeUnless { it.isAnonymous }?.userId,
                    profile = profileState.activeProfile,
                )
            }
        }

        SettingsGroup {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_profile_customization),
                description = stringResource(Res.string.settings_profile_customization_description),
                icon = SettingsIcons.Edit,
                isTablet = isTablet,
                onClick = { onPageClick(SettingsPage.ProfileCustomization) },
            )
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_profile_sharing),
                description = stringResource(Res.string.settings_profile_sharing_description),
                icon = SettingsIcons.Share,
                isTablet = isTablet,
                onClick = { onPageClick(SettingsPage.ProfileSharing) },
            )
        }

        SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EntryButton(
                text = stringResource(Res.string.settings_account_sign_out),
                filled = false,
                onClick = { showSignOutConfirm = true },
            )
            if (canDeleteAccount) {
                DeleteAccount(
                    errorMessage = deleteErrorMessage,
                    onDeleteClick = {
                        deleteErrorMessage = null
                        showDeleteConfirm = true
                    },
                )
            }
        }
    }

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_sign_out_confirm_title),
        message = stringResource(Res.string.settings_account_sign_out_confirm_message),
        isVisible = showSignOutConfirm,
        confirmText = stringResource(Res.string.settings_account_sign_out),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            showSignOutConfirm = false
            scope.launch { AuthRepository.signOut() }
        },
        onDismiss = { showSignOutConfirm = false },
    )

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_delete_confirm_title),
        message = stringResource(Res.string.settings_account_delete_confirm_message),
        isVisible = showDeleteConfirm,
        isBusy = isDeletingAccount,
        confirmText = stringResource(Res.string.settings_account_delete_account),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            if (isDeletingAccount) return@NuvioStatusModal
            isDeletingAccount = true
            scope.launch {
                val result = AuthRepository.deleteAccount()
                isDeletingAccount = false
                showDeleteConfirm = false
                deleteErrorMessage = if (result.isSuccess) {
                    null
                } else {
                    AuthRepository.error.value
                        ?: result.exceptionOrNull()?.message
                        ?: deleteAccountFallbackMessage
                }
            }
        },
        onDismiss = {
            if (!isDeletingAccount) {
                showDeleteConfirm = false
            }
        },
    )
}

@Composable
private fun AccountSyncInfo(
    userId: String?,
    profile: NuvioProfile?,
) {
    val uploadQueue by WatchProgressRepository.uploadQueue.collectAsStateWithLifecycle()

    when {
        userId == null -> SettingsBlockText(null, stringResource(Res.string.settings_account_sync_sign_in))
        profile == null -> SettingsBlockText(null, stringResource(Res.string.settings_account_sync_profile_loading))
        else -> {
            val profileId = profile.profileIndex
            val sync = profileSyncState(userId, profile)
            val pendingCount = uploadQueue?.takeIf { it.profileId == profileId }?.pendingCount
            AccountInfoRow(label = stringResource(Res.string.settings_account_profile), value = profile.name)
            AccountInfoRow(
                label = stringResource(Res.string.settings_account_sync_last),
                value = sync.lastSyncEpochMs?.let { formatAccountSyncTime(it) }
                    ?: stringResource(Res.string.settings_account_sync_no_completion),
            )
            AccountInfoRow(
                label = stringResource(Res.string.settings_account_sync_pending),
                value = pendingCount?.toString()
                    ?: stringResource(Res.string.settings_account_sync_pending_loading),
            )
            sync.status?.let { SettingsBlockText(null, stringResource(it)) }
        }
    }
}

internal data class ProfileSyncState(
    val lastSyncEpochMs: Long?,
    /** What is going on right now, or what went wrong. Null when there is nothing to say. */
    val status: StringResource?,
)

@Composable
internal fun profileSyncState(userId: String, profile: NuvioProfile): ProfileSyncState {
    val syncingProfileId by SyncManager.syncingProfileId.collectAsStateWithLifecycle()
    val syncReports by SyncManager.profileSyncReports.collectAsStateWithLifecycle()
    val network by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val syncKey = SyncManager.profileSyncKey(userId, profile)
    val report = syncReports[syncKey]
    val stored = remember(syncKey) { SyncManager.lastProfileSyncEpochMs(userId, profile) }
    return ProfileSyncState(
        lastSyncEpochMs = report?.lastSuccessfulSyncEpochMs ?: stored,
        status = when {
            syncingProfileId == profile.profileIndex -> Res.string.settings_account_sync_in_progress
            network.isOfflineLike -> Res.string.settings_account_sync_waiting_for_connection
            report?.lastAttemptIncomplete == true -> Res.string.settings_account_sync_incomplete
            else -> null
        },
    )
}

@Composable
private fun formatAccountSyncTime(epochMs: Long): String {
    val local = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
    val date = remember(local.date) { formatReleaseDateForDisplay(local.date.toString()) }
    val time = "${local.time.hour.toString().padStart(2, '0')}:${local.time.minute.toString().padStart(2, '0')}"
    return stringResource(Res.string.settings_account_sync_last_value, date, time)
}

@Composable
private fun DeleteAccount(
    errorMessage: String?,
    onDeleteClick: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Button(
        onClick = onDeleteClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = colors.danger, contentColor = colors.textInverse),
    ) {
        Text(
            text = stringResource(Res.string.settings_account_delete_account),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
    Text(
        text = stringResource(Res.string.settings_account_delete_account_description),
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = openPageDetailColor,
        textAlign = TextAlign.Center,
    )
    errorMessage?.let { message ->
        Text(
            text = message,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.danger,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * One-line summary of everything linked from this device: tracking usernames when connected plus
 * short debrid provider names, so the account page reads like a wallet of connected services.
 */
private fun linkedServicesSummary(
    aniListConnected: Boolean,
    aniListUsername: String?,
    malConnected: Boolean,
    malUsername: String?,
    debridProviders: List<String>,
): String = buildList {
    if (aniListConnected) {
        add(aniListUsername?.takeIf { it.isNotBlank() }?.let { "AniList ($it)" } ?: "AniList")
    }
    if (malConnected) {
        add(malUsername?.takeIf { it.isNotBlank() }?.let { "MyAnimeList ($it)" } ?: "MyAnimeList")
    }
    addAll(debridProviders)
}.joinToString(separator = ", ").ifBlank { "None" }

@Composable
private fun AccountInfoRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = openPageDetailColor,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

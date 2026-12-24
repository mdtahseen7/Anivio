package com.nuvio.app.features.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.features.membership.ProfileBackgroundRepository
import com.nuvio.app.features.discord.DiscordAuth
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun ProfileEditScreen(
    profile: NuvioProfile? = null,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    val isNew = profile == null
    val scope = rememberCoroutineScope()
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val discordUiState by remember {
        DiscordAuth.ensureLoaded()
        DiscordAuth.uiState
    }.collectAsStateWithLifecycle()
    val currentProfile = remember(profile?.profileIndex, profileState.profiles, profile) {
        profile?.let { snapshot ->
            profileState.profiles.find { it.profileIndex == snapshot.profileIndex } ?: snapshot
        }
    }
    val fallbackColorHex = currentProfile?.avatarColorHex ?: PROFILE_COLORS.first()

    var name by rememberSaveable { mutableStateOf(currentProfile?.name ?: "") }
    var selectedAvatarId by rememberSaveable { mutableStateOf(currentProfile?.avatarId) }
    var avatarUrl by rememberSaveable { mutableStateOf(currentProfile?.avatarUrl.orEmpty()) }
    var selectedBackgroundId by rememberSaveable { mutableStateOf(currentProfile?.profileBackgroundId) }
    var selectedBackgroundUrl by rememberSaveable { mutableStateOf(currentProfile?.profileBackgroundUrl) }
    var showBannerBrowser by rememberSaveable { mutableStateOf(false) }
    var backgroundBrightness by rememberSaveable(currentProfile?.profileIndex) {
        mutableFloatStateOf(
            currentProfile?.profileIndex
                ?.let(ProfileBackgroundAppearanceRepository::brightnessFor)
                ?: DEFAULT_PROFILE_BACKGROUND_BRIGHTNESS,
        )
    }
    var usesPrimaryAddons by rememberSaveable { mutableStateOf(currentProfile?.usesPrimaryAddons ?: false) }
    var isSaving by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val lock = LocalProfileLock.current
    val fingerprint = ProfileRepository.fingerprint
    val fingerprintChanges by fingerprint.changes.collectAsStateWithLifecycle()
    val backgroundCatalog by ProfileBackgroundRepository.catalog.collectAsStateWithLifecycle()

    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        AvatarRepository.refreshAvatars()
    }
    LaunchedEffect(Unit) {
        ProfileBackgroundRepository.preloadLandscapeImages()
    }
    LaunchedEffect(isNew, avatars, selectedAvatarId, avatarUrl) {
        if (isNew && avatarUrl.isBlank() && selectedAvatarId == null && avatars.isNotEmpty()) {
            selectedAvatarId = avatars.first().id
        }
    }

    val customAvatarUrl = remember(avatarUrl) { normalizedAvatarUrl(avatarUrl) }
    val resolvedCustomAvatarUrl = if (customAvatarUrl == DISCORD_AVATAR_MARKER) {
        discordUiState.user?.avatarUrl
    } else {
        customAvatarUrl
    }
    val avatarUrlIsInvalid = avatarUrl.isNotBlank() && customAvatarUrl == null
    val selectedAvatarItem = remember(selectedAvatarId, avatars) {
        selectedAvatarId?.let { id -> avatars.find { it.id == id } }
    }
    val visibleAvatarItem = if (customAvatarUrl == null) selectedAvatarItem else null
    val previewAccent = remember(visibleAvatarItem, fallbackColorHex) {
        parseHexColor(visibleAvatarItem?.bgColor ?: fallbackColorHex)
    }

    val catalogBackground = remember(selectedBackgroundId, selectedBackgroundUrl, backgroundCatalog) {
        if (selectedBackgroundUrl != null) null else backgroundCatalog.find { it.id == selectedBackgroundId }
    }
    val bannerUrl = selectedBackgroundUrl?.takeIf { it.isNotBlank() } ?: catalogBackground?.landscapeImageUrl
    val hasBanner = bannerUrl != null || catalogBackground?.landscapeImageBytes != null

    fun save() {
        isSaving = true
        scope.launch {
            val avatarColorHex = visibleAvatarItem?.bgColor ?: fallbackColorHex
            if (isNew) {
                ProfileRepository.createProfile(
                    name = name,
                    avatarColorHex = avatarColorHex,
                    avatarId = if (customAvatarUrl == null) selectedAvatarId else null,
                    avatarUrl = customAvatarUrl,
                    usesPrimaryAddons = usesPrimaryAddons,
                    profileBackgroundId = selectedBackgroundId,
                    profileBackgroundUrl = selectedBackgroundUrl,
                )
            } else {
                val profileIndex = requireNotNull(currentProfile).profileIndex
                ProfileRepository.updateProfile(
                    profileIndex = profileIndex,
                    name = name,
                    avatarColorHex = avatarColorHex,
                    avatarId = if (customAvatarUrl == null) selectedAvatarId else null,
                    avatarUrl = customAvatarUrl,
                    profileBackgroundId = selectedBackgroundId,
                    profileBackgroundUrl = selectedBackgroundUrl,
                    usesPrimaryAddons = usesPrimaryAddons,
                )
                ProfileBackgroundAppearanceRepository.update(
                    profileId = profileIndex,
                    brightness = backgroundBrightness,
                )
            }
            isSaving = false
            onSaved()
        }
    }

    ProfileEditPage(
        title = when {
            !showHeader -> null
            isNew -> stringResource(Res.string.profile_edit_add_title)
            else -> stringResource(Res.string.profile_edit_edit_title)
        },
        onBack = onBack,
        saveLabel = stringResource(
            when {
                isSaving -> Res.string.profile_saving
                isNew -> Res.string.profile_create_profile
                else -> Res.string.collections_editor_save_changes
            },
        ),
        canSave = name.isNotBlank() && !avatarUrlIsInvalid && !isSaving,
        onSave = ::save,
        backdrop = { scroll ->
            ProfileEditBackdrop(bannerUrl, catalogBackground?.landscapeImageBytes, backgroundBrightness, previewAccent, scroll)
        },
        modifier = modifier,
    ) {
        ProfileEditIdentity(
            name = name,
            onNameChange = { name = it },
            brightness = backgroundBrightness,
            onBrightnessChange = if (isNew || !hasBanner) null else ({ backgroundBrightness = it }),
        ) {
            ProfileEditAvatar(resolvedCustomAvatarUrl ?: visibleAvatarItem?.let(::avatarImageUrl), name, previewAccent)
        }

        ProfileEditHeading(
            stringResource(Res.string.profile_edit_picture),
            if (avatars.isEmpty()) stringResource(Res.string.profile_loading_avatars) else visibleAvatarItem?.displayName,
        )
        ProfileEditFaces(avatars, visibleAvatarItem) { avatar ->
            avatarUrl = ""
            selectedAvatarId = avatar.id
        }

        ProfileEditHeading(
            stringResource(Res.string.profile_edit_banner),
            stringResource(Res.string.profile_banner_browse),
            onDetailClick = { showBannerBrowser = true },
        )
        ProfileBackgroundPicker(
            backgrounds = backgroundCatalog,
            selectedBackgroundId = selectedBackgroundId,
            selectedBackgroundUrl = selectedBackgroundUrl,
            customBackgroundUrl = selectedBackgroundUrl ?: currentProfile?.profileBackgroundUrl,
            standardBackgroundColor = previewAccent,
            onSelectionChange = { id, url ->
                selectedBackgroundId = id
                selectedBackgroundUrl = url
            },
        )

        ProfileEditHeading(stringResource(Res.string.profile_edit_own_picture))
        ProfileEditOwnPicture(
            // The marker for Discord's picture is ours, not a link anyone typed.
            link = avatarUrl.takeIf { it != DISCORD_AVATAR_MARKER }.orEmpty(),
            invalid = avatarUrlIsInvalid,
            onLinkChange = { value ->
                avatarUrl = value
                if (value.isNotBlank()) selectedAvatarId = null
            },
            discordLabel = stringResource(
                when {
                    discordUiState.user?.avatarUrl == null -> Res.string.profile_edit_discord_connect
                    avatarUrl == DISCORD_AVATAR_MARKER -> Res.string.profile_edit_discord_using
                    else -> Res.string.profile_edit_discord_use
                },
            ),
            onUseDiscord = if (discordUiState.user?.avatarUrl == null) null else ({
                avatarUrl = DISCORD_AVATAR_MARKER
                selectedAvatarId = null
            }),
        )

        if (currentProfile != null) {
            ProfileEditHeading(stringResource(Res.string.profile_edit_lock))
            ProfileEditSwitch(
                title = stringResource(Res.string.profile_edit_pin),
                detail = stringResource(
                    if (currentProfile.pinEnabled) Res.string.profile_security_pin_enabled else Res.string.profile_security_pin_disabled,
                ),
                checked = currentProfile.pinEnabled,
            ) { turnOn ->
                lock.open(if (turnOn) ProfileLockRequest.SetPin(currentProfile) else ProfileLockRequest.RemovePin(currentProfile))
            }
            val support = rememberFingerprintSupport()
            if (currentProfile.pinEnabled && support != FingerprintSupport.Unavailable) {
                val fingerprintOn = remember(currentProfile, support, fingerprintChanges) { fingerprint.canUnlock(currentProfile) }
                ProfileEditSwitch(
                    title = stringResource(Res.string.profile_fingerprint),
                    detail = stringResource(
                        if (support == FingerprintSupport.Ready) Res.string.profile_fingerprint_description
                        else Res.string.profile_fingerprint_none_saved,
                    ),
                    checked = fingerprintOn,
                    enabled = support == FingerprintSupport.Ready,
                ) { turnOn ->
                    if (turnOn) lock.open(ProfileLockRequest.TurnOnFingerprint(currentProfile))
                    else fingerprint.turnOff(currentProfile.profileIndex)
                }
            }
        }

        ProfileEditHeading(stringResource(Res.string.profile_edit_addons))
        ProfileEditSwitch(
            title = stringResource(Res.string.profile_use_primary_addons),
            detail = stringResource(Res.string.profile_use_primary_addons_description),
            checked = usesPrimaryAddons,
        ) { usesPrimaryAddons = it }

        if (currentProfile != null && currentProfile.profileIndex > 1) {
            ProfileEditDelete { showDeleteConfirm = true }
        }
    }

    if (showBannerBrowser) {
        ProfileBannerBrowser(
            selectedUrl = selectedBackgroundUrl,
            overlayAlpha = profileBackgroundOverlayAlpha(backgroundBrightness),
            onPick = { url ->
                selectedBackgroundId = null
                selectedBackgroundUrl = url
                showBannerBrowser = false
            },
            onDismiss = { showBannerBrowser = false },
        )
    }

    NuvioStatusModal(
        title = stringResource(Res.string.profile_delete_title),
        message = stringResource(
            Res.string.profile_delete_confirm_message,
            currentProfile?.name.orEmpty(),
        ),
        isVisible = showDeleteConfirm,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            showDeleteConfirm = false
            scope.launch {
                currentProfile?.let { ProfileRepository.deleteProfile(it.profileIndex) }
                onBack()
            }
        },
        onDismiss = { showDeleteConfirm = false },
    )
}

/** Read again whenever the screen comes back, because fingerprints are saved in the phone's settings. */
@Composable
private fun rememberFingerprintSupport(): FingerprintSupport {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    return remember(lifecycle) { ProfileRepository.fingerprint.support() }
}

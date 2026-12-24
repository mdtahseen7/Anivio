package com.nuvio.app.features.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ANIVIO_WEBSITE_URL
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.mal.MalAuthSettings
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.ProfileEditAvatar
import com.nuvio.app.features.profiles.ProfileEditHeading
import com.nuvio.app.features.profiles.ProfileEditPage
import com.nuvio.app.features.profiles.ProfileEditSwitch
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.parseHexColor
import com.nuvio.app.features.profiles.profileAvatarImageUrl
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

@Composable
internal fun ProfileShareScreen(stats: ProfileStats, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val owner = rememberShareCardOwner()
    val settings by remember {
        ProfileShareSettingsRepository.ensureLoaded()
        ProfileShareSettingsRepository.settings
    }.collectAsStateWithLifecycle()
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    PlatformBackHandler(enabled = true, onBack = onBack)

    ProfileEditPage(
        title = stringResource(Res.string.profile_share_title),
        onBack = onBack,
        saveLabel = stringResource(Res.string.profile_share),
        canSave = !sharing,
        onSave = {
            sharing = true
            scope.launch {
                val shared = runCatching {
                    ProfileShare.shareImage(
                        image = layer.toImageBitmap(),
                        fileName = "anivio-profile",
                        caption = getString(Res.string.profile_share_caption, stats.level.level, stats.level.title) + "\n$ANIVIO_WEBSITE_URL",
                    )
                }.getOrDefault(false)
                if (!shared) NuvioToastController.show(getString(Res.string.profile_share_failed))
                sharing = false
            }
        },
        backdrop = { ProfilePageBackdrop() },
        modifier = modifier,
    ) {
        Column {
            ShareCardFrame(
                layer, Modifier.align(Alignment.CenterHorizontally).padding(start = OpenPagePadding, end = OpenPagePadding, top = 8.dp).widthIn(max = 460.dp),
            ) { ShareCard(stats, owner, settings) }
            ShareCardOptions(settings, owner, stats.level.title, OpenPagePadding, ProfileShareSettingsRepository::update)
        }
    }
}

/** The same choices in Settings, without the card. */
@Composable
internal fun ShareCardSettings(
    settings: ProfileShareSettings,
    sidePadding: Dp,
    onSettingsChange: ((ProfileShareSettings) -> ProfileShareSettings) -> Unit,
) {
    Column { ShareCardOptions(settings, rememberShareCardOwner(), rank = null, sidePadding = sidePadding, onSettingsChange) }
}

@Composable
private fun rememberShareCardOwner(): ShareCardOwner {
    val profile = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val aniList by remember {
        AniListAuthRepository.ensureLoaded()
        AniListAuthRepository.uiState
    }.collectAsStateWithLifecycle()
    val mal by remember {
        MalAuthSettings.ensureLoaded()
        MalAuthSettings.uiState
    }.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { AvatarRepository.refreshAvatars() }
    val fallbackName = stringResource(Res.string.profile_you)
    return remember(profile, avatars, aniList, mal, fallbackName) {
        val avatar = profile?.avatarId?.let { id -> avatars.firstOrNull { it.id == id } }
        ShareCardOwner(
            name = profile?.name?.takeIf { it.isNotBlank() } ?: fallbackName,
            avatarUrl = profile?.let { profileAvatarImageUrl(it, avatar) },
            color = parseHexColor(avatar?.bgColor ?: profile?.avatarColorHex ?: "#1E88E5"),
            aniListName = aniList.username?.takeIf { it.isNotBlank() },
            aniListAvatarUrl = aniList.avatarUrl?.takeIf { it.isNotBlank() },
            aniListBannerUrl = aniList.bannerUrl?.takeIf { it.isNotBlank() },
            malName = mal.username?.takeIf { it.isNotBlank() },
        )
    }
}

@Composable
internal fun ColumnScope.ShareCardOptions(
    settings: ProfileShareSettings,
    owner: ShareCardOwner,
    /** The rank there is now, where it is known. */
    rank: String?,
    sidePadding: Dp,
    onChange: ((ProfileShareSettings) -> ProfileShareSettings) -> Unit,
) {
    ProfileEditHeading(stringResource(Res.string.profile_share_picture), sidePadding = sidePadding)
    SharePictures(settings.avatarSource, owner, Modifier.padding(horizontal = sidePadding)) { source ->
        onChange { it.copy(avatarSource = source) }
    }

    ProfileEditHeading(stringResource(Res.string.profile_share_on_card), sidePadding = sidePadding)
    ProfileEditSwitch(
        stringResource(Res.string.profile_share_stats), stringResource(Res.string.profile_share_stats_detail),
        checked = settings.showStats, sidePadding = sidePadding,
    ) { on -> onChange { it.copy(showStats = on) } }
    ProfileEditSwitch(
        stringResource(Res.string.profile_share_rank), rank ?: stringResource(Res.string.profile_share_rank_detail),
        checked = settings.showRank, sidePadding = sidePadding,
    ) { on -> onChange { it.copy(showRank = on) } }
    ProfileEditSwitch(
        stringResource(Res.string.profile_share_anilist_username), owner.aniListName ?: stringResource(Res.string.profile_share_not_connected),
        checked = settings.showAniListUsername && owner.aniListName != null, enabled = owner.aniListName != null, sidePadding = sidePadding,
    ) { on -> onChange { it.copy(showAniListUsername = on) } }
    ProfileEditSwitch(
        stringResource(Res.string.profile_share_mal_username), owner.malName ?: stringResource(Res.string.profile_share_not_connected),
        checked = settings.showMalUsername && owner.malName != null, enabled = owner.malName != null, sidePadding = sidePadding,
    ) { on -> onChange { it.copy(showMalUsername = on) } }

    ProfileEditHeading(stringResource(Res.string.profile_share_banner), sidePadding = sidePadding)
    val hasBanner = owner.aniListBannerUrl != null
    ProfileEditSwitch(
        stringResource(Res.string.profile_share_anilist_banner),
        stringResource(
            when {
                hasBanner -> Res.string.profile_share_banner_detail
                owner.aniListName == null -> Res.string.profile_share_not_connected
                else -> Res.string.profile_share_banner_missing
            },
        ),
        checked = settings.showAniListBackground && hasBanner, enabled = hasBanner, sidePadding = sidePadding,
    ) { on -> onChange { it.copy(showAniListBackground = on) } }
    if (hasBanner && settings.showAniListBackground) {
        ShareBrightness(settings.backgroundOpacity, Modifier.padding(horizontal = sidePadding)) { value ->
            onChange { it.copy(backgroundOpacity = value) }
        }
    }
}

/** The profile's own picture, the one from AniList, or none. */
@Composable
private fun SharePictures(selected: ShareAvatarSource, owner: ShareCardOwner, modifier: Modifier, onPick: (ShareAvatarSource) -> Unit) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    Row(modifier.padding(top = 6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for (source in ShareAvatarSource.entries) {
            // Without an AniList picture there is nothing to choose, unless it was chosen before.
            if (source == ShareAvatarSource.ANILIST && owner.aniListAvatarUrl == null && selected != source) continue
            val current = source == selected
            Column(
                Modifier.width(68.dp).selectable(selected = current, role = Role.RadioButton) { onPick(source) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(68.dp).then(if (current) Modifier.border(3.5.dp, ink, CircleShape) else Modifier).padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (source == ShareAvatarSource.HIDDEN) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(openPageFrosted), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(18.dp, 2.dp).background(ink))
                        }
                    } else {
                        ProfileEditAvatar(owner.pictureFor(source), owner.name, owner.color, size = 60.dp)
                    }
                }
                Text(
                    stringResource(
                        when (source) {
                            ShareAvatarSource.ANIVIO -> Res.string.profile_share_picture_anivio
                            ShareAvatarSource.ANILIST -> Res.string.profile_share_picture_anilist
                            ShareAvatarSource.HIDDEN -> Res.string.profile_share_picture_none
                        },
                    ),
                    Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, color = if (current) ink else openPageDetailColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareBrightness(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val label = stringResource(Res.string.profile_share_brightness)
    Column(modifier.fillMaxWidth().padding(top = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = ink)
            Text(
                stringResource(Res.string.profile_share_brightness_value, (value * 100).roundToInt()),
                style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
            )
        }
        val colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = ink.copy(alpha = 0.22f))
        Slider(
            value = value, onValueChange = onChange, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            thumb = { Box(Modifier.size(22.dp).clip(CircleShape).background(ink)) },
            track = { state ->
                SliderDefaults.Track(state, Modifier.height(5.dp), colors = colors, drawStopIndicator = null, thumbTrackGapSize = 0.dp)
            },
        )
    }
}

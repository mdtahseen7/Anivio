package com.nuvio.app.features.profiles

import com.nuvio.app.core.ui.wheelScrolls
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.ProfileMeshBackground
import com.nuvio.app.core.ui.fadeAboveButtons
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import com.nuvio.app.features.profile.components.ClockLight
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** A page that shows the profile as it will look, with everything that changes it below and one button that saves it. */
@Composable
internal fun ProfileEditPage(
    title: String?,
    onBack: () -> Unit,
    saveLabel: String,
    canSave: Boolean,
    onSave: () -> Unit,
    backdrop: @Composable (ScrollState) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxSize().background(MaterialTheme.nuvio.colors.background).wheelScrolls(scroll)) {
        backdrop(scroll)
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().imePadding()) {
            // Where the system draws the bar, the header only keeps its place.
            OpenPageHeader(title.orEmpty(), onBack)
            Column(Modifier.weight(1f).fadeBelowHeader(scroll).fadeAboveButtons(scroll).verticalScroll(scroll).padding(bottom = 32.dp)) { content() }
            EntryButton(
                saveLabel, onSave, enabled = canSave,
                modifier = Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 8.dp, bottom = nuvioSafeBottomPadding(16.dp)),
            )
        }
    }
}

private fun Modifier.fadeBelowHeader(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (scroll.value > 0) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = 24.dp.toPx()), blendMode = BlendMode.DstIn)
        }
    }

/** The banner as bright as the dial has it, going over into its own blurred colors as the page is scrolled. */
@Composable
internal fun ProfileEditBackdrop(url: String?, bytes: ByteArray?, brightness: Float, color: Color, scroll: ScrollState) {
    val model: Any? = bytes ?: url
    if (model == null) {
        ProfileMeshBackground(profileColor = color, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        return
    }
    val blurred = rememberArtworkBackdrop(url)
    val veil = remember(blurred) { blurred?.let(::textVeilFor) ?: 0f }
    ArtworkBackdrop(blurred, veil = { veil })
    Box(
        Modifier.fillMaxWidth().height(BannerHeight).graphicsLayer {
            alpha = 1f - (scroll.value / 260.dp.toPx()).coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.Offscreen
        }.drawWithContent {
            drawContent()
            // It fades into its own blurred colors, so the page has no edge where the picture ends.
            drawRect(Brush.verticalGradient(0.58f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        },
    ) {
        Crossfade(model, animationSpec = tween(320), label = "profile_edit_banner") { shown ->
            AsyncImage(shown, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = profileBackgroundOverlayAlpha(brightness))))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.58f), 0.3f to Color.Transparent,
                    0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f),
                ),
            ),
        )
    }
}

private val BannerHeight = 440.dp

/** The profile itself: the picture in its dial, and the name written straight on the page. */
@Composable
internal fun ProfileEditIdentity(
    name: String,
    onNameChange: (String) -> Unit,
    brightness: Float,
    /** Null where there is no banner to dim. */
    onBrightnessChange: ((Float) -> Unit)?,
    avatar: @Composable () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val focus = LocalFocusManager.current
    val shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f)
    Column(Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding), horizontalAlignment = Alignment.CenterHorizontally) {
        BrightnessDial(
            brightness, enabled = onBrightnessChange != null, onBrightnessChange = { onBrightnessChange?.invoke(it) },
            modifier = Modifier.padding(top = 8.dp), avatar = avatar,
        )
        if (onBrightnessChange != null) {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = ClockLight, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(Res.string.profile_edit_brightness, (brightness * 100).roundToInt()), Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow), fontWeight = FontWeight.SemiBold, color = ClockLight,
                )
            }
        }
        val style = MaterialTheme.typography.headlineLarge.copy(
            fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, textAlign = TextAlign.Center, shadow = shadow,
        )
        BasicTextField(
            value = name, onValueChange = onNameChange,
            modifier = Modifier.padding(top = 12.dp).widthIn(max = 320.dp).fillMaxWidth(),
            singleLine = true, textStyle = style, cursorBrush = SolidColor(ClockLight),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { field ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (name.isEmpty()) Text(stringResource(Res.string.profile_name_placeholder), style = style, color = openPageDetailColor, maxLines = 1)
                        field()
                    }
                    Box(Modifier.padding(top = 4.dp).width(180.dp).height(1.5.dp).background(colors.textPrimary.copy(alpha = 0.55f)))
                }
            },
        )
    }
}

/** What the profile's picture is now: its own link, a face from the catalog, or its first letter. */
@Composable
internal fun ProfileEditAvatar(imageUrl: String?, name: String, color: Color, size: Dp = BrightnessDialAvatarSize) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (imageUrl != null) color else color.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            imageUrl != null -> AsyncImage(imageUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            name.isNotBlank() -> Text(
                name.take(1).uppercase(), style = MaterialTheme.typography.headlineLarge.copy(fontSize = 56.sp, lineHeight = 64.sp),
                color = MaterialTheme.nuvio.colors.textPrimary, fontWeight = FontWeight.Bold,
            )
            else -> Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.nuvio.colors.textPrimary, modifier = Modifier.size(size * 0.46f))
        }
    }
}

@Composable
internal fun ProfileEditHeading(
    title: String,
    detail: String? = null,
    /** For a page that already keeps its content from the edges. */
    sidePadding: Dp = OpenPagePadding,
    onDetailClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().padding(start = sidePadding, end = if (onDetailClick == null) sidePadding else sidePadding - 8.dp, top = 22.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, color = colors.textPrimary,
        )
        if (detail != null) {
            Text(
                detail,
                if (onDetailClick == null) Modifier.padding(start = 12.dp) else Modifier.clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onDetailClick).padding(horizontal = 8.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (onDetailClick == null) FontWeight.Normal else FontWeight.SemiBold,
                color = if (onDetailClick == null) openPageDetailColor else colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Every face there is, one show at a time. */
@Composable
internal fun ProfileEditFaces(avatars: List<AvatarCatalogItem>, selected: AvatarCatalogItem?, onPick: (AvatarCatalogItem) -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    // Grouping keeps the catalog's own order of shows.
    val shows = remember(avatars) { avatars.groupBy { it.category } }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val show = picked?.takeIf(shows::containsKey) ?: selected?.category?.takeIf(shows::containsKey) ?: shows.keys.firstOrNull() ?: return
    val names = remember(shows) { shows.keys.toList() }
    val showsState = rememberLazyListState(initialFirstVisibleItemIndex = names.indexOf(show).coerceAtLeast(0))
    // Each show opens at the face in use, or at its first one.
    val facesState = key(show) {
        rememberLazyListState(initialFirstVisibleItemIndex = shows.getValue(show).indexOfFirst { it.id == selected?.id }.coerceAtLeast(0))
    }
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 6.dp).selectableGroup(), state = showsState,
        contentPadding = PaddingValues(horizontal = OpenPagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(names, key = { it }) { name ->
            val current = name == show
            Box(
                Modifier.clip(CircleShape).background(if (current) colors.textPrimary else openPageFrosted)
                    .selectable(selected = current, role = Role.Tab) { picked = name }
                    .heightIn(min = 38.dp).padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = if (current) colors.background else colors.textPrimary, maxLines = 1,
                )
            }
        }
    }
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 14.dp).selectableGroup(), state = facesState,
        contentPadding = PaddingValues(horizontal = OpenPagePadding), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(shows.getValue(show), key = AvatarCatalogItem::id) { avatar ->
            val current = avatar.id == selected?.id
            Box(
                Modifier.size(76.dp).then(if (current) Modifier.border(3.5.dp, colors.textPrimary, CircleShape) else Modifier)
                    .padding(4.dp).clip(CircleShape)
                    .background(avatar.bgColor?.let(::parseHexColor) ?: openPageFrosted)
                    .selectable(selected = current, role = Role.RadioButton) { onPick(avatar) },
            ) {
                AsyncImage(
                    avatarImageUrl(avatar), contentDescription = avatar.displayName,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

/** A picture from a link or from Discord, in place of a face from the catalog. */
@Composable
internal fun ProfileEditOwnPicture(
    link: String,
    invalid: Boolean,
    onLinkChange: (String) -> Unit,
    discordLabel: String,
    onUseDiscord: (() -> Unit)?,
) {
    val colors = MaterialTheme.nuvio.colors
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding)) {
        BasicTextField(
            value = link, onValueChange = onLinkChange, modifier = Modifier.fillMaxWidth(), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary), cursorBrush = SolidColor(ClockLight),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { field ->
                Column {
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Link, contentDescription = null, tint = openPageDetailColor, modifier = Modifier.size(20.dp))
                        Box(Modifier.weight(1f).padding(start = 12.dp)) {
                            if (link.isEmpty()) {
                                Text(stringResource(Res.string.profile_edit_own_picture_hint), style = MaterialTheme.typography.bodyLarge, color = openPageDetailColor, maxLines = 1)
                            }
                            field()
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.5.dp).background(if (invalid) MaterialTheme.colorScheme.error else colors.textPrimary.copy(alpha = 0.4f)))
                }
            },
        )
        if (invalid) {
            Text(
                stringResource(Res.string.profile_avatar_url_invalid), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            Modifier.padding(top = 14.dp).graphicsLayer { alpha = if (onUseDiscord == null) 0.55f else 1f }
                .clip(CircleShape).background(openPageFrosted)
                .clickable(enabled = onUseDiscord != null, role = Role.Button) { onUseDiscord?.invoke() }
                .heightIn(min = 44.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            Text(
                discordLabel, Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = colors.textPrimary,
            )
        }
    }
}

@Composable
internal fun ProfileEditSwitch(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    sidePadding: Dp = OpenPagePadding,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = sidePadding, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.background, checkedTrackColor = colors.textPrimary, checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = colors.textPrimary, uncheckedTrackColor = colors.textPrimary.copy(alpha = 0.26f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
internal fun ProfileEditDelete(onClick: () -> Unit) {
    Text(
        stringResource(Res.string.profile_delete_title),
        Modifier.padding(start = OpenPagePadding - 12.dp, top = 22.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error,
    )
}

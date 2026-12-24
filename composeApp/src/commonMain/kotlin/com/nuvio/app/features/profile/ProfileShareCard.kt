package com.nuvio.app.features.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import com.nuvio.app.core.ANIVIO_WEBSITE_HOST
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.prepareArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import com.nuvio.app.features.profile.components.LevelRing
import com.nuvio.app.features.profiles.ProfileEditAvatar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Who the card is about: the profile itself, and what the connected services know. */
internal data class ShareCardOwner(
    val name: String,
    val avatarUrl: String?,
    val color: Color,
    val aniListName: String? = null,
    val aniListAvatarUrl: String? = null,
    val aniListBannerUrl: String? = null,
    val malName: String? = null,
)

/** The picture on the card. One that AniList doesn't have falls back to the profile's own. */
internal fun ShareCardOwner.pictureFor(source: ShareAvatarSource): String? = when (source) {
    ShareAvatarSource.ANIVIO -> avatarUrl
    ShareAvatarSource.ANILIST -> aniListAvatarUrl ?: avatarUrl
    ShareAvatarSource.HIDDEN -> null
}

private const val CARD_WIDTH = 353
/** Pixels for each dp of the card, on every phone, so the shared picture is 1412 wide everywhere. */
private const val CARD_DENSITY = 4f

private const val NAME_SIZE = 38f

/** The size at which a name [width] wide at full size fits on one line. The very longest are cut off instead. */
internal fun shareCardNameSize(width: Float): Float {
    val room = CARD_WIDTH - 40f
    // A little under what fits, because letters don't shrink quite evenly.
    return if (width <= room) NAME_SIZE else (NAME_SIZE * room / width * 0.98f).coerceAtLeast(20f)
}

/**
 * Lays the card out at one fixed size, whatever the phone's screen and font size are, and shows it as wide as there
 * is room. [layer] gets it at its full size and with square corners, for the picture that is shared.
 */
@Composable
internal fun ShareCardFrame(layer: GraphicsLayer, modifier: Modifier = Modifier, card: @Composable () -> Unit) {
    Layout(
        content = {
            CompositionLocalProvider(LocalDensity provides Density(CARD_DENSITY, fontScale = 1f)) {
                Box(
                    Modifier.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
                ) { card() }
            }
        },
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)),
    ) { measurables, constraints ->
        val full = (CARD_WIDTH * CARD_DENSITY).roundToInt()
        val placeable = measurables.single().measure(Constraints.fixedWidth(full))
        val scale = constraints.maxWidth / full.toFloat()
        layout(constraints.maxWidth, (placeable.height * scale).roundToInt()) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** The top of the profile on a card: the picture in its level ring, the name, and three numbers under them. */
@Composable
internal fun ShareCard(stats: ProfileStats, owner: ShareCardOwner, settings: ProfileShareSettings) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val shadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 24f)
    val body = MaterialTheme.typography.bodyMedium.copy(shadow = shadow)
    val small = MaterialTheme.nuvioTypeScale.bodySm.copy(shadow = shadow)
    val hidden = settings.avatarSource == ShareAvatarSource.HIDDEN
    Box(Modifier.fillMaxWidth()) {
        ShareCardBackdrop(
            url = owner.aniListBannerUrl.takeIf { settings.showAniListBackground },
            brightness = settings.backgroundOpacity, color = owner.color, modifier = Modifier.matchParentSize(),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ANIVIO", style = small, fontWeight = FontWeight.Bold, color = ink)
            Text(ANIVIO_WEBSITE_HOST, style = small, color = ink.copy(alpha = 0.8f))
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 34.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LevelRing(
                progress = stats.level.progress, ringSize = 98.dp, stroke = 3.6.dp,
                trackColor = ink.copy(alpha = 0.25f), ringBrush = SolidColor(ink),
            ) {
                if (hidden) {
                    Text(
                        "${stats.level.level}", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 36.sp, lineHeight = 42.sp, shadow = shadow),
                        fontWeight = FontWeight.Bold, color = ink, maxLines = 1,
                    )
                } else {
                    ProfileEditAvatar(owner.pictureFor(settings.avatarSource), owner.name, owner.color, size = 82.dp)
                }
            }
            val nameStyle = MaterialTheme.typography.headlineLarge.copy(
                fontSize = NAME_SIZE.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, shadow = shadow,
            )
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val nameWidth = remember(owner.name, nameStyle, density) {
                measurer.measure(owner.name, nameStyle, maxLines = 1, softWrap = false, density = density).size.width / density.density
            }
            Text(
                owner.name, Modifier.padding(top = 6.dp),
                style = nameStyle.copy(fontSize = shareCardNameSize(nameWidth).sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(shareCardLine(stats, settings.showRank, levelShown = hidden), style = body, color = ink.copy(alpha = 0.86f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            for (username in listOf(
                "AniList" to owner.aniListName.takeIf { settings.showAniListUsername },
                "MAL" to owner.malName.takeIf { settings.showMalUsername },
            )) {
                val (service, value) = username
                if (value != null) {
                    Text(
                        stringResource(Res.string.profile_share_username, service, value), style = small,
                        color = ink.copy(alpha = 0.74f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (settings.showStats) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    BigNumber(groupThousands(stats.totals.episodesWatched.toLong()), stringResource(Res.string.profile_episodes), Modifier.weight(1f))
                    BigNumber(formatDaysCompact(stats.totals.minutesWatched / 1440.0), stringResource(Res.string.profile_days), Modifier.weight(1f))
                    BigNumber(groupThousands(stats.totals.seriesCompleted.toLong()), stringResource(Res.string.profile_completed), Modifier.weight(1f))
                }
            }
        }
    }
}

/** Level, rank and habit in one line. The level is left out where the ring already shows it. */
@Composable
private fun shareCardLine(stats: ProfileStats, showRank: Boolean, levelShown: Boolean): String {
    val level = when {
        levelShown -> stats.level.title.takeIf { showRank }
        showRank -> stringResource(Res.string.profile_share_level_rank, stats.level.level, stats.level.title)
        else -> stringResource(Res.string.profile_share_level, stats.level.level)
    }
    return if (level == null) stats.habit.label else stringResource(Res.string.profile_share_with_habit, level, stats.habit.label)
}

/** The banner, softly blurred and dark enough for white text, or the profile's own color where there is none. */
@Composable
private fun ShareCardBackdrop(url: String?, brightness: Float, color: Color, modifier: Modifier) {
    val banner = rememberCardBanner(url)
    val veil = remember(banner) { banner?.let(::textVeilFor) ?: 0f }
    Box(modifier.background(CardBlack)) {
        if (banner != null) {
            Image(banner, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = brightness * (1f - veil))
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(lerp(CardBlack, color, 0.62f), lerp(CardBlack, color, 0.3f))),
                ),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.22f), 0.35f to Color.Black.copy(alpha = 0.1f), 1f to Color.Black.copy(alpha = 0.6f),
                ),
            ),
        )
    }
}

private val CardBlack = Color(0xFF06070C)

@Composable
private fun rememberCardBanner(url: String?): ImageBitmap? {
    val context = LocalPlatformContext.current
    var banner by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, context) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        // Small enough to blur quickly, and tall enough to keep the shapes in the picture.
        val request = ImageRequest.Builder(context).data(url).size(256, 212).scale(Scale.FILL).precision(Precision.EXACT).build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@LaunchedEffect
        banner = withContext(Dispatchers.Default) { runCatching { prepareArtworkBackdrop(result.image, blurRadius = 3) }.getOrNull() }
    }
    return banner
}

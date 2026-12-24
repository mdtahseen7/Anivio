package com.nuvio.app.features.party

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

/*
 * A watch party looks like a cinema: the show is on the screen, and everyone has a seat in front of it.
 */

internal val CinemaDark = Color(0xFF050509)
private val BlankScreen = Color(0xFF323544)
private val BlankLight = Color(0xFF969CB0)

/** The wide picture of [this], which is what the screen shows. */
internal val PartyMedia.screenArt: String?
    get() = background?.takeIf { it.isNotBlank() } ?: poster?.takeIf { it.isNotBlank() }

/** The cinema's screen: blank, or lit with [art]. */
@Composable
internal fun CinemaScreen(art: String?, modifier: Modifier = Modifier, dim: Float = 0f) {
    val dimming by animateFloatAsState(dim, tween(260), label = "cinema_dim")
    Box(
        modifier.background(
            Brush.verticalGradient(
                0f to BlankScreen.copy(alpha = 0.1f), 0.5f to BlankScreen,
                0.78f to BlankScreen.copy(alpha = 0.9f), 1f to BlankScreen.copy(alpha = 0f),
            ),
        ),
    ) {
        Crossfade(art, Modifier.fillMaxSize(), animationSpec = tween(700), label = "cinema_screen") { url ->
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                Brush.verticalGradient(0.66f to Color.Black, 1f to Color.Transparent),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            }
        }
        if (art != null) {
            // Darker where the header and the title stand.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to CinemaDark.copy(alpha = 0.72f), 0.34f to CinemaDark.copy(alpha = 0.12f),
                        0.52f to CinemaDark.copy(alpha = 0.2f), 0.78f to CinemaDark.copy(alpha = 0.66f),
                        1f to CinemaDark.copy(alpha = 0f),
                    ),
                ),
            )
        }
        Box(Modifier.fillMaxSize().drawBehind { if (dimming > 0f) drawRect(CinemaDark, alpha = dimming) })
    }
}

/** What the screen casts on the seats: the average color of [art], or a grey glow while it is blank. */
@Composable
internal fun rememberScreenLight(art: String?): Color {
    val picture = rememberArtworkBackdrop(art)
    val target = remember(picture) { picture?.let(::brightAverage) ?: BlankLight }
    val light by animateColorAsState(target, tween(700), label = "cinema_light")
    return light
}

private fun brightAverage(image: ImageBitmap): Color {
    val pixels = image.toPixelMap()
    var red = 0f
    var green = 0f
    var blue = 0f
    for (y in 0 until image.height step 4) {
        for (x in 0 until image.width step 4) {
            val pixel = pixels[x, y]
            red += pixel.red
            green += pixel.green
            blue += pixel.blue
        }
    }
    val strongest = maxOf(red, green, blue)
    if (strongest <= 0f) return BlankLight
    val gain = 0.94f / strongest
    return lerp(Color(red * gain, green * gain, blue * gain), Color.White, 0.15f)
}

/** The row in front, almost lost in the dark, along the bottom of the page. */
internal fun Modifier.cinemaFrontRow(): Modifier = drawBehind {
    val pitch = 111.dp.toPx()
    val width = 104.dp.toPx()
    val top = size.height - 116.dp.toPx()
    var x = (size.width - pitch * 4) / 2 + (pitch - width) / 2
    while (x > 0) x -= pitch
    val brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.035f), Color.Transparent), top, size.height - 24.dp.toPx())
    while (x < size.width) {
        drawRoundRect(brush, Offset(x, top), Size(width, size.height - top + 44.dp.toPx()), CornerRadius(44.dp.toPx()))
        x += pitch
    }
}

/** One seat. [guest] sits in it, [unknown] is someone whose picture isn't known yet. */
internal data class CinemaSeat(
    val key: String,
    val guest: PartyMember? = null,
    val unknown: Boolean = false,
    val invite: Boolean = false,
    val label: String? = null,
    val status: String? = null,
    val actionLabel: String? = null,
    val onClick: (() -> Unit)? = null,
)

private const val PITCH = 1.135f

internal fun seatsPerRow(count: Int): Int = if (count <= 4) count.coerceAtLeast(1) else (count + 1) / 2

/** The seats seen from behind, in the light of the screen. */
@Composable
internal fun CinemaSeats(seats: List<CinemaSeat>, light: Color, lit: Float, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier.fillMaxWidth().drawBehind {
            scale(1f, 0.42f, center) {
                val radius = min(size.width * 0.5f, 340.dp.toPx())
                drawCircle(
                    Brush.radialGradient(listOf(light.copy(alpha = 0.12f + 0.22f * lit), Color.Transparent), center, radius),
                    radius, center,
                )
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        val perRow = seatsPerRow(seats.size)
        val width = min((maxWidth.value - 24f) / (perRow * PITCH), 112f).dp
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            seats.chunked(perRow).forEach { row ->
                Row { row.forEach { seat -> key(seat.key) { SeatFromBehind(seat, width, light, lit) } } }
            }
        }
    }
}

@Composable
private fun SeatFromBehind(seat: CinemaSeat, width: Dp, light: Color, lit: Float) {
    val colors = MaterialTheme.nuvio.colors
    val taken = seat.guest != null || seat.unknown
    val action = seat.onClick
    Box(
        Modifier.size(width * PITCH, width * 1.3f).then(
            if (action == null) Modifier.semantics(mergeDescendants = true) {} else {
                Modifier.clickable(
                    interactionSource = null, indication = null,
                    onClickLabel = seat.actionLabel, role = Role.Button, onClick = action,
                )
            },
        ),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (taken) {
            // Everyone comes up from behind their seat as they sit down.
            val rise = remember { Animatable(1f) }
            LaunchedEffect(Unit) { rise.animateTo(0f, spring(0.72f, Spring.StiffnessLow)) }
            Box(
                Modifier.graphicsLayer { translationY = rise.value * width.toPx() * 0.52f }
                    .size(width * 0.68f + 5.dp).border(2.5.dp, light.copy(alpha = 0.55f + 0.4f * lit), CircleShape).padding(2.5.dp),
            ) {
                if (seat.guest != null) {
                    PartyAvatar(seat.guest, size = width * 0.68f)
                } else {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF3A3844)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Person, null, Modifier.size(width * 0.4f), tint = colors.textPrimary.copy(alpha = 0.6f))
                    }
                }
            }
        } else if (seat.invite) {
            Box(
                Modifier.padding(top = width * 0.12f).size(width * 0.5f).clip(CircleShape).background(openPageFrosted),
                contentAlignment = Alignment.TopCenter,
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.padding(top = width * 0.08f).size(24.dp), tint = colors.textPrimary)
            }
        }
        Box(Modifier.fillMaxSize().drawWithCache { val draw = seatPainter(size, light, lit); onDrawBehind { draw() } })
        if (seat.label != null) {
            Column(
                Modifier.padding(top = width * 0.72f).width(width * 0.84f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    seat.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (seat.status != null) {
                    Text(
                        seat.status, style = MaterialTheme.nuvioTypeScale.labelXs, color = colors.textPrimary.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val Velvet = Color(0xFF96222E)

private fun CacheDrawScope.seatPainter(
    size: Size,
    light: Color,
    lit: Float,
): DrawScope.() -> Unit {
    val width = size.width / PITCH
    val centerX = size.width / 2
    val top = width * 0.5f
    val height = width * 0.8f
    val high = lerp(lerp(Color(0xFF220A10), Velvet, 0.35f + 0.6f * lit), light, 0.22f * lit)
    val low = lerp(Color(0xFF0E0509), Color(0xFF340C14), lit)
    val back = seatBack(centerX, top, width * 0.97f, height, closed = true)
    val backBrush = Brush.verticalGradient(
        0f to high, 0.16f to lerp(low, high, 0.55f), 1f to low, startY = top, endY = top + height,
    )
    val seam = seatBack(centerX, top + height * 0.13f, width * 0.72f, height * 0.7f, closed = false)
    val seamBrush = Brush.verticalGradient(
        listOf(Color(0xFFFFDCD2).copy(alpha = 0.1f + 0.16f * lit), Color.Transparent),
        startY = top + height * 0.13f, endY = top + height * 0.5f,
    )
    val armTop = top + height * 0.38f
    val armBrush = Brush.verticalGradient(
        listOf(lerp(Color(0xFF14080C), Color(0xFF541820), lit), Color(0xFF0A0508)), startY = armTop, endY = top + height,
    )
    val armSize = Size(width * 0.13f, height * 0.62f)
    val seamStroke = Stroke(1.3.dp.toPx())
    return {
        for (side in intArrayOf(-1, 1)) {
            drawRoundRect(
                armBrush, Offset(centerX + side * width * 0.545f - armSize.width / 2, armTop), armSize, CornerRadius(width * 0.06f),
            )
        }
        drawPath(back, backBrush)
        drawPath(seam, seamBrush, style = seamStroke)
    }
}

/** The rounded outline of a seat's back; without [closed] only its top edge. */
private fun seatBack(centerX: Float, top: Float, width: Float, height: Float, closed: Boolean): Path = Path().apply {
    val steps = 40
    for (step in 0..steps) {
        val t = -1f + 2f * step / steps
        val x = centerX + t * width / 2
        val y = top + height * 0.42f * (1f - (1f - abs(t).pow(2.6f)).pow(1f / 2.6f))
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    if (closed) {
        lineTo(centerX + width * 0.45f, top + height)
        lineTo(centerX - width * 0.45f, top + height)
        close()
    }
}

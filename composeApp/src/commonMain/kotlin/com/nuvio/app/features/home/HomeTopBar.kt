package com.nuvio.app.features.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.content.ContentMode
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_top_bar_open_switch
import org.jetbrains.compose.resources.stringResource

/** Anime or Manga as a switch in a pill. */
@Composable
internal fun ContentModeToggle(
    selected: ContentMode,
    onSelected: (ContentMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
            .padding(3.dp),
    ) {
        ContentMode.entries.forEach { mode ->
            val active = mode == selected
            Text(
                text = mode.label,
                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) MaterialTheme.nuvio.colors.accent else Color.Transparent)
                    .clickable { onSelected(mode) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Anime or Manga as the page's title, straight on the artwork. Tapping it shows the other word under
 * it. A tap elsewhere, Back, or the bar going away ([visible]) closes it again.
 */
@Composable
internal fun ContentModeTitle(
    selected: ContentMode,
    onSelected: (ContentMode) -> Unit,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { if (!visible) open = false }
    PlatformBackHandler(enabled = open) { open = false }
    if (open) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    open = false
                }
            },
        )
    }
    val arrow by animateFloatAsState(if (open) 180f else 0f, label = "content_mode_arrow")
    val white = MaterialTheme.nuvio.colors.textPrimary
    val style = MaterialTheme.typography.headlineLarge.copy(
        fontSize = 31.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 16f),
    )
    Column(modifier.padding(start = 8.dp).softShade()) {
        Row(
            Modifier
                // The turning arrow is the answer to a tap. A ripple would draw a box on the artwork.
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = stringResource(Res.string.home_top_bar_open_switch),
                    role = Role.DropdownList,
                ) { open = !open }
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(selected.label, style = style, color = white, maxLines = 1)
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = white,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp).size(24.dp).rotate(arrow),
            )
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column {
                ContentMode.entries.filter { it != selected }.forEach { mode ->
                    OtherMode(mode, style, white.copy(alpha = 0.86f)) {
                        open = false
                        onSelected(mode)
                    }
                }
            }
        }
    }
}

@Composable
private fun OtherMode(mode: ContentMode, style: TextStyle, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(mode.label, style = style, color = color, maxLines = 1)
    }
}

private val ContentMode.label: String
    get() = if (this == ContentMode.Anime) "Anime" else "Manga"

/** Darkens the artwork just behind the words, fading out on every side, so they read on a bright cover too. */
private fun Modifier.softShade(): Modifier = drawBehind {
    val fade = 32.dp.toPx()
    val area = Rect(Offset.Zero, size).inflate(12.dp.toPx())
    drawIntoCanvas { canvas ->
        canvas.saveLayer(area.inflate(4f), Paint())
        drawRect(
            Brush.horizontalGradient(*fadeStops(fade / area.width), startX = area.left, endX = area.right),
            topLeft = area.topLeft,
            size = area.size,
            alpha = 0.5f,
        )
        drawRect(
            Brush.verticalGradient(*fadeStops(fade / area.height), startY = area.top, endY = area.bottom),
            // A little larger than the first one, or its soft edge would leave a thin line.
            topLeft = area.topLeft - Offset(4f, 4f),
            size = Size(area.width + 8f, area.height + 8f),
            blendMode = BlendMode.DstIn,
        )
        canvas.restore()
    }
}

/** Clear at both ends and black in between, easing over [share] of the length on each side. */
private fun fadeStops(share: Float): Array<Pair<Float, Color>> {
    val edge = share.coerceIn(0.01f, 0.5f)
    val ease = listOf(0f to 0f, 0.25f to 0.16f, 0.5f to 0.5f, 0.75f to 0.84f, 1f to 1f)
    val start = ease.map { (at, alpha) -> at * edge to Color.Black.copy(alpha = alpha) }
    return (start + start.reversed().map { (at, color) -> 1f - at to color }).toTypedArray()
}

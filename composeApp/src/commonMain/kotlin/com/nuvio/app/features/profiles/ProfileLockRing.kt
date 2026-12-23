package com.nuvio.app.features.profiles

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.PI

internal const val PROFILE_PIN_LENGTH = 4

/**
 * The ring around a locked profile, cut into one piece for each digit of its PIN.
 *
 * [closed] goes from 0, four separate pieces, to 1, a whole ring. [pieceAlpha] is how bright each
 * piece is, from the top right clockwise.
 */
@Composable
internal fun ProfileLockRing(
    brush: Brush,
    stroke: Dp,
    modifier: Modifier = Modifier,
    closed: () -> Float = { 0f },
    pieceAlpha: (Int) -> Float = { 1f },
) {
    Canvas(modifier) {
        val width = stroke.toPx()
        val diameter = size.minDimension - width
        // The round ends stick out of each piece by half the stroke, so they count towards the gap.
        val capDegrees = (width / (PI * diameter) * 360.0).toFloat()
        val gap = (capDegrees + GAP_DEGREES) * (1f - closed().coerceIn(0f, 1f))
        val sweep = 360f / PROFILE_PIN_LENGTH
        repeat(PROFILE_PIN_LENGTH) { piece ->
            drawArc(
                brush = brush,
                startAngle = -90f + piece * sweep + gap / 2f,
                sweepAngle = sweep - gap,
                useCenter = false,
                topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                size = Size(diameter, diameter),
                alpha = pieceAlpha(piece).coerceIn(0f, 1f),
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
    }
}

private const val GAP_DEGREES = 13f

package com.nuvio.app.features.profiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profile.components.CLOCK_BARS
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.profile.components.drawClockBar
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.profile_edit_brightness_label
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

private const val BRIGHTNESS_STEP = 0.05f
internal val BrightnessDialAvatarSize = 148.dp
private val DialInner = 86.dp
private val DialBar = 24.dp

/**
 * The brightness a finger at [turn] asks for, 0 being straight up and 1 a whole turn clockwise. [from] is the
 * brightness it is being dragged from, or null when it has only just touched the ring.
 */
internal fun dialBrightness(turn: Float, from: Float?): Float {
    // The ends meet at the top, so crossing it stops there instead of jumping to the other end.
    val stopped = when {
        from == null -> if (turn < 0.1f) MAX_PROFILE_BACKGROUND_BRIGHTNESS else turn
        from > 0.7f && turn < 0.3f -> MAX_PROFILE_BACKGROUND_BRIGHTNESS
        from < 0.45f && turn > 0.8f -> MIN_PROFILE_BACKGROUND_BRIGHTNESS
        else -> turn
    }
    return normalizeProfileBackgroundBrightness((stopped / BRIGHTNESS_STEP).roundToInt() * BRIGHTNESS_STEP)
}

/**
 * The clock from the profile page as a dial: the bars around [avatar] light up as far as the banner is bright, and
 * following the ring with a finger turns it. Without [enabled] the ring is only a frame.
 */
@Composable
internal fun BrightnessDial(
    brightness: Float,
    enabled: Boolean,
    onBrightnessChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    avatar: @Composable () -> Unit,
) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(brightness)
    val change by rememberUpdatedState(onBrightnessChange)
    val label = stringResource(Res.string.profile_edit_brightness_label)
    val control = if (!enabled) Modifier else Modifier
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(
                brightness, MIN_PROFILE_BACKGROUND_BRIGHTNESS..MAX_PROFILE_BACKGROUND_BRIGHTNESS, steps = 15,
            )
            setProgress { target -> onBrightnessChange(normalizeProfileBackgroundBrightness(target)); true }
        }
        .pointerInput(Unit) {
            val center = Offset(size.width / 2f, size.height / 2f)
            fun turnTo(position: Offset, dragging: Boolean) {
                val from = position - center
                val turn = ((atan2(from.y, from.x) / (2 * PI) + 0.25).mod(1.0)).toFloat()
                val next = dialBrightness(turn, current.takeIf { dragging })
                if (next != current) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    change(next)
                }
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                val distance = (down.position - center).getDistance()
                // Only the ring turns. The page still scrolls from the picture and from beside it.
                if (distance < DialInner.toPx() - 10.dp.toPx() || distance > (DialInner + DialBar).toPx() + 14.dp.toPx()) return@awaitEachGesture
                down.consume()
                turnTo(down.position, dragging = false)
                drag(down.id) { it.consume(); turnTo(it.position, dragging = true) }
            }
        }
    Box(modifier.size((DialInner + DialBar) * 2 + 8.dp).then(control), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val lit = if (enabled) (brightness * CLOCK_BARS).roundToInt() else 0
            repeat(CLOCK_BARS) { bar ->
                drawClockBar(
                    bar, DialInner.toPx(), DialBar.toPx(), width = 4.5.dp.toPx(),
                    color = if (bar < lit) ClockLight else ink.copy(alpha = 0.36f),
                )
            }
        }
        avatar()
    }
}

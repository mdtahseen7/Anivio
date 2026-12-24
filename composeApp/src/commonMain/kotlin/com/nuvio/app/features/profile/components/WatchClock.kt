package com.nuvio.app.features.profile.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.profile_clock_description
import nuvio.composeapp.generated.resources.profile_clock_description_empty
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The warm light of the hours that matter most. Profile and Stats share it. */
internal val ClockLight = Color(0xFFFFE2AA)

internal const val CLOCK_AVATAR_SIZE = 126
private const val PEAK_HOURS = 3
internal const val CLOCK_BARS = 48

/** The three hours in a row with the most in them, wrapping past midnight, or null when there is nothing yet. */
internal fun peakHourStart(hours: List<Int>): Int? {
    if (hours.size != 24 || hours.all { it <= 0 }) return null
    return (0 until 24).maxBy { start -> (0 until PEAK_HOURS).sumOf { hours[(start + it) % 24] } }
}

/** How long the bar at [hour] is, from 0 to 1, moving evenly from one hour to the next. */
internal fun clockBarLength(hours: List<Int>, hour: Float): Float {
    val most = hours.maxOrNull()?.takeIf { it > 0 } ?: return 0f
    val from = hour.toInt() % 24
    val part = hour - hour.toInt()
    return (hours[from] * (1 - part) + hours[(from + 1) % 24] * part) / most
}

/** 0 as "12am" and 15 as "3pm". */
internal fun formatHourLabel(hour: Int): String {
    val h = hour.mod(24)
    return "${if (h % 12 == 0) 12 else h % 12}${if (h < 12) "am" else "pm"}"
}

/** One of the [CLOCK_BARS] bars around a clock, the first one pointing straight up. */
internal fun DrawScope.drawClockBar(bar: Int, inner: Float, length: Float, width: Float, color: Color) {
    val angle = (bar / CLOCK_BARS.toFloat() * 2 * PI - PI / 2).toFloat()
    val direction = Offset(cos(angle), sin(angle))
    drawLine(color, center + direction * inner, center + direction * (inner + length), strokeWidth = width, cap = StrokeCap.Round)
}

/**
 * A 24-hour ring around [avatar]: midnight at the top, one bar for every half hour, as long as the watching done
 * then. The three best hours are lit. The thin ring inside is the way to the next level.
 */
@Composable
internal fun WatchClock(hours: List<Int>, levelProgress: Float, modifier: Modifier = Modifier, avatar: @Composable () -> Unit) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val peak = peakHourStart(hours)
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val grown by animateFloatAsState(if (started) 1f else 0f, tween(900, easing = FastOutSlowInEasing), label = "watch_clock")
    val percent = (levelProgress * 100).toInt()
    val description = if (peak == null) stringResource(Res.string.profile_clock_description_empty, percent) else stringResource(
        Res.string.profile_clock_description, formatHourLabel(peak), formatHourLabel(peak + PEAK_HOURS), percent,
    )
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        // Everything is laid out for a ring 340 wide, and shrinks as one on a narrower screen.
        val fit = min(1f, maxWidth.value / 350f)
        Box(
            Modifier.fillMaxWidth().height((354 * fit).dp).semantics(mergeDescendants = true) { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val inner = 84.dp.toPx() * fit
                val reach = 62.dp.toPx() * fit
                for (bar in 0 until CLOCK_BARS) {
                    val hour = bar / 2f
                    val lit = peak != null && (hour - peak).mod(24f) < PEAK_HOURS
                    drawClockBar(
                        bar, inner, 4.dp.toPx() * fit + reach * clockBarLength(hours, hour) * grown,
                        width = 5.dp.toPx() * fit, color = if (lit) ClockLight else ink.copy(alpha = 0.5f),
                    )
                }
                val radius = 72.dp.toPx() * fit
                val ring = Stroke(4.dp.toPx() * fit, cap = StrokeCap.Round)
                drawCircle(ink.copy(alpha = 0.22f), radius, style = ring)
                drawArc(
                    ink, -90f, 360f * levelProgress.coerceIn(0f, 1f) * grown, useCenter = false,
                    topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2), style = ring,
                )
            }
            Box(Modifier.graphicsLayer { scaleX = fit; scaleY = fit }) { avatar() }
            for (hour in listOf(0, 6, 12, 18)) {
                val angle = hour / 24.0 * 2 * PI - PI / 2
                // Just past the end of its own bar, with more room sideways for the width of the words.
                val distance = (88 + 62 * clockBarLength(hours, hour.toFloat()) + if (hour % 12 == 0) 14 else 21) * fit
                Text(
                    formatHourLabel(hour),
                    Modifier.offset((cos(angle) * distance).dp, (sin(angle) * distance).dp),
                    style = MaterialTheme.nuvioTypeScale.labelSm, color = ink.copy(alpha = 0.9f), maxLines = 1,
                )
            }
        }
    }
}

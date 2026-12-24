package com.nuvio.app.features.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageFrosted
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * The look shared by the Schedule and the Release calendar: a day's releases hang on one line, and the
 * page behind them is the sky at the hour they air.
 */

/** The sky through a day, dark enough at every hour for white text. */
private val SKY = arrayOf(
    0f to Color(0xFF060816),
    4.5f to Color(0xFF0A0B20),
    6f to Color(0xFF38243D),
    7.2f to Color(0xFF5E3D3F),
    9f to Color(0xFF253B53),
    13f to Color(0xFF1C3754),
    17f to Color(0xFF26364F),
    18.6f to Color(0xFF5E3B3F),
    19.5f to Color(0xFF743B2D),
    20.3f to Color(0xFF421F3A),
    21.2f to Color(0xFF171232),
    22.4f to Color(0xFF090A1B),
    24f to Color(0xFF060816),
)

/** The sky's color at [hour], which may run past 24 into the next days. */
internal fun skyColorAt(hour: Float): Color {
    val h = hour.mod(24f)
    val next = SKY.indexOfFirst { it.first > h }.takeIf { it > 0 } ?: SKY.lastIndex
    val (fromHour, from) = SKY[next - 1]
    val (toHour, to) = SKY[next]
    return lerp(from, to, ((h - fromHour) / (toHour - fromHour)).coerceIn(0f, 1f))
}

/** How dark the night is at [hour]: 0 by day, 1 deep at night. */
internal fun nightAt(hour: Float): Float {
    val h = hour.mod(24f)
    return when {
        h >= 12f -> ((h - 20.3f) / 1.6f).coerceIn(0f, 1f)
        else -> ((5.5f - h) / 1.2f).coerceIn(0f, 1f)
    }
}

/** A height on the page whose hour is known. */
internal data class SkyAnchor(val y: Float, val hour: Float)

/**
 * The hour at height [y] of a page whose rows sit at [anchors], ordered from the top. Before the first row
 * it is earlier and after the last one later, by [hoursPerPx]. The same goes for everything above [listTop],
 * so the header stays calm however many rows are hidden under it.
 */
internal fun skyHourAt(y: Float, anchors: List<SkyAnchor>, hoursPerPx: Float, listTop: Float = 0f): Float {
    if (y < listTop) return skyHourAt(listTop, anchors, hoursPerPx, listTop) - min((listTop - y) * hoursPerPx, 5f)
    val first = anchors.first()
    if (y <= first.y) return first.hour - min((first.y - y) * hoursPerPx, 5f)
    val last = anchors.last()
    if (y >= last.y) return last.hour + min((y - last.y) * hoursPerPx, 5f)
    val next = anchors.indexOfFirst { it.y > y }
    val a = anchors[next - 1]
    val b = anchors[next]
    return a.hour + (b.hour - a.hour) * ((y - a.y) / (b.y - a.y))
}

/** Local clock hour with minutes as a fraction, so 19:30 is 19.5. */
internal fun localHourOf(epochMs: Long, zone: TimeZone): Float {
    val time = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).time
    return time.hour + time.minute / 60f
}

internal fun localClockLabel(epochMs: Long, zone: TimeZone): String {
    val time = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).time
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

private class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

private val STARS = Random(24).let { random ->
    List(90) { Star(random.nextFloat(), random.nextFloat(), 0.4f + random.nextFloat() * 0.8f, 0.15f + random.nextFloat() * 0.5f) }
}

private val SkyPageMaxWidth = 720.dp
private val EstimatedRowHeight = 94.dp
private const val HOURS_PER_DP = 0.02f

/**
 * A page under the sky. [hours] gives the hour of every row of [content], by its place in the list, counted
 * from the first day's midnight, or null for a row that has none. [controls] slide away while reading down
 * the list and come back on the way up.
 */
@Composable
internal fun SkyPage(
    listState: LazyListState,
    hours: List<Float?>,
    /** The hour to show while there are no rows. */
    restingHour: Float,
    header: @Composable ColumnScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.(wide: Boolean) -> Unit,
) {
    val rowHours by rememberUpdatedState(hours)
    val rowSizes = remember(hours) { mutableMapOf<Int, Int>() }
    var listTop by remember { mutableFloatStateOf(0f) }
    var controlsHeight by remember { mutableFloatStateOf(0f) }
    var controlsOffset by remember { mutableFloatStateOf(0f) }
    val slideControls = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val before = controlsOffset
                // With a list too short to scroll, hiding the controls would only leave a hole.
                if (available.y < 0 && !listState.canScrollForward) return Offset.Zero
                controlsOffset = (before + available.y).coerceIn(-controlsHeight, 0f)
                return Offset(0f, controlsOffset - before)
            }
        }
    }
    BoxWithConstraints(
        modifier.fillMaxSize().drawBehind {
            drawSky(skyAnchors(listState, rowHours, rowSizes, listTop, EstimatedRowHeight.toPx()), restingHour, listTop)
        },
    ) {
        val wide = maxWidth > SkyPageMaxWidth
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = SkyPageMaxWidth).fillMaxSize().nestedScroll(slideControls),
        ) {
            header()
            Column(
                Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    controlsHeight = placeable.height.toFloat()
                    val offset = controlsOffset.coerceIn(-controlsHeight, 0f)
                    layout(placeable.width, (placeable.height + offset).roundToInt()) { placeable.place(0, offset.roundToInt()) }
                }.graphicsLayer {
                    alpha = if (controlsHeight > 0f) 1f + controlsOffset / controlsHeight else 1f
                },
                content = controls,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().onPlaced { listTop = it.positionInParent().y }.fadeUnderHeader(listState),
                contentPadding = PaddingValues(top = 12.dp, bottom = nuvioSafeBottomPadding(24.dp)),
                content = { content(wide) },
            )
        }
    }
}

/** Where each row's hour sits on the page. Rows out of view are placed by their last known or usual height. */
private fun skyAnchors(
    listState: LazyListState,
    hours: List<Float?>,
    sizes: MutableMap<Int, Int>,
    listTop: Float,
    usualHeight: Float,
): List<SkyAnchor> {
    val info = listState.layoutInfo
    val visible = info.visibleItemsInfo.filter { it.index < hours.size }
    if (visible.isEmpty()) return emptyList()
    visible.forEach { sizes[it.index] = it.size }
    val anchors = ArrayDeque<SkyAnchor>()
    val origin = listTop - info.viewportStartOffset
    var y = origin + visible.first().offset
    for (index in visible.first().index - 1 downTo 0) {
        val size = sizes[index]?.toFloat() ?: usualHeight
        y -= size
        hours[index]?.let { anchors.addFirst(SkyAnchor(y + size / 2, it)) }
        if (y < 0 && hours[index] != null) break
    }
    visible.forEach { item -> hours[item.index]?.let { anchors.addLast(SkyAnchor(origin + item.offset + item.size / 2f, it)) } }
    y = origin + visible.last().let { it.offset + it.size }
    for (index in visible.last().index + 1 until hours.size) {
        val size = sizes[index]?.toFloat() ?: usualHeight
        hours[index]?.let { anchors.addLast(SkyAnchor(y + size / 2, it)) }
        if (hours[index] != null) break
        y += size
    }
    return anchors
}

private fun DrawScope.drawSky(anchors: List<SkyAnchor>, restingHour: Float, listTop: Float) {
    if (size.height <= 0f) return
    val hoursPerPx = HOURS_PER_DP / density
    val known = anchors.ifEmpty { listOf(SkyAnchor(size.height * 0.4f, restingHour)) }
    val steps = 40
    drawRect(
        Brush.verticalGradient(List(steps + 1) { skyColorAt(skyHourAt(size.height * it / steps, known, hoursPerPx, listTop)) }),
    )
    for (star in STARS) {
        val y = star.y * size.height
        val night = nightAt(skyHourAt(y, known, hoursPerPx, listTop))
        if (night > 0f) {
            drawCircle(Color.White, star.radius.dp.toPx(), Offset(star.x * size.width, y), alpha = star.alpha * night)
        }
    }
}

private val LineX = 63.dp
private val ContentX = 81.dp
private val LineColor = Color.White.copy(alpha = 0.32f)

private fun DrawScope.drawTimeline() {
    val x = LineX.toPx()
    drawLine(LineColor, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
}

/** One moment on the line: its time on the left, a dot, then [content]. */
@Composable
internal fun TimelineRow(
    time: String?,
    modifier: Modifier = Modifier,
    past: Boolean = false,
    dotRadius: Dp = 3.5.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Box(
        modifier.fillMaxWidth().drawBehind {
            drawTimeline()
            val center = Offset(LineX.toPx(), size.height / 2)
            drawCircle(Color(0xFF14121C), (dotRadius + 1.5.dp).toPx(), center)
            drawCircle(if (past) Color(0xFF9A98A0) else Color.White, dotRadius.toPx(), center)
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (time != null) {
            Text(
                time,
                Modifier.width(LineX - 9.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary.copy(alpha = if (past) 0.75f else 1f),
                textAlign = TextAlign.End,
                softWrap = false,
                maxLines = 1,
            )
        }
        Box(Modifier.fillMaxWidth().padding(start = ContentX), content = content)
    }
}

/** A line of text beside the timeline, such as a day's name. */
@Composable
internal fun TimelineHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().drawBehind { drawTimeline() }.padding(start = ContentX, end = OpenPagePadding, top = 14.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
}

private val NowRed = Color(0xFFE8412C)

/** The line across the page at the present moment, with the sun on it by day and the moon by night if [showSun]. */
@Composable
internal fun TimelineNow(time: String, hour: Float, showSun: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(if (showSun) 72.dp else 36.dp).drawBehind {
            drawTimeline()
            val middle = size.height / 2
            if (showSun) {
                val night = nightAt(hour)
                val center = Offset(size.width - (if (size.width > 600.dp.toPx()) 72.dp else 40.dp).toPx(), middle)
                val radius = 21.dp.toPx()
                val light = lerp(Color(0xFFFFDDB0), Color(0xFFDDE3F5), night)
                val glow = radius * 2.6f
                drawCircle(
                    Brush.radialGradient(listOf(light.copy(alpha = 0.45f), light.copy(alpha = 0f)), center, glow),
                    glow, center,
                )
                drawCircle(light, radius, center)
                if (night > 0.5f) {
                    val crater = Color(0xFFBFC7DE)
                    drawCircle(crater, radius * 0.2f, center + Offset(-radius * 0.35f, -radius * 0.3f))
                    drawCircle(crater, radius * 0.13f, center + Offset(radius * 0.4f, radius * 0.35f))
                }
            }
            drawLine(NowRed, Offset(0f, middle), Offset(size.width, middle), 1.75.dp.toPx())
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.width(LineX), contentAlignment = Alignment.CenterEnd) {
            Text(
                time,
                Modifier.clip(CircleShape).background(NowRed).padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.nuvioTypeScale.bodySm,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}

/** A day on the [DayStrip], with the hour of each release on it. */
internal data class StripDay(val weekday: String, val number: String, val hours: List<Float>, val description: String)

private const val MARKS_PER_DAY = 14

/** Seven days side by side. The marks on a day are its releases, early ones at the top and late ones at the bottom. */
@Composable
internal fun DayStrip(days: List<StripDay>, selectedIndex: Int, onSelected: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        days.forEachIndexed { index, day ->
            val selected = index == selectedIndex
            val ink = if (selected) colors.background else colors.textPrimary
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(21.dp))
                    .background(if (selected) colors.textPrimary else openPageFrosted)
                    .selectable(selected = selected, role = Role.Tab) { onSelected(index) }
                    .padding(top = 10.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.clearAndSetSemantics { contentDescription = day.description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        day.weekday, style = MaterialTheme.nuvioTypeScale.labelXs, color = ink.copy(alpha = 0.72f),
                        softWrap = false, maxLines = 1,
                    )
                    Text(
                        day.number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = ink, maxLines = 1,
                    )
                }
                Spacer(
                    Modifier.padding(top = 6.dp).size(16.dp, 36.dp).drawBehind {
                        val mark = Size(size.width, 1.5.dp.toPx())
                        // Releases close together share a mark, or a busy day would be one solid block.
                        day.hours.map { (it / 24f * MARKS_PER_DAY).toInt() }.distinct().forEach { place ->
                            val y = (size.height - mark.height) * place / (MARKS_PER_DAY - 1)
                            drawRoundRect(ink.copy(alpha = if (selected) 1f else 0.72f), Offset(0f, y), mark, CornerRadius(mark.height))
                        }
                    },
                )
            }
        }
    }
}

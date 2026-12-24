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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

/*
 * The look shared by the Schedule and the Release calendar: a day's releases hang on one line, straight on
 * blurred artwork.
 */

/** Local clock hour with minutes as a fraction, so 19:30 is 19.5. */
internal fun localHourOf(epochMs: Long, zone: TimeZone): Float {
    val time = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).time
    return time.hour + time.minute / 60f
}

internal fun localClockLabel(epochMs: Long, zone: TimeZone): String {
    val time = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).time
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

private val TimelinePageMaxWidth = 720.dp

/** These pages are darker than the other open pages: the artwork is only a tint behind the rows. */
private const val EXTRA_VEIL = 0.4f

/**
 * A page of [content] over the blurred [artwork], which keeps still under the rows. [controls] slide away while
 * reading down the list and come back on the way up.
 */
@Composable
internal fun TimelinePage(
    listState: LazyListState,
    artwork: String?,
    header: @Composable ColumnScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.(wide: Boolean) -> Unit,
) {
    val loaded = rememberArtworkBackdrop(artwork)
    // Stays until the next artwork is ready, so changing the day or the week doesn't flash black.
    var backdrop by remember { mutableStateOf(loaded) }
    if (loaded != null) backdrop = loaded
    val veil = remember(backdrop) { backdrop?.let { textVeilFor(it) + EXTRA_VEIL } ?: 0f }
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
    BoxWithConstraints(modifier.fillMaxSize()) {
        ArtworkBackdrop(image = backdrop, veil = { veil })
        val wide = maxWidth > TimelinePageMaxWidth
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = TimelinePageMaxWidth).fillMaxSize().nestedScroll(slideControls),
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
                modifier = Modifier.fillMaxSize().fadeUnderHeader(listState),
                contentPadding = PaddingValues(top = 12.dp, bottom = nuvioSafeBottomPadding(24.dp)),
                content = { content(wide) },
            )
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

/** The line across the page at the present moment. */
@Composable
internal fun TimelineNow(time: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(36.dp).drawBehind {
            drawTimeline()
            val middle = size.height / 2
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

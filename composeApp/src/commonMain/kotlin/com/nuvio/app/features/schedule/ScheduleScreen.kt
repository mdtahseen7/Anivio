package com.nuvio.app.features.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Weekly airing schedule. Data comes from AniList's `airingSchedules`, the same source AniChart and
 * LiveChart render. One day at a time hangs on a timeline, under the sky at the hour each episode airs.
 */
@Composable
fun ScheduleScreen(
    onBack: () -> Unit,
    onEntryClick: (ScheduleEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    val uiState by remember {
        ScheduleRepository.ensureLoaded()
        ScheduleRepository.uiState
    }.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(LibraryScheduleClock.nowEpochMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LibraryScheduleClock.nowEpochMs()
            delay(15_000)
        }
    }
    SchedulePage(
        uiState = uiState,
        now = now,
        onBack = onBack,
        onRefresh = { scope.launch { ScheduleRepository.refresh() } },
        onEntryClick = onEntryClick,
        modifier = modifier,
    )
}

@Composable
internal fun SchedulePage(
    uiState: ScheduleRepository.UiState,
    now: Long,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onEntryClick: (ScheduleEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val today = ScheduleTime.startOfDayEpochSec(now / 1000)
    val days = remember(uiState.entries, today) { buildScheduleCalendarDays(uiState.entries, now) }
    var selectedDayStart by rememberSaveable { mutableStateOf<Long?>(null) }
    val selectedIndex = days.indexOfFirst { it.startEpochSec == selectedDayStart }.coerceAtLeast(0)
    val day = days[selectedIndex]
    val nextEntry = uiState.entries.firstOrNull { it.airingAtEpochSec * 1000 > now }
    /** Today's place for the present moment, between what has aired and what is still to come. */
    val nowIndex = if (day.isToday) day.entries.count { it.airingAtEpochSec * 1000 <= now } else -1

    val listState = rememberLazyListState()
    var positionedFor by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(day.startEpochSec, uiState.entries.isEmpty()) {
        if (uiState.entries.isEmpty() || positionedFor == day.startEpochSec) return@LaunchedEffect
        positionedFor = day.startEpochSec
        listState.scrollToItem((nowIndex - 2).coerceAtLeast(0))
    }

    val nowHour = localHourOf(now, zone)
    val hours = remember(day, nowIndex, nowHour) {
        day.entries.map<ScheduleEntry, Float?> { localHourOf(it.airingAtEpochSec * 1000, zone) }.toMutableList()
            .apply { if (nowIndex >= 0) add(nowIndex, nowHour) }
    }

    SkyPage(
        listState = listState,
        hours = if (uiState.entries.isEmpty()) emptyList() else hours,
        restingHour = nowHour,
        modifier = modifier,
        header = {
            OpenPageHeader(title = stringResource(Res.string.schedule_title), onBack = onBack, alwaysShowBack = true) {
                IconButton(onClick = onRefresh, enabled = !uiState.isLoading) {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp), color = MaterialTheme.nuvio.colors.textPrimary, strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Refresh, stringResource(Res.string.schedule_refresh),
                            tint = MaterialTheme.nuvio.colors.textPrimary,
                        )
                    }
                }
            }
        },
        controls = {
            val todayLabel = stringResource(Res.string.cw_airs_today_short)
            val stripDays = days.map { group ->
                val weekday = if (group.isToday) todayLabel else ScheduleTime.weekdayShortLabel(group.startEpochSec)
                val number = ScheduleTime.dayNumber(group.startEpochSec)
                StripDay(
                    weekday = weekday,
                    number = number,
                    hours = group.entries.map { localHourOf(it.airingAtEpochSec * 1000, zone) },
                    description = stringResource(
                        Res.string.schedule_day_description, weekday, number,
                        stringResource(Res.string.schedule_releases_count, group.entries.size),
                    ),
                )
            }
            DayStrip(
                days = stripDays,
                selectedIndex = selectedIndex,
                onSelected = { selectedDayStart = days[it].startEpochSec },
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        },
    ) { wide ->
        if (uiState.entries.isEmpty()) {
            item(key = "message") {
                ScheduleMessage(
                    stringResource(
                        when {
                            uiState.isLoading -> Res.string.schedule_loading
                            uiState.error -> Res.string.schedule_error
                            else -> Res.string.schedule_empty
                        },
                    ),
                )
            }
            return@SkyPage
        }
        day.entries.forEachIndexed { index, entry ->
            if (index == nowIndex) item(key = "now") { TimelineNow(localClockLabel(now, zone), nowHour, showSun = true) }
            item(key = "${entry.mediaId}:${entry.episodeNumber}:${entry.airingAtEpochSec}") {
                val airAtMs = entry.airingAtEpochSec * 1000
                if (entry == nextEntry) {
                    NextEntryRow(entry, localClockLabel(airAtMs, zone), airAtMs - now, wide) { onEntryClick(entry) }
                } else {
                    EntryRow(entry, localClockLabel(airAtMs, zone), past = airAtMs <= now) { onEntryClick(entry) }
                }
            }
        }
        if (nowIndex == day.entries.size) {
            item(key = "now") { TimelineNow(localClockLabel(now, zone), nowHour, showSun = true) }
        }
        if (day.entries.isEmpty()) {
            item(key = "empty") { ScheduleMessage(stringResource(Res.string.schedule_no_releases_day)) }
        }
    }
}

@Composable
private fun EntryRow(entry: ScheduleEntry, time: String, past: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    TimelineRow(time, Modifier.clickable(onClick = onClick), past = past) {
        Row(
            Modifier.fillMaxWidth().padding(end = OpenPagePadding, top = 8.dp, bottom = 8.dp).alpha(if (past) 0.75f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TimelineCover(entry.imageUrl)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                scheduleStatus(entry.episodeNumber, if (past) stringResource(Res.string.schedule_aired) else null)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                }
            }
        }
    }
}

/** The next episode to air, on its own artwork, which runs off the edge of the page. */
@Composable
private fun NextEntryRow(entry: ScheduleEntry, time: String, untilMs: Long, wide: Boolean, onClick: () -> Unit) {
    val end = if (wide) OpenPagePadding else 0.dp
    val endCorner = if (wide) 24.dp else 0.dp
    TimelineRow(time, dotRadius = 4.5.dp) {
        Box(
            Modifier.padding(end = end, top = 6.dp, bottom = 14.dp).fillMaxWidth().height(148.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = endCorner, bottomEnd = endCorner))
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onClick),
        ) {
            AsyncImage(entry.bannerUrl ?: entry.imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f)),
                ),
            )
            Column(
                Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    entry.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                scheduleStatus(entry.episodeNumber, timeUntil(untilMs))?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
                }
            }
        }
    }
}

@Composable
internal fun TimelineCover(url: String?) {
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = Modifier.size(56.dp, 78.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun scheduleStatus(episode: Int?, detail: String?): String? {
    val label = episode?.let { stringResource(Res.string.schedule_episode, it) }
    return if (label != null && detail != null) stringResource(Res.string.schedule_status, label, detail) else label ?: detail
}

@Composable
private fun timeUntil(ms: Long): String {
    val minutes = ((ms + 59_999) / 60_000).toInt().coerceAtLeast(1)
    return if (minutes < 60) {
        pluralStringResource(Res.plurals.schedule_in_minutes, minutes, minutes)
    } else {
        stringResource(Res.string.schedule_in_hours, minutes / 60, minutes % 60)
    }
}

@Composable
private fun ScheduleMessage(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = openPageDetailColor,
        textAlign = TextAlign.Center,
    )
}

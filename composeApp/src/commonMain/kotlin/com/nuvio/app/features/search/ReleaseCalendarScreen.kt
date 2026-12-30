package com.nuvio.app.features.search

import com.nuvio.app.isDesktop
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.anilist.displayTitle
import com.nuvio.app.core.format.formatReleaseDateWithoutYear
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.anilist.AniListListRepository
import com.nuvio.app.features.anilist.AniListListStatus
import com.nuvio.app.features.anilist.AniListListsSnapshot
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.schedule.DayStrip
import com.nuvio.app.features.schedule.ScheduleTime
import com.nuvio.app.features.schedule.StripDay
import com.nuvio.app.features.schedule.TimelineCover
import com.nuvio.app.features.schedule.TimelineHeading
import com.nuvio.app.features.schedule.TimelineNow
import com.nuvio.app.features.schedule.TimelinePage
import com.nuvio.app.features.schedule.TimelineRow
import com.nuvio.app.features.schedule.localClockLabel
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class CalendarTrackedTitle(val name: String, val aniListId: Int?, val malId: Int?)

internal fun calendarTrackedTitle(id: String, title: String): CalendarTrackedTitle? {
    val aniListId = parseAniListMediaId(id)
    val malId = id.takeIf { it.startsWith("mal:") }?.removePrefix("mal:")?.substringBefore(':')?.toIntOrNull()
    return if (aniListId != null || malId != null) CalendarTrackedTitle(title, aniListId, malId) else null
}

/** The shows "My shows" stands for: being watched or planned, saved, or started and not finished. */
internal fun calendarTrackedTitles(
    aniList: AniListListsSnapshot,
    library: LibraryUiState,
    progress: List<WatchProgressEntry>,
    watchedKeys: Set<String>,
    fullyWatched: Set<String>,
): List<CalendarTrackedTitle> = buildList {
    val activeStatuses = setOf(AniListListStatus.CURRENT, AniListListStatus.PLANNING, AniListListStatus.REPEATING)
    for (entry in aniList.anime) {
        val media = entry.media ?: continue
        if (entry.status in activeStatuses) add(CalendarTrackedTitle(media.displayTitle().orEmpty(), media.id, media.idMal))
    }
    val activeAniListIds = mapNotNull { it.aniListId }.toSet()
    val listedAniListIds = aniList.anime.mapNotNull { it.media?.id }.toSet()
    for (item in library.items) {
        if (item.type !in setOf("series", "movie")) continue
        val trackedTitle = calendarTrackedTitle(item.id, item.name) ?: continue
        if (trackedTitle.aniListId in listedAniListIds && trackedTitle.aniListId !in activeAniListIds) continue
        if (library.sourceMode == LibrarySourceMode.ANILIST) continue
        if (WatchingState.isPosterWatched(watchedKeys, MetaPreview(item.id, item.type, item.name), fullyWatched)) continue
        add(trackedTitle)
    }
    for (entry in progress) {
        if (entry.isCompleted || entry.parentMetaType !in setOf("series", "movie")) continue
        val title = calendarTrackedTitle(entry.parentMetaId, entry.title) ?: continue
        if (title.aniListId in listedAniListIds && title.aniListId !in activeAniListIds) continue
        add(title)
    }
}.distinct()

internal fun CalendarRelease.matchesTrackedTitle(title: CalendarTrackedTitle, match: CalendarMatch? = null): Boolean =
    (title.aniListId != null && title.aniListId == (aniListId ?: match?.aniListId)) ||
        (title.malId != null && title.malId == (malId ?: match?.malId))

internal fun calendarMatchCandidates(releases: List<CalendarRelease>, names: Set<String>): List<String> =
    releases.asSequence()
        .filterNot { it.route.startsWith("anilist:") }
        .filter { it.aniListId == null || it.malId == null }
        .filter { release -> (release.names + release.title).any { calendarTitleKey(it) in names } }
        .map { it.route }.distinct().take(24).toList()

@Composable
internal fun ReleaseCalendarScreen(
    onBack: () -> Unit,
    onOpenRelease: (MetaPreview, Int?) -> Unit,
    modifier: Modifier = Modifier,
    topChromePadding: Dp? = null,
) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    val zone = remember { TimeZone.currentSystemDefault() }
    var offset by rememberSaveable { mutableStateOf(0) }
    var track by rememberSaveable { mutableStateOf("all") }
    var mineOnly by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(EpisodeReleaseDatePlatform.nowEpochMs()) }
    LaunchedEffect(Unit) {
        LibraryRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        EpisodeReleaseNotificationsRepository.ensureLoaded()
        while (true) {
            now = EpisodeReleaseDatePlatform.nowEpochMs()
            delay(30_000)
        }
    }
    val weekStart = calendarWeekStart(calendarLocalDate(now, zone)) + DatePeriod(days = offset * 7)
    var schedule by remember(weekStart) { mutableStateOf<ReleaseWeek?>(null) }
    var failed by remember(weekStart) { mutableStateOf(false) }
    LaunchedEffect(weekStart, refresh) {
        failed = false
        schedule = runCatchingUnlessCancelled { ReleaseCalendarRepository.week(weekStart, zone, refresh > 0) }.getOrNull()
        failed = schedule == null
    }

    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val aniList by AniListListRepository.uiState.collectAsStateWithLifecycle()
    val watchProgress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val watched by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val notificationState by EpisodeReleaseNotificationsRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatched by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val tracked = remember(library, aniList.snapshot, watchProgress.entries, watched.watchedKeys, fullyWatched) {
        calendarTrackedTitles(aniList.snapshot, library, watchProgress.entries, watched.watchedKeys, fullyWatched)
    }
    val releases = schedule?.releases.orEmpty()
    var matches by remember(weekStart) { mutableStateOf<Map<String, CalendarMatch>>(emptyMap()) }
    val candidates = remember(releases, tracked) {
        calendarMatchCandidates(releases, tracked.map { calendarTitleKey(it.name) }.filter(String::isNotEmpty).toSet())
    }
    var findingMatches by remember { mutableStateOf(false) }
    LaunchedEffect(mineOnly, candidates) {
        if (mineOnly && candidates.isNotEmpty()) {
            findingMatches = true
            try {
                withTimeoutOrNull(12_000) { ReleaseCalendarRepository.resolve(candidates) }?.let { matches += it }
            } finally {
                findingMatches = false
            }
        }
    }

    val visible = remember(releases, track, mineOnly, tracked, matches) {
        releases.filter { release ->
            (track == "all" || schedule?.fromAnimeSchedule == false || release.airType == track) &&
                (!mineOnly || tracked.any { release.matchesTrackedTitle(it, matches[release.route]) })
        }.sortedBy { it.plannedAtMs ?: it.airAtMs ?: Long.MAX_VALUE }
    }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var openingRoute by remember { mutableStateOf<String?>(null) }
    var unableToOpen by remember { mutableStateOf(false) }

    CalendarPage(
        state = CalendarPageState(
            weekStart = weekStart,
            weekOffset = offset,
            now = now,
            zone = zone,
            releases = visible,
            fromAnimeSchedule = schedule?.fromAnimeSchedule,
            loading = !failed && (schedule == null || (findingMatches && visible.isEmpty())),
            failed = failed,
            unableToOpen = unableToOpen,
            openingRoute = openingRoute,
            track = track,
            mineOnly = mineOnly,
        ),
        onBack = onBack,
        topPadding = topChromePadding,
        onWeekOffset = { offset = it },
        onTrack = { track = it },
        onMineOnly = { mineOnly = it },
        onRetry = { refresh++ },
        onCredit = { runCatching { uri.openUri("https://animeschedule.net/") } },
        reminderFor = { release ->
            release.preview(matches[release.route])
                ?.takeIf { it.type == "series" && (release.airAtMs ?: 0L) > now }
                ?.let { title ->
                    val subscribed = remember(title.type, title.id, notificationState.subscribedShowKeys) {
                        EpisodeReleaseNotificationsRepository.isSubscribed(title.type, title.id)
                    }
                    CalendarReminder(subscribed) {
                        EpisodeReleaseNotificationsRepository.setSubscribed(
                            contentType = title.type,
                            contentId = title.id,
                            subscribed = !subscribed,
                            title = title.name,
                            posterUrl = title.poster,
                        )
                    }
                }
        },
        onRelease = open@{ release ->
            if (openingRoute != null) return@open
            unableToOpen = false
            scope.launch {
                openingRoute = release.route
                try {
                    val match = matches[release.route] ?: if (release.aniListId == null && release.malId == null) {
                        withTimeoutOrNull(8_000) { ReleaseCalendarRepository.resolve(listOf(release.route)) }?.get(release.route)
                    } else null
                    val preview = release.preview(match)
                    if (preview != null) {
                        onOpenRelease(preview, release.firstEpisode ?: release.episode)
                    } else {
                        unableToOpen = runCatching { uri.openUri("https://animeschedule.net/anime/${release.route}") }.isFailure
                    }
                } finally {
                    openingRoute = null
                }
            }
        },
        modifier = modifier,
    )
}

internal data class CalendarPageState(
    val weekStart: LocalDate,
    val weekOffset: Int,
    val now: Long,
    val zone: TimeZone,
    /** What the filters let through, in the order it was planned to air. */
    val releases: List<CalendarRelease>,
    /** Null until the week has loaded. */
    val fromAnimeSchedule: Boolean?,
    val loading: Boolean,
    val failed: Boolean,
    val unableToOpen: Boolean,
    val openingRoute: String?,
    val track: String,
    val mineOnly: Boolean,
)

internal class CalendarReminder(val subscribed: Boolean, val onToggle: () -> Unit)

/** One row of the week, with the date it stands under; null while its time is to be announced. */
internal sealed interface CalendarRow {
    val date: LocalDate?

    data class Heading(override val date: LocalDate?) : CalendarRow
    data class Release(override val date: LocalDate?, val release: CalendarRelease) : CalendarRow
    data class Now(override val date: LocalDate) : CalendarRow
}

private val CalendarRelease.shownAtMs: Long? get() = plannedAtMs ?: airAtMs

internal fun calendarRows(releases: List<CalendarRelease>, now: Long, zone: TimeZone): List<CalendarRow> = buildList {
    val today = calendarLocalDate(now, zone)
    for ((date, day) in releases.groupBy { release -> release.shownAtMs?.let { calendarLocalDate(it, zone) } }) {
        add(CalendarRow.Heading(date))
        val rows: MutableList<CalendarRow> = day.mapTo(mutableListOf()) { CalendarRow.Release(date, it) }
        if (date == today) rows.add(day.count { (it.shownAtMs ?: 0L) <= now }, CalendarRow.Now(date))
        addAll(rows)
    }
}

/** The cover of the first release on [day] or after it, else of the week's first one. */
internal fun calendarArtwork(releases: List<CalendarRelease>, day: LocalDate?, zone: TimeZone): String? {
    val pictured = releases.filter { it.poster != null }
    return (pictured.firstOrNull { release ->
        day != null && release.shownAtMs?.let { calendarLocalDate(it, zone) >= day } == true
    } ?: pictured.firstOrNull())?.poster
}

/** The credit stands before the rows. */
private const val ROWS_BEFORE_WEEK = 1

@Composable
internal fun CalendarPage(
    state: CalendarPageState,
    onBack: () -> Unit,
    onWeekOffset: (Int) -> Unit,
    onTrack: (String) -> Unit,
    onMineOnly: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onCredit: () -> Unit,
    reminderFor: @Composable (CalendarRelease) -> CalendarReminder?,
    onRelease: (CalendarRelease) -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    val now = state.now
    val zone = state.zone
    val minute = now / 60_000
    val rows = remember(state.releases, minute, zone) { calendarRows(state.releases, now, zone) }
    val today = calendarLocalDate(now, zone)
    val week = remember(state.weekStart) { List(7) { state.weekStart + DatePeriod(days = it) } }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var tappedDay by remember(state.weekStart) { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) tappedDay = null }
    }
    // The day opened last. Scrolling through the week leaves the artwork alone.
    var artworkDay by remember(state.weekStart) { mutableStateOf(today.takeIf { it in week }) }
    val dayInView by remember(rows, week) {
        derivedStateOf {
            val first = (listState.firstVisibleItemIndex - ROWS_BEFORE_WEEK).coerceAtLeast(0)
            rows.getOrNull(first)?.date ?: if (rows.isEmpty()) today.takeIf { it in week } ?: week.first() else week.last()
        }
    }
    // Opens at the present moment, and again when another week or filter brings up other rows.
    var positionedFor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.weekStart, state.track, state.mineOnly, rows.isEmpty()) {
        val position = "${state.weekStart}|${state.track}|${state.mineOnly}"
        if (rows.isEmpty() || positionedFor == position) return@LaunchedEffect
        positionedFor = position
        val nowRow = rows.indexOfFirst { it is CalendarRow.Now }
        val heading = rows.indexOfFirst { it is CalendarRow.Heading && (it.date ?: today) >= today }
        listState.scrollToItem(
            if (state.weekStart > today || today !in week || heading < 0) 0
            else maxOf(heading, nowRow - 2) + ROWS_BEFORE_WEEK,
        )
    }

    TimelinePage(
        listState = listState,
        artwork = remember(state.releases, artworkDay, zone) { calendarArtwork(state.releases, artworkDay, zone) },
        modifier = modifier,
        header = {
            // The app's search button floats over the end of this row.
            OpenPageHeader(
                title = stringResource(Res.string.calendar_title), onBack = onBack, alwaysShowBack = true,
                endPadding = if (isDesktop) OpenPagePadding else 76.dp, topPadding = topPadding,
            )
        },
        controls = {
            WeekPill(state.weekStart, state.weekOffset, onWeekOffset)
            Row(
                Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = OpenPagePadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterPill(
                    stringResource(Res.string.calendar_my_shows), state.mineOnly,
                    Modifier.toggleable(state.mineOnly, role = Role.Checkbox, onValueChange = onMineOnly),
                )
                if (state.fromAnimeSchedule == true) {
                    Box(Modifier.padding(horizontal = 2.dp).size(1.dp, 20.dp).background(colors.textPrimary.copy(alpha = 0.3f)))
                    for ((id, label) in CALENDAR_TRACKS) {
                        FilterPill(
                            stringResource(label), state.track == id,
                            Modifier.selectable(state.track == id, role = Role.Tab) { onTrack(id) },
                        )
                    }
                }
            }
            val todayLabel = stringResource(Res.string.cw_airs_today_short)
            val stripDays = week.map { date ->
                val releases = rows.count { it is CalendarRow.Release && it.date == date }
                val weekday = if (date == today) todayLabel else ScheduleTime.weekdayShortLabel(date.atStartOfDayIn(zone).epochSeconds)
                StripDay(
                    weekday = weekday,
                    number = date.dayOfMonth.toString(),
                    releases = releases,
                    description = stringResource(
                        Res.string.schedule_day_description, weekday, date.dayOfMonth.toString(),
                        stringResource(Res.string.schedule_releases_count, releases),
                    ),
                )
            }
            DayStrip(
                days = stripDays,
                selectedIndex = week.indexOf(tappedDay ?: dayInView),
                onSelected = { index ->
                    tappedDay = week[index]
                    artworkDay = week[index]
                    val row = rows.indexOfFirst { it is CalendarRow.Heading && (it.date == null || it.date >= week[index]) }
                    if (row >= 0) scope.launch { listState.animateScrollToItem(row + ROWS_BEFORE_WEEK) }
                },
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
            )
            if (state.unableToOpen) {
                Text(
                    stringResource(Res.string.calendar_open_failed),
                    Modifier.padding(horizontal = OpenPagePadding, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary,
                )
            }
        },
    ) {
        item(key = "credit") {
            when (state.fromAnimeSchedule) {
                true -> Text(
                    stringResource(Res.string.calendar_animeschedule_credit),
                    Modifier.padding(horizontal = 12.dp).clip(CircleShape).clickable(onClick = onCredit).padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor,
                )
                false -> Text(
                    stringResource(Res.string.calendar_anilist_broadcasts),
                    Modifier.padding(horizontal = OpenPagePadding, vertical = 6.dp),
                    style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor,
                )
                null -> Spacer(Modifier.height(1.dp))
            }
        }
        if (state.failed || state.loading || rows.isEmpty()) {
            item(key = "message") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.loading) NuvioLoadingIndicator() else Text(
                        stringResource(
                            when {
                                state.failed -> Res.string.calendar_load_failed
                                state.mineOnly -> Res.string.calendar_my_shows_empty
                                else -> Res.string.calendar_empty
                            },
                        ),
                        style = MaterialTheme.typography.bodyLarge, color = openPageDetailColor, textAlign = TextAlign.Center,
                    )
                    if (state.failed) OpenPagePill(stringResource(Res.string.action_retry), onRetry)
                }
            }
            return@TimelinePage
        }
        itemsIndexed(
            rows,
            key = { index, row ->
                when (row) {
                    is CalendarRow.Heading -> "day|${row.date}"
                    is CalendarRow.Now -> "now"
                    is CalendarRow.Release -> row.release.run { "$route|$episode|$airType|$airAtMs" }
                }
            },
        ) { _, row ->
            when (row) {
                is CalendarRow.Heading -> TimelineHeading(
                    row.date?.let { date ->
                        "${ScheduleTime.weekdayShortLabel(date.atStartOfDayIn(zone).epochSeconds)}, ${formatReleaseDateWithoutYear(date.toString())}"
                    } ?: stringResource(Res.string.calendar_time_tba),
                )
                is CalendarRow.Now -> TimelineNow(localClockLabel(now, zone))
                is CalendarRow.Release -> CalendarReleaseRow(
                    release = row.release,
                    zone = zone,
                    now = now,
                    isOpening = state.openingRoute == row.release.route,
                    reminder = reminderFor(row.release),
                    onClick = { onRelease(row.release) },
                )
            }
        }
    }
}

@Composable
private fun WeekPill(weekStart: LocalDate, offset: Int, onOffset: (Int) -> Unit) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val weekEnd = weekStart + DatePeriod(days = 6)
    Row(
        Modifier.padding(horizontal = OpenPagePadding).fillMaxWidth().height(44.dp).clip(CircleShape).background(openPageFrosted),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onOffset(offset - 1) }, enabled = offset > -8) {
            Icon(
                Icons.Rounded.KeyboardArrowLeft, stringResource(Res.string.calendar_previous_week),
                tint = ink.copy(alpha = if (offset > -8) 1f else 0.3f),
            )
        }
        Text(
            stringResource(
                Res.string.calendar_week_range,
                formatReleaseDateWithoutYear(weekStart.toString()),
                if (weekEnd.month == weekStart.month) weekEnd.dayOfMonth.toString() else formatReleaseDateWithoutYear(weekEnd.toString()),
            ),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, color = ink,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = { onOffset(offset + 1) }, enabled = offset < 8) {
            Icon(
                Icons.Rounded.KeyboardArrowRight, stringResource(Res.string.calendar_next_week),
                tint = ink.copy(alpha = if (offset < 8) 1f else 0.3f),
            )
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, action: Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Box(
        Modifier.clip(CircleShape).background(if (selected) colors.textPrimary else openPageFrosted).then(action)
            .heightIn(min = 36.dp).padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.background else colors.textPrimary, maxLines = 1,
        )
    }
}

private val CALENDAR_TRACKS = listOf(
    "all" to Res.string.calendar_all,
    "sub" to Res.string.calendar_sub,
    "dub" to Res.string.calendar_dub,
    "raw" to Res.string.calendar_broadcast,
)

@Composable
internal fun calendarTrackLabel(airType: String): String =
    stringResource(CALENDAR_TRACKS.firstOrNull { it.first == airType }?.second ?: Res.string.calendar_broadcast)

@Composable
private fun CalendarReleaseRow(
    release: CalendarRelease,
    zone: TimeZone,
    now: Long,
    isOpening: Boolean,
    reminder: CalendarReminder?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val airAt = release.airAtMs
    val aired = !release.delayed && airAt != null && airAt <= now
    val episodeLabel = when {
        release.episode == null -> null
        release.firstEpisode != null && release.firstEpisode < release.episode ->
            stringResource(Res.string.calendar_episode_range, release.firstEpisode, release.episode)
        else -> stringResource(Res.string.schedule_episode, release.episode)
    }
    val delay = when {
        !release.delayed -> null
        airAt != null -> stringResource(
            Res.string.calendar_rescheduled,
            formatReleaseDateWithoutYear(calendarLocalDate(airAt, zone).toString()),
            localClockLabel(airAt, zone),
        )
        else -> stringResource(Res.string.calendar_delayed)
    }
    val status = listOfNotNull(
        episodeLabel,
        calendarTrackLabel(release.airType).lowercase(),
        if (aired) stringResource(Res.string.schedule_aired) else null,
    ).joinToString(", ")
    TimelineRow(
        time = release.shownAtMs?.let { localClockLabel(it, zone) },
        modifier = Modifier.clickable(onClick = onClick),
        past = aired,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(end = OpenPagePadding - 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val fade = Modifier.alpha(if (aired) 0.75f else 1f)
            Box(fade) { TimelineCover(release.poster) }
            Column(Modifier.weight(1f).then(fade), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    release.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(status, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                if (delay != null) Text(delay, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            }
            if (isOpening) NuvioLoadingIndicator(size = 20.dp)
            if (reminder != null) {
                IconButton(onClick = reminder.onToggle) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape)
                            .background(if (reminder.subscribed) colors.textPrimary else openPageFrosted),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (reminder.subscribed) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone,
                            stringResource(
                                if (reminder.subscribed) Res.string.calendar_remove_release_reminder
                                else Res.string.details_notify_new_episodes,
                            ),
                            Modifier.size(20.dp),
                            tint = if (reminder.subscribed) colors.background else colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

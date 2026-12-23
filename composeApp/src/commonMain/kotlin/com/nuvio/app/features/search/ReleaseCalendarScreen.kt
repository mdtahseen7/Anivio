package com.nuvio.app.features.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.anilist.displayTitle
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.format.formatReleaseDateWithoutYear
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.anilist.AniListListRepository
import com.nuvio.app.features.anilist.AniListListStatus
import com.nuvio.app.features.anilist.AniListListsSnapshot
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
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
    val days = remember(visible, zone) {
        visible.groupBy { release -> (release.plannedAtMs ?: release.airAtMs)?.let { calendarLocalDate(it, zone) } }
    }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val tokens = MaterialTheme.nuvio
    val filterColors = FilterChipDefaults.filterChipColors(
        labelColor = tokens.colors.textPrimary,
        selectedContainerColor = tokens.colors.focusBackground,
        selectedLabelColor = tokens.colors.textPrimary,
    )
    val actionColors = ButtonDefaults.textButtonColors(contentColor = tokens.colors.textPrimary)
    var openingRoute by remember { mutableStateOf<String?>(null) }
    var unableToOpen by remember { mutableStateOf(false) }

    NuvioScreen(modifier = modifier) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompositionLocalProvider(LocalUseNativeNavigation provides false) {
                    NuvioBackButton(onClick = onBack)
                }
                Text(
                    stringResource(Res.string.calendar_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.colors.textPrimary,
                )
            }
        }
        item {
            Surface(
                shape = tokens.shapes.card,
                color = tokens.colors.surfaceCard,
                contentColor = tokens.colors.textPrimary,
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { offset-- }, enabled = offset > -8) {
                            Icon(Icons.Rounded.KeyboardArrowLeft, stringResource(Res.string.calendar_previous_week))
                        }
                        Text(
                            stringResource(
                                Res.string.calendar_week_range,
                                formatReleaseDateWithoutYear(weekStart.toString()),
                                formatReleaseDateWithoutYear((weekStart + DatePeriod(days = 6)).toString()),
                            ),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        IconButton(onClick = { offset++ }, enabled = offset < 8) {
                            Icon(Icons.Rounded.KeyboardArrowRight, stringResource(Res.string.calendar_next_week))
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mineOnly,
                            onClick = { mineOnly = !mineOnly },
                            label = { Text(stringResource(Res.string.calendar_my_shows)) },
                            colors = filterColors,
                        )
                        if (schedule?.fromAnimeSchedule == true) {
                            for ((id, label) in CALENDAR_TRACKS) {
                                FilterChip(
                                    selected = track == id,
                                    onClick = { track = id },
                                    label = { Text(stringResource(label)) },
                                    colors = filterColors,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (failed) {
            item {
                Text(stringResource(Res.string.calendar_load_failed), color = tokens.colors.textPrimary)
                TextButton(onClick = { refresh++ }, colors = actionColors) {
                    Text(stringResource(Res.string.action_retry))
                }
            }
        } else if (schedule == null || (findingMatches && visible.isEmpty())) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { NuvioLoadingIndicator() } }
        } else if (visible.isEmpty()) {
            item {
                Text(
                    stringResource(if (mineOnly) Res.string.calendar_my_shows_empty else Res.string.calendar_empty),
                    color = tokens.colors.textSecondary,
                )
            }
        }
        if (unableToOpen) item {
            Text(stringResource(Res.string.calendar_open_failed), color = tokens.colors.textPrimary)
        }
        if (schedule != null) item {
            if (schedule?.fromAnimeSchedule == true) {
                TextButton(
                    onClick = { runCatching { uri.openUri("https://animeschedule.net/") } },
                    colors = actionColors,
                ) {
                    Text(stringResource(Res.string.calendar_animeschedule_credit))
                }
            } else {
                Text(
                    stringResource(Res.string.calendar_anilist_broadcasts),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                )
            }
        }
        for ((date, day) in days) {
            item {
                Text(
                    if (date == null) stringResource(Res.string.calendar_time_tba) else formatReleaseDateForDisplay(date.toString()),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                )
            }
            items(day, key = { "${it.route}|${it.episode}|${it.airType}|${it.airAtMs}" }) { release ->
                val preview = release.preview(matches[release.route])
                val subscribed = remember(preview?.type, preview?.id, notificationState.subscribedShowKeys) {
                    preview?.let { EpisodeReleaseNotificationsRepository.isSubscribed(it.type, it.id) } == true
                }
                CalendarReleaseRow(
                    release = release,
                    zone = zone,
                    now = now,
                    isOpening = openingRoute == release.route,
                    subscribed = subscribed,
                    onReminderClick = preview?.takeIf { it.type == "series" && (release.airAtMs ?: 0L) > now }?.let { title ->
                        {
                            EpisodeReleaseNotificationsRepository.setSubscribed(
                                contentType = title.type,
                                contentId = title.id,
                                subscribed = !subscribed,
                                title = title.name,
                                posterUrl = title.poster,
                            )
                        }
                    },
                ) {
                    if (openingRoute != null) return@CalendarReleaseRow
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
                }
            }
        }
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

internal fun calendarLocalTime(epochMs: Long, zone: TimeZone): String {
    val time = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).time
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

@Composable
private fun CalendarReleaseRow(
    release: CalendarRelease,
    zone: TimeZone,
    now: Long,
    isOpening: Boolean,
    subscribed: Boolean,
    onReminderClick: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val episodeLabel = when {
        release.episode == null -> null
        release.firstEpisode != null && release.firstEpisode < release.episode ->
            stringResource(Res.string.calendar_episode_range, release.firstEpisode, release.episode)
        else -> stringResource(Res.string.compose_player_episode_code_episode_only, release.episode)
    }
    val airAt = release.airAtMs
    val time = when {
        release.delayed && airAt != null -> stringResource(
            Res.string.calendar_rescheduled,
            formatReleaseDateWithoutYear(calendarLocalDate(airAt, zone).toString()),
            calendarLocalTime(airAt, zone),
        )
        release.delayed -> stringResource(Res.string.calendar_delayed)
        airAt == null -> stringResource(Res.string.calendar_time_tba)
        else -> calendarLocalTime(airAt, zone)
    }
    val meta = listOfNotNull(episodeLabel, calendarTrackLabel(release.airType), time).joinToString(" · ")
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = tokens.shapes.compactCard,
        color = tokens.colors.surfaceCard,
        contentColor = tokens.colors.textPrimary,
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AsyncImage(release.poster, null, Modifier.size(44.dp, 62.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(release.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(meta, color = tokens.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                if (!release.delayed && airAt != null && airAt <= now) {
                    Text(stringResource(Res.string.calendar_aired), color = tokens.colors.success, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (isOpening) NuvioLoadingIndicator(size = 20.dp)
            if (onReminderClick != null) {
                IconButton(onClick = onReminderClick) {
                    Icon(
                        imageVector = if (subscribed) Icons.Rounded.NotificationsOff else Icons.Rounded.Notifications,
                        contentDescription = stringResource(
                            if (subscribed) Res.string.calendar_remove_release_reminder else Res.string.details_notify_new_episodes,
                        ),
                        tint = tokens.colors.textPrimary,
                    )
                }
            }
        }
    }
}

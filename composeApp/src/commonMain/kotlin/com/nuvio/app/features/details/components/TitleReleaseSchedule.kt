package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.formatReleaseDateWithoutYear
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.ReleaseCalendarRepository
import com.nuvio.app.features.search.calendarLocalDate
import com.nuvio.app.features.search.calendarLocalTime
import com.nuvio.app.features.search.calendarMatchCandidates
import com.nuvio.app.features.search.calendarTitleKey
import com.nuvio.app.features.search.calendarTrackLabel
import com.nuvio.app.features.search.calendarTrackedTitle
import com.nuvio.app.features.search.calendarWeekStart
import com.nuvio.app.features.search.matchesTrackedTitle
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TitleReleaseSchedule(meta: MetaDetails) {
    if (meta.type != "series" && meta.type != "movie") return
    val tracked = remember(meta.id, meta.name) { calendarTrackedTitle(meta.id, meta.name) } ?: return
    val zone = remember { TimeZone.currentSystemDefault() }
    val now = EpisodeReleaseDatePlatform.nowEpochMs()
    val nextBroadcast = meta.videos.asSequence().mapNotNull { it.airingAtEpochMs }
        .filter { it > now }.minOrNull()
    var expanded by remember(meta.id) { mutableStateOf(false) }
    var upcoming by remember(meta.id) { mutableStateOf<List<CalendarRelease>?>(null) }
    var failed by remember(meta.id) { mutableStateOf(false) }
    LaunchedEffect(meta.id, expanded) {
        if (!expanded || upcoming != null) return@LaunchedEffect
        failed = false
        upcoming = withTimeoutOrNull(22_000L) {
            runCatchingUnlessCancelled {
                val week = calendarWeekStart(calendarLocalDate(now, zone))
                val first = ReleaseCalendarRepository.week(week, zone)
                val next = runCatchingUnlessCancelled {
                    ReleaseCalendarRepository.week(week + DatePeriod(days = 7), zone)
                }.getOrNull()
                val releases = first.releases + next?.releases.orEmpty()
                val candidates = calendarMatchCandidates(releases, setOf(calendarTitleKey(meta.name)))
                val matches = ReleaseCalendarRepository.resolve(candidates)
                releases.filter { release ->
                    (release.delayed || (release.airAtMs ?: 0) >= now) &&
                        release.matchesTrackedTitle(tracked, matches[release.route])
                }.sortedBy { it.airAtMs ?: Long.MAX_VALUE }
                    .distinctBy { it.airType }
            }.getOrNull()
        }
        failed = upcoming == null
    }
    val uri = LocalUriHandler.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) Res.string.calendar_hide_times else Res.string.calendar_show_times))
            }
            if (!expanded && nextBroadcast != null) {
                Text(
                    stringResource(
                        Res.string.calendar_next_broadcast,
                        formatReleaseDateWithoutYear(calendarLocalDate(nextBroadcast, zone).toString()),
                        calendarLocalTime(nextBroadcast, zone),
                    ),
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (expanded) {
                val rows = upcoming
                when {
                    failed -> Text(stringResource(Res.string.calendar_load_failed))
                    rows == null -> NuvioLoadingIndicator(size = 24.dp)
                    rows.isEmpty() -> Text(stringResource(Res.string.calendar_title_empty))
                    else -> for (release in rows) {
                        val time = release.airAtMs?.let {
                            stringResource(
                                if (release.delayed) Res.string.calendar_rescheduled else Res.string.calendar_date_time,
                                formatReleaseDateWithoutYear(calendarLocalDate(it, zone).toString()),
                                calendarLocalTime(it, zone),
                            )
                        } ?: stringResource(if (release.delayed) Res.string.calendar_delayed else Res.string.calendar_time_tba)
                        val episode = release.episode?.let { stringResource(Res.string.compose_player_episode_code_episode_only, it) }
                        Text(listOfNotNull(episode, calendarTrackLabel(release.airType), time).joinToString(" · "))
                    }
                }
                if (rows?.any { !it.route.startsWith("anilist:") } == true) {
                    TextButton(onClick = { runCatching { uri.openUri("https://animeschedule.net/") } }) {
                        Text(stringResource(Res.string.calendar_animeschedule_credit))
                    }
                }
            }
        }
    }
}

package com.nuvio.app.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.anilist.AniListBackgroundWork
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anilist.AniListListRepository
import com.nuvio.app.features.anilist.AniListListStatus
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.ReleaseCalendarRepository
import com.nuvio.app.features.search.calendarLocalDate
import com.nuvio.app.features.search.calendarWeekStart
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

@Composable
internal fun rememberHomeLibraryPremieres(profileId: Int): List<MetaPreview> {
    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val lists by AniListListRepository.uiState.collectAsStateWithLifecycle()
    val watched by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val progress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val savedIds = remember(library.items, lists.snapshot.anime, watched.items, progress.entries) {
        val started = buildSet {
            watched.items.mapNotNullTo(this) { parseAniListMediaId(it.id) }
            progress.entries.filter { it.isCompleted || it.lastPositionMs > 0L }.mapNotNullTo(this) {
                parseAniListMediaId(it.parentMetaId)
            }
            lists.snapshot.anime.filter { it.status != AniListListStatus.PLANNING || (it.progress ?: 0) > 0 }
                .mapNotNullTo(this) { it.media?.id }
        }
        buildSet {
            library.items.filter { it.type == "series" }.mapNotNullTo(this) { parseAniListMediaId(it.id) }
            lists.snapshot.anime.filter { it.status == AniListListStatus.PLANNING }.mapNotNullTo(this) { it.media?.id }
        } - started
    }

    val now = remember(profileId) { EpisodeReleaseDatePlatform.nowEpochMs() }
    val zone = remember { TimeZone.currentSystemDefault() }
    val week = calendarWeekStart(calendarLocalDate(now, zone))
    var releases by remember(week, profileId) { mutableStateOf<List<CalendarRelease>>(emptyList()) }
    LaunchedEffect(week, profileId, savedIds.isNotEmpty()) {
        if (savedIds.isEmpty()) return@LaunchedEffect
        delay(5_000L)
        releases = withContext(AniListBackgroundWork) {
            runCatchingUnlessCancelled { ReleaseCalendarRepository.week(week, zone).releases }.getOrNull().orEmpty()
        }
    }

    return remember(releases, savedIds) {
        releases.asSequence()
            .filter { it.type == "series" && !it.delayed && (it.firstEpisode ?: it.episode) == 1 }
            .filter { it.aniListId in savedIds && it.airAtMs != null }
            .sortedBy { it.airAtMs }
            .distinctBy { it.aniListId }
            .mapNotNull { release ->
                release.preview()?.copy(
                    releaseInfo = release.airAtMs?.let { calendarLocalDate(it, zone).toString() },
                )
            }
            .toList()
    }
}

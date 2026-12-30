package com.nuvio.app.features.profile

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anilist.AniListStatisticsRepository
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ProfileStatsUiState(
    val stats: ProfileStats = ProfileStats.EMPTY,
    val isReady: Boolean = false,
    val aniListConnected: Boolean = false,
)

/**
 * Single source of truth for the Profile screen. It observes local watch history and AniList
 * statistics, and recomputes [ProfileStats] on every change via the pure [ProfileStatsEngine].
 */
object ProfileStatsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(ProfileStatsUiState())
    val uiState: StateFlow<ProfileStatsUiState> = _uiState.asStateFlow()

    private var started = false
    /** Keeps history and profile-switch emissions from overtaking each other. */
    private val recomputeMutex = Mutex()

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(
                WatchedRepository.uiState,
                AniListStatisticsRepository.uiState,
                WatchedRepository.fullyWatchedSeriesKeys,
            ) { watched, aniListStats, completedSeriesKeys ->
                Triple(watched, aniListStats, completedSeriesKeys)
            }.collect { (watched, aniListStats, completedSeriesKeys) ->
                if (!watched.isLoaded) return@collect
                recompute(
                    watchedItems = watched.items,
                    aniList = ProfileAniListInput.from(aniListStats.statistics),
                    aniListConnected = aniListStats.statistics != null,
                    completedSeriesKeys = completedSeriesKeys,
                )
            }
        }
    }

    /** Recompute for the new profile when the active one changes. */
    fun onProfileChanged() {
        scope.launch {
            if (!WatchedRepository.uiState.value.isLoaded) return@launch
            recompute(
                watchedItems = WatchedRepository.uiState.value.items,
                aniList = ProfileAniListInput.from(AniListStatisticsRepository.uiState.value.statistics),
                aniListConnected = AniListStatisticsRepository.uiState.value.statistics != null,
                completedSeriesKeys = WatchedRepository.fullyWatchedSeriesKeys.value,
            )
        }
    }

    private suspend fun recompute(
        watchedItems: List<com.nuvio.app.features.watched.WatchedItem>,
        aniList: ProfileAniListInput,
        aniListConnected: Boolean,
        completedSeriesKeys: Set<String>,
    ) {
        recomputeMutex.withLock {
            val now = EpisodeReleaseDatePlatform.nowEpochMs()
            val stats = withContext(Dispatchers.Default) {
                val events = ProfileStatsEngine.eventsFrom(watchedItems)
                ProfileStatsEngine.compute(
                    events = events,
                    aniList = aniList,
                    nowEpochMs = now,
                    completedSeriesKeys = completedSeriesKeys,
                )
            }

            _uiState.value = ProfileStatsUiState(
                stats = stats,
                isReady = true,
                aniListConnected = aniListConnected,
            )
        }
    }
}

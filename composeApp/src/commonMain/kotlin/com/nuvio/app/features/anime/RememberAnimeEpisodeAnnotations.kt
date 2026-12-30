package com.nuvio.app.features.anime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.features.player.PlayerSettingsRepository

@Composable
internal fun rememberAnimeEpisodeAnnotations(ids: AnimeEpisodeIds?, episodeNumbers: List<Int>): AnimeEpisodeAnnotations {
    if (ids == null || episodeNumbers.isEmpty()) return AnimeEpisodeAnnotations()
    val settings by PlayerSettingsRepository.uiState.collectAsStateWithLifecycle()
    val network by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val allowNetwork = !settings.dataSaverEnabled && !network.isOfflineLike
    val pageRepresentatives = remember(episodeNumbers) {
        episodeNumbers.filter { it > 0 }
            .map { (fillerPageForEpisode(it) - 1) * JIKAN_EPISODES_PER_PAGE + 1 }
            .distinct()
    }
    return key(ids, pageRepresentatives, allowNetwork) {
        produceState(AnimeEpisodeAnnotations()) {
            value = AnimeEpisodeAnnotationsRepository.load(ids, pageRepresentatives, allowNetwork)
        }.value
    }
}

package com.nuvio.app.features.player

import com.nuvio.app.features.anime.AnimeSeason
import com.nuvio.app.features.anime.AnimeSeasons
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import kotlinx.coroutines.launch

/** The season looked at in the episodes panel, or null while that is the one being played. */
internal val PlayerScreenRuntime.browsedSeason: MetaDetails?
    get() = browsedSeasonId?.let(seasonMetas::get)

/** The title that the episodes in the panel belong to. */
internal val PlayerScreenRuntime.panelMetaId: String
    get() = browsedSeasonId ?: parentMetaId

/** The episodes that the panel shows. */
internal val PlayerScreenRuntime.panelVideos: List<MetaVideo>
    get() = if (browsedSeasonId == null) playerMetaVideos else browsedSeason?.videos.orEmpty()

internal suspend fun PlayerScreenRuntime.loadAnimeSeasons() {
    if (!isSeries || animeSeasons.any { it.id == parentMetaId }) return
    val meta = MetaDetailsRepository.peek(parentMetaType, parentMetaId)
        ?: runCatchingUnlessCancelled { MetaDetailsRepository.fetch(parentMetaType, parentMetaId) }.getOrNull()
        ?: return
    animeSeasons = AnimeSeasons.of(meta)
}

/** Shows [season] in the panel. Its episodes are only asked for now that it was chosen. */
internal fun PlayerScreenRuntime.browseSeason(season: AnimeSeason) {
    seasonLoadJob?.cancel()
    isLoadingSeason = false
    browsedSeasonId = season.id.takeIf { it != parentMetaId }
    if (browsedSeasonId == null || season.id in seasonMetas) return
    isLoadingSeason = true
    seasonLoadJob = scope.launch {
        AnimeSeasons.load(parentMetaType, season)?.let { seasonMetas[season.id] = it }
        isLoadingSeason = false
    }
}

/**
 * Makes the season of [episode] the one being played, when that is another one. From here on progress,
 * tracking, skip times and the next episode are that title's, so what is left of the episode before it
 * has to be saved first.
 */
internal fun PlayerScreenRuntime.enterSeasonOf(episode: MetaVideo) {
    if (playerMetaVideos.any { it.id == episode.id }) return
    val meta = seasonMetas.values.firstOrNull { season -> season.videos.any { it.id == episode.id } } ?: return
    playingSeason = meta
    playerMetaVideos = meta.videos
    playerAnimeEpisodeIds = meta.animeEpisodeIds
    browsedSeasonId = null
}

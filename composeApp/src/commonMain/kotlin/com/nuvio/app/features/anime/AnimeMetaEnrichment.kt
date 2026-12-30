package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.KitsuClient
import com.nuvio.app.core.anilist.KitsuEpisode
import com.nuvio.app.core.anilist.TvdbArtwork
import com.nuvio.app.core.anilist.TvdbClient
import com.nuvio.app.core.anilist.TvdbEpisode
import com.nuvio.app.core.anivio.AnivioMedia
import com.nuvio.app.core.anilist.kitsuId
import com.nuvio.app.core.anilist.mappedSeasonNumber
import com.nuvio.app.core.anilist.tmdbId
import com.nuvio.app.core.anilist.tmdbSeasonNumber
import com.nuvio.app.core.anilist.tvdbId
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.anilist.ANILIST_SEASON
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tmdb.TmdbEpisodeEnrichment
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Per-title metadata gathered from the sources that sit behind whichever provider is active.
 *
 * AniList and MAL both supply only a thin record — titles, a cover, an episode count. Everything
 * that makes a details screen look finished (per-episode stills, episode titles, overviews, air
 * dates, a 1920x1080 background, a clear logo) comes from ani.zip, Kitsu and TVDB, none of which
 * care which provider asked. Keeping the gathering here means a MAL-sourced title is as rich as an
 * AniList-sourced one instead of falling back to "Episode 3" with no artwork.
 */
data class AnimeEnrichment(
    val aniZip: AniZipResponse? = null,
    val kitsuEpisodes: Map<Int, KitsuEpisode> = emptyMap(),
    val tvdbEpisodes: Map<Int, TvdbEpisode> = emptyMap(),
    val tvdbArtwork: TvdbArtwork = TvdbArtwork(),
    /** TMDB's synopses for episodes no other source describes, by this entry's episode number. */
    val tmdbOverviews: Map<Int, String> = emptyMap(),
    val anivioMedia: AnivioMedia? = null,
    val mappedSeason: Int? = null,
    /**
     * Exact upcoming broadcast times by episode number, in epoch millis. Only AniList publishes
     * these; the MAL path leaves it empty and episode notifications fall back to the air date.
     */
    val airingScheduleByEpisode: Map<Int, Long> = emptyMap(),
    val nextAiringEpisodeNumber: Int? = null,
    /** What the provider says about how far the show has come out. Null leaves every episode to its date. */
    val releaseFacts: ShowReleaseFacts? = null,
)

/**
 * Fetches Kitsu episodes, TVDB episodes and TVDB series artwork concurrently for [aniZip].
 *
 * Every lookup is best-effort: they hang off ids that ani.zip may not carry, and a title with no
 * TVDB mapping should still render from whatever the provider gave us.
 */
suspend fun loadAnimeEnrichment(
    aniZip: AniZipResponse?,
    isMovie: Boolean,
    expectedEpisodeCount: Int?,
    anivioMedia: AnivioMedia? = null,
    nextAiringEpisodeNumber: Int? = null,
): AnimeEnrichment {
    if (aniZip == null) {
        return AnimeEnrichment(
            anivioMedia = anivioMedia,
            nextAiringEpisodeNumber = nextAiringEpisodeNumber,
        )
    }
    val mappedSeason = aniZip.mappedSeasonNumber()
    val seriesId = aniZip.tvdbId()

    // ani.zip serves the same TVDB record these two lookups exist to supplement, so on a finished
    // show it usually already carries every title, still and overview. Asking anyway cost a TVDB
    // request plus up to five sequential Kitsu pages for data we had — the single largest source of
    // avoidable traffic on a details open. Each is now requested only for what is actually missing,
    // a missing synopsis included.
    val gaps = aniZip.episodeGaps(expectedEpisodeCount, isMovie)

    // The one case where ani.zip having an image is not good enough. ani.zip and TVDB model a
    // multi-season anime as one show, so their stills can be from any cour of the franchise; Kitsu's
    // ids are per-cour, so its stills are guaranteed to be this entry's. For a first season or a
    // single-cour show the two are the same show and the request is pure waste.
    val mapsToLaterSeason = !isMovie && (mappedSeason ?: 1) > 1

    val gathered = coroutineScope {
        // No error trapping here on purpose: KitsuClient and TvdbClient already log and degrade to
        // empty on failure, and wrapping them would also swallow CancellationException, which would
        // detach these requests from the caller's scope when a screen is closed mid-load.
        val kitsuDeferred = async {
            // Kitsu's value here is episode stills; its titles are romanised and rank below both
            // other sources. No missing thumbnail and no season ambiguity means nothing to gain.
            if (!gaps.needsThumbnails && !mapsToLaterSeason) {
                emptyMap()
            } else {
                aniZip.kitsuId()?.let { kitsuId ->
                    KitsuClient.episodes(kitsuId = kitsuId, expectedCount = expectedEpisodeCount)
                }.orEmpty()
            }
        }
        val tvdbEpisodesDeferred = async {
            // Without a mapped season every request would return season 1, which is worse than
            // nothing for a sequel: wrong stills and wrong titles look like corruption.
            if (seriesId == null || mappedSeason == null) {
                emptyMap()
            } else if (!gaps.needsTitles && !gaps.needsThumbnails && !gaps.needsOverviews) {
                emptyMap()
            } else {
                TvdbClient.episodes(seriesId).forEntry(aniZip, expectedEpisodeCount)
            }
        }
        // Always worth asking: ani.zip offers one pre-picked image per type, this picks by score and
        // language, and it is disk-cached for a month so it is free on any revisit.
        val artworkDeferred = async {
            seriesId?.let { TvdbClient.seriesArtwork(it) } ?: TvdbArtwork()
        }

        AnimeEnrichment(
            aniZip = aniZip,
            kitsuEpisodes = kitsuDeferred.await(),
            tvdbEpisodes = tvdbEpisodesDeferred.await(),
            tvdbArtwork = artworkDeferred.await(),
            anivioMedia = anivioMedia,
            nextAiringEpisodeNumber = nextAiringEpisodeNumber,
            mappedSeason = mappedSeason,
        )
    }
    if (!gaps.needsOverviews) return gathered

    // Kitsu and TMDB are only asked for synopses once ani.zip and TheTVDB have left some blank.
    val episodeCount = entryEpisodeCount(expectedEpisodeCount, gathered)
    val withoutSynopsis = gathered.missingOverviews(episodeCount).toSet()
    val withKitsu = if (gathered.kitsuEpisodes.isEmpty() && withoutSynopsis.isNotEmpty()) {
        val synopses = aniZip.kitsuId()?.let { KitsuClient.episodes(it, expectedEpisodeCount) }.orEmpty()
            // This title's stills were complete without Kitsu, so only its words are used.
            .filterKeys { it in withoutSynopsis }
            .mapValues { (number, episode) -> KitsuEpisode(number = number, synopsis = episode.synopsis) }
        gathered.copy(kitsuEpisodes = synopses)
    } else {
        gathered
    }
    val missing = withKitsu.missingOverviews(episodeCount)
    if (missing.isEmpty()) return withKitsu
    return withKitsu.copy(tmdbOverviews = tmdbOverviews(withKitsu, missing))
}

/** Episodes nobody has described yet. */
private fun AnimeEnrichment.missingOverviews(episodeCount: Int): List<Int> =
    (1..episodeCount).filter { overviewFor(it).isNullOrBlank() }

private fun AnimeEnrichment.overviewFor(number: Int): String? =
    aniZip?.episodes?.get(number.toString())?.overviewText
        ?: tvdbEpisodes[number]?.overview
        ?: kitsuEpisodes[number]?.synopsis
        ?: tmdbOverviews[number]

private suspend fun tmdbOverviews(enrichment: AnimeEnrichment, missing: List<Int>): Map<Int, String> {
    val aniZip = enrichment.aniZip ?: return emptyMap()
    val tmdbId = aniZip.tmdbId() ?: return emptyMap()
    val season = aniZip.tmdbSeasonNumber() ?: return emptyMap()
    val settings = TmdbSettingsRepository.snapshot()
    // "Episode titles, overviews, thumbnails, and runtime from TMDB" has its own switch.
    if (!settings.enabled || !settings.hasApiKey || !settings.useEpisodes) return emptyMap()
    val episodes = withTimeoutOrNull(TMDB_SEASON_TIMEOUT_MS) {
        TmdbMetadataService.seasonEpisodes(tmdbId, season, settings.language)
    } ?: return emptyMap()
    return pickTmdbOverviews(aniZip, missing, episodes) { number ->
        aniZip.episodes[number.toString()]?.releasedDate
            ?: enrichment.tvdbEpisodes[number]?.airDate
            ?: enrichment.kitsuEpisodes[number]?.airDate
    }
}

/**
 * TMDB's synopses for this entry's [missing] episodes, from the TMDB season it is mapped to.
 *
 * ani.zip's TMDB id comes with TheTVDB's season number, and the two sites do not always cut seasons
 * in the same place: asking for "season 2" can then return other episodes. So a synopsis is only used
 * when TMDB gives the episode the air date it is known to have, or, with a date missing on either
 * side, when Fribb's list names the TMDB season outright. No synopsis beats another season's.
 */
internal fun pickTmdbOverviews(
    aniZip: AniZipResponse,
    missing: List<Int>,
    seasonEpisodes: Map<Int, TmdbEpisodeEnrichment>,
    airDateOf: (Int) -> String?,
): Map<Int, String> {
    val listedSeason = aniZip.fallback?.tmdbSeason != null
    val result = mutableMapOf<Int, String>()
    for (number in missing) {
        val tmdbNumber = if (listedSeason) {
            number + (aniZip.fallback?.tmdbEpisodeOffset ?: 0)
        } else {
            aniZip.episodes[number.toString()]?.episodeNumber ?: number
        }
        val episode = seasonEpisodes[tmdbNumber] ?: continue
        val overview = episode.overview?.takeIf { it.isNotBlank() } ?: continue
        val ours = parseEpisodeReleaseEpochMs(airDateOf(number))
        val theirs = parseEpisodeReleaseEpochMs(episode.airDate)
        val matches = if (ours != null && theirs != null) {
            abs(ours - theirs) <= SAME_AIR_DATE_MS
        } else {
            listedSeason
        }
        if (matches) result[number] = overview
    }
    return result
}

private const val TMDB_SEASON_TIMEOUT_MS = 5_000L

/** Two days: databases disagree by one over time zones, and episodes are a week apart. */
private const val SAME_AIR_DATE_MS = 2L * 24 * 60 * 60 * 1000

/**
 * This entry's episodes out of TheTVDB's list for the whole show, by this entry's own numbering.
 *
 * ani.zip names the TheTVDB season and episode of each episode it knows, which is exact even where a
 * second cour continues the first one's numbering (its episode 1 is then TheTVDB's episode 13).
 * Episodes ani.zip has not listed yet continue from there. Without an episode list from ani.zip, the
 * season and offset come from Fribb's anime-lists. Nothing outside the mapped season is ever used for
 * a guess, so a sequel cannot be shown with season 1's episodes, and nothing past
 * [expectedEpisodeCount]: the rest of a split season belongs to the next entry.
 */
internal fun List<TvdbEpisode>.forEntry(
    aniZip: AniZipResponse,
    expectedEpisodeCount: Int?,
): Map<Int, TvdbEpisode> {
    val bySeasonAndNumber = associateBy { it.seasonNumber to it.number }
    val listed = aniZip.episodes.mapNotNull { (key, episode) ->
        val number = key.toIntOrNull() ?: return@mapNotNull null
        val season = episode.seasonNumber ?: return@mapNotNull null
        Triple(number, season, episode.episodeNumber ?: number)
    }
    val result = mutableMapOf<Int, TvdbEpisode>()
    for ((number, season, tvdbNumber) in listed) {
        bySeasonAndNumber[season to tvdbNumber]?.let { result[number] = it.copy(number = number) }
    }

    val lastListed = listed.maxByOrNull { it.first }
    val season = lastListed?.second ?: aniZip.mappedSeasonNumber() ?: return result
    val offset = lastListed?.let { (number, _, tvdbNumber) -> tvdbNumber - number }
        ?: aniZip.fallback?.tvdbEpisodeOffset
        ?: 0
    for (episode in this) {
        val number = episode.number - offset
        val isNext = number > (lastListed?.first ?: 0) && number <= (expectedEpisodeCount?.takeIf { it > 0 } ?: number)
        if (episode.seasonNumber == season && isNext) {
            result[number] = episode.copy(number = number)
        }
    }
    return result
}

/** The most episodes any source knows of; 0 when none says. */
private fun entryEpisodeCount(episodeCount: Int?, enrichment: AnimeEnrichment): Int = listOfNotNull(
    episodeCount?.takeIf { it > 0 },
    enrichment.aniZip?.episodeCount?.takeIf { it > 0 },
    enrichment.aniZip?.episodes?.keys?.mapNotNull(String::toIntOrNull)?.maxOrNull(),
    enrichment.anivioMedia?.episodes?.takeIf { it > 0 },
    enrichment.kitsuEpisodes.keys.maxOrNull(),
    enrichment.tvdbEpisodes.keys.maxOrNull(),
    enrichment.airingScheduleByEpisode.keys.maxOrNull(),
    enrichment.nextAiringEpisodeNumber?.takeIf { it > 0 },
).maxOrNull() ?: 0

/** What ani.zip is missing for the episodes that will actually be rendered. */
private data class AniZipEpisodeGaps(
    val needsTitles: Boolean,
    val needsThumbnails: Boolean,
    val needsOverviews: Boolean,
)

/**
 * Which enrichment lookups would add anything.
 *
 * A currently-airing show is the case that needs them: ani.zip emits `title.en: null` and no image
 * for episodes that have aired but not yet been catalogued. A finished show is usually complete, so
 * both lookups can be skipped outright.
 */
private fun AniZipResponse.episodeGaps(
    expectedEpisodeCount: Int?,
    isMovie: Boolean,
): AniZipEpisodeGaps {
    if (isMovie) return AniZipEpisodeGaps(needsTitles = false, needsThumbnails = false, needsOverviews = false)

    val total = expectedEpisodeCount?.takeIf { it > 0 }
        ?: episodeCount?.takeIf { it > 0 }
        ?: episodes.keys.mapNotNull(String::toIntOrNull).maxOrNull()
        // Nothing to size the walk with. Ask both sources rather than render bare episodes.
        ?: return AniZipEpisodeGaps(needsTitles = true, needsThumbnails = true, needsOverviews = true)

    var missingTitles = false
    var missingThumbnails = false
    var missingOverviews = false
    for (number in 1..total) {
        val episode = episodes[number.toString()]
        if (episode?.displayTitle.isNullOrBlank()) missingTitles = true
        if (episode?.image.isNullOrBlank()) missingThumbnails = true
        if (episode?.overviewText.isNullOrBlank()) missingOverviews = true
        if (missingTitles && missingThumbnails && missingOverviews) break
    }
    return AniZipEpisodeGaps(
        needsTitles = missingTitles,
        needsThumbnails = missingThumbnails,
        needsOverviews = missingOverviews,
    )
}

/**
 * One [MetaVideo] per episode, merging the provider's count with the enrichment sources.
 *
 * Walks `1..total` rather than ani.zip's key set because that map also holds specials under
 * `S`-prefixed keys. [episodeCount] is allowed to be null or zero — MAL reports `num_episodes = 0`
 * for anything still airing, so falling through to ani.zip's count is what keeps a currently-airing
 * show from rendering with no episodes at all.
 *
 * The count can include episodes that have not come out, or a whole season that has only been announced,
 * so [AnimeEnrichment.releaseFacts] has the last word on which ones are out.
 */
fun buildEnrichedEpisodes(
    videoIdPrefix: String,
    episodeCount: Int?,
    enrichment: AnimeEnrichment,
    seriesPoster: String?,
    seriesTitle: String? = null,
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
    fallbackTitle: (Int) -> String,
): List<MetaVideo> {
    val aniZip = enrichment.aniZip
    val total = entryEpisodeCount(episodeCount, enrichment).takeIf { it > 0 } ?: return emptyList()
    val displaySeason = animeDisplaySeason(seriesTitle, aniZip)

    return (1..total).map { number ->
        val episode = aniZip?.episodes?.get(number.toString())
        val kitsu = enrichment.kitsuEpisodes[number]
        val tvdb = enrichment.tvdbEpisodes[number]
        MetaVideo(
            id = "$videoIdPrefix:$ANILIST_SEASON:$number",
            // TVDB's English list first: ani.zip serves the same TVDB record but leaves `title.en`
            // null for many currently-airing episodes.
            title = tvdb?.title
                ?: episode?.displayTitle
                ?: kitsu?.title
                ?: fallbackTitle(number),
            released = episode?.releasedDate ?: tvdb?.airDate ?: kitsu?.airDate,
            // Kitsu first: its ids are per-cour, so its stills match this entry rather than the
            // whole franchise. TVDB then ani.zip cover what Kitsu has no art for.
            thumbnail = kitsu?.thumbnailUrl
                ?: tvdb?.imageUrl
                ?: episode?.image?.takeIf { it.isNotBlank() },
            seasonPoster = seriesPoster,
            season = ANILIST_SEASON,
            displaySeasonNumber = displaySeason,
            episode = number,
            overview = enrichment.overviewFor(number),
            runtime = episode?.runtimeMinutes ?: tvdb?.runtimeMinutes ?: kitsu?.runtimeMinutes,
            rating = episode?.ratingValue,
            airingAtEpochMs = enrichment.airingScheduleByEpisode[number],
        )
    }.withReleaseFacts(enrichment.releaseFacts, nowEpochMs)
}

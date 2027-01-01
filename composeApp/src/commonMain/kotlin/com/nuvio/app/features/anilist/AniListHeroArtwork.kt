package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniZipClient
import com.nuvio.app.core.anilist.FULL_POSTER_WIDTH
import com.nuvio.app.core.anilist.FribbAnimeLists
import com.nuvio.app.core.anilist.TvdbArtwork
import com.nuvio.app.core.anilist.TvMazeClient
import com.nuvio.app.core.anilist.TvdbClient
import com.nuvio.app.core.anilist.fanartUrl
import com.nuvio.app.core.anilist.hasArtwork
import com.nuvio.app.core.anilist.mappedSeasonNumber
import com.nuvio.app.core.anilist.isFirstSeason
import com.nuvio.app.core.anilist.isLaterSeason
import com.nuvio.app.core.anilist.malId
import com.nuvio.app.core.anilist.pickHeroPoster
import com.nuvio.app.core.anilist.tmdbSeasonNumber
import com.nuvio.app.core.anilist.logoUrl
import com.nuvio.app.core.anilist.tmdbId
import com.nuvio.app.core.anilist.tvdbId
import com.nuvio.app.core.anivio.AnivioClient
import com.nuvio.app.core.anivio.backgroundUrl
import com.nuvio.app.core.anivio.fullPosterUrl
import com.nuvio.app.core.anivio.logoUrl
import com.nuvio.app.core.anivio.posterUrl
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anime.AnimeLogo
import com.nuvio.app.features.anime.AnimeTitleLogos
import com.nuvio.app.features.anime.LogoAnswer
import com.nuvio.app.features.anime.artworkSettingsKey
import com.nuvio.app.features.anime.chooseAnimeLogo
import com.nuvio.app.features.anime.fanartArtwork
import com.nuvio.app.features.anime.resolveTvdbTitle
import com.nuvio.app.features.anime.tmdbLogo
import com.nuvio.app.features.anime.tmdbLogoLanguage
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.tmdb.TmdbArtwork
import com.nuvio.app.features.tmdb.TmdbArtworkSource
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Upgrades hero artwork for AniList items.
 *
 * AniList only offers a portrait cover plus an often-missing `bannerImage`, so the mobile hero
 * needs a sharper portrait poster and a transparent title logo:
 *
 * - **poster**: TVDB's 680x1000 key art (series or movie) -> Anivio -> TMDB -> AniList.
 * - **hero poster**: the banner's own picture: TMDB -> TVDB -> TVmaze -> fanart.tv -> Anivio -> the wide
 *   backdrop -> AniList, see [pickHeroPoster].
 * - **logo**: the order and the search shared with the details page, see [chooseAnimeLogo].
 * - **backdrop**: TVDB background -> TMDB -> fanart.tv -> ani.zip -> AniList -> Anivio.
 *
 * TVDB is tried first even when `api.ani.zip` has no mapping: the id comes from ani.zip when it
 * does, otherwise from a TVDB title search. `HomeHeroSection` already renders `MetaPreview.logo`
 * in place of the title text and falls back to text when it is absent, so nothing in the UI changes.
 */
object AniListHeroArtwork {
    private const val RETRY_AFTER_MS = 30L * 60 * 1000

    /** A source that did not answer is asked again much sooner than one that had nothing. */
    private const val RETRY_AFTER_FAILURE_MS = 60L * 1000

    /** A title with everything but a poster of its own. Many never get one, so they are asked about daily. */
    private const val POSTER_RETRY_AFTER_MS = 24L * 60 * 60 * 1000
    private const val MAX_ATTEMPT_ENTRIES = 320

    /** With Data saver on, a poster this wide is enough and nothing is gained by a bigger file. */
    private const val DATA_SAVER_POSTER_WIDTH = 680

    /**
     * Enriched copies keyed by [MetaPreview.stableKey]. Held in an atomic reference rather than
     * behind a mutex so the home publish path — which is not suspending — can read it directly.
     */
    private val cacheRef = atomic<Map<String, MetaPreview>>(emptyMap())

    /**
     * When each title that is still missing artwork was last looked up, every source having
     * answered. Keeping misses out of [cacheRef] stops them being written to disk, while this
     * timestamp stops the lookup re-firing on every publish.
     */
    private val attemptsRef = atomic<Map<String, Long>>(emptyMap())

    /**
     * As [attemptsRef], for lookups in which a source did not answer. Kept apart, retried after
     * [RETRY_AFTER_FAILURE_MS] and never written to disk: a dropped connection says nothing about
     * whether the title has a logo, and must not hide it for half an hour or past a restart.
     */
    private val failuresRef = atomic<Map<String, Long>>(emptyMap())
    private val settingsKeyRef = atomic<String?>(null)
    private val resolveMutex = Mutex()

    fun snapshot(): Map<String, MetaPreview> = cacheRef.value

    /** Last attempt timestamps for titles whose artwork never resolved, for persisting across launches. */
    fun attemptsSnapshot(): Map<String, Long> = attemptsRef.value

    /**
     * Seeds [attemptsRef] with misses recorded in an earlier session, so a title with no
     * artwork anywhere does not re-fire the whole ani.zip / TVDB / TMDB / fanart chain on
     * every cold start. Anything attempted in this process wins, so hydrating can only fill gaps.
     */
    fun hydrateAttempts(attempts: Map<String, Long>) {
        if (attempts.isEmpty()) return
        attemptsRef.update { current -> attempts + current }
    }

    /**
     * Seeds the cache with artwork resolved in an earlier session, from `HomeCatalogCache`.
     * Anything resolved in this process wins, so hydrating can only fill gaps.
     */
    fun hydrate(entries: Map<String, MetaPreview>) {
        if (entries.isEmpty()) return
        dropIfSettingsChanged()
        cacheRef.update { current -> entries + current }
        attemptsRef.update { current -> current - entries.keys }
        entries.values.forEach { item -> AnimeTitleLogos.remember(parseAniListMediaId(item.id), item.logo) }
    }

    private fun isDue(item: MetaPreview, now: Long): Boolean {
        val key = item.stableKey()
        val cached = cacheRef.value[key]
        if (item.type.equals("manga", ignoreCase = true) || !isAniListId(item.id)) return false
        if (cached != null && !needsArtworkRefresh(cached) && key !in failuresRef.value) {
            return lacksOwnPoster(cached) && now - (attemptsRef.value[key] ?: 0L) > POSTER_RETRY_AFTER_MS
        }
        if (now - (failuresRef.value[key] ?: 0L) <= RETRY_AFTER_FAILURE_MS) return false
        // The details page has found the logo this title was left without.
        val logoTurnedUp = (cached?.logo ?: item.logo).isNullOrBlank() &&
            AnimeTitleLogos.known(parseAniListMediaId(item.id)) != null
        return logoTurnedUp || now - (attemptsRef.value[key] ?: 0L) > RETRY_AFTER_MS
    }

    /** Artwork found under other settings may come from a source that is now switched off. */
    private fun dropIfSettingsChanged() {
        val key = artworkSettingsKey()
        val previous = settingsKeyRef.getAndSet(key)
        if (previous != null && previous != key) invalidate()
    }

    fun hasUnresolved(items: List<MetaPreview>): Boolean {
        dropIfSettingsChanged()
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        return items.any { item -> isDue(item, now) }
    }

    /**
     * Resolves artwork for every AniList item not already cached. A result that changed is cached;
     * one that did not is only timestamped, so the next app launch (or the retry window) tries
     * again instead of keeping the low-resolution AniList cover for a week.
     */
    suspend fun resolve(items: List<MetaPreview>) {
        resolveMutex.withLock {
            dropIfSettingsChanged()
            val now = EpisodeReleaseDatePlatform.nowEpochMs()
            val pending = items.distinctBy { it.stableKey() }.filter { item -> isDue(item, now) }
            if (pending.isEmpty()) return

            val results = coroutineScope {
                pending.map { item -> async { item to enrich(item) } }.awaitAll()
            }
            val resolved = results.filter { (item, enriched) -> enriched.item != item }
            if (resolved.isNotEmpty()) {
                cacheRef.update { current ->
                    current + resolved.associate { (item, enriched) -> item.stableKey() to enriched.item }
                }
                resolved.forEach { (item, enriched) ->
                    AnimeTitleLogos.remember(parseAniListMediaId(item.id), enriched.item.logo)
                }
            }
            // A partial success still needs a retry delay when a logo, backdrop or poster is missing, and so
            // does a lookup that changed nothing. A complete one needs none: it is in the cache.
            val (failed, missed) = results
                .filter { (item, enriched) ->
                    // With a source down the banner may have got a lesser poster than there is.
                    enriched.sourceFailed || enriched.item == item || needsArtworkRefresh(enriched.item) ||
                        lacksOwnPoster(enriched.item)
                }
                .partition { (_, enriched) -> enriched.sourceFailed }
            val keys = pending.mapTo(mutableSetOf()) { it.stableKey() }
            attemptsRef.update { it.withAttempts(settled = keys, stillMissing = missed.map { (item, _) -> item }, now) }
            failuresRef.update { it.withAttempts(settled = keys, stillMissing = failed.map { (item, _) -> item }, now) }
        }
    }

    private fun Map<String, Long>.withAttempts(
        settled: Set<String>,
        stillMissing: List<MetaPreview>,
        now: Long,
    ): Map<String, Long> {
        val next = (this - settled) + stillMissing.associate { it.stableKey() to now }
        return if (next.size <= MAX_ATTEMPT_ENTRIES) next else next.entries.toList()
            .takeLast(MAX_ATTEMPT_ENTRIES).associate { it.key to it.value }
    }

    /** Drops resolved and attempted entries, e.g. after artwork settings change. */
    fun invalidate() {
        cacheRef.value = emptyMap()
        attemptsRef.value = emptyMap()
        failuresRef.value = emptyMap()
    }

    /** [sourceFailed]: a source gave no answer, so what is missing here may still exist. */
    private data class Enriched(val item: MetaPreview, val sourceFailed: Boolean)

    private suspend fun enrich(item: MetaPreview): Enriched {
        val mediaId = parseAniListMediaId(item.id) ?: return Enriched(item, sourceFailed = false)

        return try {
            TrackingSettingsRepository.ensureLoaded()
            val isMovie = item.type.equals("movie", ignoreCase = true)
            val aniZip = AniZipClient.mappingsWithFallbacks(anilistId = mediaId, isMovie = isMovie)
            val anivioMedia = if (TrackingSettingsRepository.uiState.value.anivioAssetsEnabled) {
                AnivioClient.mediaByAniListIdOrNull(mediaId)
            } else {
                null
            }
            val tmdbId = aniZip?.tmdbId()
            val mappedSeason = aniZip?.mappedSeasonNumber()
            val tmdbSeason = aniZip?.tmdbSeasonNumber()

            // TVDB first: ani.zip's id when it has one, otherwise a TVDB title search.
            val tvdbTitle = resolveTvdbTitle(
                mappedSeriesId = aniZip?.tvdbId(),
                title = item.name,
                year = item.releaseInfo?.take(4)?.toIntOrNull(),
                isMovie = isMovie,
            )
            val tvdbId = tvdbTitle.id

            val (tmdbAnswer, fanartAnswer, tvdbAnswer) = coroutineScope {
                val tmdb = async {
                    if (tmdbId == null) TmdbArtwork() else TmdbArtworkSource.artwork(tmdbId, item.type, tmdbLogoLanguage())
                }
                val fanart = async { fanartArtwork(tvdbTitle, tmdbId, isMovie) }
                val tvdb = async {
                    when {
                        tvdbId == null -> TvdbArtwork().takeUnless { tvdbTitle.failed }
                        tvdbTitle.isMovie -> TvdbClient.movieArtwork(tvdbId)
                        else -> TvdbClient.seriesArtwork(tvdbId)
                    }
                }
                Triple(tmdb.await(), fanart.await(), tvdb.await())
            }
            // A film without artwork of its own borrows the backdrop of the series it was filed under.
            val parentArtwork = tvdbTitle.parentSeriesId
                ?.takeIf { tvdbAnswer?.hasArtwork() != true }
                ?.let { TvdbClient.seriesArtwork(it) }
            val tmdbArtwork = tmdbAnswer ?: TmdbArtwork()
            val fanartArtwork = fanartAnswer.artwork
            val tvdbArtwork = tvdbAnswer ?: TvdbArtwork()

            val knownLogo = AnimeTitleLogos.known(mediaId)
            val chosenLogo = if (knownLogo != null) AnimeLogo(knownLogo, complete = true) else chooseAnimeLogo(
                tvdb = { LogoAnswer(tvdbAnswer?.clearLogoUrl, failed = tvdbAnswer == null) },
                fanart = { LogoAnswer(fanartAnswer.artwork?.logoUrl, fanartAnswer.failed) },
                aniZip = aniZip?.logoUrl(),
                tmdb = {
                    if (tmdbId == null || TmdbArtworkSource.hasUserKey()) {
                        tmdbLogo(tmdbAnswer)
                    } else {
                        tmdbLogo(TmdbArtworkSource.logoArtwork(tmdbId, item.type, tmdbLogoLanguage()))
                    }
                },
                anivio = item.logo ?: anivioMedia?.logoUrl,
                parentShow = {
                    tvdbTitle.parentSeriesId?.let { id ->
                        TvdbClient.seriesArtwork(id).let { LogoAnswer(it?.clearLogoUrl, failed = it == null) }
                    } ?: LogoAnswer(null)
                },
            )

            // A sequel's season poster is season-specific; TVDB's series poster is the show's, so it
            // only applies to a first season or a film.
            val seasonPoster = if (!isMovie && aniZip?.isLaterSeason() == true) {
                mappedSeason?.takeIf { it > 1 }?.let { season ->
                    tvdbId?.let { TvdbClient.seasonPosterUrl(seriesId = it, seasonNumber = season) }
                } ?: tmdbSeason?.takeIf { it > 1 }?.let { season ->
                    tmdbId?.let { TmdbArtworkSource.seasonPosterUrl(tmdbId = it, seasonNumber = season) }
                }
            } else {
                null
            }
            val firstSeason = 1.takeIf { aniZip?.isFirstSeason() == true }
            val wideArtwork = tvdbArtwork.backgroundUrl
                ?: parentArtwork?.backgroundUrl
                ?: tmdbArtwork.backdropUrl
                ?: fanartArtwork?.backgroundUrl
                ?: aniZip?.fanartUrl()

            // Posters of exactly this title: a film's, the show's for its first season, and for a sequel
            // only its own season's. A title of unknown season gets none rather than another's.
            val laterSeason = mappedSeason?.takeIf { !isMovie && it > 1 && aniZip?.isLaterSeason() == true }
            val (tmdbPosters, tvdbPosters) = coroutineScope {
                val tmdb = async {
                    when {
                        tmdbId == null -> emptyList()
                        isMovie || firstSeason != null -> TmdbArtworkSource.posters(tmdbId, isMovie)
                        laterSeason == null -> emptyList()
                        // TMDB does not always cut seasons where TheTVDB does, so its number has to come
                        // from the list that knows both. Season 1 there spans several and shows the first.
                        else -> FribbAnimeLists.find(mediaId, aniZip?.malId()?.toIntOrNull())
                            ?.takeIf { it.tmdb?.tv?.toString() == tmdbId }
                            ?.season?.tmdb?.takeIf { it > 1 }
                            ?.let { TmdbArtworkSource.posters(tmdbId, isMovie = false, season = it) }
                            ?: emptyList()
                    }
                }
                val tvdb = async {
                    when {
                        isMovie || firstSeason != null -> tvdbArtwork.posters
                        laterSeason == null || tvdbId == null -> emptyList()
                        else -> TvdbClient.seasonPosters(tvdbId, laterSeason)
                    }
                }
                tmdb.await() to tvdb.await()
            }
            val fanartPosters = when {
                isMovie || firstSeason != null -> fanartArtwork?.posters
                else -> laterSeason?.let { fanartArtwork?.seasonPosters?.get(it) }
            }.orEmpty()
            PlayerSettingsRepository.ensureLoaded()
            val dataSaver = PlayerSettingsRepository.uiState.value.dataSaverEnabled
            // TVmaze is only asked when its turn comes. It has no size between a thumbnail and the full
            // file, so not with Data saver on.
            val tvMazePosters = if (firstSeason != null && !isMovie && !dataSaver && tvdbId != null &&
                tmdbPosters.isNullOrEmpty() && tvdbPosters.isNullOrEmpty()
            ) {
                TvMazeClient.showPosters(tvdbId)
            } else {
                emptyList()
            }

            val enriched = item.copy(
                // TVDB's 680x1000 portrait is the point of this path; AniList's ~460px cover is the
                // last resort. A sequel's season poster is more specific, so it wins for later seasons.
                // A first TheTVDB season that TMDB files as a later one still is not the show's start.
                poster = seasonAwareHomePoster(item.poster, isMovie,
                    firstSeason, seasonPoster,
                    tvdbArtwork.posterUrl, anivioMedia?.posterUrl, tmdbArtwork.posterUrl),
                heroPoster = pickHeroPoster(
                    sources = listOf(
                        tmdbPosters.orEmpty(),
                        tvdbPosters.orEmpty(),
                        tvMazePosters.orEmpty(),
                        fanartPosters,
                    ),
                    otherPoster = seasonPoster ?: anivioMedia?.fullPosterUrl,
                    wideArtwork = wideArtwork,
                    usefulWidth = if (dataSaver) DATA_SAVER_POSTER_WIDTH else FULL_POSTER_WIDTH,
                ),
                banner = wideArtwork
                    ?: item.banner
                    ?: anivioMedia?.backgroundUrl,
                logo = chosenLogo.url,
            )
            Enriched(
                enriched,
                sourceFailed = tmdbAnswer == null || fanartAnswer.failed || tvdbAnswer == null ||
                    tmdbPosters == null || tvdbPosters == null || tvMazePosters == null ||
                    (chosenLogo.url == null && !chosenLogo.complete),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Leave the item untouched; resolve() records the failure so it retries soon.
            Enriched(item, sourceFailed = true)
        }
    }

    /** Cached hero entries created before an artwork source was available must be retried. */
    private fun needsArtworkRefresh(item: MetaPreview): Boolean =
        item.banner.isNullOrBlank() || item.logo.isNullOrBlank()

    /** The banner is still filled by the wide picture or AniList's cover, as [pickHeroPoster] leaves it. */
    private fun lacksOwnPoster(item: MetaPreview): Boolean =
        item.heroPoster.isNullOrBlank() || item.heroPoster == item.banner
}

/** Keep exact-title artwork when a later or unmapped season has no matching season poster. */
internal fun seasonAwareHomePoster(
    original: String?, isMovie: Boolean, mappedSeason: Int?, seasonPoster: String?,
    tvdbPoster: String?, titleSpecificPoster: String?, tmdbPoster: String?,
): String? {
    val genericPosterApplies = isMovie || mappedSeason == 1
    return seasonPoster
        ?: tvdbPoster?.takeIf { genericPosterApplies }
        ?: titleSpecificPoster
        ?: tmdbPoster?.takeIf { genericPosterApplies }
        ?: original
}

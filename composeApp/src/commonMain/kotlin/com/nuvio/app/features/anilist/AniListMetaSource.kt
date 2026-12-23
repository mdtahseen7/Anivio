package com.nuvio.app.features.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.anilist.ANILIST_MEDIA_DETAIL_FIELDS
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMediaDetailDiskCache
import com.nuvio.app.core.anilist.AniListRateLimitedException
import com.nuvio.app.core.anilist.AniListUnavailableException
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.AniListMediaSummaryDiskCache
import com.nuvio.app.core.anilist.AniListBackgroundWork
import com.nuvio.app.core.anilist.AniListStaffEdge
import com.nuvio.app.core.anilist.AniZipClient
import com.nuvio.app.core.anilist.CachedMediaDetail
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.anilistId
import com.nuvio.app.core.anilist.fanartUrl
import com.nuvio.app.core.anilist.imdbId
import com.nuvio.app.core.anilist.malId
import com.nuvio.app.features.anime.AnimeEpisodeIds
import com.nuvio.app.core.anilist.KitsuEpisode
import com.nuvio.app.core.anilist.TvdbArtwork
import com.nuvio.app.core.anilist.TvdbClient
import com.nuvio.app.core.anilist.TvdbEpisode
import com.nuvio.app.core.anilist.tvdbId
import com.nuvio.app.core.anilist.kitsuId
import com.nuvio.app.core.anilist.mappedSeasonNumber
import com.nuvio.app.core.anilist.isLaterSeason
import com.nuvio.app.core.anilist.tmdbSeasonNumber
import com.nuvio.app.core.anilist.stripAniListMarkup
import com.nuvio.app.core.anilist.tmdbId
import com.nuvio.app.core.anilist.toMetaPreview
import com.nuvio.app.core.anilist.logoUrl as aniZipLogoUrl
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.anilist.airingScheduleByEpisode
import com.nuvio.app.core.anivio.AnivioClient
import com.nuvio.app.core.anivio.AnivioMedia
import com.nuvio.app.core.anivio.backgroundUrl
import com.nuvio.app.core.anivio.logoUrl
import com.nuvio.app.core.anivio.posterUrl
import com.nuvio.app.features.anime.AnimeEnrichment
import com.nuvio.app.features.anime.ShowReleaseFacts
import com.nuvio.app.features.anime.ShowReleasePhase
import com.nuvio.app.features.anime.AnimeTitleLogos
import com.nuvio.app.features.anime.buildEnrichedEpisodes
import com.nuvio.app.features.anime.isOvertaken
import com.nuvio.app.features.anime.loadAnimeEnrichment
import com.nuvio.app.features.anime.releaseFacts
import com.nuvio.app.features.anime.titleHold
import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.AnimeReview
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaLink
import com.nuvio.app.features.details.MangaInfo
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.details.RatingSource
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.formatRuntimeFromMinutes
import com.nuvio.app.features.details.franchiseRelations
import com.nuvio.app.features.tmdb.TmdbArtworkSource
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.anilist_episode_fallback_title
import org.jetbrains.compose.resources.getString

const val ANILIST_ID_PREFIX = "anilist:"

/** AniList models each season as its own entry, so episodes are flat under a single season. */
const val ANILIST_SEASON = 1

fun isAniListId(id: String): Boolean =
    id.trim().startsWith(ANILIST_ID_PREFIX, ignoreCase = true)

/** Manga records deliberately use a separate prefix so they retain their media kind through routes. */
fun isAniListMangaId(id: String): Boolean =
    id.trim().startsWith(ANILIST_MANGA_ID_PREFIX, ignoreCase = true)

/** Identifies either AniList media route without treating every Manga record as an anime. */
fun isAniListMediaId(id: String): Boolean = isAniListId(id) || isAniListMangaId(id)

/** Resolves an AniList media id from anime, episode, or manga route forms. */
fun parseAniListMediaId(id: String): Int? {
    val trimmed = id.trim()
    val value = when {
        isAniListId(trimmed) -> trimmed.substring(ANILIST_ID_PREFIX.length)
        isAniListMangaId(trimmed) -> trimmed.substring(ANILIST_MANGA_ID_PREFIX.length)
        else -> return null
    }
    return value
        .substringBefore(':')
        .toIntOrNull()
        ?.takeIf { it > 0 }
}

/**
 * Keeps ani.zip enrichment scoped to the AniList entry currently being opened.
 *
 * A related entry belongs to another cour, so its mapping must never be used as fallback. Finding
 * this entry's own mapping through its MAL id is not that: MAL ids are per entry too, and a MAL
 * document that names a different AniList id is rejected before it reaches here.
 */
internal fun currentEntryAniZipMapping(direct: AniZipResponse?): AniZipResponse? = direct

data class AniListMetaResult(
    val meta: MetaDetails,
    /** ani.zip's IMDb id, for the MdbList and Trakt lookups that key on one. */
    val externalFallbackId: String?,
    /** True when [meta] lacks what only the title's own page shows, such as the cast and reviews. */
    val isSummary: Boolean = false,
)

/**
 * Builds the details page for an `anilist:` id.
 *
 * AniList supplies the core record (synopsis, score, genres, studios, characters, staff);
 * `api.ani.zip` supplies external ids, TVDB series artwork and per-episode titles, overviews,
 * stills, air dates and runtimes; TMDB — when the user has configured a key in Settings — is the
 * last layer, reached through the TMDB id ani.zip resolved for us.
 */
object AniListMetaSource {
    private const val TMDB_ENRICH_TIMEOUT_MS = 6_000L

    /** Matches what the TMDB path used to return, so the rail's length does not visibly change. */
    private const val MAX_MORE_LIKE_THIS = 12

    /** AniList `format` values that are not watchable. */
    private val MANGA_FORMATS = setOf("MANGA", "NOVEL", "ONE_SHOT")

    /** Story relations shown in the related-titles rail, in the order they should appear. */
    private val RELATION_TYPES = listOf("PREQUEL", "SEQUEL")

    /**
     * How long the fully enriched result gets before a partial paint is published instead.
     *
     * Long enough that a warm cache always wins the race (disk reads are sub-millisecond here),
     * short enough to be under the threshold where a blank screen starts to feel broken.
     */
    private const val PARTIAL_PAINT_BUDGET_MS = 220L

    private val log = Logger.withTag("AniListMetaSource")

    /**
     * Background refreshes for cache entries that are usable but past their window. Deliberately
     * detached from the caller's scope: leaving the details screen must not cancel the refresh, and
     * the refresh must never delay the screen.
     */
    private val revalidationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val DIRECTOR_ROLE_HINTS = listOf("director")
    private val WRITER_ROLE_HINTS = listOf("original creator", "series composition", "script", "screenplay", "story")

    /**
     * AniList's staff list mixes principal credits with dub and per-episode ones. Even sorted by
     * relevance, "Director" matches "ADR Director (French)", "Episode Director (ep 15)" and
     * "Assistant Director", so those have to be filtered out explicitly.
     */
    private val NON_PRINCIPAL_ROLE_HINTS = listOf(
        "adr",
        "animation director",
        "art director",
        "assistant",
        "episode",
        "sound director",
        "sub ",
        "unit",
        // Episode-scoped credits, e.g. "Script (eps 4, 13)".
        "(ep",
    )

    /**
     * @param onPartialMeta invoked with a renderable-but-unenriched [MetaDetails] when the full
     * result is taking long enough that showing something beats showing a spinner. Never called when
     * the enrichment resolves from cache.
     * @param allowSummary accept a record without cast, reviews and related titles. Those are read many
     * at a time, so everything but the title's own page should allow it.
     */
    suspend fun fetchMeta(
        id: String,
        type: String,
        forceRefresh: Boolean = false,
        allowSummary: Boolean = false,
        onPartialMeta: ((MetaDetails) -> Unit)? = null,
    ): AniListMetaResult? = withContext(Dispatchers.Default) {
        val mediaId = parseAniListMediaId(id) ?: return@withContext null

        val isManga = type.equals("manga", ignoreCase = true)
        if (isManga) {
            val (media, mangaBaka) = coroutineScope {
                val mediaDeferred = async { fetchMediaDetail(mediaId, isManga = true, forceRefresh = forceRefresh, allowSummary = allowSummary) }
                val mangaBakaDeferred = async { MangaBakaClient.findByAniListId(mediaId) }
                mediaDeferred.await() to mangaBakaDeferred.await()
            }
            val resolvedMedia = media?.detail ?: return@withContext null
            return@withContext AniListMetaResult(
                meta = resolvedMedia
                    .toMangaMetaDetails(itemId = id, itemType = type)
                    .enrichWithMangaBaka(mangaBaka),
                externalFallbackId = null,
                isSummary = media.isSummary,
            )
        }
        TrackingSettingsRepository.ensureLoaded()
        val anivioSettings = TrackingSettingsRepository.uiState.value
        val (media, directAniZip, anivioMedia) = coroutineScope {
            val mediaDeferred = async { fetchMediaDetail(mediaId, isManga = false, forceRefresh = forceRefresh, allowSummary = allowSummary) }
            // Best-effort: a null here just means fewer episode stills and no TMDB hop. Manga never
            // reaches this request because its details are wholly keyed by its AniList media id.
            // Only when ani.zip has no AniList mapping does this wait on the record for its MAL id.
            // When ani.zip has no TheTVDB/TMDB link (a season it has not linked yet) or does not
            // answer, Fribb's anime-lists fills the gap with the season those ids refer to.
            val aniZipDeferred = async {
                AniZipClient.mappingsWithFallbacks(
                    anilistId = mediaId,
                    isMovie = type.equals("movie", ignoreCase = true),
                    forceRefresh = forceRefresh,
                ) { mediaDeferred.await()?.detail?.idMal }
            }
            val anivioDeferred = async {
                if (anivioSettings.anivioAssetsEnabled) {
                    AnivioClient.mediaByAniListIdOrNull(mediaId, forceRefresh)
                } else {
                    null
                }
            }
            Triple(mediaDeferred.await(), aniZipDeferred.await(), anivioDeferred.await())
        }
        val resolvedMedia = media?.detail ?: return@withContext null
        val releaseFacts = resolvedMedia.releaseFacts(checkedAtEpochMs = media.storedAtEpochMs)
        // AniList creates a separate media entry for every cour, while related entries can point
        // to a different season of the same franchise. Never borrow a prequel's ani.zip mapping:
        // its external ids and episode data would make an unmapped sequel render as that prequel.
        val aniZip = currentEntryAniZipMapping(directAniZip)
        val isMovie = type.equals("movie", ignoreCase = true)
        val mappedSeason = aniZip?.mappedSeasonNumber()
        val externalFallbackId = aniZip?.imdbId()

        // With TMDB artwork on, a first season's logo comes from TMDB in the user's language and
        // replaces any other, so nothing else is put on screen ahead of it.
        val tmdbLogoFirst = tmdbReplacesLogo(aniZip)
        val earlyLogo = if (tmdbLogoFirst) null else AnimeTitleLogos.known(mediaId) ?: aniZip?.aniZipLogoUrl()
        var shownLogo: String? = null

        coroutineScope {
            // Everything past this point needs ids from ani.zip, so it cannot start any earlier —
            // but it is all optional polish. Shared with the MAL provider so the two cannot drift.
            val enrichedDeferred = async {
                val enrichment = loadAnimeEnrichment(
                    aniZip = aniZip,
                    anivioMedia = anivioMedia,
                    isMovie = isMovie,
                    expectedEpisodeCount = resolvedMedia.episodes,
                    nextAiringEpisodeNumber = resolvedMedia.nextAiringEpisode?.episode,
                ).copy(airingScheduleByEpisode = resolvedMedia.airingScheduleByEpisode())
                suspend fun findLogo() = AnimeTitleLogos.find(
                    aniListId = mediaId,
                    title = resolvedMedia.preferredTitle().orEmpty(),
                    year = resolvedMedia.seasonYear ?: resolvedMedia.startDate?.year,
                    isMovie = isMovie,
                    aniZip = aniZip,
                    anivioLogo = anivioMedia?.logoUrl,
                    askTmdb = !tmdbLogoFirst,
                )
                val logoDeferred = if (tmdbLogoFirst) null else async { findLogo() }
                val base = resolvedMedia.toMetaDetails(
                    itemId = id,
                    itemType = type,
                    aniZip = aniZip,
                    kitsuEpisodes = enrichment.kitsuEpisodes,
                    tvdbEpisodes = enrichment.tvdbEpisodes,
                    tvdbArtwork = enrichment.tvdbArtwork,
                    anivioMedia = anivioMedia,
                    logo = null,
                    mappedSeason = mappedSeason,
                    releaseFacts = releaseFacts,
                )
                val enriched = enrichWithTmdb(meta = base, aniZip = aniZip)
                enriched.logo?.let { AnimeTitleLogos.remember(mediaId, it) }
                enriched.copy(logo = enriched.logo ?: if (logoDeferred != null) logoDeferred.await() else findLogo())
            }

            // Raced rather than simply published early. Wave 1 alone already renders a complete-
            // looking page — AniList's record plus ani.zip's episode list — so waiting on TVDB,
            // Kitsu and TMDB before showing anything is what made a cold open feel slow. But when
            // those are all cached the enrichment lands in microseconds, and emitting a partial
            // first would make every revisit visibly swap its artwork. So: give the full result a
            // short head start, and only fall back to a partial paint if it does not make it.
            val settled = withTimeoutOrNull(PARTIAL_PAINT_BUDGET_MS) { enrichedDeferred.await() }
            if (settled != null) {
                return@coroutineScope AniListMetaResult(settled, externalFallbackId, media.isSummary)
            }

            shownLogo = earlyLogo.takeIf { onPartialMeta != null }
            onPartialMeta?.invoke(
                resolvedMedia.toMetaDetails(
                    itemId = id,
                    itemType = type,
                    aniZip = aniZip,
                    kitsuEpisodes = emptyMap(),
                    tvdbEpisodes = emptyMap(),
                    tvdbArtwork = TvdbArtwork(),
                    anivioMedia = anivioMedia,
                    logo = earlyLogo,
                    mappedSeason = mappedSeason,
                    releaseFacts = releaseFacts,
                ),
            )

            // A logo already on screen stays: swapping it for another source's version of the same
            // logo a second later reads as a glitch. Other pages then use the one shown here.
            val enriched = enrichedDeferred.await()
            shownLogo?.let { AnimeTitleLogos.remember(mediaId, it) }
            AniListMetaResult(
                meta = enriched.copy(logo = shownLogo ?: enriched.logo),
                externalFallbackId = externalFallbackId,
                isSummary = media.isSummary,
            )
        }
    }

    /** Whether [enrichWithTmdb] will ask TMDB for show artwork, and so for a logo. */
    private fun tmdbReplacesLogo(aniZip: AniZipResponse?): Boolean {
        val settings = TmdbSettingsRepository.snapshot()
        return settings.enabled && settings.hasApiKey && settings.useArtwork &&
            aniZip?.tmdbId() != null && !aniZip.isLaterSeason()
    }

    /** What to do with a saved record before asking AniList. */
    private enum class SavedCopy { CURRENT, SHOW_THEN_REFRESH, REFRESH_FIRST }

    private fun CachedMediaDetail.standing(now: Long): SavedCopy {
        // Which episodes are out rests on this record, so it is not served once an air date it was
        // waiting for has passed, or when it is a day old and still says "not released". Showing
        // the old answer first would hide an episode that has just come out.
        val isManga = detail.format?.uppercase() in MANGA_FORMATS
        val facts = detail.releaseFacts(checkedAtEpochMs = storedAtEpochMs)
        val hidesAnEpisode = !isManga && (
            facts.isOvertaken(now) || (!isFresh && facts.phase == ShowReleasePhase.NOT_YET_RELEASED)
            )
        return when {
            hidesAnEpisode -> SavedCopy.REFRESH_FIRST
            isFresh -> SavedCopy.CURRENT
            // Past its window but still usable. Render it now and revalidate behind the screen:
            // for an airing show the only fields that moved are the score and the next air date,
            // so blocking the whole details page on that trade is the wrong one — especially
            // when the request may be the one that trips the rate limit.
            else -> SavedCopy.SHOW_THEN_REFRESH
        }
    }

    /** The most recently read copy that will do: with [allowSummary], the full record or the short one. */
    private fun savedCopy(mediaId: Int, now: Long, allowSummary: Boolean): CachedMediaDetail? {
        val full = AniListMediaDetailDiskCache.peek(mediaId, now)
        if (!allowSummary) return full
        val summary = AniListMediaSummaryDiskCache.peek(mediaId, now) ?: return full
        return full?.takeIf { it.storedAtEpochMs >= summary.storedAtEpochMs } ?: summary
    }

    /**
     * Reads what is missing or out of date among [mediaIds] in as few requests as possible, ahead of a
     * walk that then asks for them one at a time. Waits only when some of them have to be read before
     * they can be shown.
     */
    suspend fun prefetchSummaries(mediaIds: Collection<Int>) = withContext(Dispatchers.Default) {
        if (summariesRefused) return@withContext
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        val due = mediaIds.distinct()
            .associateWith { savedCopy(it, now, allowSummary = true)?.standing(now) }
            .filterValues { it != SavedCopy.CURRENT }
        if (due.isEmpty()) return@withContext
        if (due.values.all { it == SavedCopy.SHOW_THEN_REFRESH }) {
            revalidate("${due.size} titles") { AniListMediaSummaries.load(due.keys) }
            return@withContext
        }
        try {
            AniListMediaSummaries.load(due.keys)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            // Each title is asked for on its own next, which is where a failure is handled.
            log.w(error) { "Reading ${due.size} titles together failed" }
            noteRefusal(error)
        }
    }

    private fun revalidate(what: String, read: suspend () -> Unit) {
        revalidationScope.launch(AniListBackgroundWork) {
            try {
                read()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                // Nothing to report: the screen already rendered from cache.
                log.d(error) { "Background revalidation of $what failed" }
                noteRefusal(error)
            }
        }
    }

    /**
     * Set when AniList answers but will not take the shared request. Titles are then read one at a time
     * for as long as the app runs, which costs more requests but always worked.
     */
    @kotlin.concurrent.Volatile
    private var summariesRefused = false

    private fun noteRefusal(error: Throwable) {
        val isRefusal = error is IllegalStateException && error !is CancellationException &&
            error !is AniListRateLimitedException && error !is AniListUnavailableException
        if (isRefusal) summariesRefused = true
    }

    /**
     * The one call here that spends AniList's small per-minute budget, so it is read from disk
     * whenever a fresh-enough copy exists.
     *
     * When the network attempt fails for a reason that is about capacity rather than the record —
     * a 429, or AniList being down — a stale cached copy is served instead of failing. That is the
     * difference between a details screen that renders slightly old scores and one that shows an
     * error and has to be retried.
     *
     * The copy comes back with the time it was read, because "not released yet" is only as good as the
     * record is recent.
     */
    private suspend fun fetchMediaDetail(
        mediaId: Int,
        isManga: Boolean,
        forceRefresh: Boolean,
        allowSummary: Boolean,
    ): CachedMediaDetail? {
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        var forceNetwork = forceRefresh
        if (!forceRefresh) {
            val cached = savedCopy(mediaId, now, allowSummary)
            when (cached?.standing(now)) {
                SavedCopy.CURRENT -> return cached
                SavedCopy.SHOW_THEN_REFRESH -> {
                    revalidate("Media $mediaId") {
                        requestMedia(mediaId, isManga, forceRefresh = true, allowSummary = allowSummary)
                    }
                    return cached
                }
                SavedCopy.REFRESH_FIRST -> forceNetwork = true
                null -> Unit
            }
        }

        fun stale() = AniListMediaDetailDiskCache.getStale(mediaId) ?: AniListMediaSummaryDiskCache.getStale(mediaId)
        return try {
            requestMedia(mediaId, isManga, forceNetwork, allowSummary)
        } catch (error: AniListRateLimitedException) {
            stale()?.also { log.i { "AniList throttled Media $mediaId; serving stale cached detail" } }
        } catch (error: AniListUnavailableException) {
            stale()
                ?.also { log.i { "AniList unavailable; serving stale cached detail for $mediaId" } }
                ?: throw error
        } catch (cancellation: CancellationException) {
            // Navigating away cancels this; swallowing it would leave the caller's scope confused.
            throw cancellation
        } catch (error: Throwable) {
            log.w(error) { "AniList Media $mediaId lookup failed" }
            stale()
        }
    }

    /** The network half of [fetchMediaDetail]. Throws on failure. */
    private suspend fun requestMedia(
        mediaId: Int,
        isManga: Boolean,
        forceRefresh: Boolean,
        allowSummary: Boolean,
    ): CachedMediaDetail? {
        if (allowSummary && !summariesRefused) {
            try {
                AniListMediaSummaries.load(listOf(mediaId))
                return AniListMediaSummaryDiskCache.peek(mediaId, EpisodeReleaseDatePlatform.nowEpochMs())
            } catch (error: IllegalStateException) {
                noteRefusal(error)
                if (error is CancellationException || !summariesRefused) throw error
            }
        }
        return requestMediaDetail(mediaId, isManga, forceRefresh)
    }

    /** Fetches, decodes and saves the full record. */
    private suspend fun requestMediaDetail(mediaId: Int, isManga: Boolean, forceRefresh: Boolean): CachedMediaDetail? {
        val data = AniListClient.query(
            query = "query { Media(id: $mediaId, type: ${if (isManga) "MANGA" else "ANIME"}) { $ANILIST_MEDIA_DETAIL_FIELDS } }",
            forceRefresh = forceRefresh,
        )
        val mediaObject = data["Media"] as? JsonObject ?: return null
        val detail = AniListClient.json.decodeFromJsonElement(AniListMediaDetail.serializer(), mediaObject)
        val readAt = EpisodeReleaseDatePlatform.nowEpochMs()
        AniListMediaDetailDiskCache.put(mediaId, detail, readAt)
        return CachedMediaDetail(detail = detail, isFresh = true, storedAtEpochMs = readAt)
    }

    private fun AniListMediaDetail.toMetaDetails(
        itemId: String,
        itemType: String,
        aniZip: AniZipResponse?,
        kitsuEpisodes: Map<Int, KitsuEpisode>,
        tvdbEpisodes: Map<Int, TvdbEpisode>,
        tvdbArtwork: TvdbArtwork,
        anivioMedia: AnivioMedia?,
        logo: String?,
        mappedSeason: Int?,
        releaseFacts: ShowReleaseFacts,
    ): MetaDetails {
        val staffEdges = staff?.edges.orEmpty()
        val animationStudios = studios?.nodes.orEmpty()
            .sortedByDescending { it.isAnimationStudio }
            .map { MetaCompany(name = it.name) }
        val recommendedTitles = aniListRecommendations()

        return MetaDetails(
            id = itemId,
            type = itemType,
            name = preferredTitle() ?: itemId,
            // TVDB's series poster is the show's, so it is only right for a first season or a film;
            // sequels get their season poster in enrichWithTmdb instead.
            poster = anivioMedia?.posterUrl
                ?: tvdbArtwork.posterUrl?.takeIf { mappedSeason == null || mappedSeason <= 1 }
                ?: coverImage?.extraLarge?.takeIf { it.isNotBlank() }
                ?: coverImage?.large?.takeIf { it.isNotBlank() },
            // Prefer the established artwork providers first; Anivio is the final fallback.
            background = tvdbArtwork.backgroundUrl
                ?: bannerImage?.takeIf { it.isNotBlank() }
                ?: aniZip?.fanartUrl()
                ?: anivioMedia?.backgroundUrl,
            logo = logo,
            description = description?.stripAniListMarkup(),
            releaseInfo = (seasonYear ?: startDate?.year)?.toString(),
            lastAirDate = endDate?.toIsoDateOrNull(),
            status = status?.humanizeAniListEnum(),
            imdbRating = averageScore?.takeIf { it > 0 }?.let { (it / 10.0).toString() },
            ratingSource = RatingSource.ANILIST,
            runtime = duration?.takeIf { it > 0 }?.let(::formatRuntimeFromMinutes),
            genres = genres,
            director = staffEdges.namesForRoles(DIRECTOR_ROLE_HINTS),
            writer = staffEdges.namesForRoles(WRITER_ROLE_HINTS),
            cast = characters?.edges.orEmpty().mapNotNull { edge ->
                val characterName = edge.node?.name?.full?.takeIf { it.isNotBlank() }
                val actor = edge.voiceActors.firstOrNull()
                val actorName = actor?.name?.full?.takeIf { it.isNotBlank() }
                when {
                    // Mirror the app's TMDB-sourced casts: the person on top, their role beneath.
                    actorName != null -> MetaPerson(
                        name = actorName,
                        role = characterName,
                        photo = actor.image?.large ?: actor.image?.medium,
                    )

                    characterName != null -> MetaPerson(
                        name = characterName,
                        photo = edge.node.image?.large ?: edge.node.image?.medium,
                    )

                    else -> null
                }
            },
            productionCompanies = animationStudios,
            country = countryOfOrigin?.takeIf { it.isNotBlank() },
            moreLikeThis = recommendedTitles,
            moreLikeThisSource = MoreLikeThisSource.ANILIST.takeIf { recommendedTitles.isNotEmpty() },
            relatedTitles = aniListRelations(),
            franchiseRelations = franchiseRelations(),
            animeReviews = aniListReviews(),
            hasScheduledVideos = nextAiringEpisode != null,
            animeEpisodeIds = AnimeEpisodeIds(
                aniListId = id,
                malId = idMal ?: aniZip?.takeIf { it.anilistId()?.toIntOrNull() == id }?.malId()?.toIntOrNull(),
            ),
            trailers = trailerOrNull(),
            links = externalLinks.mapNotNull { link ->
                val url = link.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = link.site?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MetaLink(name = name, category = "external", url = url)
            },
            videos = if (itemType.equals("movie", ignoreCase = true)) {
                emptyList()
            } else {
                buildVideos(
                    mediaId = id,
                    episodeCount = episodes,
                    aniZip = aniZip,
                    kitsuEpisodes = kitsuEpisodes,
                    tvdbEpisodes = tvdbEpisodes,
                    airingScheduleByEpisode = airingScheduleByEpisode(),
                    anivioMedia = anivioMedia,
                    seriesPoster = coverImage?.extraLarge ?: coverImage?.large,
                    seriesTitle = preferredTitle(),
                    releaseFacts = releaseFacts,
                )
            },
            releaseHold = releaseFacts.titleHold(),
        )
    }

    /** A reading-only detail record: it deliberately has no videos or playback enrichment. */
    private fun AniListMediaDetail.toMangaMetaDetails(itemId: String, itemType: String): MetaDetails {
        val staffEdges = staff?.edges.orEmpty()
        val recommendedTitles = aniListMangaRecommendations()
        return MetaDetails(
            id = itemId,
            type = itemType,
            name = preferredTitle() ?: itemId,
            poster = coverImage?.extraLarge?.takeIf { it.isNotBlank() } ?: coverImage?.large,
            background = bannerImage?.takeIf { it.isNotBlank() },
            description = description?.stripAniListMarkup(),
            releaseInfo = (seasonYear ?: startDate?.year)?.toString(),
            status = status?.humanizeAniListEnum(),
            imdbRating = averageScore?.takeIf { it > 0 }?.let { (it / 10.0).toString() },
            ratingSource = RatingSource.ANILIST,
            genres = genres,
            writer = staffEdges.namesForRoles(WRITER_ROLE_HINTS),
            productionCompanies = studios?.nodes.orEmpty().map { MetaCompany(name = it.name) },
            country = countryOfOrigin?.takeIf { it.isNotBlank() },
            moreLikeThis = recommendedTitles,
            moreLikeThisSource = MoreLikeThisSource.ANILIST.takeIf { recommendedTitles.isNotEmpty() },
            relatedTitles = aniListMangaRelations(),
            animeReviews = aniListReviews(),
            links = externalLinks.mapNotNull { link ->
                val url = link.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MetaLink(link.site?.takeIf { it.isNotBlank() } ?: "External link", "external", url)
            },
            mangaInfo = MangaInfo(format = format, chapters = chapters, volumes = volumes),
        )
    }

    /** Keep AniList authoritative and only fill metadata it does not provide. */
    private fun MetaDetails.enrichWithMangaBaka(mangaBaka: MangaBakaSeries?): MetaDetails {
        mangaBaka ?: return this
        val manga = mangaInfo ?: return this
        val authors = mangaBaka.authors.cleanNames()
        val artists = mangaBaka.artists.cleanNames()
        val publishers = mangaBaka.publishers.mapNotNull { it.name?.takeIf(String::isNotBlank) }.distinct()
        val externalLinks = mangaBaka.links.mapNotNull { link ->
            val url = link.url?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MetaLink(link.name?.takeIf(String::isNotBlank) ?: "Official link", link.type ?: "external", url)
        }
        return copy(
            description = description ?: mangaBaka.description?.stripAniListMarkup(),
            status = status ?: mangaBaka.status?.humanizeMangaBakaStatus(),
            country = country ?: mangaBaka.originalLanguage?.takeIf(String::isNotBlank),
            // Manga posters come from MangaBaka; AniList's cover stays as the fallback.
            poster = mangaBaka.coverUrl() ?: poster,
            writer = (writer + authors + artists).distinct(),
            productionCompanies = (productionCompanies + publishers.map(::MetaCompany)).distinctBy { it.name.lowercase() },
            links = (links + externalLinks).distinctBy { it.url },
            mangaInfo = manga.copy(
                chapters = manga.chapters ?: mangaBaka.totalChapters?.toIntOrNull(),
                volumes = manga.volumes ?: mangaBaka.finalVolume?.toIntOrNull(),
                authors = authors,
                artists = artists,
                publishers = publishers,
            ),
        )
    }

    private fun List<String>.cleanNames(): List<String> =
        map { it.trim() }.filter { it.isNotBlank() }.distinct()

    private fun String.humanizeMangaBakaStatus(): String =
        replace('_', ' ').replace('-', ' ').split(' ').filter { it.isNotBlank() }
            .joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.uppercaseChar() } }

    private fun AniListMediaDetail.aniListMangaRecommendations(): List<MetaPreview> =
        recommendations?.nodes.orEmpty()
            .filter { (it.rating ?: 0) >= 0 }
            .mapNotNull { it.mediaRecommendation }
            .filterNot { it.isAdult }
            .filter { it.format?.uppercase() in MANGA_FORMATS }
            .distinctBy { it.id }
            .mapNotNull { it.toMetaPreview() }
            .take(MAX_MORE_LIKE_THIS)

    private fun AniListMediaDetail.aniListMangaRelations(): List<MetaPreview> =
        relations?.edges.orEmpty()
            .filter { it.relationType?.uppercase() in RELATION_TYPES }
            .sortedBy { RELATION_TYPES.indexOf(it.relationType?.uppercase()) }
            .mapNotNull { it.node }
            .filterNot { it.isAdult }
            .filter { it.format?.uppercase() in MANGA_FORMATS }
            .distinctBy { it.id }
            .mapNotNull { it.toMetaPreview() }

    /**
     * "More like this" from AniList's own community recommendations.
     *
     * These used to come from TMDB, which meant the rail was filled with `tmdb:` ids. Nothing in an
     * AniList-first app can open one — there is no `tmdb:` branch in the details resolver ahead of
     * the addon path — so tapping a card led nowhere. AniList's recommendations are anime-aware,
     * arrive inside the `Media` query already being made, and carry canonical `anilist:` ids that
     * every screen in the app already handles.
     *
     * Negative ratings are dropped: the field is upvotes minus downvotes, so below zero means the
     * community actively rejected the suggestion. Adult titles are dropped too, matching the rest of
     * the catalog surfaces.
     */
    private fun AniListMediaDetail.aniListRecommendations(): List<MetaPreview> =        recommendations?.nodes.orEmpty()
            .filter { (it.rating ?: 0) >= 0 }
            .mapNotNull { it.mediaRecommendation }
            .filterNot { it.isAdult }
            // AniList's recommendation graph spans both anime and manga. A manga entry would map to
            // `series` and produce a card with no episodes and nothing to play behind it.
            .filterNot { it.format?.uppercase() in MANGA_FORMATS }
            .distinctBy { it.id }
            .mapNotNull { it.toMetaPreview() }
            .take(MAX_MORE_LIKE_THIS)

    /**
     * Prequels and sequels from AniList's relation graph, prequels first so the rail reads in story
     * order. Manga/novel sources are dropped (nothing to play) and each carries an `anilist:` id the
     * details resolver already opens.
     */
    private fun AniListMediaDetail.aniListRelations(): List<MetaPreview> =
        relations?.edges.orEmpty()
            .filter { it.relationType?.uppercase() in RELATION_TYPES }
            .sortedBy { RELATION_TYPES.indexOf(it.relationType?.uppercase()) }
            .mapNotNull { it.node }
            .filterNot { it.isAdult }
            .filterNot { it.format?.uppercase() in MANGA_FORMATS }
            .distinctBy { it.id }
            .mapNotNull { it.toMetaPreview() }

    /**
     * AniList community reviews, sorted by how many users found them helpful. A review needs both a
     * summary and a body to be worth showing — an empty card helps no one.
     */
    private fun AniListMediaDetail.aniListReviews(): List<AnimeReview> =
        reviews?.nodes.orEmpty()
            .mapNotNull { node ->
                val summary = node.summary?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val body = node.body?.stripAniListMarkup()?.trim()?.takeIf { it.isNotBlank() } ?: summary
                AnimeReview(
                    id = node.id?.toString() ?: return@mapNotNull null,
                    author = node.user?.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                    avatar = node.user.avatar?.large ?: node.user.avatar?.medium,
                    score = node.score?.takeIf { it in 1..100 },
                    summary = summary,
                    body = body,
                )
            }

    /**
     * One [MetaVideo] per AniList episode, enriched from ani.zip where it has a matching entry.
     * Walks `1..episodeCount` rather than ani.zip's key set, because ani.zip also carries specials
     * (under `S`-prefixed keys) and, for long-running shows, episodes beyond this AniList entry.
     */
    private fun buildVideos(
        mediaId: Int,
        episodeCount: Int?,
        aniZip: AniZipResponse?,
        kitsuEpisodes: Map<Int, KitsuEpisode>,
        tvdbEpisodes: Map<Int, TvdbEpisode>,
        airingScheduleByEpisode: Map<Int, Long>,
        anivioMedia: AnivioMedia?,
        seriesPoster: String?,
        seriesTitle: String?,
        releaseFacts: ShowReleaseFacts,
    ): List<MetaVideo> = buildEnrichedEpisodes(
        videoIdPrefix = "$ANILIST_ID_PREFIX$mediaId",
        episodeCount = episodeCount,
        enrichment = AnimeEnrichment(
            aniZip = aniZip,
            kitsuEpisodes = kitsuEpisodes,
            tvdbEpisodes = tvdbEpisodes,
            anivioMedia = anivioMedia,
            airingScheduleByEpisode = airingScheduleByEpisode,
            releaseFacts = releaseFacts,
        ),
        seriesPoster = seriesPoster,
        seriesTitle = seriesTitle,
        fallbackTitle = ::fallbackEpisodeTitle,
    )

    private suspend fun enrichWithTmdb(meta: MetaDetails, aniZip: AniZipResponse?): MetaDetails {
        val tmdbId = aniZip?.tmdbId() ?: return meta
        TmdbSettingsRepository.ensureLoaded()
        val settings = TmdbSettingsRepository.snapshot()
        // A key is the only hard requirement: "More like this" is always fetched, so switching the
        // enrichment toggle off narrows TMDB down to recommendations rather than turning it off.
        if (!settings.hasApiKey) return meta

        // AniList gives every anime season its own entry; TMDB models the whole run as one show, so
        // Re:ZERO season 4 and season 1 share themoviedb_id 65942. Anything season-shaped that TMDB
        // returns is therefore season 1's — episode lists, stills, air dates and show artwork alike.
        val mappedSeason = aniZip.mappedSeasonNumber()
        val tmdbSeason = aniZip.tmdbSeasonNumber()
        val isLaterSeason = aniZip.isLaterSeason()

        // AniList already supplied anime-aware recommendations with openable ids. Asking TMDB for its
        // own set would spend a request to produce `tmdb:` cards that then have to be discarded.
        val hasAniListRecommendations = meta.moreLikeThisSource == MoreLikeThisSource.ANILIST &&
            meta.moreLikeThis.isNotEmpty()

        if (!settings.enabled && hasAniListRecommendations) return meta

        val enriched = withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
            runCatching {
                TmdbMetadataService.enrichMeta(
                    meta = meta,
                    // ani.zip already resolved the TMDB id, so this skips the IMDb->TMDB round trip
                    // that TmdbService.ensureTmdbId would otherwise make.
                    fallbackItemId = "tmdb:$tmdbId",
                    settings = if (!settings.enabled) recommendationsOnly(settings) else settings.copy(
                        useMoreLikeThis = settings.useMoreLikeThis && !hasAniListRecommendations,
                        // TMDB's trailer lookup is the most expensive thing in this whole enrichment:
                        // `/videos`, then a second `/tv/{id}` purely to count seasons, then one
                        // `/season/{n}/videos` per season — seven requests for a four-season show.
                        // AniList already handed us the show's trailer, so only pay that when it did
                        // not.
                        useTrailers = settings.useTrailers && meta.trailers.isEmpty(),
                        // ani.zip is keyed on the AniList id, so its episodes are season-correct and
                        // already populated. TMDB would be asked for season 1 regardless, because
                        // MetaVideo.season stays 1 to keep episode ids stable for stream lookups.
                        useEpisodes = false,
                        useSeasonPosters = false,
                        useReleaseDates = false,
                        // Show-level artwork is fine for a first season or a film, wrong for a sequel.
                        useArtwork = settings.useArtwork && !isLaterSeason,
                    ),
                )
            }.onFailure { error ->
                log.w(error) { "TMDB enrichment failed for ${meta.id}" }
            }.getOrNull()
        } ?: return meta

        // TMDB overwrites two fields outright that AniList should own here: the title (so the
        // details page matches the row the user tapped) and the production companies (TMDB lists
        // anime licensors and distributors; AniList names the actual animation studio).
        val merged = enriched.copy(
            name = meta.name,
            // TMDB's status is the whole show's, so a season that has only been announced would read
            // "Returning Series".
            status = if (meta.releaseHold != null) meta.status else enriched.status,
            productionCompanies = mergeCompanies(meta.productionCompanies, enriched.productionCompanies),
            // Belt and braces alongside the disabled toggle above: whatever TMDB returned, the
            // AniList rail is the one with ids this app can open.
            moreLikeThis = if (hasAniListRecommendations) meta.moreLikeThis else enriched.moreLikeThis,
            moreLikeThisSource = if (hasAniListRecommendations) {
                MoreLikeThisSource.ANILIST
            } else {
                enriched.moreLikeThisSource
            },
        )

        if (!isLaterSeason || !settings.enabled) return merged

        // Sequels still deserve a high-resolution poster, and this is the other thing TVDB is best
        // at: the season's own key art, filtered to Aired Order. TMDB's season endpoint is the
        // fallback, then AniList's ~460px cover.
        val seasonPoster = withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
            mappedSeason?.takeIf { it > 1 }?.let { season ->
                aniZip.tvdbId()?.let { seriesId ->
                    TvdbClient.seasonPosterUrl(seriesId = seriesId, seasonNumber = season)
                }
            } ?: tmdbSeason?.takeIf { it > 1 }?.let { season ->
                TmdbArtworkSource.seasonPosterUrl(
                    tmdbId = tmdbId,
                    seasonNumber = season,
                    language = settings.language,
                )
            }
        }
        return if (seasonPoster == null) merged else merged.copy(poster = seasonPoster)
    }

    /**
     * Everything off except recommendations, for when the user has TMDB enrichment switched off but
     * still wants a "More like this" row.
     */
    private fun recommendationsOnly(settings: TmdbSettings): TmdbSettings = TmdbSettings(
        enabled = true,
        apiKey = settings.apiKey,
        language = settings.language,
        useTrailers = false,
        useArtwork = false,
        useBasicInfo = false,
        useDetails = false,
        useReleaseDates = false,
        useCredits = false,
        useProductions = false,
        useNetworks = false,
        useEpisodes = false,
        useSeasonPosters = false,
        useMoreLikeThis = true,
        useCollections = false,
    )

    /** AniList studios first, then any TMDB company we did not already have — TMDB carries logos. */
    private fun mergeCompanies(
        preferred: List<MetaCompany>,
        extra: List<MetaCompany>,
    ): List<MetaCompany> {
        if (preferred.isEmpty()) return extra
        val merged = linkedMapOf<String, MetaCompany>()
        preferred.forEach { company -> merged[company.name.lowercase()] = company }
        extra.forEach { company ->
            val key = company.name.lowercase()
            val existing = merged[key]
            merged[key] = existing?.copy(
                logo = existing.logo ?: company.logo,
                tmdbId = existing.tmdbId ?: company.tmdbId,
            ) ?: company
        }
        return merged.values.toList()
    }

    private fun AniListMediaDetail.preferredTitle(): String? =
        title?.english?.takeIf { it.isNotBlank() }
            ?: title?.romaji?.takeIf { it.isNotBlank() }
            ?: title?.nativeTitle?.takeIf { it.isNotBlank() }

    /** Only YouTube trailers — the player's trailer resolver does not handle other sites. */
    private fun AniListMediaDetail.trailerOrNull(): List<MetaTrailer> {
        val key = trailer?.id?.takeIf { it.isNotBlank() } ?: return emptyList()
        if (!trailer.site.equals("youtube", ignoreCase = true)) return emptyList()
        return listOf(
            MetaTrailer(
                id = key,
                key = key,
                name = preferredTitle().orEmpty(),
                site = "YouTube",
                official = true,
            ),
        )
    }

    private fun List<AniListStaffEdge>.namesForRoles(hints: List<String>): List<String> =
        filter { edge ->
            val role = edge.role?.lowercase() ?: return@filter false
            hints.any { role.contains(it) } && NON_PRINCIPAL_ROLE_HINTS.none { role.contains(it) }
        }
            .mapNotNull { it.node?.name?.full?.takeIf { name -> name.isNotBlank() } }
            .distinct()

    /** `NOT_YET_RELEASED` -> `Not Yet Released`. */
    private fun String.humanizeAniListEnum(): String =
        split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.lowercase().replaceFirstChar { it.uppercaseChar() }
            }
            .ifBlank { this }

    private fun fallbackEpisodeTitle(number: Int): String =
        runBlocking { getString(Res.string.anilist_episode_fallback_title, number) }
}

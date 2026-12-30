package com.nuvio.app.core.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One `api.ani.zip/mappings` document: external ids, series artwork, and per-episode metadata
 * (TVDB-sourced titles, overviews, stills, air dates and runtimes) keyed by episode number.
 *
 * Regular episodes use numeric keys ("1", "2", …); specials and OVAs use `S`-prefixed keys, so
 * walking `1..episodeCount` naturally skips them.
 */
@Serializable
data class AniZipResponse(
    val episodes: Map<String, AniZipEpisode> = emptyMap(),
    val episodeCount: Int? = null,
    val specialCount: Int? = null,
    val images: List<AniZipImage> = emptyList(),
    val mappings: JsonObject? = null,
    /**
     * Seasons taken from Fribb's anime-lists when ani.zip had no link of its own; see
     * [mergeFribbFallback]. Never part of ani.zip's document, so never written to its disk cache.
     */
    @Transient val fallback: FallbackSeasonMapping? = null,
)

@Serializable
data class AniZipEpisode(
    val tvdbShowId: Int? = null,
    val tvdbId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val absoluteEpisodeNumber: Int? = null,
    /**
     * Values are nullable: ani.zip emits `"title": {"en": null}` for episodes that have an air date
     * but no title yet. A non-null `String` here fails the whole document's decode, which silently
     * costs that title its episode metadata *and* its artwork — observed on 8 of 8 hero items,
     * because currently-airing shows always have unaired episodes.
     */
    val title: Map<String, String?> = emptyMap(),
    val airDate: String? = null,
    /** ani.zip emits both spellings depending on the source record. */
    @SerialName("airdate") val airDateAlt: String? = null,
    val airDateUtc: String? = null,
    val runtime: Int? = null,
    val length: Int? = null,
    val overview: String? = null,
    val summary: String? = null,
    val image: String? = null,
    val episode: String? = null,
    /** Arrives as a quoted decimal, e.g. "8.19". */
    val rating: String? = null,
) {
    val displayTitle: String?
        get() = title["en"]?.takeIf { it.isNotBlank() }
            ?: title["x-jat"]?.takeIf { it.isNotBlank() }
            ?: title["ja"]?.takeIf { it.isNotBlank() }

    val overviewText: String?
        get() = overview?.takeIf { it.isNotBlank() } ?: summary?.takeIf { it.isNotBlank() }

    val runtimeMinutes: Int?
        get() = (runtime ?: length)?.takeIf { it > 0 }

    val releasedDate: String?
        get() = airDateUtc?.takeIf { it.isNotBlank() }
            ?: airDate?.takeIf { it.isNotBlank() }
            ?: airDateAlt?.takeIf { it.isNotBlank() }

    val ratingValue: Double?
        get() = rating?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 }
}

@Serializable
data class AniZipImage(
    /** Banner, Poster, Fanart or Clearlogo. */
    val coverType: String? = null,
    val url: String? = null,
)

/** ani.zip mixes quoted and unquoted ids (`"1429"` vs `267440`), so read the primitive's content. */
private fun JsonObject?.idString(key: String): String? =
    (this?.get(key) as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotBlank() && it != "null" }

fun AniZipResponse.tmdbId(): String? = mappings.idString("themoviedb_id")

fun AniZipResponse.tvdbId(): String? = mappings.idString("thetvdb_id")

fun AniZipResponse.imdbId(): String? = mappings.idString("imdb_id")

fun AniZipResponse.malId(): String? = mappings.idString("mal_id")

fun AniZipResponse.kitsuId(): String? = mappings.idString("kitsu_id")

fun AniZipResponse.anilistId(): String? = mappings.idString("anilist_id")

/** ani.zip's `type`, e.g. "TV" or "MOVIE". */
fun AniZipResponse.mappedType(): String? = mappings.idString("type")

fun AniZipResponse.artworkUrl(coverType: String): String? =
    images.firstOrNull { it.coverType.equals(coverType, ignoreCase = true) }
        ?.url
        ?.takeIf { it.isNotBlank() }

/** Transparent title art, accepting the common TVDB/Fanart spelling variants. */
fun AniZipResponse.logoUrl(): String? = listOf(
    "Clearlogo",
    "HDTVLogo",
    "Logo",
    "HDMovieLogo",
    "MovieLogo",
).asSequence().mapNotNull(::artworkUrl).firstOrNull()

/** TVDB clear logo — kept as a compatibility alias for existing callers. */
fun AniZipResponse.clearLogoUrl(): String? = logoUrl()

fun AniZipResponse.fanartUrl(): String? = artworkUrl("Fanart")

/**
 * Which TVDB/TMDB season this AniList entry actually is.
 *
 * AniList gives every season its own entry while TMDB and TVDB model a multi-season anime as one
 * show, so `themoviedb_id` is identical for Re:ZERO season 1 and season 4. This is the only signal
 * that says which season an entry maps to — without it, anything asked of TMDB comes back as
 * season 1's data. Taken as the most common value across the regular episodes, ignoring specials.
 */
fun AniZipResponse.mappedSeasonNumber(): Int? = episodeDerivedSeason() ?: fallback?.tvdbSeason

/**
 * The TMDB season to ask for. ani.zip's TMDB id has always been read with its TheTVDB season, which
 * usually matches; a TMDB id borrowed from Fribb's list comes with its own TMDB season.
 */
fun AniZipResponse.tmdbSeasonNumber(): Int? = fallback?.tmdbSeason ?: mappedSeasonNumber()

/**
 * Whether show-level artwork (a series poster, backdrop or logo from TheTVDB or TMDB) would belong
 * to an earlier season than this entry.
 */
fun AniZipResponse.isLaterSeason(): Boolean =
    if (startsWithTheShow()) {
        (fallback?.tmdbSeason ?: 1) > 1
    } else {
        (mappedSeasonNumber() ?: 1) > 1 || (tmdbSeasonNumber() ?: 1) > 1
    }

/** Whether this entry is known to be the show's start, so that show-level artwork is its own. */
fun AniZipResponse.isFirstSeason(): Boolean =
    !isLaterSeason() && (startsWithTheShow() || mappedSeasonNumber() == 1)

/**
 * Whether the entry opens with the show's very first episodes.
 *
 * AniList files a long runner such as One Piece as one entry where TheTVDB cuts it into twenty-odd
 * seasons. Its most common season is then merely its longest arc, and going by that gave the whole
 * show one arc's poster. A sequel never holds the show's first episode; three are asked for, so that
 * one mislabelled episode does not make a sequel look like the start.
 */
private fun AniZipResponse.startsWithTheShow(): Boolean =
    (1..3).all { number ->
        episodes[number.toString()]?.let { it.seasonNumber == 1 && (it.episodeNumber ?: number) == number } == true
    }

/** The season ani.zip's own episode list maps this entry to, ignoring any fallback. */
internal fun AniZipResponse.episodeDerivedSeason(): Int? =
    episodes
        .filterKeys { key -> key.toIntOrNull() != null }
        .values
        .mapNotNull { it.seasonNumber }
        .takeIf { it.isNotEmpty() }
        ?.groupingBy { it }
        ?.eachCount()
        ?.maxByOrNull { (_, count) -> count }
        ?.key

/**
 * Whether a document found by MAL id may stand in for AniList entry [aniListId].
 *
 * MAL, like AniList, gives every season or cour its own id, so a MAL hit is normally this same
 * entry — and its AniList id is usually absent, which is exactly why the AniList lookup missed.
 * When it does name a different AniList id, the two databases disagree about which entry this is,
 * and using it would render another season's episodes and external ids under this title.
 */
internal fun AniZipResponse.isMalFallbackFor(aniListId: Int): Boolean {
    val mapped = anilistId() ?: return true
    return mapped.toIntOrNull() == aniListId
}

/**
 * A body that is not a mappings document (an error object, say) still decodes — to all defaults —
 * because unknown keys are ignored. It carries nothing to enrich with.
 */
private fun AniZipResponse.isEmptyDocument(): Boolean =
    mappings == null && episodes.isEmpty() && images.isEmpty()

/** How one ani.zip request ended; lets the MAL fallback tell a miss from an outage. */
internal sealed interface AniZipLookup {
    data class Found(val response: AniZipResponse) : AniZipLookup

    /** ani.zip answered without a usable document, e.g. a 404 for an id it has not mapped. */
    data object Missing : AniZipLookup

    /** No answer at all (offline, DNS, timeout, cancelled): another id would fare no better. */
    data object Unreachable : AniZipLookup
}

/**
 * Whether a failed request still got an answer from ani.zip. The platform HTTP helpers report a
 * non-2xx status or an empty body as [IllegalStateException] and a malformed body surfaces as
 * kotlinx.serialization's [IllegalArgumentException]; transport failures are I/O exceptions.
 * Cancellation is an [IllegalStateException] on the JVM, so it is ruled out first.
 */
internal fun Throwable.isAnswerFromAniZip(): Boolean =
    this !is CancellationException && (this is IllegalStateException || this is IllegalArgumentException)

/**
 * The decision behind [AniZipClient.mappingsWithMalFallback], with the requests passed in so it can
 * be tested without a network.
 *
 * [malId] is only invoked once the AniList lookup has missed, and no MAL request is made when the
 * first one got no answer at all — the same host would only time out a second time.
 */
internal suspend fun resolveWithMalFallback(
    aniListId: Int,
    byAniListId: suspend () -> AniZipLookup,
    byMalId: suspend (Int) -> AniZipResponse?,
    malId: suspend () -> Int?,
): AniZipResponse? {
    val direct = byAniListId()
    if (direct is AniZipLookup.Found && !direct.response.isEmptyDocument()) return direct.response
    if (direct is AniZipLookup.Unreachable) return null

    // Missing, or a document with nothing in it: kept as the answer if the MAL index has no better one.
    val emptyDirect = (direct as? AniZipLookup.Found)?.response
    val resolvedMalId = malId()?.takeIf { it > 0 } ?: return emptyDirect
    return byMalId(resolvedMalId)?.takeIf { it.isMalFallbackFor(aniListId) } ?: emptyDirect
}

object AniZipClient {
    private const val ENDPOINT = "https://api.ani.zip/mappings"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    private const val CACHE_MAX_ENTRIES = 48

    private val log = Logger.withTag("AniZipClient")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val cacheMutex = Mutex()
    private val cache = linkedMapOf<String, CachedMappings>()

    /** Returns null rather than throwing — every caller treats ani.zip as best-effort enrichment. */
    suspend fun mappings(anilistId: Int, forceRefresh: Boolean = false): AniZipResponse? =
        mappingsByQuery("anilist_id", anilistId, forceRefresh)

    /**
     * [mappings], falling back to ani.zip's MAL index when its AniList index has no document.
     *
     * ani.zip can know a newly announced or just-started show by `mal_id` while `anilist_id` still
     * misses, which leaves its details page without episode titles, stills or the TMDB/TVDB hop.
     * [malId] is only invoked after that miss, so a caller still waiting on AniList's record for the
     * MAL id can start this in parallel and pay nothing on the common path. The MAL document is
     * cached under its own key and only used when it does not name another AniList entry.
     */
    suspend fun mappingsWithMalFallback(
        anilistId: Int,
        forceRefresh: Boolean = false,
        malId: suspend () -> Int?,
    ): AniZipResponse? {
        if (anilistId <= 0) return null
        return resolveWithMalFallback(
            aniListId = anilistId,
            byAniListId = { lookup("anilist_id", anilistId, forceRefresh) },
            byMalId = { id -> mappingsByMalId(id, forceRefresh) },
            malId = malId,
        )
    }

    /**
     * ani.zip's document for AniList entry [anilistId], with the TheTVDB, TMDB and Kitsu links it
     * lacks filled in from Fribb's anime-lists, as [mergeFribbFallback] describes.
     *
     * Fribb's list is only consulted when ani.zip has no TheTVDB or no TMDB link, or gave no answer
     * at all — a new season ani.zip has not linked yet, or ani.zip being down. [malId] is read only
     * then too, and may be the same lookup [mappingsWithMalFallback] already awaited.
     */
    suspend fun mappingsWithFallbacks(
        anilistId: Int,
        isMovie: Boolean,
        forceRefresh: Boolean = false,
        malId: (suspend () -> Int?)? = null,
    ): AniZipResponse? {
        if (anilistId <= 0) return null
        val aniZip = if (malId != null) {
            mappingsWithMalFallback(anilistId, forceRefresh, malId)
        } else {
            mappings(anilistId, forceRefresh)
        }
        return withFribbFallback(aniZip, anilistId, isMovie) { malId?.invoke() }
    }

    /** [mappingsWithFallbacks] for a document already in hand, e.g. one found by MAL id. */
    suspend fun withFribbFallback(
        aniZip: AniZipResponse?,
        anilistId: Int?,
        isMovie: Boolean,
        malId: suspend () -> Int? = { null },
    ): AniZipResponse? {
        // Nothing to add: both links are there and ani.zip's episodes already say which season this
        // is (a film needs no season, and never borrows a TheTVDB id).
        val complete = aniZip != null && aniZip.tmdbId() != null &&
            (isMovie || (aniZip.tvdbId() != null && aniZip.episodeDerivedSeason() != null))
        if (complete) return aniZip
        val knownMal = aniZip?.malId()?.toIntOrNull() ?: runCatching { malId() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        val knownAniList = anilistId?.takeIf { it > 0 }
        if (knownAniList == null && knownMal == null) return aniZip
        val entry = FribbAnimeLists.find(knownAniList, knownMal)
        return mergeFribbFallback(aniZip, entry, knownAniList, isMovie)
    }

    /** Reverse mapping used by the MAL fallback to retain canonical `anilist:` ids. */
    suspend fun mappingsByMalId(malId: Int, forceRefresh: Boolean = false): AniZipResponse? =
        mappingsByQuery("mal_id", malId, forceRefresh)

    /** Reverse mapping for Kitsu-sourced rows, so their items share ids with the rest of the app. */
    suspend fun mappingsByKitsuId(kitsuId: Int, forceRefresh: Boolean = false): AniZipResponse? =
        mappingsByQuery("kitsu_id", kitsuId, forceRefresh)

    private suspend fun mappingsByQuery(
        key: String,
        id: Int,
        forceRefresh: Boolean,
    ): AniZipResponse? = (lookup(key, id, forceRefresh) as? AniZipLookup.Found)?.response

    private suspend fun lookup(
        key: String,
        id: Int,
        forceRefresh: Boolean,
    ): AniZipLookup {
        if (id <= 0) return AniZipLookup.Missing
        val cacheKey = "$key:$id"

        if (!forceRefresh) {
            cacheMutex.withLock {
                cache[cacheKey]?.takeIf { nowMs() - it.storedAtMs <= CACHE_TTL_MS }
            }?.let { return AniZipLookup.Found(it.response) }

            // Disk fallback, so a cold start does not re-fetch mappings it already had. Promoted
            // into memory so repeat hits in this process skip the decode.
            AniZipDiskCache.get(cacheKey, nowMs())?.let { stored ->
                cacheMutex.withLock {
                    cache.remove(cacheKey)
                    cache[cacheKey] = CachedMappings(stored, nowMs())
                    while (cache.size > CACHE_MAX_ENTRIES) cache.remove(cache.keys.first())
                }
                return AniZipLookup.Found(stored)
            }
        }

        return runCatching {
            val payload = httpGetTextWithHeaders(
                url = "$ENDPOINT?$key=$id",
                headers = mapOf("User-Agent" to "Anivio", "Accept" to "application/json"),
            )
            json.decodeFromString<AniZipResponse>(payload)
        }.onSuccess { response ->
            cacheMutex.withLock {
                cache.remove(cacheKey)
                cache[cacheKey] = CachedMappings(response, nowMs())
                while (cache.size > CACHE_MAX_ENTRIES) cache.remove(cache.keys.first())
            }
            AniZipDiskCache.put(cacheKey, response, nowMs())
        }.fold(
            onSuccess = { response -> AniZipLookup.Found(response) },
            onFailure = { error ->
                log.w(error) { "ani.zip mappings failed for $key=$id" }
                if (error.isAnswerFromAniZip()) AniZipLookup.Missing else AniZipLookup.Unreachable
            },
        )
    }

    private fun nowMs(): Long = EpisodeReleaseDatePlatform.nowEpochMs()

    private data class CachedMappings(val response: AniZipResponse, val storedAtMs: Long)
}

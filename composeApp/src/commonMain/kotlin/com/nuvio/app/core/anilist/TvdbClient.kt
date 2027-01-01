package com.nuvio.app.core.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

@Serializable
data class TvdbEpisode(
    val number: Int,
    val seasonNumber: Int?,
    val title: String? = null,
    val overview: String? = null,
    val imageUrl: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
)

/** Best-scored artwork per slot, chosen from everything TVDB offers for the title. */
data class TvdbArtwork(
    val posterUrl: String? = null,
    val backgroundUrl: String? = null,
    val clearLogoUrl: String? = null,
    /** For the home banner: the best poster without a printed title, and the best one with. */
    val posters: List<PosterArt> = emptyList(),
)

fun TvdbArtwork.hasArtwork(): Boolean =
    !posterUrl.isNullOrBlank() || !backgroundUrl.isNullOrBlank() || !clearLogoUrl.isNullOrBlank()

/**
 * Minimal TheTVDB v4 client, for the two things TVDB does better than anything else in this app:
 * per-season posters, and episode lists that already carry `seasonNumber`.
 *
 * The id usually comes from `api.ani.zip`, but a title search is used when ani.zip has no mapping,
 * so TVDB still wins for artwork on titles ani.zip does not know. It also fixes ani.zip's
 * frequently-null English episode titles, and replaces the inferred-then-patched TMDB season poster
 * with the season's own key art.
 *
 * Auth is a single `POST /login` with the project key — no PIN, since this is not a user-supported
 * key — returning a bearer token good for about a month, cached here for a day.
 */
object TvdbClient {
    private const val BASE_URL = "https://api4.thetvdb.com/v4"

    /** Artwork type ids from `/artwork/types`: 2 poster, 3 background, 23 clear logo. */
    private const val TYPE_POSTER = 2
    private const val TYPE_SEASON_POSTER = 7
    private const val TYPE_MOVIE_POSTER = 14
    private const val TYPE_BACKGROUND = 3
    private const val TYPE_CLEARLOGO = 23

    /** TVDB seasons come in several orderings under the same number; this is the one we want. */
    private const val AIRED_ORDER = "Aired Order"

    /** TVDB takes posters at 680x1000 only. */
    private const val POSTER_WIDTH = 680

    private const val TOKEN_TTL_MS = 24 * 60 * 60 * 1000L

    /** Single-entry cache, so the key is a constant. */
    private const val TOKEN_CACHE_KEY = "tvdb_bearer"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    private const val CACHE_MAX_ENTRIES = 32
    private const val SEARCH_LIMIT = 10

    private val log = Logger.withTag("TvdbClient")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val tokenMutex = Mutex()
    private var token: String? = null
    private var tokenFetchedAtMs = 0L

    private val cacheMutex = Mutex()
    private val seasonPosters = linkedMapOf<String, CachedValue<String?>>()
    private val episodeCache = linkedMapOf<String, CachedValue<List<TvdbEpisode>>>()
    private val artworkCache = linkedMapOf<String, CachedValue<TvdbArtwork>>()
    /** A blank id records that TVDB answered and had no match. */
    private val searchCache = linkedMapOf<String, CachedValue<String>>()

    /**
     * Best series artwork TVDB has, one request for all slots.
     *
     * `api.ani.zip` exposes exactly one image per type; this endpoint returns everything — 34
     * posters, 32 backgrounds and 3 clear logos for Re:ZERO — so the pick can be by score and
     * language instead of taking whatever ani.zip chose.
     *
     * Null means TVDB gave no answer (offline, throttled, down), which callers must not remember as
     * "this title has no artwork". An empty [TvdbArtwork] is a real answer.
     */
    suspend fun seriesArtwork(seriesId: String): TvdbArtwork? {
        if (!TvdbSettingsRepository.isConfigured || seriesId.isBlank()) return TvdbArtwork()
        return artwork(
            cacheKey = seriesId,
            path = "/series/$seriesId/artworks",
            label = "series/$seriesId",
        )
    }

    /**
     * Movie artwork for titles ani.zip only knows as a film. The extended record carries the same
     * `artworks` array as the series endpoint, including clear-logo type 23. Null as [seriesArtwork].
     *
     * [movieId] must be a TVDB *movie* id. Movies and series are numbered separately, so a series id
     * passed here answers with some unrelated film.
     */
    suspend fun movieArtwork(movieId: String): TvdbArtwork? {
        if (!TvdbSettingsRepository.isConfigured || movieId.isBlank()) return TvdbArtwork()
        return artwork(
            cacheKey = "movie:$movieId",
            path = "/movies/$movieId/extended",
            label = "movie/$movieId",
        )
    }

    private suspend fun artwork(cacheKey: String, path: String, label: String): TvdbArtwork? {
        cacheMutex.withLock {
            artworkCache[cacheKey]?.takeIf { nowMs() - it.storedAtMs <= CACHE_TTL_MS }
        }?.let { return it.value }

        // Artwork is effectively immutable once published, so a full disk copy is trusted for far
        // longer than the in-memory TTL. This is what stops logos being re-fetched every launch.
        TvdbArtworkDiskCache.get(cacheKey, nowMs())?.let { stored ->
            cacheMutex.withLock {
                artworkCache.remove(cacheKey)
                artworkCache[cacheKey] = CachedValue(stored, nowMs())
                while (artworkCache.size > CACHE_MAX_ENTRIES) artworkCache.remove(artworkCache.keys.first())
            }
            return stored
        }

        val resolved = runCatching {
            val payload = authorizedGet(path)
            val artworks = json.decodeFromString<TvdbArtworksResponse>(payload)
                .data
                ?.artworks
                .orEmpty()

            TvdbArtwork(
                // Posters carry burnt-in titles, so an English one beats a Japanese one.
                posterUrl = artworks.best(TYPE_POSTER, preferEnglish = true),
                // Backgrounds are usually textless (`language: null`), which is what we want behind
                // the app's own title treatment.
                backgroundUrl = artworks.best(TYPE_BACKGROUND, preferEnglish = false),
                clearLogoUrl = artworks.best(TYPE_CLEARLOGO, preferEnglish = true),
                posters = artworks.posterArt(TYPE_POSTER, TYPE_MOVIE_POSTER),
            )
        }.onFailure { error ->
            // Leaving the screen mid-request is not an answer either, and must not be cached as one.
            if (error is CancellationException) throw error
            log.w(error) { "TVDB artwork lookup failed for $label" }
        }.getOrNull() ?: return TvdbArtworkDiskCache.getStale(cacheKey, nowMs())

        cacheMutex.withLock {
            artworkCache.remove(cacheKey)
            artworkCache[cacheKey] = CachedValue(resolved, nowMs())
            while (artworkCache.size > CACHE_MAX_ENTRIES) artworkCache.remove(artworkCache.keys.first())
        }
        TvdbArtworkDiskCache.put(cacheKey, resolved, nowMs())
        return resolved
    }

    /**
     * Highest score wins within the preferred language tier. TVDB scores run in the 100000s, and
     * `language` is null for textless art.
     */
    private fun List<TvdbArtworkEntry>.best(type: Int, preferEnglish: Boolean): String? {
        val candidates = filter { it.type == type && !it.image.isNullOrBlank() }
        if (candidates.isEmpty()) return null

        val tiers = if (preferEnglish) {
            listOf({ e: TvdbArtworkEntry -> e.language == "eng" }, { e -> e.language == null }, { _ -> true })
        } else {
            listOf({ e: TvdbArtworkEntry -> e.language == null }, { e -> e.language == "eng" }, { _ -> true })
        }
        tiers.forEach { matches ->
            candidates.filter(matches)
                .maxByOrNull { it.score ?: 0L }
                ?.image
                ?.let(::absoluteArtworkUrl)
                ?.let { return it }
        }
        return null
    }

    /**
     * Posters for the home banner. Artwork with words on it carries their language, but only by hand,
     * so a wrongly tagged one can still slip through.
     */
    private fun List<TvdbArtworkEntry>.posterArt(vararg types: Int): List<PosterArt> =
        filter { entry -> types.any { it == entry.type } }
            .sortedWith(
                compareByDescending<TvdbArtworkEntry> { it.language == "eng" }.thenByDescending { it.score ?: 0L },
            )
            .mapNotNull { entry ->
                PosterArt(
                    url = entry.image?.let(::absoluteArtworkUrl) ?: return@mapNotNull null,
                    width = entry.width?.takeIf { it > 0 } ?: POSTER_WIDTH,
                    hasTitle = !entry.language.isNullOrBlank() || entry.includesText == true,
                )
            }
            .bestOfEachKind()

    /**
     * One aired-order season's own posters, for the home banner. Null when TVDB gave no answer; empty
     * when it has no such season or no posters for it.
     */
    suspend fun seasonPosters(seriesId: String, seasonNumber: Int): List<PosterArt>? {
        if (!TvdbSettingsRepository.isConfigured || seriesId.isBlank()) return emptyList()
        return runCatching {
            val season = json.decodeFromString<TvdbSeriesExtendedResponse>(authorizedGet("/series/$seriesId/extended"))
                .data?.seasons.orEmpty()
                .firstOrNull { it.number == seasonNumber && it.type?.name == AIRED_ORDER }
            val id = season?.id ?: return@runCatching emptyList()
            json.decodeFromString<TvdbSeasonExtendedResponse>(authorizedGet("/seasons/$id/extended"))
                .data?.artwork.orEmpty()
                .posterArt(TYPE_SEASON_POSTER)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TVDB season artwork lookup failed for series/$seriesId season $seasonNumber" }
            null
        }
    }

    /** Poster for one aired-order season, or null when TVDB has none. */
    suspend fun seasonPosterUrl(seriesId: String, seasonNumber: Int): String? {
        if (!TvdbSettingsRepository.isConfigured || seriesId.isBlank()) return null
        val cacheKey = "$seriesId:$seasonNumber"

        cacheMutex.withLock {
            seasonPosters[cacheKey]?.takeIf { nowMs() - it.storedAtMs <= CACHE_TTL_MS }
        }?.let { return it.value }

        val resolved = runCatching {
            val payload = authorizedGet("/series/$seriesId/extended")
            json.decodeFromString<TvdbSeriesExtendedResponse>(payload)
                .data
                ?.seasons
                .orEmpty()
                .firstOrNull { season ->
                    season.number == seasonNumber && season.type?.name == AIRED_ORDER
                }
                ?.image
                ?.let(::absoluteArtworkUrl)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TVDB season poster lookup failed for series/$seriesId season $seasonNumber" }
            return null
        }

        cacheMutex.withLock {
            seasonPosters.remove(cacheKey)
            seasonPosters[cacheKey] = CachedValue(resolved, nowMs())
            while (seasonPosters.size > CACHE_MAX_ENTRIES) seasonPosters.remove(seasonPosters.keys.first())
        }
        return resolved
    }

    /**
     * Every episode of the show, all seasons and specials together. The numbering is TVDB's own, so
     * callers match on season *and* episode number. Empty when TVDB has none or did not answer.
     */
    suspend fun episodes(seriesId: String): List<TvdbEpisode> {
        if (!TvdbSettingsRepository.isConfigured || seriesId.isBlank()) return emptyList()

        cacheMutex.withLock {
            episodeCache[seriesId]?.takeIf { nowMs() - it.storedAtMs <= CACHE_TTL_MS }
        }?.let { return it.value }

        // Survives the process, so the first details screen after launch does not pay for a list it
        // already had. Promoted into memory so repeat hits skip the decode.
        TvdbEpisodesDiskCache.get(seriesId, nowMs())?.takeIf { it.isNotEmpty() }?.let { stored ->
            cacheMutex.withLock {
                episodeCache.remove(seriesId)
                episodeCache[seriesId] = CachedValue(stored, nowMs())
                while (episodeCache.size > CACHE_MAX_ENTRIES) episodeCache.remove(episodeCache.keys.first())
            }
            return stored
        }

        val resolved = runCatching {
            // The `/eng` variant is the point of coming here: ani.zip's `title.en` is null for a lot
            // of currently-airing episodes.
            parseTvdbEpisodes(authorizedGet("/series/$seriesId/episodes/official/eng?page=0"))
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TVDB episode lookup failed for series/$seriesId" }
            return emptyList()
        }

        cacheMutex.withLock {
            episodeCache.remove(seriesId)
            episodeCache[seriesId] = CachedValue(resolved, nowMs())
            while (episodeCache.size > CACHE_MAX_ENTRIES) episodeCache.remove(episodeCache.keys.first())
        }
        // An empty list may only mean TVDB has not catalogued the show yet; persisting it would hide
        // the episodes for a whole day once it does.
        if (resolved.isNotEmpty()) {
            TvdbEpisodesDiskCache.put(seriesId, resolved, nowMs())
        }
        return resolved
    }

    /**
     * Title search for anime `api.ani.zip` has no mapping for. fanart.tv is id-keyed with
     * no search endpoint, so callers use the returned TVDB id with the normal fanart/TVDB
     * artwork path.
     *
     * Only a result that is known by this very title counts, see [pickTvdbSearchResult]: the first
     * hit of a fuzzy search is often a different show, and its logo is worse than none.
     */
    suspend fun searchSeriesId(title: String, year: Int? = null): TvdbSearch = searchId(title, "series", year)

    suspend fun searchMovieId(title: String, year: Int? = null): TvdbSearch = searchId(title, "movie", year)

    private suspend fun searchId(title: String, type: String, year: Int?): TvdbSearch {
        if (!TvdbSettingsRepository.isConfigured || title.isBlank()) return TvdbSearch.NoMatch
        val exact = searchExact(title.trim(), type, year)
        if (exact != TvdbSearch.NoMatch || type != "series") return exact
        // TVDB files every season under one show, so a sequel is usually listed by the show's title.
        // The year then belongs to another season and says nothing.
        val showTitle = titleWithoutSeason(title.trim()) ?: return exact
        return searchExact(showTitle, type, year = null)
    }

    private suspend fun searchExact(query: String, type: String, year: Int?): TvdbSearch {
        val cacheKey = "$type:$query:${year ?: ""}"
        val resolved = cacheMutex.withLock {
            searchCache[cacheKey]?.takeIf { nowMs() - it.storedAtMs <= CACHE_TTL_MS }?.value
        } ?: runCatching {
            val payload = authorizedGet("/search?query=${query.encodeURLParameter()}&type=$type&limit=$SEARCH_LIMIT")
            pickTvdbSearchResult(payload, query, type, year).orEmpty()
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TVDB $type title search failed" }
            return TvdbSearch.Failed
        }.also { found ->
            cacheMutex.withLock {
                searchCache.remove(cacheKey)
                searchCache[cacheKey] = CachedValue(found, nowMs())
                while (searchCache.size > CACHE_MAX_ENTRIES) searchCache.remove(searchCache.keys.first())
            }
        }
        return if (resolved.isBlank()) TvdbSearch.NoMatch else TvdbSearch.Match(resolved)
    }

    /** Throws when TVDB gave no usable answer, so a failure can never be mistaken for "nothing there". */
    private suspend fun authorizedGet(path: String): String {
        val bearer = bearerToken() ?: error("No TVDB session")
        return httpGetTextWithHeaders(
            url = "$BASE_URL$path",
            headers = mapOf(
                "Authorization" to "Bearer $bearer",
                "Accept" to "application/json",
                "User-Agent" to "Anivio",
            ),
        )
    }

    private suspend fun bearerToken(): String? = tokenMutex.withLock {
        token?.takeIf { nowMs() - tokenFetchedAtMs <= TOKEN_TTL_MS }?.let { return it }

        // TVDB tokens last a day, but holding one only in memory meant a `POST /login` on every cold
        // start — a round trip in front of the first details screen after every launch.
        TvdbTokenDiskCache.get(TOKEN_CACHE_KEY, nowMs())
            ?.takeIf { it.token.isNotBlank() }
            ?.let { stored ->
                token = stored.token
                tokenFetchedAtMs = stored.fetchedAtEpochMs
                return stored.token
            }

        val fetched = runCatching {
            val payload = httpPostJsonWithHeaders(
                url = "$BASE_URL/login",
                body = """{"apikey":"${TvdbSettingsRepository.effectiveApiKey()}"}""",
                headers = mapOf("Accept" to "application/json", "User-Agent" to "Anivio"),
            )
            json.decodeFromString<TvdbLoginResponse>(payload).data?.token?.takeIf { it.isNotBlank() }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TVDB login failed" }
        }.getOrNull()

        token = fetched
        tokenFetchedAtMs = if (fetched == null) 0L else nowMs()
        if (fetched != null) {
            TvdbTokenDiskCache.put(
                TOKEN_CACHE_KEY,
                StoredTvdbToken(token = fetched, fetchedAtEpochMs = tokenFetchedAtMs),
                tokenFetchedAtMs,
            )
        }
        fetched
    }

    /** Called when the user saves a different key, so the next call re-logs in. */
    internal fun onApiKeyChanged() {
        token = null
        tokenFetchedAtMs = 0L
        // The persisted copy belongs to the old key, so expire it rather than let it outlive the
        // change and authorise requests against the wrong account for the rest of the day.
        TvdbTokenDiskCache.put(TOKEN_CACHE_KEY, StoredTvdbToken(token = "", fetchedAtEpochMs = 0L), 0L)
    }

    private fun nowMs(): Long = EpisodeReleaseDatePlatform.nowEpochMs()

    private data class CachedValue<T>(val value: T, val storedAtMs: Long)
}

/** How a TVDB title search ended. A failed search says nothing about whether the title exists. */
sealed interface TvdbSearch {
    data class Match(val id: String) : TvdbSearch
    data object NoMatch : TvdbSearch
    data object Failed : TvdbSearch
}

private const val ARTWORK_HOST = "https://artworks.thetvdb.com"

/** Season images come back absolute, episode images relative — normalise both. */
private fun absoluteArtworkUrl(path: String): String? {
    val clean = path.trim().takeIf { it.isNotBlank() } ?: return null
    return if (clean.startsWith("http", ignoreCase = true)) clean else "$ARTWORK_HOST$clean"
}

private val tvdbJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Every episode in TVDB's list. Seasons restart at episode 1, so the list is kept as a list: keyed by
 * number alone, season 2's episodes would vanish behind season 1's.
 */
internal fun parseTvdbEpisodes(payload: String): List<TvdbEpisode> =
    tvdbJson.decodeFromString<TvdbEpisodesResponse>(payload)
        .data
        ?.episodes
        .orEmpty()
        .mapNotNull { entry ->
            TvdbEpisode(
                number = entry.number ?: return@mapNotNull null,
                seasonNumber = entry.seasonNumber,
                title = entry.name?.takeIf { it.isNotBlank() },
                overview = entry.overview?.takeIf { it.isNotBlank() },
                imageUrl = entry.image?.let(::absoluteArtworkUrl),
                airDate = entry.aired?.takeIf { it.isNotBlank() },
                runtimeMinutes = entry.runtime?.takeIf { it > 0 },
            )
        }

private val trailingSeason = Regex(
    """[\s:\-–—,(]+(?:season\s+\d{1,2}|\d{1,2}(?:st|nd|rd|th)\s+season|""" +
        """(?:second|third|fourth|fifth|sixth|final)\s+season|(?:part|cour)\s+\d{1,2}|II|III|IV)\)?\s*$""",
    RegexOption.IGNORE_CASE,
)

/** "Example 2nd Season Part 2" -> "Example"; null when [title] carries no season marker. */
internal fun titleWithoutSeason(title: String): String? {
    var stem = title
    while (true) {
        val shorter = stem.replace(trailingSeason, "").trim()
        if (shorter == stem || shorter.isBlank()) break
        stem = shorter
    }
    return stem.takeIf { it != title }
}

/** Letters and digits of any script, so Japanese titles compare as themselves and not as "". */
private fun comparableTitle(value: String): String =
    value.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() }.joinToString(" ")

/** Where anime come from. Tells a show from a live-action or western namesake. */
private val animeCountries = setOf("jpn", "chn", "kor", "twn")

/**
 * The id of the search result that is known by [title], under its main name, an alias or any
 * translation (TVDB lists most anime under their Japanese name), or null when none is. Among
 * namesakes, the one from [year] wins, then one from a country that makes anime.
 */
internal fun pickTvdbSearchResult(payload: String, title: String, type: String, year: Int? = null): String? {
    val wanted = comparableTitle(title).takeIf { it.isNotEmpty() } ?: return null
    val results = tvdbJson.parseToJsonElement(payload).jsonObject["data"] as? JsonArray ?: return null

    fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    return results.asSequence()
        .mapNotNull { it as? JsonObject }
        .filter { result -> result.text("type")?.equals(type, ignoreCase = true) != false }
        .filter { result ->
            val names = listOfNotNull(result.text("name"), result.text("title")) +
                (result["aliases"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull } +
                (result["translations"] as? JsonObject).orEmpty().values.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            names.any { comparableTitle(it) == wanted }
        }
        // Stable, so TVDB's own ranking decides between equals.
        .sortedWith(
            compareByDescending<JsonObject> { year != null && it.text("year")?.toIntOrNull() == year }
                .thenByDescending { it.text("country")?.lowercase() in animeCountries },
        )
        // tvdb_id can arrive as "series-12345", "movie-12345" or a bare number.
        .firstNotNullOfOrNull { result ->
            (result.text("tvdb_id") ?: result.text("id"))
                ?.let { Regex("\\d+").findAll(it).lastOrNull()?.value }
        }
}

@Serializable
private data class TvdbLoginResponse(val data: TvdbLoginData? = null)

@Serializable
private data class TvdbLoginData(val token: String? = null)

@Serializable
private data class TvdbArtworksResponse(val data: TvdbArtworksData? = null)

@Serializable
private data class TvdbArtworksData(val artworks: List<TvdbArtworkEntry> = emptyList())

@Serializable
private data class TvdbArtworkEntry(
    val type: Int? = null,
    val image: String? = null,
    /** Three-letter code, or null for textless artwork. */
    val language: String? = null,
    val score: Long? = null,
    val width: Int? = null,
    val includesText: Boolean? = null,
)

@Serializable
private data class TvdbSeriesExtendedResponse(val data: TvdbSeriesExtended? = null)

@Serializable
private data class TvdbSeriesExtended(val seasons: List<TvdbSeason> = emptyList())

@Serializable
private data class TvdbSeasonExtendedResponse(val data: TvdbSeasonExtended? = null)

@Serializable
private data class TvdbSeasonExtended(val artwork: List<TvdbArtworkEntry>? = null)

@Serializable
private data class TvdbSeason(
    val id: Int? = null,
    val number: Int? = null,
    val image: String? = null,
    val type: TvdbSeasonType? = null,
)

@Serializable
private data class TvdbSeasonType(val name: String? = null)

@Serializable
private data class TvdbEpisodesResponse(val data: TvdbEpisodesData? = null)

@Serializable
private data class TvdbEpisodesData(val episodes: List<TvdbEpisodeEntry> = emptyList())

@Serializable
private data class TvdbEpisodeEntry(
    val number: Int? = null,
    @SerialName("seasonNumber") val seasonNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val image: String? = null,
    val aired: String? = null,
    val runtime: Int? = null,
)

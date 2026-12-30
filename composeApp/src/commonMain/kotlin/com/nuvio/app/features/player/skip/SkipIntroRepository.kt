package com.nuvio.app.features.player.skip

import com.nuvio.app.core.anilist.AniZipClient
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.mappedType
import com.nuvio.app.core.anilist.tmdbId
import com.nuvio.app.core.anilist.tvdbId
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.tmdb.TmdbService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What the online services said about one episode. */
data class SkipLookup(
    val intervals: List<SkipInterval>,
    /** Every service that was asked gave an answer, so [intervals] is all there is for now. */
    val isComplete: Boolean,
    /** No service gave an answer, most likely because there is no connection. */
    val isUnreachable: Boolean = false,
)

/** Runs requests to the skip times services, and remembers whether they were answered. */
internal class SkipServiceReplies {
    private var answered = false
    private var failed = false

    suspend fun <T> of(fallback: T, request: suspend () -> T): T = try {
        request().also { answered = true }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        failed = true
        fallback
    }

    fun toLookup(intervals: List<SkipInterval>) = SkipLookup(
        intervals = intervals,
        isComplete = !failed,
        isUnreachable = failed && !answered,
    )
}

object SkipIntroRepository {

    // The caches are only touched here. The player and the downloads can ask at the same time.
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)

    // Only answers go in. A failed request is made again the next time its answer is needed.
    private val cache = HashMap<String, SkipLookup>()
    private val idCache = HashMap<String, ArmEntry?>()
    private val imdbEntriesCache = HashMap<String, List<ArmEntry>>()
    private val animeSkipShowIdCache = HashMap<String, List<String>>()

    private val introDbConfigured: Boolean
        get() = IntroDbConfig.URL.isNotBlank()

    /** TheIntroDB (theintrodb.org) is only asked for users who entered their API key in the settings. */
    private fun theIntroDbApiKey(): String =
        PlayerSettingsRepository.uiState.value.theIntroDbApiKey.trim()

    /** The user's Anime-Skip client id, or null while Anime-Skip is off or not set up. */
    private fun animeSkipClientId(): String? {
        val settings = PlayerSettingsRepository.uiState.value
        return settings.animeSkipClientId.trim().takeIf { settings.animeSkipEnabled && it.isNotEmpty() }
    }

    /** Asks the online services about [episode] of [videoId], whichever kind of id that is. */
    suspend fun lookUp(videoId: String, season: Int, episode: Int): SkipLookup {
        val id = videoId.substringAfter(':').substringBefore(':')
        return when (videoId.substringBefore(':')) {
            "mal" -> getSkipIntervalsForMal(id, episode)
            "kitsu" -> getSkipIntervalsForKitsu(id, episode)
            "anilist" -> getSkipIntervalsForAnilist(id, season, episode)
            else -> getSkipIntervals(videoId.substringBefore(':').takeIf { it.startsWith("tt") }, season, episode)
        }
    }

    /** The credits and the scene after them, for a film. Only IntroDB has these. */
    suspend fun getMovieSkipIntervals(
        contentId: String?,
        videoId: String?,
        requireSkipIntroEnabled: Boolean = true,
    ): List<SkipInterval> {
        if (!introDbConfigured ||
            (requireSkipIntroEnabled && !PlayerSettingsRepository.uiState.value.skipIntroEnabled)
        ) return emptyList()
        val imdbId = resolveMovieSkipImdbId(
            contentId, videoId,
            resolveTmdb = { TmdbService.tmdbToImdb(it, "movie") },
            resolveAnime = { source, id -> SimklIdResolver.resolveIds(source, id)?.imdb },
        ) ?: return emptyList()
        return cachedLookUp("movie:$imdbId") { replies ->
            replies.of(null) { SkipIntroApi.getIntroDbMovieSegments(imdbId) }?.movieSkipIntervals().orEmpty()
        }.intervals
    }

    private suspend fun cachedLookUp(
        cacheKey: String,
        search: suspend CoroutineScope.(SkipServiceReplies) -> List<SkipInterval>,
    ): SkipLookup = withContext(dispatcher) {
        cache[cacheKey] ?: run {
            val replies = SkipServiceReplies()
            val intervals = search(replies)
            replies.toLookup(intervals).also { if (it.isComplete) cache[cacheKey] = it }
        }
    }

    suspend fun getSkipIntervals(imdbId: String?, season: Int, episode: Int): SkipLookup {
        // No service knows any other kind of id.
        if (imdbId == null) return SkipLookup(emptyList(), isComplete = true)
        return cachedLookUp("$imdbId:$season:$episode") { replies ->
            val theIntroDbDeferred = async { fetchFromTheIntroDbByImdbId(replies, imdbId, season, episode) }
            val introDbDeferred = async { fetchFromIntroDb(replies, imdbId, season, episode) }
            val entries = resolveImdbEntries(replies, imdbId)
            val animeSkipDeferred = async { fetchAnimeSkipForEntries(replies, entries, season, episode) }
            val malId = entries.getOrNull(season - 1)?.myanimelist?.toString()
                ?: entries.firstOrNull()?.myanimelist?.toString()
            val aniSkipDeferred = async {
                if (malId != null) fetchFromAniSkip(replies, malId, episode) else emptyList()
            }

            mergeByPriority(
                theIntroDbDeferred.await(),
                introDbDeferred.await(),
                aniSkipDeferred.await(),
                animeSkipDeferred.await(),
            )
        }
    }

    suspend fun getSkipIntervalsForMal(malId: String, episode: Int): SkipLookup =
        cachedLookUp("mal:$malId:$episode") { replies ->
            val aniSkipDeferred = async { fetchFromAniSkip(replies, malId, episode) }
            val imdbIdDeferred = async {
                resolveId(replies, "mal:$malId:imdb") { SkipIntroApi.resolveMalToImdb(malId) }?.imdb
            }
            val anilistIdDeferred = async {
                if (animeSkipClientId() == null) return@async null
                resolveId(replies, "mal:$malId:anilist") { SkipIntroApi.resolveMalToAnilist(malId) }
                    ?.anilist?.toString()
            }

            var introDbDeferred: Deferred<List<SkipInterval>>? = null
            var entries = emptyList<ArmEntry>()
            var season = 0
            val theIntroDb = fetchFromTheIntroDbByAnimeId(replies, "mal_id", malId, episode) {
                malId.toIntOrNull()?.let { AniZipClient.mappingsByMalId(it) }
            }
            val imdbId = imdbIdDeferred.await()
            if (imdbId != null) {
                entries = resolveImdbEntries(replies, imdbId)
                season = entries.indexOfFirst { it.myanimelist == malId.toIntOrNull() } + 1
                introDbDeferred = async { fetchFromIntroDb(replies, imdbId, season, episode) }
            }
            val animeSkip = fetchAnimeSkip(replies, anilistIdDeferred.await(), entries, season, episode)

            mergeByPriority(
                theIntroDb,
                introDbDeferred?.await().orEmpty(),
                aniSkipDeferred.await(),
                animeSkip,
            )
        }

    suspend fun getSkipIntervalsForKitsu(kitsuId: String, episode: Int): SkipLookup =
        cachedLookUp("kitsu:$kitsuId:$episode") { replies ->
            val imdbIdDeferred = async {
                resolveId(replies, "kitsu:$kitsuId:imdb") { SkipIntroApi.resolveKitsuToImdb(kitsuId) }?.imdb
            }
            val malIdDeferred = async {
                resolveId(replies, "kitsu:$kitsuId:mal") { SkipIntroApi.resolveKitsuToMal(kitsuId) }
                    ?.myanimelist?.toString()
            }
            val aniSkipDeferred = async {
                malIdDeferred.await()?.let { fetchFromAniSkip(replies, it, episode) }.orEmpty()
            }
            val theIntroDbDeferred = async {
                val malId = malIdDeferred.await() ?: return@async emptyList()
                fetchFromTheIntroDbByAnimeId(replies, "mal_id", malId, episode) {
                    kitsuId.toIntOrNull()?.let { AniZipClient.mappingsByKitsuId(it) }
                }
            }
            val anilistIdDeferred = async {
                if (animeSkipClientId() == null) return@async null
                resolveId(replies, "kitsu:$kitsuId:anilist") { SkipIntroApi.resolveKitsuToAnilist(kitsuId) }
                    ?.anilist?.toString()
            }

            var introDbDeferred: Deferred<List<SkipInterval>>? = null
            var entries = emptyList<ArmEntry>()
            var season = 0
            val imdbId = imdbIdDeferred.await()
            if (imdbId != null) {
                entries = resolveImdbEntries(replies, imdbId)
                season = entries.indexOfFirst { it.kitsu == kitsuId.toIntOrNull() } + 1
                introDbDeferred = async { fetchFromIntroDb(replies, imdbId, season, episode) }
            }
            val animeSkip = fetchAnimeSkip(replies, anilistIdDeferred.await(), entries, season, episode)

            mergeByPriority(
                theIntroDbDeferred.await(),
                introDbDeferred?.await().orEmpty(),
                aniSkipDeferred.await(),
                animeSkip,
            )
        }

    /** Fetches skip intervals for an AniList-sourced item (`anilist:21:1:5`). */
    suspend fun getSkipIntervalsForAnilist(anilistId: String, season: Int, episode: Int): SkipLookup =
        cachedLookUp("anilist:$anilistId:$episode") { replies ->
            val aniSkipDeferred = async {
                resolveId(replies, "anilist:$anilistId:mal") { SkipIntroApi.resolveAnilistToMal(anilistId) }
                    ?.myanimelist
                    ?.let { fetchFromAniSkip(replies, it.toString(), episode) }
                    .orEmpty()
            }
            val theIntroDb = fetchFromTheIntroDbByAnimeId(replies, "anilist_id", anilistId, episode) {
                anilistId.toIntOrNull()?.let { AniZipClient.mappings(it) }
            }

            // Anime-Skip is keyed on the AniList id alone, so it doesn't need an ani.zip mapping.
            val animeSkip = fetchFromAnimeSkip(replies, anilistId, episode, season = null)

            mergeByPriority(theIntroDb, aniSkipDeferred.await(), animeSkip)
        }

    private suspend fun resolveId(
        replies: SkipServiceReplies,
        cacheKey: String,
        request: suspend () -> ArmEntry?,
    ): ArmEntry? {
        if (cacheKey in idCache) return idCache[cacheKey]
        return replies.of(null) { request().also { idCache[cacheKey] = it } }
    }

    /**
     * TheIntroDB lookup for an anime by the id of its own entry, [idName] being `anilist_id` or `mal_id`.
     * TheIntroDB turns the entry's episode number into TheTVDB's season and episode, which differ for later
     * seasons, second halves of a season and long runners.
     *
     * [mappings] is ani.zip's document for the entry, from a client that keeps its own cache. It says
     * whether this is a film, and names the TheTVDB episode of an entry that TheIntroDB doesn't know yet.
     */
    private suspend fun fetchFromTheIntroDbByAnimeId(
        replies: SkipServiceReplies,
        idName: String,
        id: String,
        episode: Int,
        mappings: suspend () -> AniZipResponse?,
    ): List<SkipInterval> {
        if (theIntroDbApiKey().isBlank()) return emptyList()
        val aniZip = mappings()
        val isMovie = aniZip?.mappedType().equals("MOVIE", ignoreCase = true)
        val reply = askTheIntroDb(replies, theIntroDbAnimeQuery(idName, id, episode.takeUnless { isMovie }))
        if (reply == null || !reply.isAnimeNotMapped) return reply.toSkipIntervals()
        val query = aniZip?.theIntroDbQuery(episode, isMovie) ?: return emptyList()
        return askTheIntroDb(replies, query).toSkipIntervals()
    }

    /** TheIntroDB lookup for IMDb-sourced items, whose season and episode are the show's own. */
    private suspend fun fetchFromTheIntroDbByImdbId(
        replies: SkipServiceReplies,
        imdbId: String,
        season: Int,
        episode: Int,
    ): List<SkipInterval> {
        if (theIntroDbApiKey().isBlank()) return emptyList()
        return askTheIntroDb(replies, "imdb_id=$imdbId&season=$season&episode=$episode").toSkipIntervals()
    }

    private suspend fun askTheIntroDb(replies: SkipServiceReplies, query: String): TheIntroDbReply? =
        replies.of(null) { SkipIntroApi.getTheIntroDbMedia(query) }

    private fun TheIntroDbReply?.toSkipIntervals(): List<SkipInterval> {
        val media = this?.media ?: return emptyList()
        return listOfNotNull(
            media.intro.firstPositiveSpanOrNull("intro"),
            media.recap.firstPositiveSpanOrNull("recap"),
            media.credits.firstPositiveSpanOrNull("outro"),
        )
    }

    private fun List<TheIntroDbSpan>.firstPositiveSpanOrNull(type: String): SkipInterval? {
        val span = firstOrNull { s ->
            val start = s.startMs ?: 0L
            val end = s.endMs ?: Long.MAX_VALUE
            end > start
        } ?: return null
        val startSec = (span.startMs ?: 0L) / 1000.0
        val endMs = span.endMs ?: return null
        if (endMs <= (span.startMs ?: 0L)) return null
        return SkipInterval(startTime = startSec, endTime = endMs / 1000.0, type = type, provider = "theintrodb")
    }

    /**
     * Merge provider results into one best-of: fill each segment category (opening / ending /
     * recap) from the highest-priority provider that has it. Arguments MUST be passed in priority
     * order (IntroDB has the broadest coverage, then AniSkip, whose segments have a real end, then
     * Anime-Skip, whose ends are derived from the next marker), so a partial result from one provider
     * never shadows a complete segment from another.
     */
    private fun mergeByPriority(vararg providerResults: List<SkipInterval>): List<SkipInterval> {
        val chosen = LinkedHashMap<String, SkipInterval>()
        for (result in providerResults) {
            for (interval in result) {
                val category = segmentCategory(interval.type) ?: continue
                if (category !in chosen) chosen[category] = interval
            }
        }
        return chosen.values.toList()
    }

    /**
     * Anime-Skip under the title's own AniList id first, then under the IMDb show's entry for the season,
     * then under its first entry filtered by season. A [season] of 0 means the title isn't in [entries].
     */
    private suspend fun fetchAnimeSkip(
        replies: SkipServiceReplies,
        anilistId: String?,
        entries: List<ArmEntry>,
        season: Int,
        episode: Int,
    ): List<SkipInterval> {
        if (anilistId != null) {
            val own = fetchFromAnimeSkip(replies, anilistId, episode, season = null)
            if (own.isNotEmpty()) return own
        }
        return if (season > 0) fetchAnimeSkipForEntries(replies, entries, season, episode) else emptyList()
    }

    // AnimeSkip: season-specific AniList ID first, then season-1 as a season-filtered fallback.
    private suspend fun fetchAnimeSkipForEntries(
        replies: SkipServiceReplies,
        entries: List<ArmEntry>,
        season: Int,
        episode: Int
    ): List<SkipInterval> {
        val seasonAnilistId = entries.getOrNull(season - 1)?.anilist?.toString()
        val fallbackAnilistId = entries.firstOrNull()?.anilist?.toString()
        for ((anilistId, seasonFilter) in listOfNotNull(
            seasonAnilistId?.let { it to null },
            if (fallbackAnilistId != null && fallbackAnilistId != seasonAnilistId) fallbackAnilistId to season else null
        )) {
            val result = fetchFromAnimeSkip(replies, anilistId, episode, season = seasonFilter)
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }

    private suspend fun fetchFromIntroDb(
        replies: SkipServiceReplies,
        imdbId: String,
        season: Int,
        episode: Int,
    ): List<SkipInterval> {
        if (!introDbConfigured) return emptyList()
        val data = replies.of(null) { SkipIntroApi.getIntroDbSegments(imdbId, season, episode) }
            ?: return emptyList()
        return listOfNotNull(
            data.intro.toSkipIntervalOrNull("intro"),
            data.recap.toSkipIntervalOrNull("recap"),
            data.outro.toSkipIntervalOrNull("outro"),
        )
    }

    private fun IntroDbSegment?.toSkipIntervalOrNull(type: String): SkipInterval? {
        if (this == null) return null
        val start = startSec ?: startMs?.let { it / 1000.0 }
        val end = endSec ?: endMs?.let { it / 1000.0 }
        if (start == null || end == null || end <= start) return null
        return SkipInterval(startTime = start, endTime = end, type = type, provider = "introdb")
    }

    private suspend fun fetchFromAniSkip(
        replies: SkipServiceReplies,
        malId: String,
        episode: Int,
    ): List<SkipInterval> {
        val response = replies.of(null) { SkipIntroApi.getAniSkipTimes(malId, episode) }
        if (response == null || !response.found) return emptyList()
        return response.results.orEmpty().map { result ->
            SkipInterval(
                startTime = result.interval.startTime,
                endTime = result.interval.endTime,
                type = result.skipType,
                provider = "aniskip",
            )
        }
    }

    private suspend fun fetchFromAnimeSkip(
        replies: SkipServiceReplies,
        anilistId: String,
        episode: Int,
        season: Int?,
    ): List<SkipInterval> {
        val clientId = animeSkipClientId() ?: return emptyList()
        for (showId in resolveAnimeSkipShowIds(replies, anilistId, clientId)) {
            val query = "{ findEpisodesByShowId(showId: \"$showId\") { season number timestamps { at type { name } } } }"
            val response = replies.of(null) { SkipIntroApi.queryAnimeSkip(clientId, query) }
            val result = bestAnimeSkipIntervals(
                response?.data?.findEpisodesByShowId.orEmpty().filter { ep ->
                    ep.number?.toIntOrNull() == episode &&
                        (season == null || ep.season?.toIntOrNull() == season)
                },
            )
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }

    private suspend fun resolveAnimeSkipShowIds(
        replies: SkipServiceReplies,
        anilistId: String,
        clientId: String,
    ): List<String> = animeSkipShowIdCache[anilistId] ?: replies.of(emptyList()) {
        val query = "{ findShowsByExternalId(service: ANILIST, serviceId: \"$anilistId\") { id } }"
        SkipIntroApi.queryAnimeSkip(clientId, query)
            ?.data?.findShowsByExternalId.orEmpty()
            .map { it.id }
            .also { animeSkipShowIdCache[anilistId] = it }
    }

    private suspend fun resolveImdbEntries(replies: SkipServiceReplies, imdbId: String): List<ArmEntry> =
        imdbEntriesCache[imdbId] ?: replies.of(emptyList()) {
            SkipIntroApi.resolveImdbToAll(imdbId).also { imdbEntriesCache[imdbId] = it }
        }

    suspend fun submitIntro(
        imdbId: String,
        season: Int,
        episode: Int,
        startSec: Double,
        endSec: Double,
        segmentType: String,
    ): Boolean {
        val settings = PlayerSettingsRepository.uiState.value
        val apiKey = settings.introDbApiKey.trim()
        if (!settings.introSubmitEnabled || apiKey.isBlank()) return false

        val request = SubmitIntroRequest(
            imdbId = imdbId,
            season = season,
            episode = episode,
            startSec = startSec,
            endSec = endSec,
            startMs = (startSec * 1000).toLong(),
            endMs = (endSec * 1000).toLong(),
            segmentType = segmentType,
        )

        return SkipIntroApi.submitIntro(apiKey, request)
    }

    suspend fun verifyIntroDbApiKey(apiKey: String): Boolean {
        return SkipIntroApi.verifyIntroDbApiKey(apiKey)
    }
}

internal fun segmentCategory(type: String): String? = when (type.lowercase()) {
    "intro", "op", "mixed-op" -> "opening"
    "outro", "ed", "mixed-ed", "credits", "ending" -> "ending"
    "recap" -> "recap"
    else -> null
}

/**
 * The skip segments of the most complete of [episodes]. Anime-Skip can hold several community entries for
 * one episode number, some of them unfinished. The entry that covers the most kinds of segment (opening,
 * ending, recap) wins, then the one with the most segments, then the earlier one.
 */
internal fun bestAnimeSkipIntervals(episodes: List<AnimeSkipEpisode>): List<SkipInterval> =
    episodes
        .map { animeSkipIntervals(it.timestamps.orEmpty()) }
        .filter { it.isNotEmpty() }
        .maxWithOrNull(
            compareBy(
                { intervals -> intervals.mapNotNull { segmentCategory(it.type) }.distinct().size },
                { intervals -> intervals.size },
            ),
        )
        .orEmpty()

/**
 * Turns Anime-Skip timestamps into skip segments. Anime-Skip marks only where each segment starts, so a
 * segment ends where the next timestamp starts. The last timestamp has no known end and is dropped
 * rather than run to the end of the file, which would skip (and start the next-episode card over) any
 * scene after the credits.
 */
internal fun animeSkipIntervals(timestamps: List<AnimeSkipTimestamp>): List<SkipInterval> {
    val sorted = timestamps.filter { it.at.isFinite() }.sortedBy { it.at }
    return sorted.mapIndexedNotNull { i, ts ->
        val endTime = sorted.getOrNull(i + 1)?.at ?: return@mapIndexedNotNull null
        if (endTime <= ts.at) return@mapIndexedNotNull null
        val type = when (ts.type.name.lowercase()) {
            "intro", "new intro" -> "op"
            "credits", "new credits" -> "ed"
            "mixed intro" -> "mixed-op"
            "mixed credits" -> "mixed-ed"
            "recap" -> "recap"
            else -> return@mapIndexedNotNull null
        }
        SkipInterval(startTime = ts.at, endTime = endTime, type = type, provider = "animeskip")
    }
}

private val theIntroDbErrorJson = Json { ignoreUnknownKeys = true }

/** The machine-readable `code` in the body of a TheIntroDB error, or null when there is none. */
internal fun theIntroDbErrorCode(body: String): String? = try {
    ((theIntroDbErrorJson.parseToJsonElement(body) as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull
} catch (_: SerializationException) {
    null
}

/** Names an anime to TheIntroDB. [episode] is the number within the entry, and null for a film. */
internal fun theIntroDbAnimeQuery(idName: String, id: String, episode: Int?): String =
    "$idName=$id" + (episode?.let { "&episode=$it" } ?: "")

/**
 * Names [episode] of this ani.zip entry to TheIntroDB by TheTVDB's ids, or null when ani.zip doesn't say
 * which TheTVDB episode it is. A season taken from the rest of the entry could point at another episode.
 * A film goes by its TMDB id, because its TheTVDB id could also be a show's.
 */
internal fun AniZipResponse.theIntroDbQuery(episode: Int, isMovie: Boolean): String? {
    if (isMovie) return tmdbId()?.let { "tmdb_id=$it" }
    val match = episodes[episode.toString()] ?: return null
    val showId = match.tvdbShowId?.toString() ?: tvdbId() ?: return null
    val season = match.seasonNumber ?: return null
    val number = match.episodeNumber ?: return null
    return "tvdb_id=$showId&season=$season&episode=$number&mapping=official" +
        (match.tvdbId?.let { "&tvdb_episode_id=$it" } ?: "")
}

internal suspend fun resolveMovieSkipImdbId(
    contentId: String?,
    videoId: String?,
    resolveTmdb: suspend (Int) -> String?,
    resolveAnime: suspend (String, String) -> String?,
): String? {
    val ids = listOfNotNull(contentId, videoId).map(String::trim).distinct()
    val imdbPattern = Regex("tt[0-9]+")
    ids.map { it.substringBefore(':') }.firstOrNull { imdbPattern.matches(it) }?.let { return it }
    return ids.firstNotNullOfOrNull { id ->
        val parts = id.split(':')
        val value = parts.getOrNull(1)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?: return@firstNotNullOfOrNull null
        when (parts.first().lowercase()) {
            "tmdb" -> value.toIntOrNull()?.takeIf { it > 0 }?.let { resolveTmdb(it) }
            "mal", "kitsu" -> resolveAnime(parts.first().lowercase(), value)
            else -> null
        }?.trim()?.takeIf { imdbPattern.matches(it) }
    }
}

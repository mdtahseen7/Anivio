package com.nuvio.app.core.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.anilist.ANILIST_FRIBB_INDEX_CACHE_KEY
import com.nuvio.app.features.anilist.AniListCacheStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One row of Fribb's anime-lists (`anime-list-mini.json`), reduced to the fields Anivio uses.
 *
 * Unlike ani.zip, the list states outright which TheTVDB and TMDB *season* an AniList or MAL entry
 * is, and where in that season it starts (`episode_offset`, for a second cour that continues a
 * season's numbering). That is what lets a sequel borrow the show's ids without being shown as
 * season 1. Season 0 means TheTVDB/TMDB file the entry under specials.
 */
@Serializable
data class FribbEntry(
    val type: String? = null,
    @SerialName("anilist_id") val anilistId: Int? = null,
    @SerialName("mal_id") val malId: Int? = null,
    @SerialName("kitsu_id") val kitsuId: Int? = null,
    @SerialName("tvdb_id") val tvdbId: Int? = null,
    @SerialName("themoviedb_id") val tmdb: FribbTmdbIds? = null,
    val season: FribbSeasonNumbers? = null,
    @SerialName("episode_offset") val episodeOffset: FribbSeasonNumbers? = null,
) {
    /** Worth keeping only when it can link an AniList or MAL entry to TheTVDB or TMDB. */
    val isUseful: Boolean
        get() = (anilistId != null || malId != null) &&
            (tvdbId != null || tmdb?.tv != null || tmdb?.movie.orEmpty().isNotEmpty())

    /** Part of a show's own run, not a film or something filed under its specials. */
    val isSeason: Boolean
        get() = tvdbId != null && season?.tvdb != 0 && (type == "TV" || type == "ONA")

    /** A long-running show that the list gives no season for is counted as the first one. */
    val seasonNumber: Int get() = season?.tvdb ?: 1
}

@Serializable
data class FribbTmdbIds(
    val tv: Int? = null,
    val movie: List<Int> = emptyList(),
)

@Serializable
data class FribbSeasonNumbers(
    val tvdb: Int? = null,
    val tmdb: Int? = null,
)

/**
 * Which TheTVDB/TMDB season an entry is, as taken from Fribb's list rather than from ani.zip's
 * episode list. Carried on the [AniZipResponse] it was merged into; never written to disk with it.
 *
 * A null season means the list gave none for that site, or the id for that site did not come from
 * the list, so nothing season-shaped may be asked of that site on the list's word.
 */
data class FallbackSeasonMapping(
    val tvdbSeason: Int? = null,
    val tvdbEpisodeOffset: Int = 0,
    val tmdbSeason: Int? = null,
    val tmdbEpisodeOffset: Int = 0,
)

/** Fribb's rows keyed for the two lookups Anivio makes. */
class FribbIndex(entries: List<FribbEntry>, val fetchedAtMs: Long) {
    val entries: List<FribbEntry> = entries.filter { it.isUseful }
    private val byAniList: Map<Int, FribbEntry> = this.entries
        .filter { it.anilistId != null }
        .associateBy { it.anilistId!! }
    private val byMal: Map<Int, FribbEntry> = this.entries
        .filter { it.malId != null }
        .associateBy { it.malId!! }

    /**
     * The row for AniList entry [aniListId], or failing that the row for [malId] — but only when
     * that row does not name a different AniList entry, since MAL and AniList can disagree about
     * where one season ends and the next begins.
     */
    fun find(aniListId: Int?, malId: Int?): FribbEntry? =
        aniListId?.let { byAniList[it] }
            ?: malId?.takeIf { it > 0 }
                ?.let { byMal[it] }
                ?.takeIf { aniListId == null || it.anilistId == null || it.anilistId == aniListId }

    private val seasonsByShow: Map<Int?, List<FribbEntry>> by lazy { this.entries.filter { it.isSeason }.groupBy { it.tvdbId } }

    /**
     * The seasons of the show that this entry is a season of, in order: only the entry itself for a show
     * with one season, none when the entry is a film or special, and null when the list can't tell.
     */
    fun seasonsOf(aniListId: Int?, malId: Int?): List<FribbEntry>? {
        val row = find(aniListId, malId)?.takeIf { it.tvdbId != null } ?: return null
        if (!row.isSeason) return emptyList()
        return seasonsByShow[row.tvdbId].orEmpty()
            // A few shows share a page on TheTVDB with a remake, so two rows claim the same place.
            .groupBy { it.seasonNumber to (it.episodeOffset?.tvdb ?: 0) }
            .map { (place, rows) -> place to (rows.find { it === row } ?: rows.minBy { it.anilistId ?: Int.MAX_VALUE }) }
            .sortedWith(compareBy({ it.first.first }, { it.first.second }))
            .map { it.second }
    }
}

private fun Int?.positiveOrNull(): Int? = this?.takeIf { it > 0 }

/**
 * Fills the TheTVDB/TMDB/Kitsu ids ani.zip does not have for AniList entry [aniListId] (null when
 * only the MAL id is known) from Fribb's row [entry], together with the season each borrowed id
 * refers to.
 *
 * The rules, so that a sequel is never shown with season 1's data:
 *
 * - ani.zip wins. An id ani.zip already has is never replaced, and a season derived from ani.zip's
 *   own episode list beats the list's season for TheTVDB.
 * - A row that disagrees with ani.zip about any id (AniList, MAL, Kitsu, TheTVDB or TMDB) is not
 *   used at all: the two databases are describing different entries.
 * - A series id is only borrowed together with a season of 1 or more for that site. Season 0
 *   (specials) and a missing season (long-running shows numbered as one season) borrow nothing for
 *   that site, because show-level data is exactly what made sequels look like season 1.
 * - A film borrows a TMDB movie id only when the row names exactly one, and never a TheTVDB id:
 *   the list files films under their parent series' specials.
 * - Nothing is borrowed for the IMDb id. It is show-level for anime, and it feeds rating and
 *   tracking lookups that would then treat a sequel as the whole show.
 *
 * Returns [aniZip] unchanged when there is nothing to add. When ani.zip had no document at all, a
 * document holding only the borrowed ids is returned, or null when there are none.
 */
fun mergeFribbFallback(
    aniZip: AniZipResponse?,
    entry: FribbEntry?,
    aniListId: Int?,
    isMovie: Boolean,
): AniZipResponse? {
    if (entry == null) return aniZip
    if (aniListId != null && entry.anilistId != null && entry.anilistId != aniListId) return aniZip

    val zipAniList = aniZip?.anilistId()?.toIntOrNull()
    val zipMal = aniZip?.malId()?.toIntOrNull()
    val zipKitsu = aniZip?.kitsuId()?.toIntOrNull()
    val zipTvdb = aniZip?.tvdbId()?.toIntOrNull()
    val zipTmdb = aniZip?.tmdbId()?.toIntOrNull()

    val rowTmdb = if (isMovie) entry.tmdb?.movie?.singleOrNull() else entry.tmdb?.tv
    val rowTvdb = if (isMovie) null else entry.tvdbId

    fun conflicts(ours: Int?, theirs: Int?): Boolean = ours != null && theirs != null && ours != theirs
    if (conflicts(zipAniList, entry.anilistId) || conflicts(zipMal, entry.malId) ||
        conflicts(zipKitsu, entry.kitsuId) || conflicts(zipTvdb, entry.tvdbId) ||
        conflicts(zipTmdb, rowTmdb)
    ) {
        return aniZip
    }

    val tvdbSeason = if (isMovie) null else entry.season?.tvdb.positiveOrNull()
    val tmdbSeason = if (isMovie) null else entry.season?.tmdb.positiveOrNull()

    // A series id is only usable with a season to ask for; a film needs none.
    val borrowTvdb = zipTvdb == null && rowTvdb != null && tvdbSeason != null
    val borrowTmdb = zipTmdb == null && rowTmdb != null && (isMovie || tmdbSeason != null)
    val borrowKitsu = zipKitsu == null && entry.kitsuId != null

    // The list's season is also worth having for an id ani.zip already holds (they agree, or we
    // would have returned above) when ani.zip has no episodes to derive the season from.
    val zipHasOwnSeason = aniZip?.episodeDerivedSeason() != null
    val finalTvdb = zipTvdb ?: rowTvdb?.takeIf { borrowTvdb }
    val finalTmdb = zipTmdb ?: rowTmdb?.takeIf { borrowTmdb }
    val useTvdbSeason = !isMovie && !zipHasOwnSeason && finalTvdb != null && finalTvdb == rowTvdb &&
        tvdbSeason != null
    val useTmdbSeason = !isMovie && finalTmdb != null && finalTmdb == rowTmdb && tmdbSeason != null &&
        // ani.zip's TMDB id has always been read with ani.zip's (TVDB) season; keep that unless the
        // TMDB id is ours.
        (borrowTmdb || !zipHasOwnSeason)

    if (!borrowTvdb && !borrowTmdb && !borrowKitsu && !useTvdbSeason && !useTmdbSeason) return aniZip

    val fallback = FallbackSeasonMapping(
        tvdbSeason = tvdbSeason.takeIf { useTvdbSeason },
        tvdbEpisodeOffset = if (useTvdbSeason) entry.episodeOffset?.tvdb.positiveOrNull() ?: 0 else 0,
        tmdbSeason = tmdbSeason.takeIf { useTmdbSeason },
        tmdbEpisodeOffset = if (useTmdbSeason) entry.episodeOffset?.tmdb.positiveOrNull() ?: 0 else 0,
    ).takeIf { it.tvdbSeason != null || it.tmdbSeason != null }

    // A Kitsu id alone, with no ani.zip document, still brings back per-cour episode stills.
    val base = aniZip ?: AniZipResponse()
    val mappings = buildJsonObject {
        base.mappings?.forEach { (key, value) -> put(key, value) }
        if (base.anilistId() == null) (aniListId ?: entry.anilistId)?.let { put("anilist_id", it) }
        if (zipMal == null) entry.malId?.let { put("mal_id", it) }
        if (borrowKitsu) put("kitsu_id", entry.kitsuId)
        if (borrowTvdb) put("thetvdb_id", rowTvdb)
        if (borrowTmdb) put("themoviedb_id", JsonPrimitive(rowTmdb.toString()))
    }
    return base.copy(mappings = mappings, fallback = fallback ?: base.fallback)
}

/**
 * Fribb's anime-lists, downloaded at most once a day and kept on disk as a compact index.
 *
 * Anivio's own copy (the `anime-lists` branch of its repository, rebuilt daily by the Anime lists
 * sync workflow with Anivio's fixes merged in and trimmed to these fields) is read first; Fribb's
 * original is the backup when that copy is missing, unreadable or implausibly small. Both use
 * Fribb's field names, so one parser reads either.
 *
 * Consulted for the seasons of a show, and when ani.zip has no TheTVDB or TMDB link for a title or did
 * not answer. A page never waits long for it: a first-ever
 * download that has not finished within [LOOKUP_WAIT_MS] is left to finish in the background and the
 * page renders as it does without the list.
 */
object FribbAnimeLists {
    private val SOURCE_URLS = listOf(
        "https://raw.githubusercontent.com/mdtahseen7/Anivio/anime-lists/anime-list.json",
        "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-mini.json",
    )

    /** About 8,500 rows are useful today; far fewer means a broken file, not a smaller world. */
    private const val MIN_USEFUL_ROWS = 1_000
    private const val REFRESH_AFTER_MS = 24L * 60 * 60 * 1000
    private const val STALE_LIMIT_MS = 30L * 24 * 60 * 60 * 1000
    private const val RETRY_AFTER_FAILURE_MS = 30L * 60 * 1000
    private const val LOOKUP_WAIT_MS = 4_000L

    private val log = Logger.withTag("FribbAnimeLists")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** Downloads outlive the screen that started them, so the next open finds the list ready. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private var index: FribbIndex? = null
    private var diskChecked = false
    private var lastFailureAtMs = 0L
    private var refresh: Deferred<FribbIndex?>? = null

    /** Fribb's row for this entry, or null when the list has none or is not available yet. */
    suspend fun find(aniListId: Int?, malId: Int?): FribbEntry? = try {
        withTimeoutOrNull(LOOKUP_WAIT_MS) { currentIndex() }?.find(aniListId, malId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Fribb anime-lists lookup failed" }
        null
    }

    /**
     * See [FribbIndex.seasonsOf]. Nothing on screen waits for this, so a first download may take its time.
     */
    suspend fun seasonsOf(aniListId: Int?, malId: Int?): List<FribbEntry>? = try {
        currentIndex()?.seasonsOf(aniListId, malId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Fribb anime-lists season lookup failed" }
        null
    }

    private suspend fun currentIndex(): FribbIndex? {
        val pending = mutex.withLock {
            val now = nowMs()
            if (!diskChecked) {
                diskChecked = true
                if (index == null) index = FribbIndexDiskCache.load()
            }
            val cached = index?.takeIf { now - it.fetchedAtMs <= STALE_LIMIT_MS }
            if (cached != null && now - cached.fetchedAtMs <= REFRESH_AFTER_MS) return cached
            if (now - lastFailureAtMs < RETRY_AFTER_FAILURE_MS) return cached

            val running = refresh?.takeIf { it.isActive } ?: scope.async { download() }.also { refresh = it }
            // Stale but usable: answer now and let the refresh land for the next lookup.
            if (cached != null) return cached
            running
        }
        return pending.await()
    }

    private suspend fun download(): FribbIndex? {
        val fresh = SOURCE_URLS.firstNotNullOfOrNull { url -> downloadFrom(url) }
        return mutex.withLock {
            if (fresh != null) {
                index = fresh
                lastFailureAtMs = 0L
                FribbIndexDiskCache.save(fresh)
                fresh
            } else {
                lastFailureAtMs = nowMs()
                index?.takeIf { nowMs() - it.fetchedAtMs <= STALE_LIMIT_MS }
            }
        }
    }

    /** One source's index, or null when it failed or held too few rows to be the real list. */
    private suspend fun downloadFrom(url: String): FribbIndex? = try {
        val payload = httpGetTextWithHeaders(
            url = url,
            headers = mapOf("User-Agent" to "Anivio", "Accept" to "application/json"),
        )
        FribbIndex(json.decodeFromString<List<FribbEntry>>(payload), fetchedAtMs = nowMs())
            .takeIf { it.entries.size >= MIN_USEFUL_ROWS }
            .also { if (it == null) log.w { "Anime id list from $url is too small; trying the next source" } }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Anime id list download failed from $url" }
        null
    }

    private fun nowMs(): Long = EpisodeReleaseDatePlatform.nowEpochMs()
}

/**
 * The useful rows only (about 8,500 of 40,000), one compact line each, shared by every profile.
 *
 * Line format: `anilist|mal|kitsu|tvdb|tvdbSeason|tvdbOffset|tmdbTv|tmdbMovies|tmdbSeason|tmdbOffset|type`,
 * with empty fields for nulls and `;` between TMDB movie ids.
 */
internal object FribbIndexDiskCache {
    private const val VERSION = "fribb-v2"
    private val log = Logger.withTag("FribbIndexDiskCache")

    fun load(): FribbIndex? = runCatching {
        val payload = AniListCacheStorage.loadPayload(ANILIST_FRIBB_INDEX_CACHE_KEY, profileId = 0)
            ?.takeIf { it.isNotBlank() } ?: return null
        decode(payload)
    }.onFailure { error -> log.w(error) { "Discarding unreadable Fribb index" } }.getOrNull()

    fun save(index: FribbIndex) {
        runCatching {
            AniListCacheStorage.savePayload(ANILIST_FRIBB_INDEX_CACHE_KEY, encode(index), profileId = 0)
        }.onFailure { error -> log.w(error) { "Failed to persist Fribb index" } }
    }

    fun encode(index: FribbIndex): String = buildString {
        append(VERSION).append('\n').append(index.fetchedAtMs).append('\n')
        index.entries.forEach { entry ->
            append(
                listOf(
                    entry.anilistId, entry.malId, entry.kitsuId, entry.tvdbId,
                    entry.season?.tvdb, entry.episodeOffset?.tvdb,
                    entry.tmdb?.tv, entry.tmdb?.movie.orEmpty().joinToString(";").ifEmpty { null },
                    entry.season?.tmdb, entry.episodeOffset?.tmdb, entry.type,
                ).joinToString("|") { it?.toString().orEmpty() },
            ).append('\n')
        }
    }

    fun decode(payload: String): FribbIndex? {
        val lines = payload.lineSequence().iterator()
        if (!lines.hasNext() || lines.next() != VERSION) return null
        val fetchedAt = if (lines.hasNext()) lines.next().toLongOrNull() else null
        fetchedAt ?: return null
        val entries = buildList {
            lines.forEach { line ->
                if (line.isBlank()) return@forEach
                val f = line.split('|')
                if (f.size != 11) return@forEach
                fun int(i: Int) = f[i].toIntOrNull()
                fun pair(a: Int?, b: Int?) = if (a == null && b == null) null else FribbSeasonNumbers(a, b)
                val movies = f[7].split(';').mapNotNull(String::toIntOrNull)
                add(
                    FribbEntry(
                        type = f[10].ifEmpty { null },
                        anilistId = int(0), malId = int(1), kitsuId = int(2), tvdbId = int(3),
                        season = pair(int(4), int(8)),
                        episodeOffset = pair(int(5), int(9)),
                        tmdb = if (int(6) == null && movies.isEmpty()) null else FribbTmdbIds(int(6), movies),
                    ),
                )
            }
        }
        return FribbIndex(entries, fetchedAt).takeIf { it.entries.isNotEmpty() }
    }
}

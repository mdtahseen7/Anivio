package com.nuvio.app.features.search

import com.nuvio.app.core.anilist.AniListAiringPage
import com.nuvio.app.core.anilist.ANILIST_MEDIA_CARD_FIELDS
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.toMetaPreview
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import io.github.jan.supabase.functions.functions
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class CalendarRelease(
    val route: String,
    val title: String,
    val episode: Int? = null,
    val firstEpisode: Int? = null,
    val airType: String,
    val delayed: Boolean = false,
    val airAtMs: Long? = null,
    val plannedAtMs: Long? = null,
    val names: List<String> = emptyList(),
    val poster: String? = null,
    val type: String = "series",
    val aniListId: Int? = null,
    val malId: Int? = null,
) {
    fun preview(match: CalendarMatch? = null): MetaPreview? {
        val id = (aniListId ?: match?.aniListId)?.let { "anilist:$it" }
            ?: (malId ?: match?.malId)?.let { "mal:$it" }
            ?: return null
        return MetaPreview(id = id, type = type, name = title, poster = poster)
    }
}

@Serializable
internal data class CalendarMatch(
    val route: String,
    val aniListId: Int? = null,
    val malId: Int? = null,
)

@Serializable
private data class ReleaseResponse(val entries: List<CalendarRelease>)

@Serializable
private data class MatchResponse(val matches: List<CalendarMatch>)

internal data class ReleaseWeek(val releases: List<CalendarRelease>, val fromAnimeSchedule: Boolean)

internal fun calendarWeekStart(date: LocalDate): LocalDate =
    date - DatePeriod(days = date.dayOfWeek.isoDayNumber - 1)

internal fun calendarLocalDate(epochMs: Long, zone: TimeZone): LocalDate =
    Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).date

internal fun calendarTitleKey(value: String): String =
    value.lowercase().filter { it.isLetterOrDigit() }

internal object ReleaseCalendarRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache = linkedMapOf<Pair<Long, Long>, Pair<Long, ReleaseWeek>>()
    private val matchesCache = linkedMapOf<String, Pair<Long, CalendarMatch>>()

    suspend fun week(week: LocalDate, zone: TimeZone, refresh: Boolean = false): ReleaseWeek {
        val start = week.atStartOfDayIn(zone).toEpochMilliseconds()
        val end = (week + DatePeriod(days = 7)).atStartOfDayIn(zone).toEpochMilliseconds()
        val key = start to end
        val cached = mutex.withLock { cache[key] }
        if (!refresh && cached != null && cached.first > EpisodeReleaseDatePlatform.nowEpochMs()) return cached.second
        val entries = withTimeoutOrNull(12_000L) {
            runCatchingUnlessCancelled {
                val response = SupabaseProvider.client.functions.invoke("release-calendar", buildJsonObject {
                    put("action", "week")
                    put("startMs", start)
                    put("endMs", end)
                })
                json.decodeFromString<ReleaseResponse>(response.bodyAsText()).entries
            }.getOrNull()
        }
        val result = if (entries != null) {
            ReleaseWeek(
                entries.distinctBy { listOf(it.route, it.airType, it.episode, it.airAtMs) },
                fromAnimeSchedule = true,
            )
        } else if (cached?.second?.fromAnimeSchedule == true) {
            return cached.second
        } else {
            val broadcasts = withTimeoutOrNull(20_000L) {
                runCatchingUnlessCancelled { broadcastWeek(start, end, refresh) }.getOrNull()
            }
            if (broadcasts == null) return cached?.second ?: error("No release schedule available")
            ReleaseWeek(broadcasts, fromAnimeSchedule = false)
        }
        val ttl = when {
            end <= EpisodeReleaseDatePlatform.nowEpochMs() -> 7 * 24 * 60 * 60_000L
            result.fromAnimeSchedule -> 10 * 60_000L
            else -> 15 * 60_000L
        }
        mutex.withLock {
            cache[key] = (EpisodeReleaseDatePlatform.nowEpochMs() + ttl) to result
            if (cache.size > 10) cache.remove(cache.keys.first())
        }
        return result
    }

    suspend fun resolve(routes: Collection<String>): Map<String, CalendarMatch> {
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        val present = mutex.withLock {
            routes.mapNotNull { route ->
                matchesCache[route]?.takeIf { it.first > now }?.second?.let { route to it }
            }.toMap()
        }
        val found = present.toMutableMap()
        for (chunk in routes.distinct().filterNot(present::containsKey).chunked(8)) {
            val fetched = runCatchingUnlessCancelled {
                val response = SupabaseProvider.client.functions.invoke("release-calendar", buildJsonObject {
                    put("action", "resolve")
                    put("routes", JsonArray(chunk.map { JsonPrimitive(it) }))
                })
                json.decodeFromString<MatchResponse>(response.bodyAsText()).matches
            }.getOrNull() ?: break
            val expiry = EpisodeReleaseDatePlatform.nowEpochMs() + 60 * 60_000L
            mutex.withLock {
                for (match in fetched) matchesCache[match.route] = expiry to match
                while (matchesCache.size > 256) matchesCache.remove(matchesCache.keys.first())
            }
            fetched.associateByTo(found) { it.route }
        }
        return found
    }

    private suspend fun broadcastWeek(start: Long, end: Long, refresh: Boolean): List<CalendarRelease> = buildList {
        val historical = end <= EpisodeReleaseDatePlatform.nowEpochMs()
        val data = AniListClient.query(
            query = BROADCAST_QUERY,
            forceRefresh = refresh,
            // Broadcast times are published well ahead, so an episode airing now is already in here.
            cacheTtlMs = if (historical) 7 * 24 * 60 * 60_000L else 60 * 60_000L,
            persistPublicResponse = true,
            variables = buildJsonObject {
                put("start", start / 1000 - 1)
                put("end", end / 1000)
            },
        )
        for (page in 1..BROADCAST_PAGES) {
            val pageObject = data["page$page"] ?: break
            val airing = AniListClient.json.decodeFromJsonElement(AniListAiringPage.serializer(), pageObject)
            for (release in airing.airingSchedules) {
                val media = release.media ?: continue
                if (media.isAdult || media.countryOfOrigin == "CN" || media.format in setOf("TV_SHORT", "MUSIC") ||
                    (media.duration?.let { it in 1..14 } == true)) continue
                val preview = media.toMetaPreview() ?: continue
                add(
                    CalendarRelease(
                        route = preview.id,
                        title = preview.name,
                        episode = release.episode,
                        airType = "raw",
                        airAtMs = release.airingAt?.times(1000) ?: continue,
                        poster = preview.poster,
                        type = preview.type,
                        aniListId = media.id,
                        malId = media.idMal,
                    ),
                )
            }
            if (airing.pageInfo?.hasNextPage != true) break
        }
    }.distinctBy { Triple(it.route, it.episode, it.airAtMs) }
}

private const val BROADCAST_PAGES = 4

/** The whole week in one request: AniList returns 50 broadcasts a page, and pages can be asked for together. */
internal val BROADCAST_QUERY: String = (1..BROADCAST_PAGES).joinToString(
    separator = "\n",
    prefix = "query ReleaseWeek(\$start: Int, \$end: Int) {\n",
    postfix = "\n}\nfragment Week on Page {\n" +
        "pageInfo { hasNextPage }\n" +
        "airingSchedules(airingAt_greater: \$start, airingAt_lesser: \$end, sort: TIME) {\n" +
        "episode airingAt media { $ANILIST_MEDIA_CARD_FIELDS }\n}\n}",
) { page -> "page$page: Page(page: $page, perPage: 50) { ...Week }" }

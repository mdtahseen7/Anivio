package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.ANILIST_MEDIA_FIELDS
import com.nuvio.app.features.search.DiscoverFilterSelection
import com.nuvio.app.features.search.DiscoverFormat
import com.nuvio.app.features.search.DiscoverStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * A Discover sort. The constraints a sort implies travel as data rather than as text spliced into
 * the query, so they can be merged with the user's own filters instead of colliding with them.
 */
internal data class AniListDiscoverSort(
    val key: String,
    val label: String,
    /** AniList `MediaSort` value. */
    val mediaSort: String,
    /** Statuses the sort is scoped to by default; empty means any. */
    val statusScope: List<DiscoverStatus> = emptyList(),
    val minAverageScore: Int? = null,
)

internal val ANILIST_DISCOVER_SORTS = listOf(
    // Airing-only for the same reason as the home Trending row: unfiltered TRENDING_DESC ranks on
    // recent activity and surfaces long-finished titles.
    AniListDiscoverSort("trending", "Trending", "TRENDING_DESC", statusScope = listOf(DiscoverStatus.RELEASING)),
    AniListDiscoverSort("popular", "Popular", "POPULARITY_DESC"),
    AniListDiscoverSort("top-rated", "Top Rated", "SCORE_DESC", minAverageScore = 60),
    AniListDiscoverSort(
        "newest",
        "Newest",
        "START_DATE_DESC",
        statusScope = listOf(DiscoverStatus.RELEASING, DiscoverStatus.FINISHED),
    ),
    AniListDiscoverSort(
        "upcoming",
        "Upcoming",
        "POPULARITY_DESC",
        statusScope = listOf(DiscoverStatus.NOT_YET_RELEASED),
    ),
)

/** One Discover page request: a fixed document plus the variables that make it this page. */
internal data class AniListDiscoverRequest(
    val query: String,
    val variables: JsonObject,
)

/**
 * Discover's only GraphQL document. Every filter is a variable, so no user-chosen value is ever
 * pasted into the query text (a genre or tag containing a quote used to break the request), and the
 * document stays byte-identical across filter combinations.
 *
 * Every declared variable is referenced, because AniList rejects unused ones. A variable left out of
 * the variables object leaves its argument unset, which is how an unused filter is expressed.
 */
internal val ANILIST_DISCOVER_QUERY: String = """
    query (
        ${'$'}page: Int, ${'$'}perPage: Int, ${'$'}type: MediaType, ${'$'}sort: [MediaSort], ${'$'}isAdult: Boolean,
        ${'$'}genres: [String], ${'$'}tags: [String], ${'$'}formatIn: [MediaFormat], ${'$'}formatNotIn: [MediaFormat],
        ${'$'}statusIn: [MediaStatus], ${'$'}season: MediaSeason, ${'$'}seasonYear: Int,
        ${'$'}startDateGreater: FuzzyDateInt, ${'$'}startDateLesser: FuzzyDateInt, ${'$'}minAverageScore: Int
    ) {
        Page(page: ${'$'}page, perPage: ${'$'}perPage) {
            pageInfo { currentPage hasNextPage }
            media(
                type: ${'$'}type, sort: ${'$'}sort, isAdult: ${'$'}isAdult,
                genre_in: ${'$'}genres, tag_in: ${'$'}tags,
                format_in: ${'$'}formatIn, format_not_in: ${'$'}formatNotIn, status_in: ${'$'}statusIn,
                season: ${'$'}season, seasonYear: ${'$'}seasonYear,
                startDate_greater: ${'$'}startDateGreater, startDate_lesser: ${'$'}startDateLesser,
                averageScore_greater: ${'$'}minAverageScore
            ) {
                $ANILIST_MEDIA_FIELDS
            }
        }
    }
""".trimIndent()

/**
 * Builds the request for one Discover page. Pure, so the query/variable contract is unit-tested.
 *
 * - Genres and tags combine: AniList's `genre_in` and `tag_in` both require a title to carry every
 *   listed value, so each pick narrows the grid.
 * - [contentType] keeps its meaning: "movie" is pinned to the MOVIE format and ignores format picks;
 *   series exclude movies unless specific formats are picked; manga takes format picks as they are.
 * - A picked status replaces the sort's default status scope rather than intersecting with it, so
 *   e.g. Trending + Finished shows finished titles instead of an always-empty grid.
 * - A year alone filters on start date (AniList's own browse does the same, and it works for manga,
 *   which has no seasons); with a season it becomes that season's year, as in "Winter 2024".
 */
internal fun buildAniListDiscoverRequest(
    page: Int,
    perPage: Int,
    contentType: String,
    sort: AniListDiscoverSort,
    filters: DiscoverFilterSelection,
    includeAdult: Boolean,
): AniListDiscoverRequest {
    val selection = filters.normalized()
    val isManga = contentType.equals(ANILIST_SEARCH_MANGA_TYPE, ignoreCase = true)
    val isMovie = !isManga && contentType.equals(ANILIST_SEARCH_MOVIE_TYPE, ignoreCase = true)
    val pickedFormats = selection.formats.filter { it in DiscoverFormat.optionsFor(contentType) }
    val statuses = selection.status?.let(::listOf) ?: sort.statusScope
    val season = selection.season?.takeIf { !isManga }
    val year = selection.year

    val variables = buildJsonObject {
        put("page", page)
        put("perPage", perPage)
        put("type", if (isManga) "MANGA" else "ANIME")
        putJsonArray("sort") { add(JsonPrimitive(sort.mediaSort)) }
        if (!includeAdult) put("isAdult", false)
        if (selection.genres.isNotEmpty()) putJsonArray("genres") { selection.genres.forEach { add(JsonPrimitive(it)) } }
        if (selection.tags.isNotEmpty()) putJsonArray("tags") { selection.tags.forEach { add(JsonPrimitive(it)) } }
        when {
            isMovie -> putJsonArray("formatIn") { add(JsonPrimitive(MOVIE_FORMAT)) }
            pickedFormats.isNotEmpty() -> putJsonArray("formatIn") { pickedFormats.forEach { add(JsonPrimitive(it.name)) } }
            !isManga -> putJsonArray("formatNotIn") { add(JsonPrimitive(MOVIE_FORMAT)) }
        }
        if (statuses.isNotEmpty()) putJsonArray("statusIn") { statuses.forEach { add(JsonPrimitive(it.name)) } }
        if (season != null) {
            put("season", season.name)
            if (year != null) put("seasonYear", year)
        } else if (year != null) {
            // FuzzyDateInt is YYYYMMDD with unknown parts as 00, so this spans the whole year,
            // including titles AniList only knows the year of.
            put("startDateGreater", (year - 1) * 10_000 + 9_999)
            put("startDateLesser", (year + 1) * 10_000)
        }
        sort.minAverageScore?.let { put("minAverageScore", it) }
    }
    return AniListDiscoverRequest(query = ANILIST_DISCOVER_QUERY, variables = variables)
}

/**
 * The in-memory and on-disk page cache key. It is built from the request itself, so two filter
 * combinations can only share pages when AniList would be asked exactly the same thing.
 *
 * The sort key and [source] are added because MAL and the Anivio API also fill these pages and read
 * the sort by name (Popular and Upcoming can share AniList variables but not fallback results); the
 * source also keeps a provider switch from serving the previous provider's pages.
 */
internal fun aniListDiscoverCacheKey(request: AniListDiscoverRequest, sortKey: String, source: String): String =
    "$sortKey|$source|${request.variables}"

private const val MOVIE_FORMAT = "MOVIE"

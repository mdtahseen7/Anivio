package com.nuvio.app.features.anilist

import com.nuvio.app.features.search.DiscoverFilterSelection
import com.nuvio.app.features.search.DiscoverFilterSelectionCodec
import com.nuvio.app.features.search.DiscoverFormat
import com.nuvio.app.features.search.DiscoverSeason
import com.nuvio.app.features.search.DiscoverStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AniListDiscoverQueryTest {

    @Test
    fun `several genres and tags travel together as lists`() {
        val request = buildRequest(
            filters = DiscoverFilterSelection(genres = listOf("Comedy", "Action"), tags = listOf("School", "Isekai")),
        )

        assertEquals(listOf("Action", "Comedy"), request.variables.strings("genres"))
        assertEquals(listOf("Isekai", "School"), request.variables.strings("tags"))
    }

    @Test
    fun `a value containing a quote stays out of the query text`() {
        val hostile = "Boy's \"Love\") { id } #"
        val request = buildRequest(filters = DiscoverFilterSelection(genres = listOf(hostile), tags = listOf(hostile)))

        assertEquals(ANILIST_DISCOVER_QUERY, request.query)
        assertFalse(hostile in request.query)
        assertEquals(listOf(hostile), request.variables.strings("genres"))
        // The variables survive a JSON round trip unchanged, i.e. they are escaped, not spliced.
        val reparsed = Json.parseToJsonElement(request.variables.toString()).jsonObject
        assertEquals(listOf(hostile), reparsed.strings("tags"))
    }

    @Test
    fun `the query document is identical for every filter combination`() {
        val plain = buildRequest()
        val filtered = buildRequest(
            contentType = "manga",
            sort = sortFor("upcoming"),
            filters = DiscoverFilterSelection(
                genres = listOf("Drama"),
                year = 2020,
                formats = listOf(DiscoverFormat.NOVEL),
                status = DiscoverStatus.HIATUS,
            ),
        )

        assertEquals(plain.query, filtered.query)
    }

    @Test
    fun `empty filters only send the type, sort and adult scope`() {
        val request = buildRequest(sort = sortFor("popular"))

        assertEquals(
            setOf("page", "perPage", "type", "sort", "isAdult", "formatNotIn"),
            request.variables.keys,
        )
        assertEquals(1, request.variables.getValue("page").jsonPrimitive.int)
        assertEquals(24, request.variables.getValue("perPage").jsonPrimitive.int)
        assertEquals("ANIME", request.variables.getValue("type").jsonPrimitive.content)
        assertEquals(listOf("POPULARITY_DESC"), request.variables.strings("sort"))
        assertFalse(request.variables.getValue("isAdult").jsonPrimitive.boolean)
        assertEquals(listOf("MOVIE"), request.variables.strings("formatNotIn"))
    }

    @Test
    fun `adult titles are not filtered when adult content is enabled`() {
        assertFalse("isAdult" in buildRequest(includeAdult = true).variables)
    }

    @Test
    fun `sorts keep their own constraints when no status is picked`() {
        assertEquals(listOf("RELEASING"), buildRequest(sort = sortFor("trending")).variables.strings("statusIn"))
        assertEquals(listOf("RELEASING", "FINISHED"), buildRequest(sort = sortFor("newest")).variables.strings("statusIn"))
        assertEquals(listOf("NOT_YET_RELEASED"), buildRequest(sort = sortFor("upcoming")).variables.strings("statusIn"))
        assertEquals(60, buildRequest(sort = sortFor("top-rated")).variables.getValue("minAverageScore").jsonPrimitive.int)
        assertNull(buildRequest(sort = sortFor("popular")).variables["statusIn"])
    }

    @Test
    fun `a picked status replaces the sort status scope`() {
        val request = buildRequest(sort = sortFor("trending"), filters = DiscoverFilterSelection(status = DiscoverStatus.FINISHED))

        assertEquals(listOf("FINISHED"), request.variables.strings("statusIn"))
    }

    @Test
    fun `season and year become that season of that year`() {
        val request = buildRequest(filters = DiscoverFilterSelection(year = 2024, season = DiscoverSeason.WINTER))

        assertEquals("WINTER", request.variables.getValue("season").jsonPrimitive.content)
        assertEquals(2024, request.variables.getValue("seasonYear").jsonPrimitive.int)
        assertNull(request.variables["startDateGreater"])
        assertNull(request.variables["startDateLesser"])
    }

    @Test
    fun `a year alone spans start dates in that year`() {
        val request = buildRequest(filters = DiscoverFilterSelection(year = 2024))

        assertEquals(20239999, request.variables.getValue("startDateGreater").jsonPrimitive.int)
        assertEquals(20250000, request.variables.getValue("startDateLesser").jsonPrimitive.int)
        assertNull(request.variables["seasonYear"])
        assertNull(request.variables["season"])
    }

    @Test
    fun `a season alone is sent without a year`() {
        val request = buildRequest(filters = DiscoverFilterSelection(season = DiscoverSeason.FALL))

        assertEquals("FALL", request.variables.getValue("season").jsonPrimitive.content)
        assertNull(request.variables["seasonYear"])
    }

    @Test
    fun `picked formats replace the series exclusion of movies`() {
        val request = buildRequest(
            filters = DiscoverFilterSelection(formats = listOf(DiscoverFormat.ONA, DiscoverFormat.TV)),
        )

        assertEquals(listOf("TV", "ONA"), request.variables.strings("formatIn"))
        assertNull(request.variables["formatNotIn"])
    }

    @Test
    fun `movies stay movies whatever formats are picked`() {
        val request = buildRequest(
            contentType = "movie",
            filters = DiscoverFilterSelection(formats = listOf(DiscoverFormat.TV, DiscoverFormat.OVA)),
        )

        assertEquals(listOf("MOVIE"), request.variables.strings("formatIn"))
        assertNull(request.variables["formatNotIn"])
    }

    @Test
    fun `series ignore formats that only apply to manga`() {
        val request = buildRequest(filters = DiscoverFilterSelection(formats = listOf(DiscoverFormat.NOVEL)))

        assertNull(request.variables["formatIn"])
        assertEquals(listOf("MOVIE"), request.variables.strings("formatNotIn"))
    }

    @Test
    fun `manga takes manga formats and drops anime-only filters`() {
        val request = buildRequest(
            contentType = "manga",
            filters = DiscoverFilterSelection(
                year = 2010,
                season = DiscoverSeason.SPRING,
                formats = listOf(DiscoverFormat.TV, DiscoverFormat.ONE_SHOT),
            ),
        )

        assertEquals("MANGA", request.variables.getValue("type").jsonPrimitive.content)
        assertEquals(listOf("ONE_SHOT"), request.variables.strings("formatIn"))
        assertNull(request.variables["formatNotIn"])
        assertNull(request.variables["season"])
        assertEquals(20099999, request.variables.getValue("startDateGreater").jsonPrimitive.int)
    }

    @Test
    fun `manga without formats is not format-filtered`() {
        val request = buildRequest(contentType = "manga")

        assertNull(request.variables["formatIn"])
        assertNull(request.variables["formatNotIn"])
    }

    @Test
    fun `every declared variable is used and every sent variable is declared`() {
        val declared = Regex("""\$(\w+)\s*:""").findAll(ANILIST_DISCOVER_QUERY).map { it.groupValues[1] }.toSet()
        val used = Regex(""":\s*\$(\w+)""").findAll(ANILIST_DISCOVER_QUERY).map { it.groupValues[1] }.toSet()
        // AniList rejects a document that declares a variable it never uses.
        assertEquals(declared, used)

        val everything = buildRequest(
            filters = DiscoverFilterSelection(
                genres = listOf("Action"),
                tags = listOf("Isekai"),
                year = 2024,
                season = DiscoverSeason.SUMMER,
                formats = listOf(DiscoverFormat.TV),
                status = DiscoverStatus.RELEASING,
            ),
            sort = sortFor("top-rated"),
        )
        val yearOnly = buildRequest(contentType = "movie", filters = DiscoverFilterSelection(year = 2024))
        assertTrue(declared.containsAll(everything.variables.keys + yearOnly.variables.keys))
    }

    @Test
    fun `cache keys differ whenever the request or the provider differs`() {
        val selections = listOf(
            DiscoverFilterSelection(),
            DiscoverFilterSelection(genres = listOf("Action")),
            DiscoverFilterSelection(genres = listOf("Action", "Comedy")),
            DiscoverFilterSelection(tags = listOf("Action")),
            DiscoverFilterSelection(year = 2024),
            DiscoverFilterSelection(year = 2024, season = DiscoverSeason.WINTER),
            DiscoverFilterSelection(season = DiscoverSeason.WINTER),
            DiscoverFilterSelection(formats = listOf(DiscoverFormat.TV)),
            DiscoverFilterSelection(status = DiscoverStatus.FINISHED),
        )
        val built = buildList {
            for (contentType in listOf("series", "movie", "manga")) {
                for (sort in ANILIST_DISCOVER_SORTS) {
                    for (filters in selections) {
                        for (page in 1..2) {
                            for (includeAdult in listOf(false, true)) {
                                for (source in listOf("anilist", "mal")) {
                                    val req = buildRequest(contentType, sort, filters, page, includeAdult)
                                    add(CacheCase(req.variables, sort.key, source, aniListDiscoverCacheKey(req, sort.key, source)))
                                }
                            }
                        }
                    }
                }
            }
        }

        // One key per distinct (request, sort, provider): never two different requests on one key.
        val distinctRequests = built.map { Triple(it.variables, it.sortKey, it.source) }.distinct().size
        assertEquals(distinctRequests, built.map { it.cacheKey }.distinct().size)

        // Every selection above changes what a series page asks AniList for.
        val seriesKeys = selections.map { filters ->
            aniListDiscoverCacheKey(buildRequest(filters = filters), "popular", "anilist")
        }
        assertEquals(selections.size, seriesKeys.distinct().size)

        // Content type, page, adult scope and provider each split the cache on their own.
        val base = buildRequest()
        val baseKey = aniListDiscoverCacheKey(base, "popular", "anilist")
        assertNotEquals(baseKey, aniListDiscoverCacheKey(buildRequest(contentType = "movie"), "popular", "anilist"))
        assertNotEquals(baseKey, aniListDiscoverCacheKey(buildRequest(contentType = "manga"), "popular", "anilist"))
        assertNotEquals(baseKey, aniListDiscoverCacheKey(buildRequest(page = 2), "popular", "anilist"))
        assertNotEquals(baseKey, aniListDiscoverCacheKey(buildRequest(includeAdult = true), "popular", "anilist"))
        assertNotEquals(baseKey, aniListDiscoverCacheKey(base, "popular", "mal"))
    }

    @Test
    fun `equivalent selections share a cache key`() {
        val one = buildRequest(filters = DiscoverFilterSelection(genres = listOf("Action", "Comedy", " Action ")))
        val other = buildRequest(filters = DiscoverFilterSelection(genres = listOf("Comedy", "Action")))

        assertEquals(
            aniListDiscoverCacheKey(one, "popular", "anilist"),
            aniListDiscoverCacheKey(other, "popular", "anilist"),
        )
    }

    @Test
    fun `popular and upcoming never share fallback pages`() {
        // Popular + Not yet released asks AniList exactly what Upcoming does, but MAL and the
        // Anivio API pick their list by sort name, so the keys must still differ.
        val popular = buildRequest(sort = sortFor("popular"), filters = DiscoverFilterSelection(status = DiscoverStatus.NOT_YET_RELEASED))
        val upcoming = buildRequest(sort = sortFor("upcoming"))

        assertEquals(popular.variables, upcoming.variables)
        assertNotEquals(
            aniListDiscoverCacheKey(popular, "popular", "anivio"),
            aniListDiscoverCacheKey(upcoming, "upcoming", "anivio"),
        )
    }

    @Test
    fun `names are sorted into genres and tags against the tag vocabulary`() {
        val picked = DiscoverFilterSelection(genres = listOf("Isekai", "Action", "School"))

        val classified = picked.withNamesClassified(tagNames = setOf("Isekai", "School"))

        assertEquals(listOf("Action"), classified.genres)
        assertEquals(listOf("Isekai", "School"), classified.tags)
    }

    @Test
    fun `a restored tag stays a tag before the vocabulary has loaded`() {
        val restored = DiscoverFilterSelection(genres = listOf("Action"), tags = listOf("Isekai"), year = 2020)

        val classified = restored.withNamesClassified(tagNames = emptySet())

        assertEquals(listOf("Action"), classified.genres)
        assertEquals(listOf("Isekai"), classified.tags)
        assertEquals(2020, classified.year)
    }

    @Test
    fun `selection survives persistence and a bad payload falls back to no filters`() {
        val selection = DiscoverFilterSelection(
            genres = listOf("Action"),
            tags = listOf("Isekai"),
            year = 2023,
            season = DiscoverSeason.SPRING,
            formats = listOf(DiscoverFormat.TV),
            status = DiscoverStatus.FINISHED,
        )

        assertEquals(selection, DiscoverFilterSelectionCodec.decode(DiscoverFilterSelectionCodec.encode(selection)))
        assertNull(DiscoverFilterSelectionCodec.encode(DiscoverFilterSelection()))
        assertEquals(DiscoverFilterSelection(), DiscoverFilterSelectionCodec.decode(null))
        assertEquals(DiscoverFilterSelection(), DiscoverFilterSelectionCodec.decode("{not json"))
        assertEquals(DiscoverFilterSelection(), DiscoverFilterSelectionCodec.decode("""{"season":"MONSOON"}"""))
    }

    private fun buildRequest(
        contentType: String = "series",
        sort: AniListDiscoverSort = sortFor("popular"),
        filters: DiscoverFilterSelection = DiscoverFilterSelection(),
        page: Int = 1,
        includeAdult: Boolean = false,
    ): AniListDiscoverRequest = buildAniListDiscoverRequest(
        page = page,
        perPage = 24,
        contentType = contentType,
        sort = sort,
        filters = filters,
        includeAdult = includeAdult,
    )

    private data class CacheCase(
        val variables: JsonObject,
        val sortKey: String,
        val source: String,
        val cacheKey: String,
    )

    private fun sortFor(key: String): AniListDiscoverSort = ANILIST_DISCOVER_SORTS.first { it.key == key }

    private fun JsonObject.strings(key: String): List<String>? =
        this[key]?.jsonArray?.map { it.jsonPrimitive.content }
}

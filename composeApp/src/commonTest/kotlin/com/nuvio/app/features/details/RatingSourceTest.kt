package com.nuvio.app.features.details

import com.nuvio.app.core.anilist.AniListCoverImage
import com.nuvio.app.core.anilist.AniListMedia
import com.nuvio.app.core.anilist.AniListTitle
import com.nuvio.app.core.anilist.toMetaPreview
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.home.HomeHeroMeta
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.withHeroMeta
import com.nuvio.app.features.tmdb.TmdbEnrichment
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json

class RatingSourceTest {
    private fun details(
        rating: String? = "8.7",
        source: RatingSource? = RatingSource.ANILIST,
        external: List<String> = emptyList(),
    ) = MetaDetails(
        id = "anilist:1",
        type = "series",
        name = "Show",
        imdbRating = rating,
        ratingSource = source,
        externalRatings = external.map { MetaExternalRating(source = it, value = 8.0) },
    )

    @Test
    fun `AniList scores say AniList`() {
        val preview = AniListMedia(
            id = 1,
            title = AniListTitle(english = "Show"),
            coverImage = AniListCoverImage(large = "https://cover"),
            averageScore = 87,
        ).toMetaPreview()

        assertEquals("8.7", preview?.imdbRating)
        assertEquals(RatingSource.ANILIST, preview?.ratingSource)
    }

    @Test
    fun `addon scores keep the IMDb label except on Kitsu entries`() {
        fun previewSource(id: String) = HomeCatalogParser.parseCatalog(
            """{"metas":[{"id":"$id","type":"series","name":"Show","imdbRating":"8.2"}]}""",
        ).single().ratingSource

        fun detailsSource(id: String) = MetaDetailsParser.parse(
            """{"meta":{"id":"$id","type":"series","name":"Show","imdbRating":"8.2"}}""",
        ).ratingSource

        for (source in listOf(::previewSource, ::detailsSource)) {
            assertEquals(RatingSource.IMDB, source("tt0944947"))
            assertEquals(RatingSource.IMDB, source("tmdb:1399"))
            assertNull(source("kitsu:1"))
        }
    }

    @Test
    fun `TMDB details do not take over a score from another site`() {
        val enrichment = TmdbEnrichment(
            localizedTitle = null,
            description = null,
            genres = emptyList(),
            backdrop = null,
            logo = null,
            poster = null,
            people = emptyList(),
            director = emptyList(),
            writer = emptyList(),
            releaseInfo = null,
            rating = 6.4,
            runtimeMinutes = null,
            ageRating = null,
            status = null,
            countries = emptyList(),
            language = null,
            productionCompanies = emptyList(),
            networks = emptyList(),
        )
        fun enriched(meta: MetaDetails) = TmdbMetadataService.applyEnrichment(
            meta = meta,
            enrichment = enrichment,
            episodeMap = emptyMap(),
            settings = TmdbSettings(enabled = true),
        )

        val kept = enriched(details())
        assertEquals("8.7", kept.imdbRating)
        assertEquals(RatingSource.ANILIST, kept.ratingSource)

        val filled = enriched(details(rating = null, source = RatingSource.IMDB))
        assertEquals("6.4", filled.imdbRating)
        assertEquals(RatingSource.TMDB, filled.ratingSource)
    }

    @Test
    fun `the home banner takes score and source together`() {
        val preview = MetaPreview("tt1", "series", "Show", imdbRating = "7.1", ratingSource = RatingSource.IMDB)

        val replaced = preview.withHeroMeta(HomeHeroMeta(details = details()))
        assertEquals("8.7", replaced.imdbRating)
        assertEquals(RatingSource.ANILIST, replaced.ratingSource)

        val kept = preview.withHeroMeta(HomeHeroMeta(details = details(rating = " ")))
        assertEquals("7.1", kept.imdbRating)
        assertEquals(RatingSource.IMDB, kept.ratingSource)
    }

    @Test
    fun `an unknown details source is not covered up by the preview's`() {
        val preview = MetaPreview("kitsu:1", "series", "Show", imdbRating = "7.1", ratingSource = RatingSource.IMDB)

        assertNull(preview.withHeroMeta(HomeHeroMeta(details = details(source = null))).ratingSource)
    }

    @Test
    fun `scores cached before sources were recorded claim none`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<MetaPreview>(
            """{"id":"anilist:1","type":"series","name":"Show","imdbRating":"8.7"}""",
        )
        assertEquals("8.7", old.imdbRating)
        assertNull(old.ratingSource)

        val current = old.copy(ratingSource = RatingSource.ANILIST)
        assertEquals(current, json.decodeFromString(json.encodeToString(current)))
    }

    @Test
    fun `the title's own score is shown once`() {
        assertEquals("8.7", details().standaloneRating())
        assertEquals("8.7", details(external = listOf("trakt")).standaloneRating())
        assertNull(details(external = listOf("imdb")).standaloneRating())
        assertNull(details(source = RatingSource.TMDB, external = listOf("tmdb")).standaloneRating())
        assertEquals("8.7", details(source = RatingSource.TMDB, external = listOf("mal")).standaloneRating())
        assertNull(details(source = RatingSource.MAL, external = listOf("mal")).standaloneRating())
        assertNull(details(rating = "0.0").standaloneRating())
        assertNull(details(rating = null).standaloneRating())
    }
}

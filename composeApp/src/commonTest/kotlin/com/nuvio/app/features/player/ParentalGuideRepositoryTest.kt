package com.nuvio.app.features.player

import com.nuvio.app.core.anilist.ANILIST_MEDIA_DETAIL_FIELDS
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.AniListMediaTag
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParentalGuideRepositoryTest {

    @Test
    fun `dominant severity ignores none when none has more votes`() {
        val category = ImdbApiParentsGuideCategory(
            category = "VIOLENCE",
            severityBreakdowns = listOf(
                ImdbApiSeverityBreakdown("none", 12),
                ImdbApiSeverityBreakdown("mild", 7),
                ImdbApiSeverityBreakdown("moderate", 3),
            ),
        )

        assertNull(resolveParentalGuideSeverity(category))
    }

    @Test
    fun `dominant severity chooses highest voted non-none severity`() {
        val category = ImdbApiParentsGuideCategory(
            category = "VIOLENCE",
            severityBreakdowns = listOf(
                ImdbApiSeverityBreakdown("none", 2),
                ImdbApiSeverityBreakdown("mild", 5),
                ImdbApiSeverityBreakdown("severe", 9),
            ),
        )

        assertEquals("severe", resolveParentalGuideSeverity(category))
    }

    @Test
    fun `warnings are sorted by severity and localized`() {
        val warnings = buildParentalWarnings(
            guide = ParentalGuideResult(
                nudity = "mild",
                violence = "severe",
                profanity = "moderate",
            ),
            labels = ParentalGuideLabels(
                nudity = "Nudity",
                violence = "Violence",
                profanity = "Profanity",
                alcohol = "Alcohol/Drugs",
                frightening = "Frightening",
                severe = "Severe",
                moderate = "Moderate",
                mild = "Mild",
            ),
        )

        assertEquals(listOf("Violence", "Profanity", "Nudity"), warnings.map { it.label })
        assertEquals(listOf("Severe", "Moderate", "Mild"), warnings.map { it.severity })
    }

    @Test
    fun `ids are extracted from common player id shapes`() {
        assertEquals("tt15398776", extractParentalGuideImdbId("tt15398776:1:2"))
        assertEquals("tt15398776", extractParentalGuideImdbId("series:tt15398776:1:2"))
        assertEquals(12345, extractParentalGuideTmdbId("tmdb:12345"))
        assertEquals(12345, extractParentalGuideTmdbId("series:tmdb:12345"))
    }

    @Test
    fun `anilist content warnings keep only content tags, rank as severity, spoilers dropped`() {
        val labels = ParentalGuideLabels(
            nudity = "", violence = "", profanity = "", alcohol = "", frightening = "",
            severe = "Severe", moderate = "Moderate", mild = "Mild",
        )
        val warnings = buildAniListContentWarnings(
            tags = listOf(
                AniListMediaTag(name = "Gore", rank = 80),
                AniListMediaTag(name = "Nudity", rank = 40),
                AniListMediaTag(name = "Drugs", rank = 20),
                AniListMediaTag(name = "Time Skip", rank = 90),          // not a content tag
                AniListMediaTag(name = "Male Protagonist", rank = 95),   // not a content tag
                AniListMediaTag(name = "Cannibalism", rank = 8),         // below mild floor
                AniListMediaTag(name = "Cannibalism", rank = 70, isMediaSpoiler = true), // spoiler
            ),
            labels = labels,
        )

        assertEquals(listOf("Gore", "Nudity", "Drugs"), warnings.map { it.label })
        assertEquals(listOf("Severe", "Moderate", "Mild"), warnings.map { it.severity })
    }

    @Test
    fun `tags from the details record give the same warnings as the standalone tags query`() {
        val tags = """
            [
                {"name": "Gore", "rank": 80, "isMediaSpoiler": false},
                {"name": "Nudity", "rank": 40, "isMediaSpoiler": false},
                {"name": "Suicide", "rank": 90, "isMediaSpoiler": true},
                {"name": "Time Skip", "rank": 95, "isMediaSpoiler": false}
            ]
        """
        val detail = lenientJson.decodeFromString(
            AniListMediaDetail.serializer(),
            """{"id": 1, "status": "FINISHED", "genres": ["Action"], "tags": $tags}""",
        )
        val standalone = lenientJson.decodeFromString(AniListTagsMedia.serializer(), """{"tags": $tags}""")

        val fromDetail = buildAniListContentWarnings(requireNotNull(detail.tags), aniListLabels)

        assertEquals(buildAniListContentWarnings(standalone.tags, aniListLabels), fromDetail)
        assertEquals(listOf("Gore", "Nudity"), fromDetail.map { it.label })
    }

    @Test
    fun `details cached before tags were requested read as unknown rather than as no tags`() {
        // Same settings as the media detail disk cache, which stores this model as JSON.
        val cacheJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val beforeTags = cacheJson.decodeFromString(
            AniListMediaDetail.serializer(),
            """{"id": 1, "status": "FINISHED", "genres": ["Action"]}""",
        )
        val withoutTags = cacheJson.decodeFromString(AniListMediaDetail.serializer(), """{"id": 1, "tags": []}""")
        val stored = AniListMediaDetail(id = 1, tags = listOf(AniListMediaTag(name = "Gore", rank = 80)))
        val roundTripped = cacheJson.decodeFromString(
            AniListMediaDetail.serializer(),
            cacheJson.encodeToString(AniListMediaDetail.serializer(), stored),
        )

        assertNull(beforeTags.tags)
        assertEquals(emptyList<AniListMediaTag>(), withoutTags.tags)
        assertEquals(stored.tags, roundTripped.tags)
    }

    @Test
    fun `details query asks for every tag field the warnings read`() {
        assertTrue("tags { name rank isMediaSpoiler }" in ANILIST_MEDIA_DETAIL_FIELDS)
    }

    private companion object {
        /** Same settings as `AniListClient.json`, without starting the client. */
        val lenientJson = Json { ignoreUnknownKeys = true }

        val aniListLabels = ParentalGuideLabels(
            nudity = "", violence = "", profanity = "", alcohol = "", frightening = "",
            severe = "Severe", moderate = "Moderate", mild = "Mild",
        )
    }
}

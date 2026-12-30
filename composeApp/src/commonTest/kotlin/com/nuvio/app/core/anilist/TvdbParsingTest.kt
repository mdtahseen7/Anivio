package com.nuvio.app.core.anilist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvdbParsingTest {
    @Test
    fun `episodes of every season survive when their numbers repeat`() {
        val episodes = parseTvdbEpisodes(
            """{"data":{"episodes":[
                {"number":1,"seasonNumber":0,"overview":"special"},
                {"number":1,"seasonNumber":1,"overview":"first season"},
                {"number":1,"seasonNumber":2,"overview":"second season","image":"/banners/s2e1.jpg","aired":"2026-10-01"}
            ]}}""",
        )
        assertEquals(listOf("special", "first season", "second season"), episodes.map { it.overview })
        assertEquals("https://artworks.thetvdb.com/banners/s2e1.jpg", episodes.last().imageUrl)
    }

    private fun results(vararg entries: String) = """{"data":[${entries.joinToString()}]}"""

    @Test
    fun `a show listed under its Japanese name is found by a translation or an alias`() {
        val payload = results(
            """{"tvdb_id":"111","type":"series","name":"Firefly"}""",
            """{"tvdb_id":"472641","type":"series","name":"ホタルの嫁入り","aliases":["Hotaru no Yomeiri"],
                "translations":{"eng":"Firefly Wedding"}}""",
        )
        assertEquals("472641", pickTvdbSearchResult(payload, "Firefly Wedding", "series"))
        assertEquals("472641", pickTvdbSearchResult(payload, "Hotaru no yomeiri!", "series"))
        assertEquals("472641", pickTvdbSearchResult(payload, "ホタルの嫁入り", "series"))
    }

    @Test
    fun `a merely similar first hit is not taken`() {
        val payload = results("""{"tvdb_id":"111","type":"series","name":"Firefly"}""")
        assertNull(pickTvdbSearchResult(payload, "Firefly Wedding", "series"))
        // Neither do two titles in another script count as equal for having no latin letters.
        val japanese = results("""{"tvdb_id":"222","type":"series","name":"別の作品"}""")
        assertNull(pickTvdbSearchResult(japanese, "ホタルの嫁入り", "series"))
        assertNull(pickTvdbSearchResult(results(), "Firefly Wedding", "series"))
    }

    @Test
    fun `namesakes are told apart by year and then by country`() {
        val payload = results(
            """{"tvdb_id":"1","type":"series","name":"Example","year":"2023","country":"usa"}""",
            """{"tvdb_id":"2","type":"series","name":"Example","year":"2001","country":"jpn"}""",
            """{"tvdb_id":"3","type":"series","name":"Example","year":"2019","country":"jpn"}""",
        )
        assertEquals("3", pickTvdbSearchResult(payload, "Example", "series", year = 2019))
        assertEquals("2", pickTvdbSearchResult(payload, "Example", "series"))
    }

    @Test
    fun `only the asked kind of record is taken and its id is reduced to a number`() {
        val payload = results(
            """{"tvdb_id":"9","type":"series","name":"Example"}""",
            """{"id":"movie-77","type":"movie","name":"Example"}""",
        )
        assertEquals("77", pickTvdbSearchResult(payload, "Example", "movie"))
    }

    @Test
    fun `season markers are removed from the end of a title only`() {
        assertEquals("Example", titleWithoutSeason("Example Season 2"))
        assertEquals("Example", titleWithoutSeason("Example 2nd Season Part 2"))
        assertEquals("Example", titleWithoutSeason("Example: The Final Season".replace("The ", "")))
        assertEquals(
            "The Iceblade Sorcerer Shall Rule the World",
            titleWithoutSeason("The Iceblade Sorcerer Shall Rule the World II"),
        )
        assertNull(titleWithoutSeason("Firefly Wedding"))
        assertNull(titleWithoutSeason("Part 2"))
        assertNull(titleWithoutSeason("Mob Psycho 100"))
        assertNull(titleWithoutSeason("Hawaii"))
    }
}

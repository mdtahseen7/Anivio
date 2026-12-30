package com.nuvio.app.features.home

import com.nuvio.app.core.anilist.AniZipEpisode
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.PosterArt
import com.nuvio.app.core.anilist.fanartPosters
import com.nuvio.app.core.anilist.fanartSeasonPosters
import com.nuvio.app.core.anilist.isFirstSeason
import com.nuvio.app.core.anilist.isLaterSeason
import com.nuvio.app.core.anilist.pickHeroPoster
import com.nuvio.app.core.anilist.tvMazePosterArt
import com.nuvio.app.features.home.components.homeHeroImageUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeBannerPosterTest {
    /** Entries numbered through, cut into seasons of the given lengths, starting at [firstSeason]. */
    private fun entry(firstSeason: Int, vararg lengths: Int) = AniZipResponse(
        episodes = lengths.flatMapIndexed { index, length ->
            (1..length).map { AniZipEpisode(seasonNumber = firstSeason + index, episodeNumber = it) }
        }.mapIndexed { index, episode -> "${index + 1}" to episode }.toMap(),
    )

    @Test fun `a long show is the whole show and not its longest season`() {
        val longShow = entry(1, 8, 22, 17, 13, 9, 194, 67)
        assertFalse(longShow.isLaterSeason())
        assertTrue(longShow.isFirstSeason())
    }

    @Test fun `a sequel stays its own season`() {
        assertTrue(entry(2, 12).isLaterSeason())
        assertFalse(entry(2, 12).isFirstSeason())
        // One episode filed under season 1 by mistake does not make it the start of the show.
        val mislabelled = entry(2, 12).let { sequel ->
            sequel.copy(episodes = sequel.episodes + ("1" to AniZipEpisode(seasonNumber = 1, episodeNumber = 1)))
        }
        assertTrue(mislabelled.isLaterSeason())
        assertFalse(AniZipResponse().isFirstSeason(), "an unknown season is not the first")
    }

    @Test fun `the first source with a poster wins and the wide picture comes after every poster`() {
        val titled = PosterArt("titled", width = 2000, hasTitle = true)
        val small = PosterArt("tvdb", width = 680, hasTitle = false)
        val sharp = PosterArt("fanart", width = 1000, hasTitle = false)
        // Within a source the one without a title comes first, then the sharper one.
        assertEquals("fanart", pickHeroPoster(listOf(listOf(titled, small, sharp)), "other", "wide"))
        // Between sources only their order counts.
        assertEquals("titled", pickHeroPoster(listOf(listOf(titled), listOf(sharp)), "other", "wide"))
        assertEquals("tvdb", pickHeroPoster(listOf(emptyList(), listOf(small), listOf(titled)), "other", "wide"))
        assertEquals("other", pickHeroPoster(listOf(emptyList()), "other", "wide"))
        assertEquals("wide", pickHeroPoster(emptyList(), null, "wide"))
        assertNull(pickHeroPoster(emptyList(), null, null))
        // Data saver: nothing is gained by the bigger file, so the first good enough one is taken.
        assertEquals("tvdb", pickHeroPoster(listOf(listOf(small, sharp)), null, null, usefulWidth = 680))
    }

    @Test fun `TVmaze gives a poster that fills the banner and no bigger than it needs`() {
        fun poster(url: String, width: Int, main: Boolean = false, type: String = "poster") =
            """{"type":"$type","main":$main,"resolutions":{"original":{"url":"$url","width":$width,"height":1}}}"""
        fun pick(vararg images: String) = tvMazePosterArt(images.joinToString(",", "[", "]")).map { it.url }

        assertEquals(listOf("main"), pick(poster("huge", 4084), poster("main", 2000, main = true)))
        assertEquals(listOf("enough"), pick(poster("main", 1064, main = true), poster("huge", 2897), poster("enough", 2000)))
        assertEquals(emptyList(), pick(poster("tiny", 299, main = true), poster("wide", 1920, type = "background")))
        assertEquals(emptyList(), tvMazePosterArt("""[{"type":null,"main":false,"resolutions":{}}]"""))
    }

    @Test fun `only the banner uses the banner poster and AniList's cover comes last`() {
        val item = MetaPreview("anilist:1", "series", "Example", poster = "cover", banner = "wide")
        assertEquals("cover", homeHeroImageUrl(item))
        assertEquals("sharp", homeHeroImageUrl(item.copy(heroPoster = "sharp")))
        assertEquals("cover", item.withResolvedDiscoveryArtwork(item.copy(heroPoster = "sharp")).poster)
    }

    @Test fun `fanart posters are read with their season and without a language for no title`() {
        val answer = Json.parseToJsonElement(
            """{"tvposter":[{"url":"en","lang":"en","likes":"9"},{"url":"clean","lang":"00","likes":"1"}],
                "seasonposter":[{"url":"s2","lang":"","season":"2"},{"url":"any","lang":"00","season":"all"}]}""",
        ).jsonObject
        assertEquals(
            listOf(PosterArt("clean", 1000, hasTitle = false), PosterArt("en", 1000, hasTitle = true)),
            answer.fanartPosters("tvposter"),
        )
        assertEquals(mapOf(2 to listOf(PosterArt("s2", 1000, hasTitle = false))), answer.fanartSeasonPosters())
    }
}

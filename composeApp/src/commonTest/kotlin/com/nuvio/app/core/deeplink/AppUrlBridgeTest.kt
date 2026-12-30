package com.nuvio.app.core.deeplink

import com.nuvio.app.features.party.partyInviteLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppUrlBridgeTest {

    @Test
    fun `shares watch party invitations on the Anivio website`() {
        assertEquals("https://anivio.eu.cc/party?code=ABC234", partyInviteLink("abc 234"))
    }

    @Test
    fun `opens watch party invitations from Anivio and legacy app links`() {
        assertEquals(AppDeepLink.Party("ABC234"), parseAppDeepLink("anivio://party/ABC234"))
        assertEquals(AppDeepLink.Party("ABC234"), parseAppDeepLink("nuvio://party/ABC234"))
        assertNull(parseAppDeepLink("anivio://party/ABC"))
        assertNull(parseAppDeepLink("anivio://example.com/manifest.json"))
    }

    @Test
    fun `opens every in-app route from Anivio and legacy nuvio links alike`() {
        val routes = listOf(
            "meta?type=series&id=tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "meta/series/tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "detail/movie/tt0111161" to AppDeepLink.Meta(type = "movie", id = "tt0111161"),
            "details/series/anilist:21" to AppDeepLink.Meta(type = "series", id = "anilist:21"),
            "open/series/tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "watch/series/tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "series/tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "movie/tt0111161" to AppDeepLink.Meta(type = "movie", id = "tt0111161"),
            "imdb/series/tt0944947" to AppDeepLink.Meta(type = "series", id = "tt0944947"),
            "tmdb/tv/1399" to AppDeepLink.Meta(type = "series", id = "tmdb:1399"),
            "downloads" to AppDeepLink.Downloads,
            "party/ABC234" to AppDeepLink.Party("ABC234"),
        )
        for (scheme in listOf("anivio", "nuvio", "ANIVIO")) {
            for ((route, expected) in routes) {
                assertEquals(expected, parseAppDeepLink("$scheme://$route"), "$scheme://$route")
            }
        }
    }

    @Test
    fun `installs addons only from the schemes that already did`() {
        val addon = AppDeepLink.AddonInstall("https://free.nebulapro.xyz/sports/i/free/manifest.json")
        assertEquals(addon, parseAppDeepLink("nuvio://free.nebulapro.xyz/sports/i/free/manifest.json"))
        assertEquals(addon, parseAppDeepLink("stremio://free.nebulapro.xyz/sports/i/free/manifest.json"))
        // Addon installs have no confirmation step, so anivio:// links never start one.
        assertNull(parseAppDeepLink("anivio://free.nebulapro.xyz/sports/i/free/manifest.json"))
        assertNull(parseAppDeepLink("ANIVIO://free.nebulapro.xyz/sports/i/free/manifest.json"))
        assertNull(parseAppDeepLink("anivio://localhost/manifest.json"))
    }

    @Test
    fun `opens a title focused on one episode`() {
        val frierenEpisode = AppDeepLink.Meta(type = "series", id = "anilist:154587", season = 1, episode = 5)
        assertEquals(
            frierenEpisode,
            parseAppDeepLink("anivio://meta?type=series&id=anilist%3A154587&season=1&episode=5"),
        )
        assertEquals(
            frierenEpisode,
            parseAppDeepLink("anivio://watch?type=series&id=anilist%3A154587&season=1&ep=5"),
        )
        assertEquals(
            frierenEpisode,
            parseAppDeepLink("nuvio://meta?type=series&id=anilist%3A154587&season=1&episode=5"),
        )
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947", season = 2, episode = 3),
            parseAppDeepLink("anivio://series/tt0944947?season=2&episode=3"),
        )
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947", season = 2, episode = 3),
            parseAppDeepLink("anivio://imdb/series/tt0944947?season=2&episode=3"),
        )
    }

    @Test
    fun `an episode without a season or type still means a series episode`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "anilist:154587", episode = 5),
            parseAppDeepLink("anivio://watch/anilist:154587?ep=5"),
        )
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "anilist:154587", episode = 5),
            parseAppDeepLink("anivio://meta?id=anilist%3A154587&episode=5"),
        )
        assertEquals(
            AppDeepLink.Meta(type = "movie", id = "anilist:199"),
            parseAppDeepLink("anivio://watch/anilist:199?type=movie"),
        )
        assertNull(parseAppDeepLink("anivio://watch/anilist:154587"))
    }

    @Test
    fun `ignores episode targets that cannot be followed`() {
        val title = AppDeepLink.Meta(type = "series", id = "tt0944947")
        assertEquals(title, parseAppDeepLink("anivio://meta?type=series&id=tt0944947&episode=-1"))
        assertEquals(title, parseAppDeepLink("anivio://meta?type=series&id=tt0944947&episode=five"))
        assertEquals(title, parseAppDeepLink("anivio://meta?type=series&id=tt0944947&season=2"))
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947", episode = 4),
            parseAppDeepLink("anivio://meta?type=series&id=tt0944947&season=x&episode=4"),
        )
        assertEquals(
            AppDeepLink.Meta(type = "movie", id = "tt0111161"),
            parseAppDeepLink("anivio://meta?type=movie&id=tt0111161&season=1&episode=2"),
        )
    }

    @Test
    fun `keeps other catalogue types and rejects malformed ones`() {
        assertEquals(
            AppDeepLink.Meta(type = "manga", id = "mangadex:abc-123"),
            parseAppDeepLink("anivio://meta?type=manga&id=mangadex%3Aabc-123"),
        )
        assertNull(parseAppDeepLink("anivio://meta?type=..%2Fseries&id=tt0944947"))
        assertNull(parseAppDeepLink("anivio://meta?type=series"))
    }

    @Test
    fun `builds Anivio links that open the same title and episode`() {
        assertEquals("anivio://meta?type=series&id=anilist%3A21", buildMetaDeepLinkUrl("series", "anilist:21"))
        assertEquals(
            "anivio://meta?type=series&id=anilist%3A21&season=1&episode=1071",
            buildMetaDeepLinkUrl(type = "series", id = "anilist:21", season = 1, episode = 1071),
        )
        assertEquals(
            "anivio://meta?type=series&id=tt0944947&episode=3",
            buildMetaDeepLinkUrl(type = "series", id = "tt0944947", episode = 3),
        )
        // A season with no episode names nothing to focus on.
        assertEquals(
            "anivio://meta?type=series&id=tt0944947",
            buildMetaDeepLinkUrl(type = "series", id = "tt0944947", season = 2),
        )
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "anilist:21", season = 1, episode = 1071),
            parseAppDeepLink(buildMetaDeepLinkUrl(type = "series", id = "anilist:21", season = 1, episode = 1071)),
        )
        assertEquals("anivio://downloads", buildDownloadsDeepLinkUrl())
        assertEquals(AppDeepLink.Downloads, parseAppDeepLink(buildDownloadsDeepLinkUrl()))
    }

    @Test
    fun `shares titles and episodes on the Anivio website`() {
        assertEquals(
            "https://anivio.eu.cc/watch?type=series&id=anilist%3A21&title=One%20Piece",
            buildMetaShareUrl(type = "series", id = "anilist:21", title = "One Piece"),
        )
        assertEquals(
            "https://anivio.eu.cc/watch?type=series&id=anilist%3A21&season=1&episode=5" +
                "&title=Frieren%3A%20Beyond%20Journey%27s%20End",
            buildMetaShareUrl(
                type = "series",
                id = "anilist:21",
                season = 1,
                episode = 5,
                title = "Frieren: Beyond Journey's End",
            ),
        )
        assertEquals(
            "https://anivio.eu.cc/watch?type=movie&id=tt0111161",
            buildMetaShareUrl(type = "movie", id = "tt0111161", title = "  "),
        )
        // The website forwards the same query to the app, so both links must agree on it.
        val shareQuery = buildMetaShareUrl(type = "series", id = "anilist:21", season = 1, episode = 5)
            .substringAfter('?')
        assertEquals(
            buildMetaDeepLinkUrl(type = "series", id = "anilist:21", season = 1, episode = 5).substringAfter('?'),
            shareQuery,
        )
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "anilist:21", season = 1, episode = 5),
            parseAppDeepLink("anivio://watch?$shareQuery"),
        )
    }

    @Test
    fun `parses existing notification meta deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://meta?type=series&id=tt0944947"),
        )
    }

    @Test
    fun `parses direct nuvio addon install deeplink`() {
        assertEquals(
            AppDeepLink.AddonInstall("https://free.nebulapro.xyz/sports/i/free/manifest.json"),
            parseAppDeepLink("nuvio://free.nebulapro.xyz/sports/i/free/manifest.json"),
        )
    }

    @Test
    fun `parses stremio addon install deeplink`() {
        assertEquals(
            AppDeepLink.AddonInstall("https://free.nebulapro.xyz/sports/i/free/manifest.json"),
            parseAppDeepLink("stremio://free.nebulapro.xyz/sports/i/free/manifest.json"),
        )
    }

    @Test
    fun `parses direct imdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://series/tt0944947"),
        )
    }

    @Test
    fun `parses provider imdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://imdb/series/tt0944947"),
        )
    }

    @Test
    fun `parses provider tmdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tmdb:1399"),
            parseAppDeepLink("nuvio://tmdb/tv/1399"),
        )
    }

    @Test
    fun `does not treat reserved auth link as addon install`() {
        assertNull(parseAppDeepLink("nuvio://auth/trakt?code=abc"))
        assertNull(parseAppDeepLink("anivio://auth/trakt?code=abc"))
        assertNull(parseAppDeepLink("anivio://auth/discord?code=abc&state=xyz"))
        assertNull(parseAppDeepLink("anivio://auth/anilist#access_token=abc"))
    }

    @Test
    fun `ignores links on other schemes`() {
        assertNull(parseAppDeepLink("https://anivio.eu.cc/watch?type=series&id=tt0944947"))
        assertNull(parseAppDeepLink("anivios://meta?type=series&id=tt0944947"))
    }

    @Test
    fun `does not treat non-host stremio link as addon install`() {
        assertNull(parseAppDeepLink("stremio://detail/series/tt0944947"))
    }
}

package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.FanartClient
import com.nuvio.app.core.anilist.FanartConfig
import com.nuvio.app.core.anilist.TvdbClient
import com.nuvio.app.core.anilist.TvdbSettingsRepository
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.anilist.AniListHeroArtwork
import com.nuvio.app.features.anilist.AniListMetaSource
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The home and info pages' logo lookups against scripted answers from the real services' addresses.
 *
 * Each test uses ids of its own, because the clients keep what they learn for the whole process.
 */
class AnimeLogoLookupTest {
    private val clientField = AddonHttpClientProvider::class.java.getDeclaredField("client").apply { isAccessible = true }
    private val originalClient = clientField.get(AddonHttpClientProvider)
    private val requests = ConcurrentLinkedQueue<String>()

    /** Address fragment to answer. A null body is a dropped connection; unlisted addresses are a 404. */
    private val answers = linkedMapOf<String, () -> String?>()

    @Before
    fun setUp() {
        // Needs a build with some fanart.tv key, which only release builds have by default.
        assumeTrue(FanartConfig.isConfigured)
        TvdbSettingsRepository.setApiKey("test")
        answers["/v4/login"] = { """{"data":{"token":"t"}}""" }
        val scripted = Interceptor { chain ->
            val url = chain.request().url.toString()
            requests += url
            val answer = answers.entries.firstOrNull { it.key in url }?.value
            val body = if (answer == null) null else answer() ?: throw java.io.IOException("dropped")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200).message("")
                .body((body ?: "{}").toResponseBody("application/json".toMediaType()))
                .build()
        }
        clientField.set(AddonHttpClientProvider, OkHttpClient.Builder().addInterceptor(scripted).build())
    }

    @After
    fun tearDown() {
        clientField.set(AddonHttpClientProvider, originalClient)
    }

    private fun requested(fragment: String) = requests.count { fragment in it }

    private fun mapping(aniListId: Int, tvdbId: Int, season: Int = 1, extra: String = "", episodes: String? = null) = """{
        "mappings":{"anilist_id":$aniListId,"thetvdb_id":$tvdbId,"themoviedb_id":"5$tvdbId","mal_id":1$extra},
        "episodes":${episodes ?: """{"1":{"seasonNumber":$season,"episodeNumber":1,"title":{"en":"One"},"image":"still","overview":"synopsis"}}"""}
    }"""

    private fun media(aniListId: Int, title: String) = """{"data":{"Media":{
        "id":$aniListId,"title":{"english":"$title"},"episodes":1,"seasonYear":2026,"format":"TV",
        "coverImage":{"extraLarge":"cover"}
    }}}"""

    private val noArtwork = """{"data":{"artworks":[]}}"""
    private fun fanart(url: String) = """{"hdtvlogo":[{"url":"$url","lang":"en","likes":"3"}]}"""

    private suspend fun openInfoPage(aniListId: Int, onPartial: ((MetaDetails) -> Unit)? = null): MetaDetails =
        assertNotNull(AniListMetaSource.fetchMeta("anilist:$aniListId", "series", onPartialMeta = onPartial)).meta

    @Test
    fun `the info page finds the logo of a mapped show that only fanart has`(): Unit = runBlocking {
        answers["anilist_id=8100001"] = { mapping(8100001, 710001) }
        answers["graphql.anilist.co"] = { media(8100001, "Example Wedding") }
        answers["/series/710001/artworks"] = { noArtwork }
        answers["/tv/710001"] = { fanart("fanart-logo") }

        assertEquals("fanart-logo", openInfoPage(8100001).logo)
        assertEquals(0, requested("/search"), "a mapped show needs no title search")
    }

    @Test
    fun `a sequel uses its show's logo`(): Unit = runBlocking {
        answers["anilist_id=8100002"] = { mapping(8100002, 710002, season = 2) }
        answers["graphql.anilist.co"] = { media(8100002, "Example II") }
        answers["/series/710002/artworks"] = { noArtwork }
        answers["/tv/710002"] = { fanart("show-logo") }

        assertEquals("show-logo", openInfoPage(8100002).logo)
    }

    @Test
    fun `the info page shows home's logo at once and asks nobody for it`(): Unit = runBlocking {
        answers["anilist_id=8100003"] = { mapping(8100003, 710003) }
        answers["graphql.anilist.co"] = { media(8100003, "Example") }
        answers["/series/710003/artworks"] = { noArtwork }
        answers["/tv/710003"] = { fanart("home-logo") }
        val item = MetaPreview("anilist:8100003", "series", "Example")

        AniListHeroArtwork.resolve(listOf(item))
        assertEquals("home-logo", AniListHeroArtwork.snapshot()[item.stableKey()]?.logo)

        // Even with fanart.tv gone by then, and in the first quick version of the page.
        answers["/tv/710003"] = { null }
        answers["/series/710003/artworks"] = { Thread.sleep(600); noArtwork }
        val asked = requested("/tv/710003")
        var partial: MetaDetails? = null
        val full = openInfoPage(8100003) { partial = it }
        assertEquals("home-logo", full.logo)
        partial?.let { assertEquals("home-logo", it.logo) }
        assertEquals(asked, requested("/tv/710003"))
    }

    @Test
    fun `a logo already on screen is not swapped for another one`(): Unit = runBlocking {
        val clearLogo = ""","x":0},"images":[{"coverType":"Clearlogo","url":"early-logo"}],"y":{"z":0"""
        answers["anilist_id=8100004"] = { mapping(8100004, 710004, extra = clearLogo) }
        answers["graphql.anilist.co"] = { media(8100004, "Example") }
        answers["/series/710004/artworks"] = {
            Thread.sleep(900)
            """{"data":{"artworks":[{"type":23,"image":"https://late-logo","language":"eng","score":1}]}}"""
        }
        var partial: MetaDetails? = null
        val full = openInfoPage(8100004) { partial = it }

        assertEquals("early-logo", assertNotNull(partial).logo)
        assertEquals("early-logo", full.logo)
        assertEquals("early-logo", AnimeTitleLogos.known(8100004))
    }

    @Test
    fun `a dropped connection is not remembered as a title without a logo`(): Unit = runBlocking {
        answers["anilist_id=8100005"] = { mapping(8100005, 710005) }
        answers["/series/710005/artworks"] = { null }
        answers["/tv/710005"] = { null }
        val item = MetaPreview("anilist:8100005", "series", "Example")

        AniListHeroArtwork.resolve(listOf(item))
        assertNull(AniListHeroArtwork.snapshot()[item.stableKey()]?.logo)
        assertFalse(item.stableKey() in AniListHeroArtwork.attemptsSnapshot(), "would block the next launch")
        assertFalse(AniListHeroArtwork.hasUnresolved(listOf(item)), "must not ask again on every redraw")

        // The connection is back: neither client may answer from the failure.
        answers["/series/710005/artworks"] = { noArtwork }
        answers["/tv/710005"] = { fanart("found-later") }
        assertEquals("found-later", FanartClient.tvArtwork("710005")?.logoUrl)
        assertNotNull(TvdbClient.seriesArtwork("710005"))
    }

    @Test
    fun `the banner takes the whole show's untitled poster from the first source with one for a long show`(): Unit = runBlocking {
        val seasons = (1..8).map { 1 to it } + (1..30).map { 21 to it }
        val episodes = seasons.withIndex().joinToString(",", "{", "}") { (index, episode) ->
            """"${index + 1}":{"seasonNumber":${episode.first},"episodeNumber":${episode.second}}"""
        }
        answers["anilist_id=8100009"] = { mapping(8100009, 710009, episodes = episodes) }
        answers["/series/710009/artworks"] = {
            """{"data":{"artworks":[
                {"type":2,"image":"https://tvdb-titled","language":"eng","score":9,"width":680},
                {"type":2,"image":"https://tvdb-clean","language":null,"score":5,"width":680},
                {"type":3,"image":"https://wide","language":null,"score":5}]}}"""
        }
        answers["/tv/710009"] = { """{"tvposter":[{"url":"https://fanart-clean","lang":"00","likes":"2"}]}""" }
        val item = MetaPreview("anilist:8100009", "series", "Long Show", poster = "cover")

        AniListHeroArtwork.resolve(listOf(item))
        val found = assertNotNull(AniListHeroArtwork.snapshot()[item.stableKey()])
        assertEquals("https://tvdb-clean", found.heroPoster)
        assertEquals("https://tvdb-titled", found.poster, "not season 21's")
        assertEquals("https://wide", found.banner)
    }

    @Test
    fun `a sequel's banner only takes its own season's posters`(): Unit = runBlocking {
        answers["anilist_id=8100010"] = { mapping(8100010, 710010, season = 2) }
        answers["/seasons/55/extended"] = {
            """{"data":{"artwork":[{"type":7,"image":"https://season-two","language":null,"score":1,"width":680}]}}"""
        }
        answers["/series/710010/extended"] = {
            """{"data":{"seasons":[{"id":55,"number":2,"type":{"name":"Aired Order"},"image":"https://season-titled"}]}}"""
        }
        answers["/series/710010/artworks"] = {
            """{"data":{"artworks":[{"type":2,"image":"https://season-one","language":null,"score":5,"width":680}]}}"""
        }
        answers["/tv/710010"] = { """{"tvposter":[{"url":"https://fanart-one","lang":"00"}]}""" }
        val item = MetaPreview("anilist:8100010", "series", "Example II", poster = "cover")

        AniListHeroArtwork.resolve(listOf(item))
        assertEquals("https://season-two", AniListHeroArtwork.snapshot()[item.stableKey()]?.heroPoster)
    }

    @Test
    fun `a banner without a poster of its own gets the one added since`(): Unit = runBlocking {
        answers["anilist_id=8100011"] = { mapping(8100011, 710011) }
        answers["/series/710011/artworks"] = {
            """{"data":{"artworks":[
                {"type":2,"image":"https://new-poster","language":null,"score":5,"width":680},
                {"type":3,"image":"https://wide","language":null,"score":5}]}}"""
        }
        val item = MetaPreview("anilist:8100011", "series", "New Show", poster = "cover")
        val kept = item.copy(banner = "https://wide", heroPoster = "https://wide", logo = "logo")
        AniListHeroArtwork.hydrate(mapOf(item.stableKey() to kept))

        assertTrue(AniListHeroArtwork.hasUnresolved(listOf(kept)))
        AniListHeroArtwork.resolve(listOf(kept))
        assertEquals("https://new-poster", AniListHeroArtwork.snapshot()[item.stableKey()]?.heroPoster)
        assertFalse(AniListHeroArtwork.hasUnresolved(listOf(kept)))

        // Looked up just now and still without one: not again before tomorrow.
        val now = System.currentTimeMillis()
        val missing = kept.copy(id = "anilist:8100012")
        AniListHeroArtwork.hydrate(mapOf(missing.stableKey() to missing))
        AniListHeroArtwork.hydrateAttempts(mapOf(missing.stableKey() to now - 2 * 60 * 60 * 1000))
        assertFalse(AniListHeroArtwork.hasUnresolved(listOf(missing)))
    }

    @Test
    fun `a title nobody has a logo for is recorded as a miss`(): Unit = runBlocking {
        answers["anilist_id=8100006"] = { mapping(8100006, 710006) }
        answers["/series/710006/artworks"] = { noArtwork }
        answers["/tv/710006"] = { "{}" }
        val item = MetaPreview("anilist:8100006", "series", "Example")

        AniListHeroArtwork.resolve(listOf(item))
        assertTrue(item.stableKey() in AniListHeroArtwork.attemptsSnapshot())
        assertFalse(AniListHeroArtwork.hasUnresolved(listOf(item)))
    }

    @Test
    fun `scrolling away mid lookup is not remembered as a title without a logo`(): Unit = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        answers["/tv/710007"] = {
            asked.complete(Unit)
            release.await(5, TimeUnit.SECONDS)
            fanart("logo")
        }
        val lookup = launch(Dispatchers.Default) { FanartClient.tvArtwork("710007") }
        asked.await()
        lookup.cancel()
        release.countDown()
        lookup.cancelAndJoin()

        assertEquals("logo", FanartClient.tvArtwork("710007")?.logoUrl)
    }

    @Test
    fun `episodes without a synopsis get the right season's from TheTVDB`(): Unit = runBlocking {
        val episodes = (1..3).joinToString(",", "{", "}") { n ->
            """"$n":{"seasonNumber":2,"episodeNumber":$n,"title":{"en":"T$n"},"image":"still$n"}"""
        }
        answers["anilist_id=8100008"] = { mapping(8100008, 710008, episodes = episodes) }
        answers["graphql.anilist.co"] = { media(8100008, "Example II").replace(""""episodes":1""", """"episodes":3""") }
        answers["/series/710008/artworks"] = { noArtwork }
        answers["/series/710008/episodes"] = {
            listOf(1, 2).flatMap { s -> (1..3).map { n -> """{"number":$n,"seasonNumber":$s,"overview":"s$s e$n"}""" } }
                .joinToString(",", """{"data":{"episodes":[""", "]}}")
        }
        assertEquals(listOf("s2 e1", "s2 e2", "s2 e3"), openInfoPage(8100008).videos.map { it.overview })
    }
}

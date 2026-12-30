package com.nuvio.app.features.anilist

import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.details.FranchiseRelation
import com.nuvio.app.features.details.FranchiseRelationKind
import com.nuvio.app.features.details.loadFranchiseWatchOrder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.ReleaseCalendarRepository
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.resolveWatchedBadgesBulk
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Before
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals

/** Counts what the app really sends to AniList for everyday actions, against a scripted AniList. */
class AniListRequestCountTest {
    private val clientField = AddonHttpClientProvider::class.java.getDeclaredField("client").apply { isAccessible = true }
    private val originalClient = clientField.get(AddonHttpClientProvider)
    private val sent = ConcurrentLinkedQueue<String>()

    /** Episodes watched per show, as AniList has it. */
    private val progress = linkedMapOf(500 to 2, 501 to 7)
    private var refusesWrites = false

    @Before
    fun setUp() {
        val scripted = Interceptor { chain ->
            val request = chain.request()
            val answer = if (request.url.host == "graphql.anilist.co") {
                val body = Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
                aniList(body["query"]!!.jsonPrimitive.content, body["variables"]!!.jsonObject)
            } else {
                null
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (answer == null) 404 else 200).message("")
                .body((answer ?: "{}").toResponseBody("application/json".toMediaType()))
                .build()
        }
        clientField.set(AddonHttpClientProvider, OkHttpClient.Builder().addInterceptor(scripted).build())
    }

    @After
    fun tearDown() {
        clientField.set(AddonHttpClientProvider, originalClient)
    }

    private fun aniList(query: String, variables: JsonObject): String? {
        val word = Regex("SaveMediaListEntry|MediaListCollection|Summaries|Franchise|ReleaseWeek|Media\\(id|bannerImage avatar")
            .find(query)?.value ?: "other"
        sent += word
        fun ids() = variables["ids"]!!.jsonArray.map { it.jsonPrimitive.int }
        val data = when (word) {
            "bannerImage avatar" -> """{"Viewer":{"id":1,"name":"Viewer"}}"""
            "MediaListCollection" -> """{"anime":{"lists":[{"status":"CURRENT","entries":[${
                progress.keys.joinToString(transform = ::entry)
            }]}]},"manga":{"lists":[]},"Viewer":{"unreadNotificationCount":0}}"""
            "SaveMediaListEntry" -> {
                if (refusesWrites) return """{"data":null,"errors":[{"message":"validation"}]}"""
                val id = variables["mediaId"]!!.jsonPrimitive.int
                progress[id] = variables["progress"]!!.jsonPrimitive.int
                """{"SaveMediaListEntry":${entry(id)}}"""
            }
            "Summaries" -> """{"Page":{"media":[${ids().joinToString(transform = ::media)}]}}"""
            "Media(id" -> """{"Media":${media(Regex("id: (\\d+)").find(query)!!.groupValues[1].toInt())}}"""
            "Franchise" -> """{"Page":{"media":[${ids().joinToString { related(it, depth = 2) }}]}}"""
            "ReleaseWeek" -> {
                fun page(n: Int) = """{"pageInfo":{"hasNextPage":${n < 4}},"airingSchedules":[{"episode":$n,"airingAt":${1_800_000_000 + n},"media":${media(700 + n)}}]}"""
                val single = variables["page"]?.jsonPrimitive?.int
                if (single != null) """{"Page":${page(single)}}""" else (1..4).joinToString(",", "{", "}") { """"page$it":${page(it)}""" }
            }
            else -> return null
        }
        return """{"data":$data}"""
    }

    private fun media(id: Int) = """{"id":$id,"type":"ANIME","format":"TV","status":"FINISHED","episodes":12,"duration":24,
        "title":{"english":"Show $id"},"coverImage":{"extraLarge":"cover"}}"""

    private fun entry(id: Int) = """{"id":${id * 10},"status":"CURRENT","progress":${progress[id]},"updatedAt":${1_700_000_000 + progress.getValue(id)},"media":${media(id)}}"""

    /** A story of seven parts, 901 to 907. */
    private fun related(id: Int, depth: Int): String {
        val edges = if (depth == 0) null else listOfNotNull(
            (id - 1).takeIf { it >= 901 }?.let { """{"relationType":"PREQUEL","node":${related(it, depth - 1)}}""" },
            (id + 1).takeIf { it <= 907 }?.let { """{"relationType":"SEQUEL","node":${related(it, depth - 1)}}""" },
        )
        return media(id).dropLast(1) + (edges?.let { ""","relations":{"edges":[${it.joinToString()}]}""" } ?: "") + "}"
    }

    private fun count(what: String, action: suspend () -> Unit): Int = runBlocking {
        val before = sent.size
        withTimeout(110_000) { action() }
        (sent.size - before).also { println("ANILIST REQUESTS $what: $it ${sent.drop(before)}") }
    }

    private fun signIn() = runBlocking {
        AniListAuthRepository.handleAuthCallback("nuvio://auth/anilist#access_token=test&expires_in=9999999")
        withTimeout(10_000) { while (AniListAuthRepository.snapshot().accountId == null) delay(50) }
        AniListListRepository.refresh(forceRefresh = true)
    }

    private fun episode(show: Int, number: Int) =
        WatchedItem(id = "anilist:$show", type = "series", name = "Show", season = 1, episode = number, markedAtEpochMs = 1L)

    private fun shown(show: Int) = AniListListRepository.snapshot().anime.first { it.media?.id == show }.progress

    @Test
    fun `opening Home checks all watched shows with one request`() {
        val watched = (1..12).map { episode(8_200_000 + it, 1) }
        assertEquals(1, count("badges for 12 watched shows") { resolveWatchedBadgesBulk(watched, emptyList()) })
        assertEquals(0, count("the same on the next visit") { resolveWatchedBadgesBulk(watched, emptyList()) })
    }

    @Test
    fun `an episode marked watched is one request and shows at once`() {
        signIn()
        assertEquals(1, count("one episode watched") { AniListWatchedSyncAdapter.push(1, listOf(episode(500, 3))) })
        assertEquals(3, shown(500))
        assertEquals(7, shown(501))
    }

    @Test
    fun `after a refused write the lists show what AniList has`() {
        signIn()
        val before = shown(500)
        refusesWrites = true
        assertEquals(2, count("a refused write") { AniListWatchedSyncAdapter.push(1, listOf(episode(500, 11))) })
        assertEquals(before, shown(500))
    }

    @Test
    fun `a seven part story takes three requests at most`() {
        fun title(id: Int) = MetaPreview("anilist:$id", "series", "Show $id")
        val requests = count("watch order of a seven part story") {
            val order = loadFranchiseWatchOrder(title(901), listOf(FranchiseRelation(title(902), FranchiseRelationKind.Sequel)))
            assertEquals((901..907).map { "anilist:$it" }, order?.main?.map { it.title.id })
        }
        assertEquals(3, requests)
    }

    @Test
    fun `a calendar week is one request`() {
        val requests = count("one calendar week") {
            val week = ReleaseCalendarRepository.week(LocalDate(2027, 1, 11), TimeZone.UTC)
            assertEquals(listOf(1, 2, 3, 4), week.releases.map { it.episode })
        }
        assertEquals(1, requests)
    }
}

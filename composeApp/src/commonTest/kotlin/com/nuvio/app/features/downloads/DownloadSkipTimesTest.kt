package com.nuvio.app.features.downloads

import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.SkipLookup
import com.nuvio.app.features.player.skip.SkipServiceReplies
import com.nuvio.app.features.player.skip.isSkipServiceAnswer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadSkipTimesTest {
    private val hour = 60L * 60 * 1000
    private val opening = SkipInterval(60.0, 150.0, "op", "aniskip")
    private val ending = SkipInterval(1_300.0, 1_390.0, "ed", "aniskip")

    private fun episode(id: String, number: Int?, createdAt: Long = 1L, skipTimes: DownloadedSkipTimes? = null) =
        DownloadItem(
            id = id,
            contentType = "series",
            parentMetaId = "anilist:21",
            parentMetaType = "series",
            videoId = "anilist:21:1:$number",
            title = "Example",
            seasonNumber = number?.let { 1 },
            episodeNumber = number,
            streamTitle = "1080p",
            skipTimes = skipTimes,
            providerName = "Provider",
            sourceUrl = "https://example.test/video.mp4",
            fileName = "$id.mp4",
            status = DownloadStatus.Completed,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
        )

    @Test
    fun `downloads saved before skip times were kept still load and get theirs`() {
        val stored = Json.encodeToString(DownloadItem.serializer(), episode("old", 1))
        assertFalse("skipTimes" in stored)
        val loaded = Json.decodeFromString(DownloadItem.serializer(), stored)
        assertNull(loaded.skipTimes)
        assertTrue(loaded.needsSkipTimes(nowEpochMs = hour))
    }

    @Test
    fun `saved skip times survive a restart`() {
        val item = episode("a", 1, skipTimes = DownloadedSkipTimes(listOf(opening), 5L, isComplete = true))
        val stored = Json.encodeToString(DownloadItem.serializer(), item)
        assertEquals(item, Json.decodeFromString(DownloadItem.serializer(), stored))
    }

    @Test
    fun `movies and episodes with all their times are left alone and empty ones asked about less and less`() {
        assertFalse(episode("movie", null).needsSkipTimes(hour))
        val full = DownloadedSkipTimes(listOf(opening), checkedAtEpochMs = 0L, isComplete = true)
        assertFalse(episode("a", 1, skipTimes = full).needsSkipTimes(10_000 * hour))

        val new = episode("b", 1, createdAt = 0L, skipTimes = DownloadedSkipTimes(checkedAtEpochMs = 0L, isComplete = true))
        assertFalse(new.needsSkipTimes(23 * hour))
        assertTrue(new.needsSkipTimes(24 * hour))
        val old = new.copy(skipTimes = DownloadedSkipTimes(checkedAtEpochMs = 96 * hour, isComplete = true))
        assertFalse(old.needsSkipTimes(191 * hour))
        assertTrue(old.needsSkipTimes(192 * hour))
    }

    @Test
    fun `a full answer replaces the saved times and a partial one only adds`() {
        val newOpening = opening.copy(startTime = 65.0)
        assertEquals(listOf(newOpening), SkipLookup(listOf(newOpening), isComplete = true).updating(listOf(opening, ending)))
        assertEquals(
            listOf(newOpening, ending),
            SkipLookup(listOf(newOpening), isComplete = false).updating(listOf(opening, ending)),
        )
        assertEquals(listOf(opening), SkipLookup(emptyList(), isComplete = false, isUnreachable = true).updating(listOf(opening)))
    }

    @Test
    fun `a failed request is not an answer`() = runTest {
        val offline = SkipServiceReplies().also { it.of(null) { error("No connection") } }.toLookup(emptyList())
        assertTrue(offline.isUnreachable)
        assertFalse(offline.isComplete)

        val oneDown = SkipServiceReplies()
        assertEquals(1, oneDown.of(0) { 1 })
        assertEquals(0, oneDown.of(0) { error("Down") })
        assertFalse(oneDown.toLookup(emptyList()).isComplete)
        assertFalse(oneDown.toLookup(emptyList()).isUnreachable)

        assertTrue(isSkipServiceAnswer(404))
        assertFalse(isSkipServiceAnswer(429))
        assertFalse(isSkipServiceAnswer(503))
    }

    @Test
    fun `missing times are found one at a time from the newest and stop without a connection`() = runTest {
        var items = listOf(episode("old", 1, createdAt = 1L), episode("new", 2, createdAt = 2L), episode("movie", null))
        var online = false
        val asked = mutableListOf<Pair<String, Long>>()
        val finder = DownloadSkipTimesFinder(
            scope = backgroundScope,
            items = { items },
            lookUp = {
                asked += it.id to testScheduler.currentTime
                if (online) SkipLookup(listOf(opening), isComplete = true)
                else SkipLookup(emptyList(), isComplete = false, isUnreachable = true)
            },
            save = { saved, lookup ->
                items = items.map {
                    if (it.id == saved.id) it.copy(skipTimes = DownloadedSkipTimes(lookup.intervals, 1L, true)) else it
                }
            },
            isWanted = { true },
        )
        finder.request()
        testScheduler.advanceTimeBy(60_000)
        assertEquals(listOf("new"), asked.map { it.first })

        online = true
        asked.clear()
        finder.request()
        testScheduler.advanceTimeBy(60_000)
        assertEquals(listOf("new", "old"), asked.map { it.first })
        assertTrue(asked[1].second - asked[0].second >= 2_000)
        assertTrue(items.filter { it.isEpisode }.all { it.skipTimes?.intervals == listOf(opening) })
    }
}

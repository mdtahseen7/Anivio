package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMedia
import com.nuvio.app.core.anilist.AniListMediaListEntry
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AniListListWritesTest {
    private val lists = AniListListsSnapshot(
        anime = listOf(entry(1, progress = 3), entry(2, progress = 5)),
        manga = listOf(entry(3, type = "MANGA")),
        loadedAtEpochMs = 1_000L,
    )

    @Test
    fun aSavedEntryReplacesTheOldOneAndLeavesTheReadTimeAlone() {
        val updated = lists.withWrite(AniListListWrite.Saved(entry(1, progress = 4, updatedAt = 20)))
        assertEquals(listOf(4, 5), updated.anime.map { it.progress })
        assertEquals(lists.manga, updated.manga)
        assertEquals(1_000L, updated.loadedAtEpochMs, "the next full read must still happen on time")
    }

    @Test
    fun aNewTitleGoesOnTheListOfItsKind() {
        val anime = lists.withWrite(AniListListWrite.Saved(entry(9)))
        assertEquals(listOf(1, 2, 9), anime.anime.map { it.media?.id })
        val manga = lists.withWrite(AniListListWrite.Saved(entry(8, type = "MANGA")))
        assertEquals(listOf(3, 8), manga.manga.map { it.media?.id })
    }

    @Test
    fun anAnswerOlderThanTheListDoesNotUndoIt() {
        val updated = lists.withWrite(AniListListWrite.Saved(entry(1, progress = 1, updatedAt = 5)))
        assertEquals(3, updated.anime.first().progress)
    }

    @Test
    fun aRemovedEntryIsGone() {
        assertEquals(listOf(2), lists.withWrite(AniListListWrite.Removed(101)).anime.map { it.media?.id })
    }

    @Test
    fun anAnswerThatCannotBeReadIsNotGuessedAt() {
        fun decode(json: String) = decodeSavedListEntry(AniListClient.json.parseToJsonElement(json).jsonObject)
        assertNull(decode("""{"SaveMediaListEntry":null}"""))
        assertNull(decode("""{"SaveMediaListEntry":{"id":1,"status":"CURRENT","progress":2}}"""))
        assertEquals(
            2,
            decode("""{"SaveMediaListEntry":{"id":1,"status":"CURRENT","progress":2,"media":{"id":7}}}""")?.progress,
        )
        fun isDeleted(json: String) = isListEntryDeleted(AniListClient.json.parseToJsonElement(json).jsonObject)
        assertTrue(isDeleted("""{"DeleteMediaListEntry":{"deleted":true}}"""))
        assertFalse(isDeleted("""{"DeleteMediaListEntry":{"deleted":false}}"""))
    }

    @Test
    fun onlyTheLastEpisodeAsksForTheListsAgain() {
        assertFalse(entry(1, progress = 11).mayStillChange())
        assertTrue(entry(1, progress = 12).mayStillChange())
        assertFalse(entry(1, progress = 12, status = "COMPLETED").mayStillChange())
        assertTrue(entry(1, progress = 3, status = "COMPLETED").mayStillChange())
    }

    private fun entry(
        mediaId: Int,
        progress: Int = 0,
        type: String = "ANIME",
        status: String = "CURRENT",
        updatedAt: Long = 10,
    ) = AniListMediaListEntry(
        id = 100 + mediaId,
        status = status,
        progress = progress,
        updatedAt = updatedAt,
        media = AniListMedia(id = mediaId, type = type, episodes = 12),
    )
}

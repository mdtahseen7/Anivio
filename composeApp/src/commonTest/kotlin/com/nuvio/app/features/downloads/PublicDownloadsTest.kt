package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PublicDownloadsTest {
    private val episode = DownloadItem(
        id = "episode",
        contentType = "series",
        parentMetaId = "show",
        parentMetaType = "series",
        videoId = "show:1:2",
        title = "Re:ZERO",
        seasonNumber = 1,
        episodeNumber = 2,
        episodeTitle = "What? A \"new\" start/end",
        streamTitle = "Stream",
        providerName = "Provider",
        sourceUrl = "https://example.com/video.mkv",
        localFileUri = "file:/downloads/episode.mkv",
        fileName = "episode.mkv",
        status = DownloadStatus.Completed,
        downloadedBytes = 100L,
        totalBytes = 100L,
        createdAtEpochMs = 0L,
        updatedAtEpochMs = 0L,
    )

    @Test
    fun namesAreReadableAndAllowed() {
        assertEquals("Re-ZERO - S01E02 - What A new start-end", episode.publicDisplayName())
        assertEquals("Re-ZERO", episode.publicFolderName())
        assertEquals("Re-ZERO - S01E02", episode.copy(episodeTitle = null).publicDisplayName())
        assertEquals("葬送のフリーレン", episode.copy(title = "葬送のフリーレン", seasonNumber = null).publicDisplayName())
        assertEquals("Demon Slayer - Mugen Train", episode.copy(title = "Demon Slayer: Mugen Train").publicFolderName())
        assertEquals("Anivio", episode.copy(title = "???", seasonNumber = null).publicDisplayName())
        assertEquals("hidden", ".hidden.".toPublicFileName())
    }

    @Test
    fun longNamesAreCutBetweenCharacters() {
        val name = "あ".repeat(100).toPublicFileName(maxBytes = 80)
        assertEquals("あ".repeat(26), name)
        assertEquals("😀", "😀😀".toPublicFileName(maxBytes = 7))
        assertTrue(episode.copy(title = "a".repeat(300)).publicDisplayName().endsWith("start-end"))
    }

    @Test
    fun missingFilesAreNotCountedAsSaved() {
        val state = DownloadsUiState(listOf(episode, episode.copy(id = "gone")), missingIds = setOf("gone"))

        assertEquals(listOf("episode"), state.availableItems.map { it.id })
        assertEquals(1, state.storageSummary().completedCount)
        assertEquals(100L, state.storageSummary().bytes)
        // Being downloaded again.
        assertFalse(state.isMissing(episode.copy(id = "gone", status = DownloadStatus.Queued)))
    }

    @Test
    fun aFileIsInUseWhileItOpensAndPlays() {
        var now = 0L
        val use = DownloadPlaybackUse { now }
        assertFalse(use.isInUse("a"))

        use.handedOut("a")
        assertTrue(use.isInUse("a"))
        now = 20_000L
        assertFalse(use.isInUse("a"))

        use.handedOut("a")
        use.started("a")
        now = 90_000L
        assertTrue(use.isInUse("a"))
        use.ended("a")
        assertFalse(use.isInUse("a"))

        use.moved("a", "b")
        assertEquals("b", use.currentUri("a"))
        assertEquals("c", use.currentUri("c"))
    }
}

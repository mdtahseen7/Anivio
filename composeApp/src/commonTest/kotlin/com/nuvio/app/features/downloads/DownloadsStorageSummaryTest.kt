package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadsStorageSummaryTest {
    @Test
    fun `watched cleanup finds only the completed episode at the played file`() {
        val episode = DownloadItem(
            id = "download-1",
            contentType = "series",
            parentMetaId = "show-1",
            parentMetaType = "series",
            videoId = "episode-1",
            title = "Example",
            seasonNumber = 1,
            episodeNumber = 1,
            streamTitle = "1080p",
            providerName = "Provider",
            sourceUrl = "https://example.test/video.mp4",
            localFileUri = "file:///downloads/episode.mp4",
            fileName = "episode.mp4",
            status = DownloadStatus.Completed,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val replacement = episode.copy(id = "replacement", localFileUri = "file:///downloads/replacement.mp4")
        val movie = episode.copy(seasonNumber = null, episodeNumber = null)
        val unfinished = episode.copy(status = DownloadStatus.Paused)

        assertEquals(episode, listOf(replacement, episode).findCompletedEpisodeByLocalUri("file:///downloads/episode.mp4"))
        assertNull(listOf(replacement, movie, unfinished).findCompletedEpisodeByLocalUri("file:///downloads/episode.mp4"))
        assertNull(listOf(episode).findCompletedEpisodeByLocalUri(episode.sourceUrl))
    }

    @Test
    fun `summary counts queued paused active failed and stored bytes`() {
        val video = DownloadItem(
            id = "video-1",
            contentType = "series",
            parentMetaId = "show-1",
            parentMetaType = "series",
            videoId = "episode-1",
            title = "Example",
            streamTitle = "1080p",
            providerName = "Provider",
            sourceUrl = "https://example.test/video.mp4",
            fileName = "video.mp4",
            status = DownloadStatus.Completed,
            downloadedBytes = 120L,
            totalBytes = 100L,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val queued = video.copy(id = "video-2", status = DownloadStatus.Queued, totalBytes = null, downloadedBytes = 7L)
        val paused = video.copy(id = "video-3", status = DownloadStatus.Paused)
        val failed = video.copy(id = "video-4", status = DownloadStatus.Failed)

        val summary = DownloadsUiState(listOf(video, queued, paused, failed)).storageSummary()

        assertEquals(1, summary.queuedCount)
        assertEquals(0, summary.activeCount)
        assertEquals(1, summary.pausedCount)
        assertEquals(1, summary.completedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(100L + 7L + 120L + 120L, summary.bytes)
    }

    @Test
    fun `manga summary uses persisted page sizes`() {
        val item = MangaDownloadItem(
            id = "manga-1",
            parentMetaId = "manga",
            title = "Example",
            providerId = "provider",
            providerName = "Provider",
            chapterId = "chapter",
            chapterNumber = "1",
            pages = listOf(
                MangaDownloadPage(0, "one.jpg", "file:///one.jpg", sizeBytes = 12L),
                MangaDownloadPage(1, "two.jpg", "file:///two.jpg", sizeBytes = 30L),
            ),
            status = DownloadStatus.Completed,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        assertEquals(42L, MangaDownloadsUiState(listOf(item)).storageSummary().bytes)
    }
}

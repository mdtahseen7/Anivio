package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadedTitlesTest {
    @Test
    fun chaptersSitUnderTheirMangaInReadingOrder() {
        val manga = listOf(
            chapter("b", "Moth", "10"),
            chapter("a", "Lantern", "2"),
            chapter("b", "Moth", "9.5", DownloadStatus.Failed),
            chapter("b", "Moth", "Extra"),
        ).groupedByManga()

        assertEquals(listOf("Lantern", "Moth"), manga.map { it.title })
        assertEquals(listOf("9.5", "10", "Extra"), manga.last().chapters.map { it.chapterNumber })
        assertEquals(1, manga.last().failedCount)
    }

    @Test
    fun episodesSitUnderTheirShowAndMoviesDoNot() {
        val shows = listOf(video("a", 2, 1), video("a", 1, 12), video("film", null, null)).groupedByShow()

        assertEquals(1, shows.size)
        assertEquals(listOf(12, 1), shows.single().episodes.map { it.episodeNumber })
    }

    @Test
    fun queuedDownloadsComeAfterTheOthers() {
        val state = DownloadsUiState(
            listOf(
                video("a", 1, 3, DownloadStatus.Queued, createdAt = 1L),
                video("a", 1, 2, DownloadStatus.Paused, createdAt = 3L),
                video("a", 1, 1, DownloadStatus.Downloading, createdAt = 2L),
                video("a", 1, 4),
            ),
        )

        assertEquals(listOf(1, 2, 3), state.unfinishedItems.map { it.episodeNumber })
    }

    @Test
    fun continuesAfterTheLastFinishedOne() {
        assertEquals(3, listOf(1, 2, 3, 4).nextAfterLast { it == 2 })
        assertEquals(1, listOf(1, 2, 3).nextAfterLast { false })
        assertEquals(1, listOf(1, 2, 3).nextAfterLast { true })
        assertNull(emptyList<Int>().nextAfterLast { true })
    }

    private fun chapter(id: String, title: String, number: String, status: DownloadStatus = DownloadStatus.Completed) =
        MangaDownloadItem(
            id = "$id-$number", parentMetaId = id, title = title, providerId = "p", providerName = "P",
            chapterId = number, chapterNumber = number, status = status, createdAtEpochMs = 0L, updatedAtEpochMs = 0L,
        )

    private fun video(
        show: String, season: Int?, episode: Int?,
        status: DownloadStatus = DownloadStatus.Completed, createdAt: Long = 0L,
    ) = DownloadItem(
        id = "$show-$season-$episode", contentType = "series", parentMetaId = show, parentMetaType = "series",
        videoId = "v", title = show, seasonNumber = season, episodeNumber = episode, streamTitle = "s",
        providerName = "P", sourceUrl = "https://example.test/v.mp4", fileName = "v.mp4", status = status,
        createdAtEpochMs = createdAt, updatedAtEpochMs = createdAt,
    )
}

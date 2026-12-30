package com.nuvio.app.features.downloads

/** One show and the episodes of it that finished downloading, in viewing order. */
internal data class DownloadedShow(val id: String, val episodes: List<DownloadItem>) {
    val title: String get() = episodes.first().title
    val poster: String? get() = episodes.firstNotNullOfOrNull { it.poster } ?: episodes.firstNotNullOfOrNull { it.background }
}

/** One manga and every chapter of it that was downloaded or is on its way, in reading order. */
internal data class DownloadedManga(val id: String, val chapters: List<MangaDownloadItem>) {
    val title: String get() = chapters.first().title
    val poster: String? get() = chapters.firstNotNullOfOrNull { it.poster }
    val activeChapter: MangaDownloadItem? get() = chapters.firstOrNull { it.status == DownloadStatus.Downloading }
    val failedCount: Int get() = chapters.count { it.status == DownloadStatus.Failed }
}

internal fun List<DownloadItem>.groupedByShow(): List<DownloadedShow> =
    filter(DownloadItem::isEpisode)
        .sortedForSeriesDownloads()
        .groupBy { it.parentMetaId }
        .map { (id, episodes) -> DownloadedShow(id, episodes) }
        .sortedBy { it.title.lowercase() }

internal fun List<MangaDownloadItem>.groupedByManga(): List<DownloadedManga> =
    sortedWith(compareBy({ it.chapterNumber.toDoubleOrNull() ?: Double.MAX_VALUE }, { it.chapterNumber }))
        .groupBy { it.parentMetaId }
        .map { (id, chapters) -> DownloadedManga(id, chapters) }
        .sortedBy { it.title.lowercase() }

/** The downloads that need something first, oldest first, and then the ones waiting for their turn. */
internal val DownloadsUiState.unfinishedItems: List<DownloadItem>
    get() = activeItems.sortedWith(compareBy({ it.status == DownloadStatus.Queued }, { it.createdAtEpochMs }))

/** What to continue with: the one after the last that is [done], or the first when there is none. */
internal fun <T> List<T>.nextAfterLast(done: (T) -> Boolean): T? =
    getOrNull(indexOfLast(done) + 1) ?: firstOrNull()

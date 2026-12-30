package com.nuvio.app.features.downloads

import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.isDesktop
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.core.ui.OpenPage
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.details.MangaReaderProgressRepository
import com.nuvio.app.features.details.mangaReaderProgressKey
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.mangaChapterName
import com.nuvio.app.features.watched.WatchedRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val ANIME_TAB = 0

/** How many unfinished downloads show before the rest are folded away. */
private const val UNFINISHED_SHOWN = 4

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenMangaDownload: (MangaDownloadItem) -> Unit = {},
    initialShowId: String? = null,
    onNavigateToShow: ((showId: String, title: String) -> Unit)? = null,
    onBackFromShow: (() -> Unit)? = null,
) {
    val uiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val mangaUiState by remember {
        MangaDownloadsRepository.ensureLoaded()
        MangaDownloadsRepository.uiState
    }.collectAsStateWithLifecycle()

    // Seen here, so the button that leads here drops its mark.
    LaunchedEffect(uiState.completedItems.size) { DownloadsRepository.markCompletedSeen() }

    var selectedShowId by rememberSaveable(initialShowId) { mutableStateOf(initialShowId) }
    var selectedMangaId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTab by rememberSaveable { mutableStateOf(ANIME_TAB) }
    var downloadPendingDeletionId by rememberSaveable { mutableStateOf<String?>(null) }
    var mangaPendingDeletionId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    // Files and the permission can change in other apps while this screen is in the background.
    LifecycleResumeEffect(Unit) {
        DownloadSettingsRepository.refreshPublicFolderAccess()
        DownloadsRepository.refreshMissingFiles()
        DownloadsRepository.findMissingSkipTimes()
        onPauseOrDispose { }
    }
    val permissionRefusedText = stringResource(Res.string.downloads_public_folder_permission_refused)
    val requestPublicFolderPermission = rememberPublicFolderPermissionRequest { granted ->
        if (granted) {
            DownloadSettingsRepository.setSaveToPublicFolder(true)
            DownloadsRepository.refreshMissingFiles()
            DownloadsRepository.moveFinishedDownloads()
        } else {
            NuvioToastController.show(permissionRefusedText)
        }
    }
    val downloadStartedText = stringResource(Res.string.downloads_enqueue_started)
    val onDownloadAgain: (DownloadItem) -> Unit = { item ->
        // Without the permission the file may well be there, only out of reach.
        if (PublicDownloadsFolder.contains(item.localFileUri) &&
            PublicDownloadsFolder.access() == PublicFolderAccess.NeedsPermission
        ) {
            requestPublicFolderPermission()
        } else {
            DownloadsRepository.downloadMissingAgain(item.id) { NuvioToastController.show(downloadStartedText) }
        }
    }

    val manga = remember(mangaUiState.items) { mangaUiState.items.groupedByManga() }
    val openedManga = selectedMangaId?.let { id -> manga.firstOrNull { it.id == id } }
    val shows = remember(uiState.items) { uiState.completedItems.groupedByShow() }

    val closeShow: () -> Unit = { onBackFromShow?.invoke() ?: run { selectedShowId = null } }
    PlatformBackHandler(enabled = openedManga != null || (selectedShowId != null && onBackFromShow == null)) {
        if (openedManga != null) selectedMangaId = null else closeShow()
    }

    val showId = selectedShowId
    when {
        showId != null -> key(showId) {
            ShowPage(
                show = shows.firstOrNull { it.id == showId },
                uiState = uiState,
                onBack = closeShow,
                onOpenDownload = onOpenDownload,
                onDownloadAgain = onDownloadAgain,
                onDeleteDownload = { downloadPendingDeletionId = it },
            )
        }
        openedManga != null -> key(openedManga.id) {
            MangaPage(
                manga = openedManga,
                onBack = { selectedMangaId = null },
                onOpenChapter = onOpenMangaDownload,
                onDeleteChapter = { mangaPendingDeletionId = it },
            )
        }
        else -> {
            val animeListState = rememberLazyListState()
            val mangaListState = rememberLazyListState()
            val animeTab = selectedTab == ANIME_TAB
            val summary = if (animeTab) uiState.storageSummary() else mangaUiState.storageSummary()
            OpenPage(
                artwork = if (animeTab) uiState.pageArtwork(shows) else manga.firstOrNull()?.poster,
                listState = if (animeTab) animeListState else mangaListState,
                header = {
                    OpenPageHeader(
                        title = stringResource(Res.string.compose_settings_root_downloads_title),
                        onBack = onBack,
                        actions = {
                            // Manga stays inside the app, so it has no folder to show.
                            if (animeTab) OpenFolderButton()
                            val offersMove = PublicDownloadsFolder.access() != PublicFolderAccess.Unsupported &&
                                rememberPublicFolderSettings(uiState, requestPublicFolderPermission).offersMove
                            DownloadsHeaderButton(
                                icon = Icons.Rounded.Tune,
                                label = stringResource(
                                    if (offersMove) Res.string.downloads_settings_move_available else Res.string.downloads_settings,
                                ),
                                marked = offersMove,
                                onClick = { showSettings = true },
                            )
                        },
                    )
                    DownloadsTabs(
                        selectedIndex = selectedTab,
                        size = summary.bytes.takeIf { it > 0L }?.let { formatBytes(it) },
                        // There is no manga reader on a PC, so there is nothing to save for it either.
                        showManga = !isDesktop || manga.isNotEmpty(),
                        onSelected = { selectedTab = it },
                    )
                },
            ) {
                if (animeTab) {
                    animeTabContent(
                        uiState = uiState,
                        shows = shows,
                        summary = summary,
                        onOpenDownload = onOpenDownload,
                        onOpenShow = { show ->
                            onNavigateToShow?.invoke(show.id, show.title) ?: run { selectedShowId = show.id }
                        },
                        onDownloadAgain = onDownloadAgain,
                        onDeleteDownload = { downloadPendingDeletionId = it },
                    )
                } else {
                    mangaTabContent(
                        manga = manga,
                        summary = summary,
                        onOpenChapter = onOpenMangaDownload,
                        onOpenManga = { selectedMangaId = it.id },
                    )
                }
            }
        }
    }

    DeleteDownloadModal(
        downloadId = downloadPendingDeletionId,
        onDelete = DownloadsRepository::cancelDownload,
        onDismiss = { downloadPendingDeletionId = null },
    )
    DeleteDownloadModal(
        downloadId = mangaPendingDeletionId,
        onDelete = MangaDownloadsRepository::cancelDownload,
        onDismiss = { mangaPendingDeletionId = null },
    )
    if (showSettings) {
        SettingsSheet(
            publicFolder = if (PublicDownloadsFolder.access() == PublicFolderAccess.Unsupported) {
                null
            } else {
                rememberPublicFolderSettings(uiState, requestPublicFolderPermission)
            },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun OpenFolderButton() {
    val nothingSavedText = stringResource(Res.string.downloads_folder_empty)
    val failedText = stringResource(Res.string.downloads_folder_failed)
    DownloadsHeaderButton(Icons.Rounded.FolderOpen, stringResource(Res.string.downloads_open_directory)) {
        when (DownloadsPlatformDownloader.openDownloadsDirectory()) {
            OpenFolderResult.Opened -> Unit
            OpenFolderResult.NothingSaved -> NuvioToastController.show(nothingSavedText)
            OpenFolderResult.Failed -> NuvioToastController.show(failedText)
        }
    }
}

@Composable
private fun rememberPublicFolderSettings(
    uiState: DownloadsUiState,
    requestPermission: () -> Unit,
): PublicFolderSettings {
    val settings by remember {
        DownloadSettingsRepository.ensureLoaded()
        DownloadSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val moves by DownloadsRepository.publicMoves.collectAsStateWithLifecycle()
    val waitingCount = remember(uiState) {
        uiState.availableItems.count { !PublicDownloadsFolder.contains(it.localFileUri) }
    }
    return PublicFolderSettings(
        enabled = settings.saveToPublicFolder,
        onEnabledChange = { enabled ->
            if (enabled && PublicDownloadsFolder.access() == PublicFolderAccess.NeedsPermission) {
                requestPermission()
            } else {
                DownloadSettingsRepository.setSaveToPublicFolder(enabled)
                DownloadsRepository.moveFinishedDownloads()
            }
        },
        waitingCount = waitingCount,
        moves = moves,
        onMove = DownloadsRepository::moveAllToPublicFolder,
    )
}

@Composable
private fun SettingsSheet(publicFolder: PublicFolderSettings?, onDismiss: () -> Unit) {
    val settings by DownloadSettingsRepository.uiState.collectAsStateWithLifecycle()
    // Downloads are fetched from an installed plugin, which stream matching knows by its name. The
    // plugins may not be loaded yet when their own screen hasn't been opened this session.
    val plugins by remember {
        PluginRepository.initialize()
        PluginRepository.uiState
    }.collectAsStateWithLifecycle()
    DownloadSettingsSheet(
        serverNames = remember(plugins) { plugins.scrapers.filter { it.enabled }.map { it.name }.distinct() },
        currentServerName = settings.defaultServerAddonName,
        onSelectServer = DownloadSettingsRepository::setDefaultServerAddonName,
        removeWatchedEpisodes = settings.removeWatchedEpisodes,
        onRemoveWatchedEpisodesChange = DownloadSettingsRepository::setRemoveWatchedEpisodes,
        publicFolder = publicFolder,
        onDismiss = onDismiss,
    )
}

@Composable
private fun DeleteDownloadModal(downloadId: String?, onDelete: (String) -> Unit, onDismiss: () -> Unit) {
    if (downloadId == null) return
    NuvioStatusModal(
        title = stringResource(Res.string.action_delete_confirm_title),
        message = stringResource(Res.string.action_delete_confirm_message),
        isVisible = true,
        confirmText = stringResource(Res.string.action_yes),
        dismissText = stringResource(Res.string.action_no),
        onConfirm = {
            onDelete(downloadId)
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

private fun DownloadsUiState.pageArtwork(shows: List<DownloadedShow>): String? =
    (unfinishedItems.firstOrNull() ?: shows.firstOrNull()?.episodes?.first() ?: items.firstOrNull())
        ?.let { it.background ?: it.poster ?: it.episodeThumbnail }

private fun LazyListScope.animeTabContent(
    uiState: DownloadsUiState,
    shows: List<DownloadedShow>,
    summary: DownloadsStorageSummary,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenShow: (DownloadedShow) -> Unit,
    onDownloadAgain: (DownloadItem) -> Unit,
    onDeleteDownload: (String) -> Unit,
) {
    if (uiState.items.isEmpty()) {
        item(key = "empty") {
            DownloadEmptyState(
                title = stringResource(Res.string.downloads_empty_title),
                subtitle = stringResource(Res.string.downloads_empty_hint),
            )
        }
        return
    }

    val unfinished = uiState.unfinishedItems
    if (unfinished.isNotEmpty()) {
        item(key = "unfinished-title") {
            DownloadsSectionTitle(
                title = summary.unfinishedTitle(),
                summary = summary,
                actions = DownloadBulkActions(
                    onPause = DownloadsRepository::pauseActiveDownloads,
                    onResume = DownloadsRepository::resumePausedDownloads,
                    onRetry = DownloadsRepository::retryFailedDownloads,
                ),
            )
        }
        foldedItems(unfinished, key = { it.id }) { item ->
            VideoRow(
                item = item,
                title = item.title,
                detail = listOfNotNull(item.episodeCode(), item.unfinishedText()).joinToString(" • "),
                onOpen = { onOpenDownload(item) },
                onRetry = { DownloadsRepository.retryDownload(item.id) },
                onDelete = { onDeleteDownload(item.id) },
            )
        }
    }

    val movies = uiState.completedItems.filterNot(DownloadItem::isEpisode).sortedBy { it.title.lowercase() }
    if (shows.isEmpty() && movies.isEmpty()) return
    if (unfinished.isNotEmpty()) {
        item(key = "saved-title") {
            Spacer(Modifier.height(12.dp))
            DownloadsSectionTitle(stringResource(Res.string.downloads_saved))
        }
    }
    items(shows, key = { "show-${it.id}" }) { show ->
        DownloadedTitleRow(
            title = show.title,
            detail = show.detail(uiState),
            artwork = show.poster,
            manga = false,
            onClick = { onOpenShow(show) },
        )
    }
    items(movies, key = { "movie-${it.id}" }) { movie ->
        val missing = uiState.isMissing(movie)
        DownloadItemRow(
            title = movie.title,
            detail = if (missing) {
                stringResource(Res.string.downloads_missing)
            } else {
                "${stringResource(Res.string.media_movie)} • ${formatBytes(movie.totalBytes ?: movie.downloadedBytes)}"
            },
            status = if (missing) DownloadStatus.Failed else movie.status,
            playable = movie.isPlayable && !missing,
            onOpen = { onOpenDownload(movie) },
            onPause = {},
            onResume = {},
            onRetry = { onDownloadAgain(movie) },
            onDelete = { onDeleteDownload(movie.id) },
            artwork = { DownloadArtwork(movie.poster ?: movie.background, width = 62.dp, height = 88.dp) },
        )
    }
}

private fun LazyListScope.mangaTabContent(
    manga: List<DownloadedManga>,
    summary: DownloadsStorageSummary,
    onOpenChapter: (MangaDownloadItem) -> Unit,
    onOpenManga: (DownloadedManga) -> Unit,
) {
    if (manga.isEmpty()) {
        item(key = "empty") {
            DownloadEmptyState(
                title = stringResource(Res.string.downloads_manga_empty_title),
                subtitle = stringResource(Res.string.downloads_manga_empty_hint),
                manga = true,
            )
        }
        return
    }
    if (summary.activeCount + summary.queuedCount + summary.pausedCount + summary.failedCount > 0) {
        item(key = "unfinished-title") {
            DownloadsSectionTitle(
                title = summary.unfinishedTitle(),
                summary = summary,
                actions = DownloadBulkActions(
                    onPause = MangaDownloadsRepository::pauseActiveDownloads,
                    onResume = MangaDownloadsRepository::resumePausedDownloads,
                    onRetry = MangaDownloadsRepository::retryFailedDownloads,
                ),
            )
        }
    }
    items(manga, key = { it.id }) { title ->
        DownloadedTitleRow(
            title = title.title,
            detail = title.activityText() ?: title.detail(),
            isError = title.activeChapter == null && title.failedCount > 0,
            artwork = title.poster,
            manga = true,
            onClick = { onOpenManga(title) },
        )
        MangaChapterChips(
            chapters = title.chapters,
            next = title.rememberNextChapter(),
            // An unfinished chapter can't be read, but its manga's page shows what it is waiting for.
            onOpen = { chapter -> if (chapter.isPlayable) onOpenChapter(chapter) else onOpenManga(title) },
        )
    }
}

@Composable
private fun ShowPage(
    show: DownloadedShow?,
    uiState: DownloadsUiState,
    onBack: () -> Unit,
    onOpenDownload: (DownloadItem) -> Unit,
    onDownloadAgain: (DownloadItem) -> Unit,
    onDeleteDownload: (String) -> Unit,
) {
    OpenPage(
        artwork = show?.let { it.episodes.first().background ?: it.poster },
        listState = rememberLazyListState(),
        header = { OpenPageHeader(title = "", onBack = onBack) },
    ) {
        if (show == null) {
            item(key = "empty") {
                DownloadEmptyState(
                    title = stringResource(Res.string.downloads_empty_episodes),
                    subtitle = stringResource(Res.string.downloads_empty_hint),
                )
            }
            return@OpenPage
        }
        item(key = "header") {
            val available = show.episodes.filterNot(uiState::isMissing)
            val next = remember(available) {
                available.nextAfterLast { episode ->
                    WatchedRepository.isWatched(
                        id = episode.parentMetaId,
                        type = episode.parentMetaType,
                        season = episode.seasonNumber,
                        episode = episode.episodeNumber,
                    )
                }
            }
            DownloadedTitleHeader(
                title = show.title,
                detail = show.detail(uiState),
                artwork = show.poster,
                manga = false,
                openLabel = next?.episodeCode()?.let { stringResource(Res.string.downloads_play_item, it) },
                onOpen = { next?.let(onOpenDownload) },
            )
        }
        val seasons = show.episodes.groupBy { it.seasonNumber ?: 0 }
        seasons.forEach { (season, episodes) ->
            if (seasons.size > 1 || season == 0) {
                item(key = "season-$season") {
                    DownloadsSectionTitle(
                        if (season == 0) {
                            stringResource(Res.string.episodes_specials)
                        } else {
                            stringResource(Res.string.episodes_season, season)
                        },
                    )
                }
            }
            items(episodes, key = { it.id }) { episode ->
                val missing = uiState.isMissing(episode)
                val name = episode.episodeTitle?.trim()?.takeIf(String::isNotBlank)
                VideoRow(
                    item = episode,
                    title = name?.let { "${episode.episodeNumber}. $it" } ?: episode.episodeCode().orEmpty(),
                    detail = if (missing) {
                        stringResource(Res.string.downloads_missing)
                    } else {
                        formatBytes(episode.totalBytes ?: episode.downloadedBytes)
                    },
                    missing = missing,
                    onOpen = { onOpenDownload(episode) },
                    onRetry = { onDownloadAgain(episode) },
                    onDelete = { onDeleteDownload(episode.id) },
                )
            }
        }
    }
}

@Composable
private fun MangaPage(
    manga: DownloadedManga,
    onBack: () -> Unit,
    onOpenChapter: (MangaDownloadItem) -> Unit,
    onDeleteChapter: (String) -> Unit,
) {
    OpenPage(
        artwork = manga.poster,
        listState = rememberLazyListState(),
        header = { OpenPageHeader(title = "", onBack = onBack, alwaysShowBack = true) },
    ) {
        item(key = "header") {
            val next = manga.rememberNextChapter()
            DownloadedTitleHeader(
                title = manga.title,
                detail = manga.detail(),
                artwork = manga.poster,
                manga = true,
                openLabel = next?.let { stringResource(Res.string.downloads_read_item, it.chapterNumber) },
                onOpen = { next?.let(onOpenChapter) },
            )
        }
        items(manga.chapters, key = { it.id }) { chapter ->
            val completed = chapter.status == DownloadStatus.Completed
            DownloadItemRow(
                title = stringResource(Res.string.downloads_chapter, chapter.chapterNumber),
                detail = if (completed) mangaChapterName(chapter.chapterNumber, chapter.chapterTitle) else chapter.unfinishedText(),
                status = chapter.status,
                playable = chapter.isPlayable,
                progress = chapter.progressFraction.takeIf { chapter.totalPages > 0 },
                trailing = if (completed) {
                    pluralStringResource(Res.plurals.downloads_pages, chapter.pages.size, chapter.pages.size)
                } else {
                    null
                },
                onOpen = { onOpenChapter(chapter) },
                onPause = { MangaDownloadsRepository.pauseDownload(chapter.id) },
                onResume = { MangaDownloadsRepository.resumeDownload(chapter.id) },
                onRetry = { MangaDownloadsRepository.retryDownload(chapter.id) },
                onDelete = { onDeleteChapter(chapter.id) },
            )
        }
    }
}

@Composable
private fun VideoRow(
    item: DownloadItem,
    title: String,
    detail: String,
    missing: Boolean = false,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    DownloadItemRow(
        title = title,
        detail = detail,
        // Shown like a failed download: the retry button gets the file back.
        status = if (missing) DownloadStatus.Failed else item.status,
        playable = item.isPlayable && !missing,
        progress = item.progressFraction.takeIf { (item.totalBytes ?: 0L) > 0L },
        onOpen = onOpen,
        onPause = { DownloadsRepository.pauseDownload(item.id) },
        onResume = { DownloadsRepository.resumeDownload(item.id) },
        onRetry = onRetry,
        onDelete = onDelete,
        artwork = { DownloadArtwork(item.episodeThumbnail ?: item.background ?: item.poster, width = 104.dp, height = 62.dp) },
    )
}

/** Shows the first few items, and the rest once asked, so a whole queued season doesn't fill the page. */
private fun <T> LazyListScope.foldedItems(items: List<T>, key: (T) -> Any, row: @Composable (T) -> Unit) {
    items(items.take(UNFINISHED_SHOWN), key = key) { row(it) }
    val rest = items.drop(UNFINISHED_SHOWN)
    if (rest.isEmpty()) return
    item(key = "folded") {
        var open by rememberSaveable { mutableStateOf(false) }
        if (open) {
            Column(Modifier.fillMaxWidth()) {
                rest.forEach { key(key(it)) { row(it) } }
            }
        } else {
            OpenPagePill(
                label = stringResource(Res.string.downloads_show_more, rest.size),
                onClick = { open = true },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun DownloadsStorageSummary.unfinishedTitle(): String =
    stringResource(if (activeCount + queuedCount > 0) Res.string.downloads_downloading else Res.string.downloads_unfinished)

@Composable
private fun DownloadedShow.detail(uiState: DownloadsUiState): String {
    val available = episodes.filterNot(uiState::isMissing)
    val missingCount = episodes.size - available.size
    return listOfNotNull(
        pluralStringResource(Res.plurals.downloads_episodes, available.size, available.size),
        if (missingCount > 0) stringResource(Res.string.downloads_missing_count, missingCount) else null,
        formatBytes(available.sumOf { it.totalBytes ?: it.downloadedBytes }),
    ).joinToString(" • ")
}

@Composable
private fun DownloadedManga.detail(): String {
    val saved = chapters.count { it.status == DownloadStatus.Completed }
    val size = formatBytes(chapters.sumOf { chapter -> chapter.pages.sumOf { it.sizeBytes } })
    return "${pluralStringResource(Res.plurals.downloads_chapters, saved, saved)} • $size"
}

/** What is happening with the chapters that aren't finished, or null when they all are. */
@Composable
private fun DownloadedManga.activityText(): String? {
    val active = activeChapter
    val unfinished = chapters.count { it.status != DownloadStatus.Completed }
    return when {
        active != null -> "${stringResource(Res.string.downloads_chapter, active.chapterNumber)} • ${active.unfinishedText()}"
        failedCount > 0 -> pluralStringResource(Res.plurals.downloads_chapters_failed, failedCount, failedCount)
        unfinished > 0 -> pluralStringResource(Res.plurals.downloads_chapters_waiting, unfinished, unfinished)
        else -> null
    }
}

@Composable
private fun DownloadedManga.rememberNextChapter(): MangaDownloadItem? {
    val changes by MangaReaderProgressRepository.changes.collectAsStateWithLifecycle()
    return remember(this, changes) {
        chapters.filter(MangaDownloadItem::isPlayable).nextAfterLast { chapter ->
            MangaReaderProgressRepository.progressFor(
                mangaReaderProgressKey(chapter.parentMetaId, chapter.providerId, chapter.chapterId),
            )?.completed == true
        }
    }
}

@Composable
private fun DownloadItem.episodeCode(): String? {
    val season = seasonNumber ?: return null
    val episode = episodeNumber ?: return null
    return stringResource(Res.string.compose_player_episode_code_full, season, episode)
}

@Composable
private fun DownloadItem.unfinishedText(): String = when (status) {
    DownloadStatus.Queued -> stringResource(Res.string.downloads_queued)
    DownloadStatus.Paused -> stringResource(Res.string.downloads_status_paused, formatBytes(downloadedBytes))
    DownloadStatus.Failed -> errorMessage ?: stringResource(Res.string.downloads_status_failed)
    else -> if (bytesPerSecond > 0) {
        "${formatBytes(downloadedBytes)} • ${formatBytes(bytesPerSecond)}/s"
    } else {
        formatBytes(downloadedBytes)
    }
}

@Composable
private fun MangaDownloadItem.unfinishedText(): String = when {
    status == DownloadStatus.Failed -> errorMessage ?: stringResource(Res.string.downloads_status_failed)
    status == DownloadStatus.Queued -> stringResource(Res.string.downloads_queued)
    status == DownloadStatus.Paused -> stringResource(Res.string.downloads_paused)
    totalPages > 0 -> stringResource(Res.string.downloads_pages_progress, downloadedPages, totalPages)
    else -> stringResource(Res.string.downloads_downloading)
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 ${localizedByteUnit("B")}"
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    return when {
        value >= gib -> "${((value / gib) * 10.0).toInt() / 10.0} ${localizedByteUnit("GB")}"
        value >= mib -> "${((value / mib) * 10.0).toInt() / 10.0} ${localizedByteUnit("MB")}"
        value >= kib -> "${((value / kib) * 10.0).toInt() / 10.0} ${localizedByteUnit("KB")}"
        else -> "$bytes ${localizedByteUnit("B")}"
    }
}

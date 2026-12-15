package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.anilist.recordAniListMangaChapterRead
import com.nuvio.app.features.details.MangaReaderSettingsRepository
import com.nuvio.app.features.details.MangaImageScaleMode
import com.nuvio.app.features.details.MangaReadingMode
import com.nuvio.app.features.details.MangaReaderBookmark
import com.nuvio.app.features.details.MangaReaderProgressRepository
import com.nuvio.app.features.details.mangaReaderProgressKey
import com.nuvio.app.features.plugins.MangaPluginChapter
import com.nuvio.app.features.plugins.MangaPluginPage
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginScraper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.nuvio.app.features.settings.ReaderDisplayOptions
import com.nuvio.app.features.settings.readerModeText
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.rememberPlayerGestureController
import kotlin.math.roundToInt

private const val CONTROLS_AUTO_HIDE_MS = 3000L
private const val READER_SHEET_SCRIM = 0xFF16181D
private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Single reader implementation, rendered fullscreen at the details screen root
 * via [MangaReaderOverlay]. Owns page loading, completion reporting and
 * dismissal so every entry point shares one behavior.
 */
@Composable
internal fun MangaReaderHost(request: MangaReaderRequest) {
    var pages by remember(request.chapter.id, request.provider?.id, request.localPageUris) {
        mutableStateOf(emptyList<MangaPluginPage>())
    }
    var loadingPages by remember(request.chapter.id, request.provider?.id, request.localPageUris) {
        mutableStateOf(false)
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(request.chapter.id, request.provider?.id, request.localPageUris) {
        val localPages = request.localPageUris
        if (localPages != null) {
            pages = localPages.map(::MangaPluginPage)
            loadingPages = false
            return@LaunchedEffect
        }
        val provider = request.provider ?: run {
            pages = emptyList()
            loadingPages = false
            return@LaunchedEffect
        }
        loadingPages = true
        pages = PluginRepository.getMangaChapterPages(provider, request.chapter.id)
            .getOrDefault(emptyList())
            .filter { it.url.isNotBlank() }
        loadingPages = false
    }
    PlatformBackHandler(enabled = true, onBack = MangaReaderOverlay::close)
    val progressKey = mangaReaderProgressKey(
        metaId = request.metaId,
        providerId = request.providerId,
        chapterId = request.chapter.id,
    )
    LaunchedEffect(progressKey) {
        MangaReaderProgressRepository.recordChapterOpened(
            key = progressKey,
            title = request.title,
            chapterId = request.chapter.id,
            chapterNumber = request.chapter.number,
        )
    }
    MangaReaderDialog(
        title = request.title,
        sourceName = request.provider?.name ?: "Offline",
        chapter = request.chapter,
        chapters = request.chapters,
        pages = pages,
        loading = loadingPages,
        progressKey = progressKey,
        onDismiss = MangaReaderOverlay::close,
        onSelectChapter = MangaReaderOverlay::selectChapter,
        onChapterCompleted = { completed ->
            scope.launch { recordAniListMangaChapterRead(request.metaId, completed.number) }
        },
        recentHistory = MangaReaderProgressRepository.recentHistory(
            contentKeyPrefix = progressKey.substringBeforeLast('|') + "|",
        ),
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun MangaReaderDialog(
    title: String,
    sourceName: String,
    chapter: MangaPluginChapter,
    chapters: List<MangaPluginChapter>,
    pages: List<MangaPluginPage>,
    loading: Boolean,
    progressKey: String,
    onDismiss: () -> Unit,
    onSelectChapter: (MangaPluginChapter) -> Unit,
    onChapterCompleted: (MangaPluginChapter) -> Unit,
    recentHistory: List<com.nuvio.app.features.details.MangaReaderHistoryEntry> = emptyList(),
) {
    MangaReaderSettingsRepository.ensureLoaded()
    // Reuse the existing platform immersive abstraction. Android hides system bars;
    // iOS keeps the reader active while this overlay is mounted.
    val readerSettings by MangaReaderSettingsRepository.uiState.collectAsStateWithLifecycle()
    MangaReaderScreenMode(readerSettings.keepScreenAwake)
    val mode = readerSettings.readingMode
    val vertical = mode == MangaReadingMode.TOP_TO_BOTTOM || mode == MangaReadingMode.BOTTOM_TO_TOP
    val pageGap = if (readerSettings.pageSpacing) 8.dp else 0.dp
    val brightnessController = rememberPlayerGestureController()
    var brightness by remember(brightnessController) {
        mutableStateOf(brightnessController?.currentBrightness() ?: 1f)
    }
    val isPager = mode != MangaReadingMode.WEBTOON

    val scope = rememberCoroutineScope()
    val listState = key(progressKey) { rememberLazyListState() }
    val pagerState = key(progressKey, mode) {
        rememberPagerState(pageCount = { (pages.size + mode.pagesPerTurn - 1) / mode.pagesPerTurn })
    }
    var controlsVisible by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    // Pages currently pinched past 1x. The pager locks swiping while any is zoomed so
    // pan gestures never fight page turns.
    val zoomedPages = remember(progressKey, mode) { mutableStateListOf<Int>() }
    var positionRestored by remember(progressKey, mode) { mutableStateOf(false) }
    var completionReported by remember(progressKey) { mutableStateOf(false) }
    var bookmarkRevision by remember(progressKey) { mutableStateOf(0) }

    var preferredPage by remember(progressKey, mode) { mutableStateOf(0) }

    fun currentPosition(): Pair<Int, Int> = if (!isPager) {
        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
    } else {
        mode.pageForProgress(pagerState.currentPage, preferredPage) to 0
    }

    fun saveCurrentPosition() {
        if (!positionRestored || pages.isEmpty()) return
        val (pageIndex, offset) = currentPosition()
        MangaReaderProgressRepository.save(progressKey, pageIndex, offset)
    }

    LaunchedEffect(progressKey, pages.size, mode) {
        zoomedPages.clear()
        if (pages.isEmpty()) {
            positionRestored = false
            return@LaunchedEffect
        }

        val saved = MangaReaderProgressRepository.progressFor(progressKey)
        val pageIndex = saved?.pageIndex?.coerceIn(0, pages.lastIndex) ?: 0
        if (isPager) {
            preferredPage = pageIndex
            pagerState.scrollToPage(mode.turnForPage(pageIndex))
        } else {
            listState.scrollToItem(pageIndex, saved?.webtoonOffset?.coerceAtLeast(0) ?: 0)
        }
        positionRestored = true
        controlsVisible = true
    }

    LaunchedEffect(progressKey, pages.size, mode, positionRestored) {
        if (!positionRestored || pages.isEmpty()) return@LaunchedEffect
        snapshotFlow { currentPosition() }
            .distinctUntilChanged()
            .collect { (pageIndex, offset) ->
                MangaReaderProgressRepository.save(progressKey, pageIndex, offset)
            }
    }

    DisposableEffect(progressKey, mode, pages.size) {
        onDispose {
            if (positionRestored && pages.isNotEmpty()) {
                val (pageIndex, offset) = currentPosition()
                MangaReaderProgressRepository.save(progressKey, pageIndex, offset)
            }
        }
    }

    // Focus mode: controls hide a few seconds after the last tap or page turn.
    val currentPage = if (isPager) {
        (mode.firstPageOfTurn(pagerState.currentPage) + 1).coerceAtMost(pages.size.coerceAtLeast(1))
    } else {
        (listState.firstVisibleItemIndex + 1).coerceAtMost(pages.size.coerceAtLeast(1))
    }
    val currentOffset = if (isPager) 0 else listState.firstVisibleItemScrollOffset
    val webtoonAtEnd = if (isPager || pages.isEmpty()) {
        false
    } else {
        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()
        last != null && last.size > 0 && last.index == pages.lastIndex &&
            last.offset + last.size <= listState.layoutInfo.viewportEndOffset
    }
    LaunchedEffect(controlsVisible, currentPage, chapter.id, pages.size) {
        if (!controlsVisible) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        controlsVisible = false
    }
    fun reportChapterCompletedOnce() {
        if (completionReported || pages.isEmpty()) return
        completionReported = true
        val (pageIndex, offset) = currentPosition()
        MangaReaderProgressRepository.save(progressKey, pageIndex, offset, completed = true)
        onChapterCompleted(chapter)
    }

    val chapterIndex = chapters.indexOfFirst { it.id == chapter.id }
    val previous = chapters.getOrNull(chapterIndex - 1)
    val next = if (chapterIndex >= 0) chapters.getOrNull(chapterIndex + 1) else null

    val reachedEnd = positionRestored && pages.isNotEmpty() && if (isPager) {
        !pagerState.isScrollInProgress && pagerState.settledPage == mode.turnForPage(pages.lastIndex)
    } else {
        webtoonAtEnd && !listState.isScrollInProgress
    }
    LaunchedEffect(progressKey, reachedEnd) {
        if (reachedEnd) reportChapterCompletedOnce()
    }
    val canAutoAdvance = reachedEnd && readerSettings.autoAdvanceChapters && !settingsOpen && zoomedPages.isEmpty()
    LaunchedEffect(progressKey, canAutoAdvance, next?.id) {
        if (canAutoAdvance && next != null) {
            delay(700)
            onSelectChapter(next)
        }
    }

    val bookmarkPage = currentPosition().first
    fun toggleCurrentBookmark() {
        MangaReaderProgressRepository.toggleBookmark(progressKey, bookmarkPage, currentOffset)
        bookmarkRevision++
        controlsVisible = true
    }

    fun handlePageTap(x: Float, y: Float) {
        val fraction = if (vertical) y else x
        if (isPager) {
            val advance = if (mode.reversed) fraction < 0.30f else fraction > 0.70f
            when {
                fraction < 0.30f || fraction > 0.70f -> scope.launch {
                    val target = if (advance) pagerState.currentPage + 1 else pagerState.currentPage - 1
                    pagerState.animateScrollToPage(target.coerceIn(0, mode.turnForPage(pages.lastIndex)))
                    controlsVisible = true
                }
                else -> {
                    controlsVisible = !controlsVisible
                }
            }
        } else {
            val viewport = (listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset)
                .coerceAtLeast(1)
            when {
                fraction < 0.25f -> scope.launch {
                    listState.animateScrollBy(-viewport * 0.85f)
                    controlsVisible = true
                }
                fraction > 0.75f -> scope.launch {
                    listState.animateScrollBy(viewport * 0.85f)
                    controlsVisible = true
                }
                else -> controlsVisible = !controlsVisible
            }
        }
    }
    val bookmarkCount = remember(progressKey, bookmarkRevision, currentPage, currentOffset) {
        MangaReaderProgressRepository.bookmarksFor(progressKey).size
    }
    val currentBookmarked = remember(progressKey, bookmarkRevision, bookmarkPage, currentOffset) {
        MangaReaderProgressRepository.isBookmarked(progressKey, bookmarkPage, currentOffset)
    }

    // Advancing to a later chapter counts the current one as read even when the
    // last page was never reached (picker jump, next button). Backward moves
    // never report.
    fun goToChapter(target: MangaPluginChapter) {
        val currentNumber = chapterNumberOf(chapter)
        val targetNumber = chapterNumberOf(target)
        if (currentNumber != null && targetNumber != null && targetNumber > currentNumber) {
            reportChapterCompletedOnce()
        }
        saveCurrentPosition()
        onSelectChapter(target)
    }

    fun selectPreviousChapter(target: MangaPluginChapter) {
        saveCurrentPosition()
        onSelectChapter(target)
    }

    // In-window content (rendered by MangaReaderHost inside the details screen's
    // own root Box): no Dialog window, so no platform dialog width, no dim and no
    // separate-window touch handling.
    Box(modifier = Modifier.fillMaxSize()) {
                when {
                    loading -> ReaderStatus("Loading chapter pages…")
                    pages.isEmpty() -> ReaderStatus("This provider returned no pages for this chapter.")
                    isPager -> key(progressKey, mode) {
                        val onPageZoomChanged: (Int, Boolean) -> Unit = { index, zoomed ->
                            if (zoomed) {
                                if (index !in zoomedPages) zoomedPages.add(index)
                            } else {
                                zoomedPages.remove(index)
                            }
                        }
                        if (vertical) {
                            VerticalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                reverseLayout = mode == MangaReadingMode.BOTTOM_TO_TOP,
                                pageSpacing = pageGap,
                                userScrollEnabled = zoomedPages.isEmpty(),
                            ) { index ->
                                pages.getOrNull(index)?.let { page ->
                                    ZoomableMangaPage(
                                        page = page,
                                        onTap = ::handlePageTap,
                                        onZoomChanged = { onPageZoomChanged(index, it) },
                                        scaleMode = readerSettings.imageScaleMode,
                                        dataSaverEnabled = readerSettings.dataSaverEnabled,
                                        fillHeight = true,
                                        modifier = Modifier.fillMaxSize().clipToBounds(),
                                    )
                                }
                            }
                        } else {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                reverseLayout = mode.reverseHorizontalPager(LocalLayoutDirection.current == LayoutDirection.Rtl),
                                pageSpacing = pageGap,
                                userScrollEnabled = zoomedPages.isEmpty(),
                            ) { turn ->
                                val indices = mode.pagesForTurn(turn, pages.size)
                                if (indices.isEmpty()) return@HorizontalPager
                                if (indices.first == indices.last) {
                                    val index = indices.first
                                    ZoomableMangaPage(
                                        page = pages[index],
                                        onTap = ::handlePageTap,
                                        onZoomChanged = { onPageZoomChanged(index, it) },
                                        scaleMode = readerSettings.imageScaleMode,
                                        dataSaverEnabled = readerSettings.dataSaverEnabled,
                                        fillHeight = true,
                                        modifier = Modifier.fillMaxSize().clipToBounds(),
                                    )
                                } else {
                                    // Lay out physical left/right slots independently of the system locale.
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(pageGap)) {
                                            indices.forEachIndexed { slot, index ->
                                                key(index) {
                                                    ZoomableMangaPage(
                                                        page = pages[index],
                                                        onTap = { x, y -> handlePageTap((slot + x) / 2f, y) },
                                                        onZoomChanged = { onPageZoomChanged(index, it) },
                                                        scaleMode = readerSettings.imageScaleMode,
                                                        dataSaverEnabled = readerSettings.dataSaverEnabled,
                                                        fillHeight = true,
                                                        modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds(),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(pageGap),
                        userScrollEnabled = zoomedPages.isEmpty(),
                    ) {
                        itemsIndexed(pages, key = { index, page -> "${page.url}-$index" }) { index, page ->
                            ZoomableMangaPage(
                                page = page,
                                onTap = ::handlePageTap,
                                onZoomChanged = { zoomed ->
                                    if (zoomed) {
                                        if (index !in zoomedPages) zoomedPages.add(index)
                                    } else {
                                        zoomedPages.remove(index)
                                    }
                                },
                                scaleMode = readerSettings.imageScaleMode,
                                dataSaverEnabled = readerSettings.dataSaverEnabled,
                                fillHeight = false,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = controlsVisible,
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    ReaderTopBar(
                        title = title,
                        chapter = chapter,
                        sourceName = sourceName.takeIf { readerSettings.showSource },
                        chapters = chapters,
                        onDismiss = onDismiss,
                        onSelectChapter = ::goToChapter,
                        onSettings = { settingsOpen = true },
                        bookmarked = currentBookmarked,
                        bookmarkCount = bookmarkCount,
                        onToggleBookmark = ::toggleCurrentBookmark,
                    )
                }

                AnimatedVisibility(
                    visible = controlsVisible && pages.isNotEmpty(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    ReaderBottomBar(
                        showPageNumbers = readerSettings.showPageNumbers,
                        currentPage = currentPage,
                        lastVisiblePage = (currentPage + mode.pagesPerTurn - 1).coerceAtMost(pages.size),
                        totalPages = pages.size,
                        progressFraction = readerProgressFraction(
                            isPager = isPager,
                            currentPage = (currentPage + mode.pagesPerTurn - 1).coerceAtMost(pages.size),
                            totalPages = pages.size,
                            listState = listState,
                        ),
                        previous = previous,
                        next = next,
                        rightToLeft = mode == MangaReadingMode.RIGHT_TO_LEFT || mode == MangaReadingMode.SPREAD_RIGHT_TO_LEFT,
                        onPrevious = { previous?.let(::selectPreviousChapter) },
                        onNext = { next?.let(::goToChapter) },
                    )
                }
            }

    if (settingsOpen) {
        ReaderSettingsSheet(
            bookmarks = MangaReaderProgressRepository.bookmarksFor(progressKey),
            recentHistory = recentHistory,
            onSelectHistory = { entry ->
                chapters.firstOrNull { it.id == entry.chapterId }?.let {
                    goToChapter(it)
                    settingsOpen = false
                }
            },
            brightness = brightness,
            onBrightnessChange = { value ->
                brightness = brightnessController?.setBrightness(value) ?: value
            },
            onDismiss = { settingsOpen = false },
            onSelectBookmark = { bookmark ->
                if (pages.isNotEmpty()) {
                    scope.launch {
                        val targetPage = bookmark.pageIndex.coerceIn(0, pages.lastIndex)
                        if (isPager) {
                            pagerState.scrollToPage(mode.turnForPage(targetPage))
                            preferredPage = targetPage
                        } else listState.animateScrollToItem(
                            targetPage,
                            bookmark.webtoonOffset,
                        )
                        settingsOpen = false
                    }
                }
            },
        )
    }
}

/**
 * One manga page with pinch-to-zoom and double-tap zoom. Reports zoom state so the
 * pager can lock swiping while zoomed; zoom resets whenever the url changes.
 */
@Composable
private fun ZoomableMangaPage(
    page: MangaPluginPage,
    onTap: (Float, Float) -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    scaleMode: MangaImageScaleMode,
    dataSaverEnabled: Boolean,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val latestTap by rememberUpdatedState(onTap)
    val url = page.url
    val platformContext = LocalPlatformContext.current
    var scale by remember(url) { mutableStateOf(MIN_ZOOM) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var size by remember(url) { mutableStateOf(IntSize.Zero) }
    var retryAttempt by remember(url) { mutableStateOf(0) }
    var hasFailed by remember(url) { mutableStateOf(false) }

    fun applyZoom(next: Float) {
        val clamped = next.coerceIn(MIN_ZOOM, MAX_ZOOM)
        scale = clamped
        if (clamped <= MIN_ZOOM) offset = Offset.Zero
        onZoomChanged(clamped > MIN_ZOOM)
    }

    DisposableEffect(url) {
        onDispose { onZoomChanged(false) }
    }
    val transformable = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
        scale = next
        offset = if (next <= MIN_ZOOM) Offset.Zero else offset + panChange
        onZoomChanged(next > MIN_ZOOM)
    }
    val imageRequest = remember(url, page.headers, retryAttempt, dataSaverEnabled) {
        val sortedHeaders = page.headers.entries.sortedBy { it.key }.joinToString(prefix = "{", postfix = "}") { "${it.key}=${it.value}" }
        ImageRequest.Builder(platformContext)
            .data(url)
            .httpHeaders(
                NetworkHeaders.Builder().apply {
                    page.headers.forEach { (name, value) ->
                        if (name.isNotBlank() && value.isNotBlank()) set(name, value)
                    }
                }.build(),
            )
            // Keep provider headers in the cache identity so a cached anonymous response
            // cannot mask an authenticated image request.
            .memoryCacheKey("manga:$url:$sortedHeaders:$retryAttempt:${if (dataSaverEnabled) "small" else "full"}")
            .diskCacheKey("manga:$url:$sortedHeaders:$retryAttempt:${if (dataSaverEnabled) "small" else "full"}")
            .apply {
                if (dataSaverEnabled && fillHeight) size(1600, 2400)
            }
            .build()
    }
    Box(modifier = modifier) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            modifier = (if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                .onSizeChanged { size = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                // Let the pager/list win ordinary one-finger drags at 1x. The
                // transform gesture still receives pinch gestures, and takes over
                // panning after the page has been zoomed.
                .transformable(
                    state = transformable,
                    canPan = { scale > MIN_ZOOM },
                )
                .pointerInput(url) {
                    detectTapGestures(
                        onTap = {
                            if (size.width > 0 && size.height > 0) latestTap(it.x / size.width, it.y / size.height)
                        },
                        onDoubleTap = { if (scale > MIN_ZOOM) applyZoom(MIN_ZOOM) else applyZoom(DOUBLE_TAP_ZOOM) },
                    )
                },
            contentScale = when (scaleMode) {
                MangaImageScaleMode.FIT_WIDTH -> ContentScale.FillWidth
                MangaImageScaleMode.FIT_SCREEN -> ContentScale.Fit
                MangaImageScaleMode.ORIGINAL -> ContentScale.None
            },
            onError = {
                if (retryAttempt < 2) {
                    retryAttempt++
                } else {
                    hasFailed = true
                }
            },
        )
        if (hasFailed) {
            Surface(
                modifier = Modifier.align(Alignment.Center).clickable {
                    retryAttempt = 0
                    hasFailed = false
                },
                color = Color.Black.copy(alpha = 0.76f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "Retry image",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

private fun readerProgressFraction(
    isPager: Boolean,
    currentPage: Int,
    totalPages: Int,
    listState: androidx.compose.foundation.lazy.LazyListState,
): Float {
    if (totalPages <= 0) return 0f
    if (isPager) return (currentPage.toFloat() / totalPages).coerceIn(0f, 1f)
    val first = listState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0f
    val withinPage = if (first.size > 0) {
        (-first.offset).coerceIn(0, first.size).toFloat() / first.size.toFloat()
    } else {
        0f
    }
    return ((first.index + withinPage) / totalPages.toFloat()).coerceIn(0f, 1f)
}

@Composable
private fun ReaderStatus(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ReaderTopBar(
    title: String,
    chapter: MangaPluginChapter,
    sourceName: String?,
    chapters: List<MangaPluginChapter>,
    onDismiss: () -> Unit,
    onSelectChapter: (MangaPluginChapter) -> Unit,
    onSettings: () -> Unit,
    bookmarked: Boolean,
    bookmarkCount: Int,
    onToggleBookmark: () -> Unit,
) {
    var chapterMenuOpen by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent),
                ),
            )
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close reader", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Box {
                    Text(
                        text = "Chapter ${chapter.number}",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.pointerInput(chapter.id) {
                            detectTapGestures(onTap = { chapterMenuOpen = !chapterMenuOpen })
                        },
                    )
                    ChapterPickerDropdown(
                        expanded = chapterMenuOpen,
                        chapter = chapter,
                        chapters = chapters,
                        onDismiss = { chapterMenuOpen = false },
                        onSelectChapter = { chapterMenuOpen = false; onSelectChapter(it) },
                    )
                }
                Text(
                    text = title,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (sourceName != null) Text(
                text = sourceName,
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(end = 4.dp),
            )
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (bookmarked) "Remove bookmark" else "Bookmark page",
                    tint = if (bookmarked) MaterialTheme.colorScheme.primary else Color.White,
                )
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Rounded.MoreVert, "Reader settings${if (bookmarkCount > 0) ", $bookmarkCount bookmarks" else ""}", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ReaderBottomBar(
    showPageNumbers: Boolean,
    lastVisiblePage: Int,
    currentPage: Int,
    totalPages: Int,
    progressFraction: Float,
    previous: MangaPluginChapter?,
    next: MangaPluginChapter?,
    rightToLeft: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val progress = progressFraction.coerceIn(0f, 1f)
    val previousIcon = if (rightToLeft) Icons.Rounded.KeyboardArrowRight else Icons.Rounded.KeyboardArrowLeft
    val nextIcon = if (rightToLeft) Icons.Rounded.KeyboardArrowLeft else Icons.Rounded.KeyboardArrowRight
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)),
                ),
            )
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalIconButton(onClick = onPrevious, enabled = previous != null) {
                Icon(previousIcon, "Previous chapter", tint = Color.White)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showPageNumbers) Text(
                    text = if (lastVisiblePage > currentPage) {
                        "Pages $currentPage–$lastVisiblePage of $totalPages · ${(progress * 100).roundToInt()}%"
                    } else {
                        "Page $currentPage of $totalPages · ${(progress * 100).roundToInt()}%"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.18f),
                )
            }
            FilledTonalIconButton(onClick = onNext, enabled = next != null) {
                Icon(nextIcon, "Next chapter", tint = Color.White)
            }
        }
    }
}

/**
 * Range-first chapter picker: opens on the current chapter's 1–10 / 11–20 / …
 * range, with a back entry to the full range list. Pure (data in, callbacks
 * out) so it renders in Compose previews with fake chapters.
 */
@Composable
internal fun ChapterPickerDropdown(
    expanded: Boolean,
    chapter: MangaPluginChapter,
    chapters: List<MangaPluginChapter>,
    onDismiss: () -> Unit,
    onSelectChapter: (MangaPluginChapter) -> Unit,
) {
    val ranges = remember(chapters) { buildChapterRanges(chapters) }
    // The picker always opens on the range list so every 1–10 / 11–20 / … page is
    // visible first; picking a range drills into its chapters.
    var pickerRangeIndex by remember(expanded, chapter.id) {
        mutableStateOf(-1)
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = Color(READER_SHEET_SCRIM),
    ) {
        if (ranges.isEmpty()) {
            chapters.forEach { option ->
                DropdownMenuItem(
                    text = { Text("Chapter ${option.number}", color = Color.White) },
                    onClick = { onSelectChapter(option) },
                )
            }
        } else if (pickerRangeIndex !in ranges.indices) {
            ranges.forEachIndexed { index, (range, rangeChapters) ->
                DropdownMenuItem(
                    text = { Text("Chapters ${range.label} (${rangeChapters.size})", color = Color.White) },
                    trailingIcon = {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f),
                        )
                    },
                    onClick = { pickerRangeIndex = index },
                )
            }
        } else {
            val (range, rangeChapters) = ranges[pickerRangeIndex]
            DropdownMenuItem(
                text = {
                    Text(
                        "← ${range.label}",
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                },
                onClick = { pickerRangeIndex = -1 },
            )
            rangeChapters.forEach { option ->
                val isCurrent = option.id == chapter.id
                DropdownMenuItem(
                    text = {
                        Text(
                            "Chapter ${option.number}",
                            fontWeight = if (isCurrent) FontWeight.Bold else null,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            },
                        )
                    },
                    onClick = { onSelectChapter(option) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(
    bookmarks: List<MangaReaderBookmark>,
    recentHistory: List<com.nuvio.app.features.details.MangaReaderHistoryEntry>,
    onSelectHistory: (com.nuvio.app.features.details.MangaReaderHistoryEntry) -> Unit,
    brightness: Float,
    onBrightnessChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    onSelectBookmark: (MangaReaderBookmark) -> Unit,
) {
    val readerSettings by MangaReaderSettingsRepository.uiState.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(READER_SHEET_SCRIM),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Reading mode",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            MangaReadingMode.entries.forEach { mode ->
                val selected = readerSettings.readingMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton) {
                            MangaReaderSettingsRepository.setReadingMode(mode)
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(mode.readerModeText.titleRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                        )
                        Text(
                            text = stringResource(mode.readerModeText.descriptionRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f),
                        )
                    }
                }
            }
            Text(
                "Brightness",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(top = 12.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Brightness6, contentDescription = null, tint = Color.White.copy(alpha = 0.8f))
                Slider(
                    value = brightness,
                    onValueChange = onBrightnessChange,
                    valueRange = 0.05f..1f,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${(brightness * 100).roundToInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(
                "Image scaling",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(top = 12.dp),
            )
            MangaImageScaleMode.entries.forEach { scaleMode ->
                val selected = readerSettings.imageScaleMode == scaleMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton) {
                            MangaReaderSettingsRepository.setImageScaleMode(scaleMode)
                        }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(scaleMode.title, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                }
            }
            ReaderToggleRow(
                title = "Auto-advance chapters",
                description = "Open the next chapter after reaching the end.",
                checked = readerSettings.autoAdvanceChapters,
                onCheckedChange = MangaReaderSettingsRepository::setAutoAdvanceChapters,
            )
            ReaderToggleRow(
                title = "Data saver",
                description = "Reduce speculative page loading while reading.",
                checked = readerSettings.dataSaverEnabled,
                onCheckedChange = MangaReaderSettingsRepository::setDataSaverEnabled,
            )
            ReaderDisplayOptions(isTablet = false)
            if (recentHistory.isNotEmpty()) {
                Text(
                    "Recent chapters",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(top = 12.dp),
                )
                recentHistory.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectHistory(entry) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Chapter ${entry.chapterNumber}", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                entry.title,
                                color = Color.White.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Text(
                "Bookmarks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (bookmarks.isEmpty()) {
                Text(
                    "Bookmark a page with the ribbon button while reading.",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                bookmarks.forEach { bookmark ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectBookmark(bookmark) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Page ${bookmark.pageIndex + 1}${if (bookmark.webtoonOffset > 0) " · offset ${bookmark.webtoonOffset}" else ""}",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            Text(
                "Pinch or double-tap a page to zoom. Tap a page to hide or reveal controls.",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun ReaderToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            Text(description, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private val MangaImageScaleMode.title: String
    get() = when (this) {
        MangaImageScaleMode.FIT_WIDTH -> "Fit width"
        MangaImageScaleMode.FIT_SCREEN -> "Fit screen"
        MangaImageScaleMode.ORIGINAL -> "Original size"
    }

@Preview
@Composable
private fun ChapterPickerDropdownPreview() {
    val chapters = remember {
        (1..65).map { n -> MangaPluginChapter(id = "ch-$n", number = n.toString()) }
    }
    val current = remember { chapters.first { it.number == "58" } }
    NuvioTheme(darkTheme = true) {
        Surface(color = Color(0xFF0D0E12)) {
            Box(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Chapter ${current.number}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                ChapterPickerDropdown(
                    expanded = true,
                    chapter = current,
                    chapters = chapters,
                    onDismiss = {},
                    onSelectChapter = {},
                )
            }
        }
    }
}

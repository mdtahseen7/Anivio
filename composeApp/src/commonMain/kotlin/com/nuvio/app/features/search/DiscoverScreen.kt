package com.nuvio.app.features.search

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.features.anilist.AniListDiscoverRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.core.ui.desktopPageHorizontalPaddingForWidth
import com.nuvio.app.isDesktop
import com.nuvio.app.features.content.ContentModeRepository
import com.nuvio.app.features.content.ContentMode
import com.nuvio.app.features.home.components.posterGridColumnCountForWidth
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_title
import nuvio.composeapp.generated.resources.compose_search_discover_title
import org.jetbrains.compose.resources.stringResource

/**
 * Discover, lifted out of the search screen into its own tab.
 *
 * It was only ever reachable by opening Search and scrolling past the recent-searches list, which
 * buried a browsing surface behind a typing one. The section itself is unchanged — this owns the
 * same [SearchRepository] discover state, refresh and pagination that `SearchScreen` used to.
 */
@Composable
fun DiscoverScreen(
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    topChromePadding: Dp? = null,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    onCalendarReleaseClick: ((MetaPreview, Int?) -> Unit)? = null,
) {
    LaunchedEffect(Unit) { WatchedRepository.ensureLoaded() }
    val scope = rememberCoroutineScope()

    val discoverUiState by AniListDiscoverRepository.uiState.collectAsStateWithLifecycle()
    val contentMode by ContentModeRepository.mode.collectAsStateWithLifecycle()
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    if (showCalendar && contentMode == ContentMode.Anime) {
        ReleaseCalendarScreen(
            onBack = { showCalendar = false },
            onOpenRelease = { preview, episode ->
                if (onCalendarReleaseClick != null) {
                    onCalendarReleaseClick(preview, episode)
                } else {
                    onPosterClick?.invoke(preview)
                }
            },
            modifier = modifier,
            topChromePadding = topChromePadding,
        )
        return
    }
    val watchedUiState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(scrollToTopRequests) {
        scrollToTopRequests.collect { listState.animateScrollToItem(0) }
    }

    // A new page is a new screenful, so start it at the top rather than mid-grid.
    LaunchedEffect(discoverUiState.currentPage) {
        listState.animateScrollToItem(0)
    }

    // Each filter selection clears the page list, so this reloads whenever one changes.
    LaunchedEffect(
        discoverUiState.selectedType,
        discoverUiState.selectedCatalogKey,
        discoverUiState.filters,
    ) {
        if (discoverUiState.items.isEmpty()) AniListDiscoverRepository.refresh()
    }


    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val pagePadding = if (isDesktop) desktopPageHorizontalPaddingForWidth(maxWidth.value) else 16.dp
        val discoverColumns = if (isDesktop) {
            ((maxWidth.value - pagePadding.value * 2 + 12f) / 174f).toInt().coerceIn(2, 12)
        } else {
            posterGridColumnCountForWidth(maxWidth)
        }

        NuvioScreen(
            horizontalPadding = 0.dp,
            listState = listState,
            topPadding = if (topChromePadding != null) 0.dp else null,
            modifier = Modifier.fillMaxSize(),
        ) {
            stickyHeader {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(MaterialTheme.colorScheme.background)
                            .nuvioConsumePointerEvents(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = pagePadding)
                            .padding(
                                top = topChromePadding ?: WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                                bottom = if (isDesktop) 10.dp else 4.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.compose_search_discover_title),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (contentMode == ContentMode.Anime) {
                            TextButton(onClick = { showCalendar = true }) {
                                Text(stringResource(Res.string.calendar_title))
                            }
                        }
                    }
                }
            }

            discoverContent(
                state = discoverUiState,
                columns = discoverColumns,
                networkCondition = networkStatusUiState.condition,
                isSourceLoading = false,
                onTypeSelected = AniListDiscoverRepository::selectType,
                onCatalogSelected = AniListDiscoverRepository::selectCatalog,
                onFiltersChanged = AniListDiscoverRepository::setFilters,
                onRetry = {
                    NetworkStatusRepository.requestRefresh(force = true)
                    scope.launch { AniListDiscoverRepository.refresh(forceRefresh = true) }
                },
                watchedKeys = watchedUiState.watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                // The screen header above already says "Discover".
                showHeader = false,
                horizontalPadding = pagePadding,
                onPreviousPage = { scope.launch { AniListDiscoverRepository.previousPage() } },
                onNextPage = { scope.launch { AniListDiscoverRepository.nextPage() } },
            )
        }
    }
}

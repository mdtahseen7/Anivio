package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import com.nuvio.app.features.anime.PublicAnimeSource
import com.nuvio.app.features.anilist.ANILIST_ADDON_ID
import com.nuvio.app.features.anilist.ANILIST_SEARCH_MOVIE_TYPE
import com.nuvio.app.features.anilist.ANILIST_SEARCH_MANGA_TYPE
import com.nuvio.app.features.anilist.AniListSearchSource
import com.nuvio.app.features.anilist.AniListCatalogSource
import com.nuvio.app.features.anivio.enrichPreviewPostersWithAnivio
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.content.ContentMode
import com.nuvio.app.features.content.ContentModeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.anilist_row_movies
import nuvio.composeapp.generated.resources.anilist_row_popular
import nuvio.composeapp.generated.resources.anilist_source_name
import nuvio.composeapp.generated.resources.compose_search_results_series
import org.jetbrains.compose.resources.getString

/** Results per type, per page. Two types means two rows, so this is the size of each. */
private const val SEARCH_PER_PAGE = 30

/**
 * Text search backed by AniList instead of installed addons.
 *
 * Series and movies share one AniList request and keep separate rows. Both rows carry a paginating
 * [CatalogTarget.AniList] so "see all" continues through AniList rather than dead-ending.
 */
object AniListSearchRepository {
    private val log = Logger.withTag("AniListSearch")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var lastRequestKey: String? = null

    fun search(
        query: String,
        forceRefresh: Boolean = false,
        selectedType: String? = null,
        genre: String? = null,
        sort: String = "relevance",
    ) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            clear()
            return
        }

        val hideUnreleased = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent
        val includeAdult = AniListCatalogSource.adultContentEnabled()
        val mode = ContentModeRepository.mode.value
        val requestKey = "${normalizedQuery.lowercase()}|$hideUnreleased|$includeAdult|$mode|$selectedType|$genre|$sort"
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        lastRequestKey = requestKey

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            try {
                val manga = mode == ContentMode.Manga
                val types = if (manga) {
                    listOf(ANILIST_SEARCH_MANGA_TYPE)
                } else {
                    selectedType?.let(::listOf)
                        ?: listOf(com.nuvio.app.features.anilist.ANILIST_SEARCH_SERIES_TYPE, ANILIST_SEARCH_MOVIE_TYPE)
                }
                val pages = if (manga) {
                    AniListSearchSource.searchPages(
                        normalizedQuery, types, 1, SEARCH_PER_PAGE, forceRefresh, genre, sort,
                    )
                } else {
                    PublicAnimeSource.searchAnime(normalizedQuery, SEARCH_PER_PAGE, forceRefresh, types, genre, sort)
                }
                val sections = pages.mapNotNull { (type, page) ->
                    val visiblePage = if (manga) page else page.withUnreleasedFilter()
                    visiblePage.toSection(normalizedQuery, type, genre, sort)
                }
                ensureActive()
                val result = SearchUiState(
                    isLoading = false,
                    sections = sections,
                    emptyStateReason = SearchEmptyStateReason.NoResults.takeIf { sections.isEmpty() },
                )
                _uiState.value = result
                val enriched = enrichPreviewPostersWithAnivio(sections.flatMap { it.items }).associateBy { it.id }
                ensureActive()
                _uiState.compareAndSet(result, result.copy(sections = sections.map { section ->
                    section.copy(items = section.items.map { item -> enriched[item.id] ?: item })
                }))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w(error) { "AniList search failed for '$normalizedQuery'" }
                lastRequestKey = null
                _uiState.value = SearchUiState(
                    isLoading = false,
                    emptyStateReason = SearchEmptyStateReason.RequestFailed,
                    errorMessage = error.message,
                )
            }
        }
    }

    fun clear() {
        activeJob?.cancel()
        lastRequestKey = null
        _uiState.value = SearchUiState()
    }

    private suspend fun CatalogPage.toSection(query: String, contentType: String, genre: String?, sort: String): HomeCatalogSection? {
        if (items.isEmpty()) return null
        val sourceName = getString(Res.string.anilist_source_name)

        return HomeCatalogSection(
            key = "$ANILIST_ADDON_ID:search:$contentType:${query.lowercase()}:$genre:$sort",
            title = getString(contentType.searchSectionTitle()),
            subtitle = sourceName,
            addonName = sourceName,
            target = CatalogTarget.AniList(
                catalogId = contentType,
                contentType = contentType,
                searchQuery = query,
                searchGenre = genre,
                searchSort = sort,
            ),
            items = items,
            availableItemCount = items.size,
            hasMore = nextSkip != null,
        )
    }

    private fun String.searchSectionTitle() =
        if (equals(ANILIST_SEARCH_MANGA_TYPE, ignoreCase = true)) {
            Res.string.anilist_row_popular
        } else if (equals(ANILIST_SEARCH_MOVIE_TYPE, ignoreCase = true)) {
            Res.string.anilist_row_movies
        } else {
            Res.string.compose_search_results_series
        }

    private fun CatalogPage.withUnreleasedFilter(): CatalogPage {
        if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return this
        val filtered: List<MetaPreview> = items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        return if (filtered.size == items.size) this else copy(items = filtered)
    }
}

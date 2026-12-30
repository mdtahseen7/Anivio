package com.nuvio.app.features.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListPage
import com.nuvio.app.core.anilist.toMetaPreview
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anime.PublicAnimeRouter
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.DiscoverCatalogOption
import com.nuvio.app.features.search.DiscoverEmptyStateReason
import com.nuvio.app.features.search.DiscoverFilterSelection
import com.nuvio.app.features.search.DiscoverFilterSelectionCodec
import com.nuvio.app.features.search.DiscoverSelectionStorage
import com.nuvio.app.features.search.DiscoverUiState
import com.nuvio.app.features.content.ContentMode
import com.nuvio.app.features.content.ContentModeRepository
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * One screenful: 24 divides evenly into both the 3-column phone grid (8 rows) and the 4-column one
 * (6 rows). Discover pages explicitly rather than scrolling forever, so one page is one request and
 * AniList's 30-per-minute limit is unreachable by browsing.
 */
private const val PER_PAGE = 24

/** Content types the filter row offers, using the app's own type names. */
private const val TYPE_SERIES = "series"
private const val TYPE_MOVIE = "movie"
private const val TYPE_MANGA = "manga"

/**
 * Drives the Discover tab from AniList instead of installed addons.
 *
 * It publishes the same [DiscoverUiState] the addon-backed Discover did; the sort options (see
 * [ANILIST_DISCOVER_SORTS]) fill its "catalog" slot. Genres come from AniList's own
 * `GenreCollection`, so the list stays correct without being hard-coded here.
 */
object AniListDiscoverRepository {
    private val log = Logger.withTag("AniListDiscover")
    private val loadMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val hydrated = atomic(false)
    private var filtersJob: Job? = null

    private val _uiState = MutableStateFlow(
        DiscoverUiState(
            typeOptions = listOf(TYPE_SERIES, TYPE_MOVIE),
            selectedType = TYPE_SERIES,
            catalogOptions = catalogOptions(TYPE_SERIES, emptyList()),
            selectedCatalogKey = ANILIST_DISCOVER_SORTS.first().key,
        ),
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    fun setContentMode(mode: ContentMode) {
        val types = if (mode == ContentMode.Manga) listOf(TYPE_MANGA) else listOf(TYPE_SERIES, TYPE_MOVIE)
        val selectedType = types.first()
        _uiState.value = DiscoverUiState(
            typeOptions = types,
            selectedType = selectedType,
            catalogOptions = catalogOptions(selectedType, genres),
            selectedCatalogKey = ANILIST_DISCOVER_SORTS.first().key,
            filters = loadFilters(mode),
        )
    }

    /**
     * Pages already fetched for a given filter combination, so paging back — or returning to a
     * filter you had open earlier — costs nothing. [AniListClient] also caches the raw responses,
     * but this keeps the mapped previews too.
     */
    private val pageCache = mutableMapOf<String, CachedPage>()

    private var genres: List<String> = emptyList()
    /** Names from [genres] that are AniList *tags*, which take a different query argument. */
    private var tagNames: Set<String> = emptySet()

    fun selectType(type: String) {
        if (_uiState.value.selectedType == type) return
        _uiState.value = _uiState.value.copy(
            selectedType = type,
            catalogOptions = catalogOptions(type, genres),
            items = emptyList(),
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
    }

    fun selectCatalog(key: String) {
        if (_uiState.value.selectedCatalogKey == key) return
        _uiState.value = _uiState.value.copy(
            selectedCatalogKey = key,
            items = emptyList(),
            currentPage = 1,
            hasPreviousPage = false,
            hasNextPage = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
    }

    /**
     * Applies a whole filter combination at once. The filter sheet commits when it closes, so a
     * user ticking five chips costs one request rather than five against AniList's rate limit.
     */
    fun setFilters(filters: DiscoverFilterSelection) {
        val classified = filters.withNamesClassified(tagNames)
        if (_uiState.value.filters == classified) return
        _uiState.value = _uiState.value.copy(
            filters = classified,
            items = emptyList(),
            currentPage = 1,
            hasPreviousPage = false,
            hasNextPage = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        saveFilters(ContentModeRepository.mode.value, classified)
    }

    /** Loads the first page for the current filters. */
    suspend fun refresh(forceRefresh: Boolean = false) = load(page = 1, forceRefresh = forceRefresh)

    suspend fun nextPage() {
        val state = _uiState.value
        if (!state.hasNextPage || state.isLoading) return
        load(page = state.currentPage + 1, forceRefresh = false)
    }

    suspend fun previousPage() {
        val state = _uiState.value
        if (!state.hasPreviousPage || state.isLoading) return
        load(page = state.currentPage - 1, forceRefresh = false)
    }

    private suspend fun load(page: Int, forceRefresh: Boolean) = loadMutex.withLock {
        val current = _uiState.value
        if (current.isLoading) return@withLock
        val sort = ANILIST_DISCOVER_SORTS.firstOrNull { it.key == current.selectedCatalogKey }
            ?: ANILIST_DISCOVER_SORTS.first()

        // Pages and filter chips from the last session, so opening the tab paints without a request.
        hydrateFromCache()
        // Genres and tags feed the chip row, not the grid, so they resolve alongside rather than in
        // front of it: those two extra requests were most of what made Discover slow to open.
        ensureFiltersLoaded()

        val type = current.selectedType ?: TYPE_SERIES
        val request = buildAniListDiscoverRequest(
            page = page,
            perPage = PER_PAGE,
            contentType = type,
            sort = sort,
            filters = current.filters,
            includeAdult = AniListCatalogSource.adultContentEnabled(),
        )
        val cacheKey = aniListDiscoverCacheKey(
            request = request,
            sortKey = sort.key,
            source = PublicAnimeRouter.activeProvider.name.lowercase(),
        )
        pageCache[cacheKey]?.takeIf { !forceRefresh }?.let { cached ->
            _uiState.value = current.copy(
                items = cached.items,
                isLoading = false,
                currentPage = page,
                hasPreviousPage = page > 1,
                hasNextPage = cached.hasNextPage,
                nextSkip = null,
                emptyStateReason = DiscoverEmptyStateReason.NoResults.takeIf { cached.items.isEmpty() },
                errorMessage = null,
            )
            return@withLock
        }

        _uiState.value = current.copy(isLoading = true, errorMessage = null, emptyStateReason = null)

        try {
            val fetched = withContext(Dispatchers.Default) {
                fetchPage(
                    page = page,
                    type = type,
                    filters = current.filters,
                    sort = sort,
                    request = request,
                    forceRefresh = forceRefresh,
                )
            }
            val items = fetched.items.distinctBy { item -> "${item.type}:${item.id}" }
            pageCache[cacheKey] = CachedPage(items = items, hasNextPage = fetched.nextPage != null)
            _uiState.value = _uiState.value.copy(
                catalogOptions = catalogOptions(type, genres),
                items = items,
                isLoading = false,
                currentPage = page,
                hasPreviousPage = page > 1,
                hasNextPage = fetched.nextPage != null,
                nextSkip = null,
                emptyStateReason = DiscoverEmptyStateReason.NoResults.takeIf { items.isEmpty() },
                errorMessage = null,
            )
            withContext(Dispatchers.Default) { AniListDiscoverCache.savePages(pageCache) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "AniList discover load failed" }
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                emptyStateReason = DiscoverEmptyStateReason.RequestFailed.takeIf { _uiState.value.items.isEmpty() },
                errorMessage = error.message,
            )
        }
    }

    /**
     * Fills [pageCache] and the filter chips from disk, once per process. The in-memory caches die
     * with the process, so without this every launch paid for the first page again.
     */
    private suspend fun hydrateFromCache() {
        if (!hydrated.compareAndSet(expect = false, update = true)) return

        val (filters, pages) = withContext(Dispatchers.Default) {
            AniListDiscoverCache.loadFilters() to AniListDiscoverCache.loadPages()
        }
        if (filters != null && genres.isEmpty()) {
            genres = filters.genres
            tagNames = filters.tagNames
            _uiState.value = _uiState.value.copy(
                catalogOptions = catalogOptions(_uiState.value.selectedType ?: TYPE_SERIES, genres),
            )
        }
        // A page fetched in this session is fresher than the stored one.
        pages?.forEach { (key, cached) -> if (!pageCache.containsKey(key)) pageCache[key] = cached }
    }

    /** Filters are remembered per content mode: anime and manga offer different formats. */
    private fun loadFilters(mode: ContentMode): DiscoverFilterSelection =
        DiscoverFilterSelectionCodec.decode(DiscoverSelectionStorage.loadFilterSelection(mode.filterScope()))

    private fun saveFilters(mode: ContentMode, filters: DiscoverFilterSelection) {
        DiscoverSelectionStorage.saveFilterSelection(mode.filterScope(), DiscoverFilterSelectionCodec.encode(filters))
    }

    private fun ContentMode.filterScope(): String = name.lowercase()

data class AniListDiscoverPage(val items: List<MetaPreview>, val nextPage: Int?)

    private suspend fun fetchPage(
        page: Int,
        type: String,
        filters: DiscoverFilterSelection,
        sort: AniListDiscoverSort,
        request: AniListDiscoverRequest,
        forceRefresh: Boolean,
    ): AniListDiscoverPage {
        if (ContentModeRepository.mode.value == ContentMode.Manga) {
            return fetchAniListPage(page, request, forceRefresh)
        }
        // MAL and the Anivio API browse by at most one genre, so they get the first picked name
        // and the filters they cannot express are dropped rather than failing the page. A tag
        // still goes through when no genre is picked, as the single-select row always sent it:
        // dropping it would show an unfiltered page under an active tag.
        val selection = filters.normalized()
        val result = com.nuvio.app.features.anime.PublicAnimeSource.discover(
            page = page,
            contentType = type,
            genre = selection.genres.firstOrNull() ?: selection.tags.firstOrNull(),
            sort = sort.key,
            forceRefresh = forceRefresh,
        ) {
            val fetched = fetchAniListPage(page, request, forceRefresh)
            com.nuvio.app.features.catalog.CatalogPage(
                items = fetched.items,
                rawItemCount = fetched.items.size,
                nextSkip = fetched.nextPage,
            )
        }
        return AniListDiscoverPage(result.items, result.nextSkip)
    }

    private suspend fun fetchAniListPage(
        page: Int,
        request: AniListDiscoverRequest,
        forceRefresh: Boolean,
    ): AniListDiscoverPage {
        val data = AniListClient.query(
            query = request.query,
            variables = request.variables,
            forceRefresh = forceRefresh,
        )
        val pageObject = data["Page"] as? JsonObject ?: return AniListDiscoverPage(emptyList(), null)
        val parsed = AniListClient.json.decodeFromJsonElement(AniListPage.serializer(), pageObject)
        return AniListDiscoverPage(
            items = parsed.media.mapNotNull { it.toMetaPreview() },
            nextPage = (page + 1).takeIf { parsed.pageInfo?.hasNextPage == true && parsed.media.isNotEmpty() },
        )
    }

    /**
     * Resolves the chip row's vocabulary without holding up the grid, publishing whenever it lands.
     * AniList's 18 genres and the curated tags below are both pulled from the API so a name can never
     * drift from what it actually accepts, and a bad entry here drops out silently instead of
     * producing an empty grid.
     */
    private fun ensureFiltersLoaded() {
        if (genres.isNotEmpty()) return
        if (filtersJob?.isActive == true) return

        filtersJob = scope.launch {
            val (apiGenres, resolvedTags) = fetchFilterVocabulary()
            if (apiGenres.isEmpty() && resolvedTags.isEmpty()) return@launch

            tagNames = resolvedTags.toSet()
            genres = apiGenres + resolvedTags
            _uiState.value = _uiState.value.copy(
                catalogOptions = catalogOptions(_uiState.value.selectedType ?: TYPE_SERIES, genres),
            )
            AniListDiscoverCache.saveFilters(genres = genres, tagNames = tagNames)
        }
    }

    /**
     * Genres and curated tags as `(genres, tags)`, from **one** request: they were two separate
     * queries, which cost Discover's first open an extra slot of AniList's per-minute budget.
     *
     * Each half still degrades on its own, as when they were separate: a collection AniList returns
     * as `null` (a field-level error) empties only that half. A request that fails outright empties
     * both, and since the caller then publishes nothing, the next load simply tries again.
     */
    private suspend fun fetchFilterVocabulary(): Pair<List<String>, List<String>> {
        val data = runCatching {
            AniListClient.query(ANILIST_DISCOVER_FILTERS_QUERY)
        }.onFailure { error ->
            log.w(error) { "AniList genre and tag list lookup failed" }
        }.getOrNull() ?: return emptyList<String>() to emptyList<String>()

        val genres = runCatching { parseAniListGenreCollection(data) }
            .onFailure { error -> log.w(error) { "AniList genre list lookup failed" } }
            .getOrDefault(emptyList())
        val tags = runCatching { parseAniListCuratedTags(data) }
            .onFailure { error -> log.w(error) { "AniList tag list lookup failed" } }
            .getOrDefault(emptyList())
        return genres to tags
    }
}

/**
 * Both filter vocabularies in one request, read by [parseAniListGenreCollection] and
 * [parseAniListCuratedTags].
 */
private const val ANILIST_DISCOVER_FILTERS_QUERY =
    "query { GenreCollection MediaTagCollection { name isAdult isGeneralSpoiler } }"

/** AniList's genre names, blanks dropped. Throws when the collection is `null`. */
internal fun parseAniListGenreCollection(data: JsonObject): List<String> =
    data["GenreCollection"]
        ?.jsonArray
        ?.mapNotNull { it.jsonPrimitive.content.takeIf { name -> name.isNotBlank() } }
        .orEmpty()

/**
 * The [CURATED_TAGS] AniList actually offers, minus adult and spoiler tags. Throws when the
 * collection is `null`.
 */
internal fun parseAniListCuratedTags(data: JsonObject): List<String> {
    val collection = data["MediaTagCollection"]
        ?.jsonArray
        .orEmpty()
        .mapNotNull { element ->
            val tag = element as? JsonObject ?: return@mapNotNull null
            val name = tag["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val isAdult = tag["isAdult"]?.jsonPrimitive?.content == "true"
            val isSpoiler = tag["isGeneralSpoiler"]?.jsonPrimitive?.content == "true"
            name.takeIf { !isAdult && !isSpoiler }
        }
        .toSet()
    // Order follows CURATED_TAGS so the chip row reads deliberately rather than alphabetically.
    return CURATED_TAGS.filter { it in collection }
}

private fun catalogOptions(type: String, genres: List<String>): List<DiscoverCatalogOption> =
    ANILIST_DISCOVER_SORTS.map { sort ->
        DiscoverCatalogOption(
            key = sort.key,
            addonName = "AniList",
            manifestUrl = "",
            type = type,
            catalogId = sort.key,
            catalogName = sort.label,
            genreOptions = genres,
            genreRequired = false,
            supportsPagination = true,
        )
    }

private data class CachedPage(
    val items: List<MetaPreview>,
    val hasNextPage: Boolean,
)

private data class DiscoverFilters(
    val genres: List<String>,
    val tagNames: Set<String>,
)

/**
 * Discover's two disk caches.
 *
 * The filter vocabulary changes maybe once a season, so it is kept for a month and costs no requests
 * after the first run. Pages are kept for a day and bounded to the most recent handful, which is
 * enough for the tab to open on content and for paging back to be free.
 */
private object AniListDiscoverCache {
    // 2: the Trending sort gained a RELEASING filter, and the page cache key carries only the sort
    // name, so stored pages from the unfiltered query would otherwise keep being served.
    private const val VERSION = 2
    private const val FILTERS_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    private const val PAGES_MAX_AGE_MS = 24L * 60 * 60 * 1000
    private const val MAX_PAGES = 8

    private val log = Logger.withTag("AniListDiscoverCache")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun loadFilters(): DiscoverFilters? {
        val stored = decode<StoredDiscoverFilters>(ANILIST_DISCOVER_FILTERS_CACHE_KEY) ?: return null
        if (stored.version != VERSION || stored.isExpired(FILTERS_MAX_AGE_MS)) return null
        if (stored.genres.isEmpty()) return null
        return DiscoverFilters(genres = stored.genres, tagNames = stored.tagNames.toSet())
    }

    fun saveFilters(genres: List<String>, tagNames: Set<String>) {
        if (genres.isEmpty()) return
        encode(
            key = ANILIST_DISCOVER_FILTERS_CACHE_KEY,
            payload = StoredDiscoverFilters(
                version = VERSION,
                storedAtEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
                genres = genres,
                tagNames = tagNames.toList(),
            ),
        )
    }

    fun loadPages(): Map<String, CachedPage>? {
        val stored = decode<StoredDiscoverPages>(ANILIST_DISCOVER_PAGES_CACHE_KEY) ?: return null
        if (stored.version != VERSION || stored.isExpired(PAGES_MAX_AGE_MS)) return null
        return stored.pages
            .filter { page -> page.key.isNotBlank() && page.items.isNotEmpty() }
            .associate { page -> page.key to CachedPage(items = page.items, hasNextPage = page.hasNextPage) }
            .takeIf { it.isNotEmpty() }
    }

    fun savePages(pages: Map<String, CachedPage>) {
        // Newest keys last in a LinkedHashMap, so the tail is what the user was just looking at.
        val recent = pages.entries.toList().takeLast(MAX_PAGES)
        if (recent.isEmpty()) return
        encode(
            key = ANILIST_DISCOVER_PAGES_CACHE_KEY,
            payload = StoredDiscoverPages(
                version = VERSION,
                storedAtEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
                pages = recent.map { (key, cached) ->
                    StoredDiscoverPage(
                        key = key,
                        items = cached.items,
                        hasNextPage = cached.hasNextPage,
                    )
                },
            ),
        )
    }

    private inline fun <reified T> decode(key: String): T? {
        val payload = AniListCacheStorage.loadPayload(key)?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { json.decodeFromString<T>(payload) }
            .onFailure { error -> log.w(error) { "Discarding unreadable discover cache ($key)" } }
            .getOrNull()
    }

    private inline fun <reified T> encode(key: String, payload: T) {
        runCatching { AniListCacheStorage.savePayload(key, json.encodeToString(payload)) }
            .onFailure { error -> log.w(error) { "Failed to persist discover cache ($key)" } }
    }
}

private interface StoredWithTimestamp {
    val storedAtEpochMs: Long
}

private fun StoredWithTimestamp.isExpired(maxAgeMs: Long): Boolean =
    storedAtEpochMs <= 0L || EpisodeReleaseDatePlatform.nowEpochMs() - storedAtEpochMs > maxAgeMs

@Serializable
private data class StoredDiscoverFilters(
    val version: Int = 0,
    override val storedAtEpochMs: Long = 0L,
    val genres: List<String> = emptyList(),
    val tagNames: List<String> = emptyList(),
) : StoredWithTimestamp

@Serializable
private data class StoredDiscoverPages(
    val version: Int = 0,
    override val storedAtEpochMs: Long = 0L,
    val pages: List<StoredDiscoverPage> = emptyList(),
) : StoredWithTimestamp

@Serializable
private data class StoredDiscoverPage(
    val key: String = "",
    val items: List<MetaPreview> = emptyList(),
    val hasNextPage: Boolean = false,
)

/**
 * Finer-grained browse options on top of AniList's 18 genres, drawn from its tag vocabulary. Kept to
 * the ones people actually browse by — the full collection is 353 usable tags, far too many for a
 * chip row. Each is validated against the API before being offered.
 */
private val CURATED_TAGS = listOf(
    "Isekai",
    "Shounen",
    "Seinen",
    "Shoujo",
    "Josei",
    "School",
    "Magic",
    "Martial Arts",
    "Military",
    "Post-Apocalyptic",
    "Cyberpunk",
    "Space",
    "Robots",
    "Iyashikei",
    "Vampire",
    "Samurai",
    "Ninja",
    "Assassins",
    "Food",
    "Idol",
    "Revenge",
    "Survival",
    "Super Power",
    "Coming of Age",
)

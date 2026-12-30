package com.nuvio.app.features.plugins

import com.nuvio.app.features.addons.encodeUnsafeHttpUrlCharacters
import co.touchlab.kermit.Logger
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.plugins.runtime.PluginRuntime
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugins_error_enter_repo_url
import nuvio.composeapp.generated.resources.plugins_error_enter_valid_url
import nuvio.composeapp.generated.resources.plugins_error_provider_not_found
import nuvio.composeapp.generated.resources.plugins_repository_already_installed
import nuvio.composeapp.generated.resources.plugins_repository_install_failed
import nuvio.composeapp.generated.resources.plugins_repository_refresh_failed
import org.jetbrains.compose.resources.getString

@Serializable
private data class PluginRow(
    val url: String,
    val name: String? = null,
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

@Serializable
private data class PluginPushItem(
    val url: String,
    val name: String = "",
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

private data class PluginPersistenceSnapshot(
    val profileId: Int,
    val generation: Long,
    val revision: Long,
    val state: PluginsUiState,
)

private data class LoadedPluginState(
    val state: PluginsUiState,
    val requiresMigration: Boolean,
)

actual object PluginRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("PluginRepository")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(PluginsUiState())
    actual val uiState: StateFlow<PluginsUiState> = _uiState.asStateFlow()

    private var initialized = false
    private var pulledFromServer = false
    private var currentProfileId = 1
    private val activeRefreshJobs = mutableMapOf<String, Job>()
    private val automaticRefreshAttempts = mutableMapOf<String, Long>()
    private val persistenceGeneration = atomic(0L)
    private val persistenceRevision = atomic(0L)
    private val persistenceLock = SynchronizedObject()
    private val persistedRevisionByProfile = mutableMapOf<Int, Long>()

    actual fun initialize() {
        val effectiveProfileId = resolveEffectiveProfileId(ProfileRepository.activeProfileId)
        ensureStateLoadedForProfile(effectiveProfileId)
        val state = _uiState.value
        val nowEpochMs = currentEpochMillis()
        state.repositories.filter { repo ->
            shouldRefreshRepository(repo, state.scrapers, nowEpochMs) &&
                nowEpochMs - (automaticRefreshAttempts[repo.manifestUrl] ?: 0L) >= 15 * 60_000L
        }.forEach { repo ->
            automaticRefreshAttempts[repo.manifestUrl] = nowEpochMs
            refreshRepositoryInternal(repo.manifestUrl, pushAfterRefresh = false, ensureInitialized = false)
        }
    }

    actual fun onProfileChanged(profileId: Int) {
        val effectiveProfileId = resolveEffectiveProfileId(profileId)
        if (effectiveProfileId == currentProfileId && initialized) return

        cancelActiveRefreshes()
        automaticRefreshAttempts.clear()
        currentProfileId = effectiveProfileId
        initialized = false
        pulledFromServer = false
        _uiState.value = PluginsUiState()
    }

    actual fun clearLocalState() {
        cancelActiveRefreshes()
        automaticRefreshAttempts.clear()
        persistenceGeneration.incrementAndGet()
        currentProfileId = 1
        initialized = false
        pulledFromServer = false
        _uiState.value = PluginsUiState()
    }

    actual suspend fun pullFromServer(profileId: Int) {
        val effectiveProfileId = resolveEffectiveProfileId(profileId)
        ensureStateLoadedForProfile(effectiveProfileId)
        runCatching {
            val rows = SupabaseProvider.client.postgrest
                .from("plugins")
                .select {
                    filter { eq("profile_id", currentProfileId) }
                    order("sort_order", Order.ASCENDING)
                }
                .decodeList<PluginRow>()

            val urls = dedupeManifestUrls(rows.map { it.url })
            if (urls.isEmpty() && !pulledFromServer) {
                val localUrls = _uiState.value.repositories.map { it.manifestUrl }
                if (localUrls.isNotEmpty()) {
                    initialize()
                    pulledFromServer = true
                    pushToServer()
                    return
                }
            }

            val existingState = _uiState.value
            val existingReposByUrl = existingState.repositories.associateBy { it.manifestUrl }
            val nowEpochMs = currentEpochMillis()
            val nextRepos = urls.map { url ->
                val existing = existingReposByUrl[url]
                if (existing == null) {
                    PluginRepositoryItem(
                        manifestUrl = url,
                        name = url.substringBefore("?").substringAfterLast('/'),
                        isRefreshing = true,
                    )
                } else {
                    val shouldRefresh = shouldRefreshRepository(
                        repository = existing,
                        scrapers = existingState.scrapers,
                        nowEpochMs = nowEpochMs,
                    )
                    existing.copy(
                        isRefreshing = shouldRefresh,
                        errorMessage = if (shouldRefresh) null else existing.errorMessage,
                    )
                }
            }
            val nextScrapers = existingState.scrapers.filter { scraper ->
                urls.contains(scraper.repositoryUrl)
            }

            _uiState.value = PluginsUiState(
                pluginsEnabled = _uiState.value.pluginsEnabled,
                groupStreamsByRepository = _uiState.value.groupStreamsByRepository,
                repositories = nextRepos,
                scrapers = nextScrapers,
            )
            persist()

            nextRepos.filter(PluginRepositoryItem::isRefreshing).forEach { repository ->
                refreshRepository(repository.manifestUrl, pushAfterRefresh = false)
            }

            pulledFromServer = true
            initialized = true
        }.onFailure { error ->
            log.e(error) { "pullFromServer failed" }
        }
    }

    actual suspend fun addRepository(rawUrl: String): AddPluginRepositoryResult {
        initialize()
        val manifestUrl = try {
            normalizeManifestUrl(rawUrl)
        } catch (error: IllegalArgumentException) {
            return AddPluginRepositoryResult.Error(error.message ?: getString(Res.string.plugins_error_enter_valid_url))
        }

        if (_uiState.value.repositories.any { it.manifestUrl == manifestUrl }) {
            return AddPluginRepositoryResult.Error(getString(Res.string.plugins_repository_already_installed))
        }

        return try {
            val previousById = _uiState.value.scrapers.associateBy { it.id }
            val (repo, scrapers) = fetchRepositoryData(
                manifestUrl = manifestUrl,
                previousScrapers = previousById,
            )
            _uiState.update { state ->
                state.copy(
                    repositories = state.repositories + repo,
                    scrapers = mergeRefreshedScrapers(state.scrapers, manifestUrl, scrapers),
                )
            }
            persist()
            pushToServer()
            AddPluginRepositoryResult.Success(repo)
        } catch (error: Throwable) {
            AddPluginRepositoryResult.Error(error.message ?: getString(Res.string.plugins_repository_install_failed))
        }
    }

    actual fun removeRepository(manifestUrl: String) {
        initialize()
        _uiState.update { state ->
            state.copy(
                repositories = state.repositories.filterNot { it.manifestUrl == manifestUrl },
                scrapers = state.scrapers.filterNot { it.repositoryUrl == manifestUrl },
            )
        }
        persist()
        pushToServer()
    }

    actual fun refreshAll() {
        initialize()
        _uiState.value.repositories.forEach { repo ->
            refreshRepositoryInternal(repo.manifestUrl, pushAfterRefresh = false, ensureInitialized = false)
        }
    }

    actual fun refreshRepository(manifestUrl: String, pushAfterRefresh: Boolean) {
        refreshRepositoryInternal(manifestUrl, pushAfterRefresh, ensureInitialized = true)
    }

    private fun refreshRepositoryInternal(
        manifestUrl: String,
        pushAfterRefresh: Boolean,
        ensureInitialized: Boolean,
    ) {
        if (ensureInitialized) {
            initialize()
        }
        val existingJob = activeRefreshJobs[manifestUrl]
        if (existingJob?.isActive == true) return

        markRefreshing(manifestUrl)
        val refreshProfileId = currentProfileId
        var refreshJob: Job? = null
        refreshJob = scope.launch {
            try {
                val result = runCatching {
                    val previous = _uiState.value.scrapers.associateBy { it.id }
                    fetchRepositoryData(manifestUrl, previous)
                }

                if (refreshProfileId != currentProfileId || !isActive) return@launch

                _uiState.update { state ->
                    if (state.repositories.none { it.manifestUrl == manifestUrl }) return@update state
                    result.fold(
                        onSuccess = { (repo, scrapers) ->
                            val updatedRepos = state.repositories.map { existing ->
                                if (existing.manifestUrl == manifestUrl) repo else existing
                            }
                            state.copy(
                                repositories = updatedRepos,
                                scrapers = mergeRefreshedScrapers(state.scrapers, manifestUrl, scrapers),
                            )
                        },
                        onFailure = { error ->
                            state.copy(
                                repositories = state.repositories.map { existing ->
                                    if (existing.manifestUrl == manifestUrl) {
                                        existing.copy(
                                            isRefreshing = false,
                                            errorMessage = error.message ?: runBlocking { getString(Res.string.plugins_repository_refresh_failed) },
                                        )
                                    } else {
                                        existing
                                    }
                                },
                            )
                        },
                    )
                }
                persist()
                if (pushAfterRefresh) {
                    pushToServer()
                }
            } finally {
                if (activeRefreshJobs[manifestUrl] === refreshJob) {
                    activeRefreshJobs.remove(manifestUrl)
                }
            }
        }
        activeRefreshJobs[manifestUrl] = refreshJob
    }

    actual fun toggleScraper(scraperId: String, enabled: Boolean) {
        initialize()
        val current = _uiState.value.scrapers.firstOrNull { it.id == scraperId } ?: return
        if (!enabled || !current.manifestEnabled) {
            _uiState.update { state ->
                state.copy(
                    scrapers = state.scrapers.map { scraper ->
                        if (scraper.id == scraperId) scraper.copy(enabled = false) else scraper
                    },
                )
            }
            persist()
            return
        }

        // A newly discovered provider has metadata but no downloaded script yet. Fetch only this
        // provider when the user explicitly enables it, instead of installing every script in the
        // repository during repository discovery.
        if (current.code.isBlank()) {
            _uiState.update { state ->
                state.copy(
                    scrapers = state.scrapers.map { scraper ->
                        if (scraper.id == scraperId) {
                            scraper.copy(isInstalling = true, downloadErrorMessage = null)
                        } else {
                            scraper
                        }
                    },
                )
            }
            scope.launch {
                val result = runCatching {
                    fetchProviderCode(current.repositoryUrl, current.filename)
                }
                val code = result.getOrNull()?.takeIf { it.isNotBlank() }
                if (code == null) {
                    _uiState.update { state ->
                        state.copy(
                            scrapers = state.scrapers.map { scraper ->
                                if (scraper.id == scraperId) {
                                    // Keep only the provider name in state. The localized UI string
                                    // is resolved by Compose, avoiding resource access from the
                                    // repository's background scope.
                                    scraper.copy(isInstalling = false, downloadErrorMessage = current.name)
                                } else {
                                    scraper
                                }
                            },
                        )
                    }
                    persist()
                    return@launch
                }

                PluginStorage.saveScraperCode(
                    profileId = currentProfileId,
                    scraperId = current.id,
                    code = code,
                    overwrite = true,
                )
                _uiState.update { state ->
                    state.copy(
                        scrapers = state.scrapers.map { scraper ->
                            if (scraper.id == scraperId) {
                                scraper.copy(
                                    enabled = true,
                                    code = code,
                                    isInstalling = false,
                                    downloadErrorMessage = null,
                                )
                            } else {
                                scraper
                            }
                        },
                    )
                }
                moveScraperToTop(scraperId)
                persist()
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                scrapers = state.scrapers.map { scraper ->
                    if (scraper.id == scraperId) {
                        scraper.copy(enabled = if (scraper.manifestEnabled) enabled else false)
                    } else {
                        scraper
                    }
                },
            )
        }
        if (enabled) {
            moveScraperToTop(scraperId)
        }
        persist()
    }

    actual fun moveScraper(scraperId: String, moveUp: Boolean) {
        initialize()
        _uiState.update { state ->
            val list = state.scrapers.toMutableList()
            val index = list.indexOfFirst { it.id == scraperId }
            if (index < 0) return@update state
            // Constrained to the same repository so the grouped settings list and the
            // global order never disagree with each other.
            val repoUrl = list[index].repositoryUrl
            val neighbor = if (moveUp) {
                (index - 1 downTo 0).firstOrNull { list[it].repositoryUrl == repoUrl }
            } else {
                (index + 1 until list.size).firstOrNull { list[it].repositoryUrl == repoUrl }
            } ?: return@update state
            val moving = list.removeAt(index)
            // Removal shifts everything after it left by one, which exactly cancels
            // the +1 a downward move would otherwise need — both cases insert at
            // the neighbor's pre-removal index.
            list.add(neighbor, moving)
            state.copy(scrapers = list)
        }
        persist()
    }

    actual fun moveScraperTo(scraperId: String, targetScraperId: String) {
        initialize()
        _uiState.update { state ->
            val list = state.scrapers.toMutableList()
            val from = list.indexOfFirst { it.id == scraperId }
            val target = list.indexOfFirst { it.id == targetScraperId }
            if (from < 0 || target < 0 || from == target || list[from].repositoryUrl != list[target].repositoryUrl) {
                return@update state
            }
            val moving = list.removeAt(from)
            // The target is a drop position, including when dragging downward past it.
            list.add(target, moving)
            state.copy(scrapers = list)
        }
        persist()
    }

    private fun moveScraperToTop(scraperId: String) {
        _uiState.update { state ->
            val list = state.scrapers.toMutableList()
            val from = list.indexOfFirst { it.id == scraperId }
            if (from <= 0) return@update state
            val repositoryUrl = list[from].repositoryUrl
            val firstInRepository = list.indexOfFirst { it.repositoryUrl == repositoryUrl }
            if (firstInRepository < 0 || from == firstInRepository) return@update state
            val moving = list.removeAt(from)
            list.add(firstInRepository, moving)
            state.copy(scrapers = list)
        }
    }

    actual fun setPluginsEnabled(enabled: Boolean) {
        initialize()
        _uiState.update { it.copy(pluginsEnabled = enabled) }
        persist()
    }

    actual fun setGroupStreamsByRepository(enabled: Boolean) {
        initialize()
        _uiState.update { it.copy(groupStreamsByRepository = enabled) }
        persist()
    }

    actual fun exportSetupPayload(): String {
        initialize()
        val state = _uiState.value
        return json.encodeToString(
            PluginSetupBackup(
                pluginsEnabled = state.pluginsEnabled,
                groupStreamsByRepository = state.groupStreamsByRepository,
                repositories = state.repositories.map {
                    PluginRepositoryBackup(it.manifestUrl, it.name, it.version)
                },
                scrapers = state.scrapers.mapIndexed { index, scraper ->
                    PluginScraperBackup(
                        id = scraper.id,
                        repositoryUrl = scraper.repositoryUrl,
                        enabled = scraper.enabled,
                        order = index,
                    )
                },
            ),
        )
    }

    actual fun restoreSetupPayload(payload: String): Boolean {
        val backup = runCatching { json.decodeFromString<PluginSetupBackup>(payload) }.getOrNull() ?: return false
        if (backup.version != 1) return false
        initialize()
        val backupRepositories = backup.repositories.map {
            it.copy(manifestUrl = canonicalOfficialAnimeManifest(it.manifestUrl))
        }.distinctBy { it.manifestUrl }
        val backupRepos = backupRepositories.map { it.manifestUrl }.toSet()
        val enabledById = backup.scrapers.associate { canonicalOfficialAnimeScraperId(it.id) to it.enabled }
        val orderById = backup.scrapers.associate { canonicalOfficialAnimeScraperId(it.id) to it.order }
        _uiState.update { state ->
            val repositories = backupRepositories.map { requested ->
                state.repositories.firstOrNull { it.manifestUrl == requested.manifestUrl }
                    ?: PluginRepositoryItem(
                        manifestUrl = requested.manifestUrl,
                        name = requested.name.ifBlank { requested.manifestUrl },
                        version = requested.version,
                        isRefreshing = true,
                    )
            }
            val scrapers = state.scrapers
                .filter { it.repositoryUrl in backupRepos }
                .map { scraper ->
                    // Hentai providers are only ever turned on by hand, past the age check.
                    val restored = enabledById[scraper.id]?.takeIf { !it || scraper.group != ProviderGroup.Hentai }
                    scraper.copy(enabled = restored ?: scraper.enabled)
                }
                .sortedWith(compareBy { orderById[it.id] ?: Int.MAX_VALUE })
            state.copy(
                pluginsEnabled = backup.pluginsEnabled,
                groupStreamsByRepository = backup.groupStreamsByRepository,
                repositories = repositories,
                scrapers = scrapers,
            )
        }
        persist()
        backupRepositories.forEach { refreshRepositoryInternal(it.manifestUrl, pushAfterRefresh = false, ensureInitialized = false) }
        return true
    }

    actual fun setLocalPluginSearchPaused(paused: Boolean) {
        PluginRuntime.setSearchPaused(paused)
    }

    actual fun getEnabledScrapersForType(type: String): List<PluginScraper> {
        initialize()
        if (!_uiState.value.pluginsEnabled) return emptyList()
        return _uiState.value.scrapers.filter { scraper ->
            scraper.enabled && scraper.code.isNotBlank() && !scraper.manga && scraper.supportsType(type)
        }
    }

    actual fun getEnabledMangaScrapers(): List<PluginScraper> {
        initialize()
        if (!_uiState.value.pluginsEnabled) return emptyList()
        return _uiState.value.scrapers.filter { it.enabled && it.manga }
    }

    actual suspend fun getMangaChapters(
        scraper: PluginScraper,
        mangaId: String,
        title: String,
    ): Result<List<MangaPluginChapter>> = pluginResult {
        PluginRuntime.getMangaChapters(scraper.code, scraper.id, mangaId, title)
    }

    actual suspend fun getMangaChapterPages(
        scraper: PluginScraper,
        chapterId: String,
    ): Result<List<MangaPluginPage>> = pluginResult {
        PluginRuntime.getMangaChapterPages(scraper.code, scraper.id, chapterId)
    }

    actual suspend fun testScraper(scraperId: String): Result<List<PluginRuntimeResult>> {
        initialize()
        val scraper = _uiState.value.scrapers.find { it.id == scraperId }
            ?: return Result.failure(IllegalArgumentException(getString(Res.string.plugins_error_provider_not_found)))

        val mediaType = if (scraper.supportsType("movie")) "movie" else "tv"
        val season = if (mediaType == "tv") 1 else null
        val episode = if (mediaType == "tv") 1 else null
        return executeScraperInternal(
            scraper = scraper,
            tmdbId = "603",
            mediaType = mediaType,
            season = season,
            episode = episode,
            respectSearchPause = false,
        )
    }

    actual suspend fun executeScraper(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): Result<List<PluginRuntimeResult>> =
        executeScraperInternal(scraper, tmdbId, mediaType, season, episode, respectSearchPause = true)

    private suspend fun executeScraperInternal(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        respectSearchPause: Boolean,
    ): Result<List<PluginRuntimeResult>> {
        val resolvedTmdbId = resolvePluginTmdbId(
            tmdbId = tmdbId,
            mediaType = mediaType,
        )

        return pluginResult {
            PluginRuntime.executePlugin(
                code = scraper.code,
                tmdbId = resolvedTmdbId,
                mediaType = pluginCallMediaType(mediaType, scraper.supportedTypes, season, episode),
                season = season,
                episode = episode,
                scraperId = scraper.id,
                respectSearchPause = respectSearchPause,
            )
        }
    }

    /** A plugin that times out is a failed plugin; only the caller's own cancellation is passed on. */
    private suspend fun <T> pluginResult(run: suspend () -> T): Result<T> = try {
        Result.success(run())
    } catch (error: Throwable) {
        currentCoroutineContext().ensureActive()
        Result.failure(error)
    }

    private suspend fun resolvePluginTmdbId(
        tmdbId: String,
        mediaType: String,
    ): String {
        val trimmed = tmdbId.trim()
        if (trimmed.isBlank()) return tmdbId

        return TmdbService.ensureTmdbId(
            videoId = trimmed,
            mediaType = mediaType,
        ) ?: trimmed
    }

    private suspend fun fetchRepositoryData(
        manifestUrl: String,
        previousScrapers: Map<String, PluginScraper>,
    ): Pair<PluginRepositoryItem, List<PluginScraper>> {
        val storageProfileId = currentProfileId
        return withContext(Dispatchers.Default) {
            val payload = httpGetText(manifestUrl)
            val manifest = PluginManifestParser.parse(payload)
            val officialRepository = officialPluginRepositoryFor(manifestUrl)

            val scrapers = manifest.scrapers
                .filter { scraper -> scraper.isSupportedOnCurrentPlatform() }
                .filter { scraper -> officialRepository == null || scraper.isListedIn(officialRepository) }
                .mapNotNull { info ->
                    val scraperId = "${manifestUrl.lowercase()}:${info.id}"
                    val previous = previousScrapers[scraperId]
                    val shouldLoadCode = previous?.code?.isNotBlank() == true || previous?.enabled == true
                    runCatching {
                        val code = if (shouldLoadCode) {
                            try {
                                fetchProviderCode(manifestUrl, info.filename)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                if (manifestUrl != OfficialPluginRepository.Anime.manifestUrl || previous == null) throw error
                                // A failed download must not discard a migrated provider's settings or saved order.
                                previous.code
                            }
                        } else {
                            ""
                        }
                        if (code.isNotBlank()) {
                            val cached = PluginStorage.saveScraperCode(
                                profileId = storageProfileId,
                                scraperId = scraperId,
                                code = code,
                                overwrite = true,
                            )
                            if (!cached) {
                                log.w { "Failed to cache plugin scraper $scraperId" }
                            }
                        }
                        val enabled = when {
                            !info.enabled -> false
                            previous != null -> previous.enabled
                            // Repositories may advertise many providers. Installing the repository
                            // must not silently opt the user into every provider; a first-time
                            // scraper is explicitly enabled from the provider list instead.
                            else -> false
                        }

                        PluginScraper(
                            id = scraperId,
                            repositoryUrl = manifestUrl,
                            name = info.name,
                            description = info.description.orEmpty(),
                            version = info.version,
                            filename = info.filename,
                            supportedTypes = info.supportedTypes,
                            enabled = enabled,
                            manifestEnabled = info.enabled,
                            manga = info.manga,
                            hasSettings = info.hasSettings,
                            logo = info.logo,
                            contentLanguage = info.contentLanguage ?: emptyList(),
                            formats = info.formats ?: info.supportedFormats,
                            needsCaptcha = info.needsCaptcha ?: false,
                            domains = info.domains ?: emptyList(),
                            code = code,
                        )
                    }.getOrNull()
                }

            val repo = PluginRepositoryItem(
                manifestUrl = manifestUrl,
                name = manifest.name,
                description = manifest.description,
                version = manifest.version,
                scraperCount = scrapers.size,
                lastUpdated = currentEpochMillis(),
                isRefreshing = false,
                errorMessage = null,
            )
            repo to scrapers
        }
    }

    private fun PluginManifestScraper.isSupportedOnCurrentPlatform(): Boolean {
        val platformTags = currentPluginPlatformTags().map { it.lowercase() }.toSet()
        val supported = supportedPlatforms?.map { it.lowercase() }?.toSet().orEmpty()
        val disabled = disabledPlatforms?.map { it.lowercase() }?.toSet().orEmpty()
        if (supported.isNotEmpty() && platformTags.none { it in supported }) return false
        if (platformTags.any { it in disabled }) return false
        return true
    }

    private fun scraperCodeUrl(manifestUrl: String, filename: String): String {
        if (filename.startsWith("http://") || filename.startsWith("https://")) return filename
        val baseUrl = manifestUrl.substringBefore("?").removeSuffix("/manifest.json")
        return "$baseUrl/${filename.trimStart('/')}"
    }

    private suspend fun fetchProviderCode(manifestUrl: String, filename: String): String {
        val code = httpGetText(scraperCodeUrl(manifestUrl, filename))
        if (manifestUrl == OfficialPluginRepository.Anime.manifestUrl) {
            check(code.startsWith(PROVIDER_ENVELOPE_PREFIX)) { "The official provider download was not encrypted." }
        }
        return code
    }

    private fun shouldRefreshRepository(
        repository: PluginRepositoryItem,
        scrapers: List<PluginScraper>,
        nowEpochMs: Long,
    ): Boolean = isPluginRepositoryRefreshDue(repository.lastUpdated, nowEpochMs) ||
        scrapers.count { scraper -> scraper.repositoryUrl == repository.manifestUrl } < repository.scraperCount ||
        (repository.manifestUrl == OfficialPluginRepository.Anime.manifestUrl &&
            scrapers.any { it.repositoryUrl == repository.manifestUrl && it.enabled && it.code.isBlank() })

    private fun markRefreshing(manifestUrl: String) {
        _uiState.update { state ->
            state.copy(
                repositories = state.repositories.map { repo ->
                    if (repo.manifestUrl == manifestUrl) {
                        repo.copy(isRefreshing = true, errorMessage = null)
                    } else {
                        repo
                    }
                },
            )
        }
    }

    private fun pushToServer() {
        scope.launch {
            runCatching {
                val repos = _uiState.value.repositories.mapIndexed { index, repo ->
                    PluginPushItem(
                        url = repo.manifestUrl,
                        name = repo.name,
                        enabled = true,
                        sortOrder = index,
                    )
                }

                val params = buildJsonObject {
                    put("p_profile_id", currentProfileId)
                    put("p_plugins", json.encodeToJsonElement(repos))
                }
                SupabaseProvider.client.postgrest.rpc("sync_push_plugins", params)
            }.onFailure { error ->
                log.e(error) { "pushToServer failed" }
            }
        }
    }

    private fun persist() {
        val snapshot = PluginPersistenceSnapshot(
            profileId = currentProfileId,
            generation = persistenceGeneration.value,
            revision = persistenceRevision.incrementAndGet(),
            state = _uiState.value,
        )
        val requiresCodeWrite = snapshot.state.scrapers.any { scraper ->
            !PluginStorage.hasScraperCode(snapshot.profileId, scraper.id)
        }
        if (requiresCodeWrite) {
            scope.launch { persist(snapshot) }
        } else {
            persist(snapshot)
        }
    }

    private fun persist(snapshot: PluginPersistenceSnapshot) {
        if (snapshot.generation != persistenceGeneration.value) return
        var cached = true
        snapshot.state.scrapers.forEach { scraper ->
            val scraperCached = PluginStorage.saveScraperCode(
                profileId = snapshot.profileId,
                scraperId = scraper.id,
                code = scraper.code,
                overwrite = false,
            )
            cached = scraperCached && cached
        }
        if (!cached || snapshot.generation != persistenceGeneration.value) {
            if (!cached) {
                log.w { "Failed to persist plugin scraper cache for profile ${snapshot.profileId}" }
            }
            return
        }

        synchronized(persistenceLock) {
            if (snapshot.generation != persistenceGeneration.value) return@synchronized
            val persistedRevision = persistedRevisionByProfile[snapshot.profileId] ?: Long.MIN_VALUE
            if (snapshot.revision < persistedRevision) return@synchronized
            val payload = snapshot.state.toStoredPluginsState()
            PluginStorage.saveState(snapshot.profileId, json.encodeToString(payload))
            persistedRevisionByProfile[snapshot.profileId] = snapshot.revision
        }
    }

    private fun loadStoredState(profileId: Int): StoredPluginsState? {
        val raw = PluginStorage.loadState(profileId)?.trim().orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            json.decodeFromString<StoredPluginsState>(raw)
        }.getOrNull()
    }

    private fun cancelActiveRefreshes() {
        activeRefreshJobs.values.forEach(Job::cancel)
        activeRefreshJobs.clear()
    }

    private fun ensureStateLoadedForProfile(profileId: Int) {
        if (initialized && currentProfileId == profileId) return

        if (currentProfileId != profileId) {
            cancelActiveRefreshes()
            pulledFromServer = false
        }

        currentProfileId = profileId
        val loadedState = loadStateAsUiState(profileId)
        _uiState.value = loadedState.state
        initialized = true
        if (loadedState.requiresMigration) persist()
    }

    private fun loadStateAsUiState(profileId: Int): LoadedPluginState {
        val stored = loadStoredState(profileId)
        var requiresMigration = false
        val scrapers = stored?.scrapers
            ?.mapNotNull { storedScraper ->
                val officialUrl = canonicalOfficialAnimeManifest(storedScraper.repositoryUrl)
                val canonicalId = canonicalOfficialAnimeScraperId(storedScraper.id, storedScraper.repositoryUrl)
                if (canonicalId != storedScraper.id || officialUrl != storedScraper.repositoryUrl) {
                    requiresMigration = true
                    PluginStorage.loadScraperSettings(storedScraper.id)?.let { settings ->
                        if (PluginStorage.loadScraperSettings(canonicalId) == null) {
                            PluginStorage.saveScraperSettings(canonicalId, settings)
                        }
                    }
                    if (canonicalId != storedScraper.id) PluginStorage.removeScraperCode(profileId, storedScraper.id)
                    storedScraper.copy(id = canonicalId, repositoryUrl = officialUrl, code = null)
                        .restorePluginScraper { id -> PluginStorage.loadScraperCode(profileId, id).orEmpty() }
                        ?.scraper
                } else storedScraper.restorePluginScraper { scraperId ->
                    PluginStorage.loadScraperCode(profileId, scraperId)
                }?.also { restored ->
                    requiresMigration = requiresMigration || restored.requiresMigration
                }?.scraper
            }
            ?.distinctBy { it.id }
            ?: emptyList()
        return LoadedPluginState(
            state = PluginsUiState(
                pluginsEnabled = stored?.pluginsEnabled ?: true,
                groupStreamsByRepository = stored?.groupStreamsByRepository ?: false,
                repositories = stored?.repositories
                    ?.map {
                        val manifestUrl = canonicalOfficialAnimeManifest(it.manifestUrl)
                        val migrated = manifestUrl != it.manifestUrl
                        requiresMigration = requiresMigration || migrated
                        PluginRepositoryItem(
                            manifestUrl = manifestUrl,
                            name = it.name,
                            description = it.description,
                            version = it.version,
                            scraperCount = it.scraperCount,
                            lastUpdated = if (migrated) 0L else it.lastUpdated,
                            isRefreshing = false,
                            errorMessage = null,
                        )
                    }
                    ?.distinctBy { it.manifestUrl }
                    ?: emptyList(),
                scrapers = scrapers,
            ),
            requiresMigration = requiresMigration,
        )
    }

    private fun dedupeManifestUrls(urls: List<String>): List<String> =
        urls.map { canonicalOfficialAnimeManifest(it).let(::ensureManifestSuffix) }.distinct()

    private fun ensureManifestSuffix(url: String): String {
        val path = url.substringBefore("?").trimEnd('/')
        val query = url.substringAfter("?", "")
        val withSuffix = if (path.endsWith("/manifest.json")) path else "$path/manifest.json"
        val manifestUrl = if (query.isEmpty()) withSuffix else "$withSuffix?$query"
        return manifestUrl.encodeUnsafeHttpUrlCharacters()
    }

    private fun normalizeManifestUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { runBlocking { getString(Res.string.plugins_error_enter_repo_url) } }
        officialPluginRepositoryFor(trimmed)?.let { return it.manifestUrl }

        val normalizedScheme = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            else -> "https://$trimmed"
        }

        val withoutFragment = normalizedScheme.substringBefore("#")
        val query = withoutFragment.substringAfter("?", "")
        val path = withoutFragment.substringBefore("?").trimEnd('/')
        val manifestPath = if (path.endsWith("/manifest.json")) path else "$path/manifest.json"
        val manifestUrl = if (query.isEmpty()) manifestPath else "$manifestPath?$query"
        return manifestUrl.encodeUnsafeHttpUrlCharacters()
    }

    private fun resolveEffectiveProfileId(profileId: Int): Int {
        val active = ProfileRepository.state.value.activeProfile
        return if (active != null && !active.id.isBlank() && active.usesPrimaryPlugins) 1 else profileId
    }
}

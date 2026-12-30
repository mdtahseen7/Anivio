package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.anime.PublicAnimeSource
import com.nuvio.app.features.anilist.isAniListId
import com.nuvio.app.features.anime.AnimeTitleLogos
import com.nuvio.app.features.anime.PublicAnimeRouter
import com.nuvio.app.features.anime.PublicAnimeProvider
import com.nuvio.app.features.anime.PublicAnimeMetaResult
import com.nuvio.app.features.anilist.isAniListMediaId
import com.nuvio.app.features.anilist.AniListMetaSource
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object MetaDetailsRepository {
    private data class CachedMetaEntry(
        val baseMeta: MetaDetails,
        val metaScreenMeta: MetaDetails? = null,
        val metaScreenSettingsFingerprint: String? = null,
    )

    private val log = Logger.withTag("MetaDetailsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(MetaDetailsUiState())
    val uiState: StateFlow<MetaDetailsUiState> = _uiState.asStateFlow()
    private var activeRequestKey: String? = null
    private val cachedMetaByRequestKey = mutableMapOf<String, CachedMetaEntry>()

    /**
     * Titles read for a card, a badge or the player, without the cast, reviews and related titles. Good
     * for everything but the title's own page, which paints from it and then reads the full record.
     */
    private val summaryByRequestKey = mutableMapOf<String, MetaDetails>()

    /** The page that had to stay with its short version, and when. */
    private var incompletePage: Pair<String, Long>? = null

    private fun isTimeToComplete(requestKey: String): Boolean = incompletePage?.let { (key, since) ->
        key == requestKey && EpisodeReleaseDatePlatform.nowEpochMs() - since >= COMPLETION_RETRY_MS
    } == true

    fun load(type: String, id: String) {
        log.d { "load() called — type=$type id=$id" }
        val requestKey = "$type:$id"
        val currentState = _uiState.value
        val mdbListSettings = MdbListSettingsRepository.snapshot()
        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(mdbListSettings)

        if (cachedMetaByRequestKey[requestKey]?.baseMeta?.needsReload() == true) {
            cachedMetaByRequestKey.remove(requestKey)
        }
        // Only when the title is opened anew: reloading the page being looked at would blank it.
        val isOnScreen = currentState.meta?.type == type && currentState.meta.id == id
        if (!isOnScreen && cachedMetaByRequestKey[requestKey]?.baseMeta?.needsLogoRetry() == true) {
            cachedMetaByRequestKey.remove(requestKey)
        }

        cachedMetaByRequestKey[requestKey]?.let { cachedEntry ->
            cachedEntry.metaScreenMeta
                ?.takeIf {
                    cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint &&
                        !it.needsReload()
                }
                ?.let { cachedMeta ->
                    _uiState.value = MetaDetailsUiState(meta = cachedMeta.withUnreleasedFilter())
                    activeRequestKey = requestKey
                    return
                }

            val cachedBaseMeta = cachedEntry.baseMeta
            if (!shouldEnrichForMetaScreen(cachedBaseMeta, id, mdbListSettings) && !cachedBaseMeta.needsReload()) {
                _uiState.value = MetaDetailsUiState(meta = cachedBaseMeta.withUnreleasedFilter())
                activeRequestKey = requestKey
                return
            }

            if (currentState.isLoading && activeRequestKey == requestKey) {
                log.d { "Meta screen enrichment already in flight — type=$type id=$id" }
                return
            }

            activeRequestKey = requestKey
            _uiState.value = MetaDetailsUiState(
                isLoading = true,
                meta = cachedBaseMeta,
            )

            scope.launch {
                val enrichedMeta = withContext(Dispatchers.Default) {
                    enrichForMetaScreen(
                        requestKey = requestKey,
                        meta = cachedBaseMeta,
                        fallbackItemId = id,
                        settings = mdbListSettings,
                        settingsFingerprint = metaScreenSettingsFingerprint,
                    )
                }
                _uiState.value = MetaDetailsUiState(meta = enrichedMeta.withUnreleasedFilter())
                activeRequestKey = requestKey
            }
            return
        }

        if (currentState.meta?.type == type && currentState.meta.id == id && !currentState.isLoading && !currentState.meta.needsReload() &&
            !isTimeToComplete(requestKey)
        ) {
            log.d { "Skipping reload for cached meta — type=$type id=$id" }
            activeRequestKey = requestKey
            return
        }

        if (currentState.isLoading && activeRequestKey == requestKey) {
            log.d { "Request already in flight — type=$type id=$id" }
            return
        }

        activeRequestKey = requestKey
        val summary = summaryByRequestKey[requestKey]?.takeUnless { it.needsReload() }?.withUnreleasedFilter()
        _uiState.value = MetaDetailsUiState(isLoading = true, meta = summary)

        scope.launch {
            // AniList ids are served by the built-in source, not by addons. On failure we fall
            // through to the addon/TMDB path below rather than erroring outright.
            if (isAniListId(id) || id.startsWith("mal:", ignoreCase = true)) {
                val aniListResult = withContext(Dispatchers.Default) {
                    if (summary != null) return@withContext detailsOrNull(type, id)
                    PublicAnimeSource.details(
                        id = id,
                        contentType = type,
                        // Renders the page from AniList's own record while TVDB, Kitsu and TMDB are
                        // still resolving, instead of holding a spinner until every one of them has
                        // answered. `isLoading` stays true so the screen keeps showing progress.
                        onPartialMeta = { partial ->
                            if (activeRequestKey == requestKey) {
                                _uiState.value = MetaDetailsUiState(
                                    isLoading = true,
                                    meta = partial.withUnreleasedFilter(),
                                )
                            }
                        },
                    )
                }
                if (aniListResult?.isSummary == true) summaryByRequestKey[requestKey] = aniListResult.meta
                val shortVersion = summary
                    ?: aniListResult?.takeIf { it.isSummary }?.meta?.withUnreleasedFilter()
                if (shortVersion != null && aniListResult?.isSummary != false) {
                    // AniList is busy or out of reach. The short version stays on screen, and opening
                    // the page again a minute later asks once more.
                    incompletePage = requestKey to EpisodeReleaseDatePlatform.nowEpochMs()
                    if (activeRequestKey == requestKey) _uiState.value = MetaDetailsUiState(meta = shortVersion)
                    return@launch
                }
                if (aniListResult != null) {
                    incompletePage = null
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = aniListResult.meta,
                        fallbackItemId = aniListResult.externalFallbackId ?: id,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    )
                    return@launch
                }
                log.w { "AniList meta lookup failed for id=$id; falling back to addons" }
            }

            val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            val manifests = findReadyMetaManifests(type = type, id = metaLookupId)

            if (manifests.isEmpty()) {
                val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
                if (tmdbMeta != null) {
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = tmdbMeta,
                        fallbackItemId = id,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    )
                    return@launch
                }

                log.w { "No addon provides meta for type=$type id=$id" }
                _uiState.value = MetaDetailsUiState(
                    errorMessage = getString(Res.string.details_no_addon_meta),
                )
                activeRequestKey = null
                return@launch
            }

            for (manifest in manifests) {
                val result = withContext(Dispatchers.Default) {
                    tryFetchMeta(manifest, type, metaLookupId, includeMdbList = false)
                }
                if (result != null) {
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = result,
                        fallbackItemId = metaLookupId,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    )
                    return@launch
                }
            }

            val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id)
            if (tmdbMeta != null) {
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = tmdbMeta,
                    fallbackItemId = id,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                )
                return@launch
            }

            _uiState.value = MetaDetailsUiState(
                errorMessage = getString(Res.string.details_load_failed_all_addons),
            )
            activeRequestKey = null
        }
    }

    fun peek(type: String, id: String): MetaDetails? {
        val requestKey = "$type:$id"
        val currentMeta = _uiState.value.meta?.takeIf { it.type == type && it.id == id }
        if (currentMeta != null) return currentMeta

        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(MdbListSettingsRepository.snapshot())
        val cachedEntry = cachedMetaByRequestKey[requestKey] ?: return summaryByRequestKey[requestKey]
        val cachedMeta = cachedEntry.metaScreenMeta
            ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
            ?: cachedEntry.baseMeta
        return cachedMeta.withUnreleasedFilter()
    }

    fun clear() {
        activeRequestKey = null
        cachedMetaByRequestKey.clear()
        summaryByRequestKey.clear()
        _uiState.value = MetaDetailsUiState()
    }

    /** The full record for a page that already shows a summary, or null to leave that page as it is. */
    private suspend fun detailsOrNull(type: String, id: String): PublicAnimeMetaResult? = try {
        // No partial result: the summary on screen already has more than one would.
        PublicAnimeSource.details(id = id, contentType = type)?.takeUnless { it.isSummary }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Could not complete the page for $id" }
        null
    }

    /**
     * Reads what [fetch] will need for [ids] in as few requests as possible. Call it before asking for
     * several titles one after the other.
     */
    suspend fun prefetch(type: String, ids: Collection<String>) {
        if (PublicAnimeRouter.activeProvider != PublicAnimeProvider.ANILIST) return
        val mediaIds = ids.mapNotNull { id ->
            val requestKey = "$type:$id"
            val known = cachedMetaByRequestKey[requestKey]?.baseMeta ?: summaryByRequestKey[requestKey]
            parseAniListMediaId(id).takeIf { known == null || known.hasReloadableReleaseHold() }
        }
        if (mediaIds.size > 1) AniListMetaSource.prefetchSummaries(mediaIds)
    }

    /**
     * A title's episodes and basics. For an AniList title that nobody has opened yet the result can lack
     * what only its own page shows: cast, staff, links, reviews and related titles.
     */
    suspend fun fetch(type: String, id: String, cacheResult: Boolean = true): MetaDetails? {
        val requestKey = "$type:$id"
        val cached = cachedMetaByRequestKey[requestKey]?.baseMeta ?: summaryByRequestKey[requestKey]
        if (cached != null && !cached.hasReloadableReleaseHold()) return cached

        if (isAniListMediaId(id) || id.startsWith("mal:", ignoreCase = true)) {
            val result = PublicAnimeSource.details(id = id, contentType = type, allowSummary = true)
            val publicMeta = result?.meta?.enrichWithAnivioArtwork()
            if (publicMeta != null) {
                when {
                    !cacheResult -> Unit
                    result.isSummary -> {
                        summaryByRequestKey[requestKey] = publicMeta
                        // Newer than the full copy, which had an episode date that has passed.
                        cachedMetaByRequestKey.remove(requestKey)
                    }
                    else -> cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = publicMeta)
                }
                return publicMeta
            }
        }

        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        val manifests = findReadyMetaManifests(type = type, id = metaLookupId)

        for (manifest in manifests) {
            val result = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                tryFetchMeta(manifest, type, metaLookupId, includeMdbList = false)
            }
            if (result != null) {
                if (cacheResult) {
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = result)
                }
                return result
            }
        }

        return tryFetchTmdbFallbackMeta(type = type, id = id)?.also { result ->
            if (cacheResult) {
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = result)
            }
        } ?: cached
    }

    private const val FETCH_TIMEOUT_MS = 5_000L
    private const val COMPLETION_RETRY_MS = 60_000L
    private const val METADATA_PROVIDER_READY_TIMEOUT_MS = 10_000L
    private const val TMDB_ENRICH_TIMEOUT_MS = 5_000L
    private const val MDBLIST_ENRICH_TIMEOUT_MS = 5_000L

    private suspend fun tryFetchMeta(
        manifest: AddonManifest,
        type: String,
        id: String,
        includeMdbList: Boolean,
    ): MetaDetails? {
        val url = buildAddonResourceUrl(
            manifestUrl = manifest.transportUrl,
            resource = "meta",
            type = type,
            id = id,
        )

        return try {
            TmdbSettingsRepository.ensureLoaded()
            log.d { "Fetching meta from: $url" }
            val payload = fetchAddonResponseText(url)
            log.d { "Raw payload length=${payload.length}, first 500 chars: ${payload.take(500)}" }
            val result = MetaDetailsParser.parse(payload)
            val tmdbEnriched = withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                TmdbMetadataService.enrichMeta(
                    meta = result,
                    fallbackItemId = id,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            } ?: result
            val enriched = if (includeMdbList) {
                MdbListSettingsRepository.ensureLoaded()
                withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
                    MdbListMetadataService.enrichMeta(
                        meta = tmdbEnriched,
                        fallbackItemId = id,
                        settings = MdbListSettingsRepository.snapshot(),
                    )
                } ?: tmdbEnriched
            } else {
                tmdbEnriched
            }
            log.d { "Parsed meta: type=${enriched.type}, name=${enriched.name}, videos=${enriched.videos.size}" }
            if (enriched.videos.isNotEmpty()) {
                val first = enriched.videos.first()
                log.d { "First video: id=${first.id} title=${first.title} s=${first.season} e=${first.episode} embeddedStreams=${first.streams.size}" }
            }
            enriched
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.e(e) { "Failed to fetch/parse meta from $url (manifest=${manifest.transportUrl})" }
            null
        }
    }

    private suspend fun findReadyMetaManifests(type: String, id: String): List<AddonManifest> {
        AddonRepository.initialize()

        findMetaManifests(AddonRepository.uiState.value, type, id).takeIf { it.isNotEmpty() }?.let { return it }

        if (!AddonRepository.uiState.value.hasPendingEnabledAddonManifests()) {
            return emptyList()
        }

        val readyState = withTimeoutOrNull(METADATA_PROVIDER_READY_TIMEOUT_MS) {
            AddonRepository.uiState.first { state ->
                findMetaManifests(state, type, id).isNotEmpty() ||
                    !state.hasPendingEnabledAddonManifests()
            }
        } ?: AddonRepository.uiState.value

        return findMetaManifests(readyState, type, id)
    }

    private fun findMetaManifests(state: com.nuvio.app.features.addons.AddonsUiState, type: String, id: String): List<AddonManifest> =
        state.addons
            .enabledAddons()
            .mapNotNull { it.manifest }
            .filter { manifest ->
                manifest.resources.any { resource ->
                    resource.name == "meta" &&
                        resource.types.contains(type) &&
                        (resource.idPrefixes.isEmpty() || resource.idPrefixes.any { id.startsWith(it) })
                }
            }

    private fun com.nuvio.app.features.addons.AddonsUiState.hasPendingEnabledAddonManifests(): Boolean =
        addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }

    private suspend fun resolveMetaLookupId(itemId: String, itemType: String): String {
        val tmdbId = itemId
            .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?: return itemId

        return withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = itemType)
        }
            ?.takeIf { it.isNotBlank() }
            ?: itemId
    }

    private suspend fun tryFetchTmdbFallbackMeta(type: String, id: String): MetaDetails? =
        withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
            TmdbMetadataService.fetchStandaloneMeta(
                type = type,
                id = id,
                settings = TmdbSettingsRepository.snapshot(),
            )
        }

    private suspend fun publishLoadedMeta(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
    ) {
        val cachedEntry = CachedMetaEntry(baseMeta = meta)
        cachedMetaByRequestKey[requestKey] = cachedEntry

        if (!shouldEnrichForMetaScreen(meta, fallbackItemId, mdbListSettings)) {
            _uiState.value = MetaDetailsUiState(meta = meta.withUnreleasedFilter())
            activeRequestKey = requestKey
            return
        }

        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = meta,
        )
        val enrichedMeta = withContext(Dispatchers.Default) {
            enrichForMetaScreen(
                requestKey = requestKey,
                meta = meta,
                fallbackItemId = fallbackItemId,
                settings = mdbListSettings,
                settingsFingerprint = metaScreenSettingsFingerprint,
            )
        }
        cachedMetaByRequestKey[requestKey] = cachedEntry.copy(
            metaScreenMeta = enrichedMeta,
            metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
        )
        _uiState.value = MetaDetailsUiState(meta = enrichedMeta.withUnreleasedFilter())
        activeRequestKey = requestKey
    }

    private suspend fun enrichForMetaScreen(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
        settingsFingerprint: String,
    ): MetaDetails {
        val mdbListEnrichedMeta = withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
            MdbListMetadataService.enrichMeta(
                meta = meta,
                fallbackItemId = fallbackItemId,
                settings = settings,
            )
        } ?: meta
        val enrichedMeta = applyMoreLikeThisSource(mdbListEnrichedMeta)

        cachedMetaByRequestKey[requestKey] = cachedMetaByRequestKey[requestKey]
            ?.copy(
                metaScreenMeta = enrichedMeta,
                metaScreenSettingsFingerprint = settingsFingerprint,
            )
            ?: CachedMetaEntry(
                baseMeta = meta,
                metaScreenMeta = enrichedMeta,
                metaScreenSettingsFingerprint = settingsFingerprint,
            )

        return enrichedMeta
    }

    private fun applyMoreLikeThisSource(meta: MetaDetails): MetaDetails {
        TmdbSettingsRepository.ensureLoaded()

        // AniList labels its own recommendations upstream. Leave them alone: they are not governed
        // by the TMDB toggle, and stamping TMDB on them would credit the wrong service.
        if (meta.moreLikeThisSource != null && meta.moreLikeThisSource != MoreLikeThisSource.TMDB) {
            return meta
        }

        val tmdbSettings = TmdbSettingsRepository.snapshot()
        // Only clear when there is nothing to show. Recommendations are fetched regardless of the
        // enrichment toggle now, and wiping ones that were already resolved would undo that.
        if ((!tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis) && meta.moreLikeThis.isEmpty()) {
            return meta.copy(moreLikeThis = emptyList(), moreLikeThisSource = null)
        }

        return meta.copy(
            moreLikeThisSource = MoreLikeThisSource.TMDB.takeIf { meta.moreLikeThis.isNotEmpty() },
        )
    }

    private fun shouldFetchMdbListOnMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean = MdbListMetadataService.shouldFetchForMeta(
        meta = meta,
        fallbackItemId = fallbackItemId,
        settings = settings,
    )

    private fun shouldEnrichForMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean {
        if (shouldFetchMdbListOnMetaScreen(meta, fallbackItemId, settings)) return true
        return shouldApplyMoreLikeThisSource(meta)
    }

    private fun shouldApplyMoreLikeThisSource(meta: MetaDetails): Boolean {
        TmdbSettingsRepository.ensureLoaded()

        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return !tmdbSettings.enabled ||
            !tmdbSettings.useMoreLikeThis ||
            meta.moreLikeThisSource == null && meta.moreLikeThis.isNotEmpty()
    }

    private fun buildMetaScreenSettingsFingerprint(
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): String {
        TmdbSettingsRepository.ensureLoaded()
        val providers = settings.enabledProvidersInPriorityOrder().joinToString(",")
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return buildString {
            append("${settings.enabled}:${settings.apiKey.trim()}:$providers")
            append("|tmdb=${tmdbSettings.enabled}:${tmdbSettings.useMoreLikeThis}:${tmdbSettings.hasApiKey}:${tmdbSettings.language}")
        }
    }

    private fun MetaDetails.withUnreleasedFilter(): MetaDetails {
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
        }
        val base = withCustomPosterUrls(posterPattern)
        if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return base
        val todayIsoDate = CurrentDateProvider.todayIsoDate()
        val releasedMoreLikeThis = base.moreLikeThis.filterReleasedItems(todayIsoDate)
        return base.copy(
            moreLikeThis = releasedMoreLikeThis,
            moreLikeThisSource = base.moreLikeThisSource.takeIf { releasedMoreLikeThis.isNotEmpty() },
            collectionItems = base.collectionItems.filterReleasedItems(todayIsoDate),
        )
    }

    /**
     * A copy in memory lives as long as the app does. One that still calls something unreleased after
     * the day it was read, or after its date has passed, is loaded again unless there is no network.
     */
    private fun MetaDetails.needsReload(): Boolean = needsEpisodeRetry() || hasReloadableReleaseHold()

    private fun MetaDetails.hasReloadableReleaseHold(): Boolean =
        hasOutdatedReleaseHold() && !NetworkStatusRepository.uiState.value.isOfflineLike

    /** Kept without a logo, but one has turned up since or a logo source had not answered. */
    private fun MetaDetails.needsLogoRetry(): Boolean =
        logo.isNullOrBlank() && isAniListId(id) && AnimeTitleLogos.worthAnotherLook(parseAniListMediaId(id))

    private fun MetaDetails.needsEpisodeRetry(): Boolean =
        !type.equals("movie", ignoreCase = true) &&
            hasScheduledVideos &&
            videos.none { it.season != null || it.episode != null }

   
    fun findEmbeddedStreams(videoId: String): List<com.nuvio.app.features.streams.StreamItem> {
        val meta = _uiState.value.meta ?: return emptyList()
        val videosWithStreams = meta.videos.filter { it.streams.isNotEmpty() }
        if (videosWithStreams.isEmpty()) return emptyList()

        val directMatch = videosWithStreams.firstOrNull { it.id == videoId }
        if (directMatch != null) return directMatch.streams

        val parts = videoId.split(":")
        if (parts.size >= 3) {
            val season = parts[parts.size - 2].toIntOrNull()
            val episode = parts[parts.size - 1].toIntOrNull()
            if (season != null && episode != null) {
                val episodeMatch = videosWithStreams.firstOrNull { it.season == season && it.episode == episode }
                if (episodeMatch != null) return episodeMatch.streams
            }
        }

        val prefixMatch = videosWithStreams.firstOrNull { it.id.startsWith("$videoId:") }
        if (prefixMatch != null) return prefixMatch.streams

        if (videoId == meta.id && videosWithStreams.size == 1) {
            return videosWithStreams.first().streams
        }

        if (videoId == meta.id && videosWithStreams.isNotEmpty()) {
            return videosWithStreams.flatMap { it.streams }
        }

        return emptyList()
    }
}

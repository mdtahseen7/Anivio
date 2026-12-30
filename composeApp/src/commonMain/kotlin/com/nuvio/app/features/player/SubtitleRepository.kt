package com.nuvio.app.features.player

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_no_subtitles_found
import nuvio.composeapp.generated.resources.player_no_subtitle_addons
import nuvio.composeapp.generated.resources.player_subtitle_search_failed
import nuvio.composeapp.generated.resources.player_addon_subtitle_display_format
import org.jetbrains.compose.resources.getString

object SubtitleRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    private val _addonSubtitles = MutableStateFlow<List<AddonSubtitle>>(emptyList())
    val addonSubtitles: StateFlow<List<AddonSubtitle>> = _addonSubtitles.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** How far the add-ons are, for the loading status on the player. */
    private val _loadingProgress = MutableStateFlow<SubtitleLoadingProgress?>(null)
    internal val loadingProgress: StateFlow<SubtitleLoadingProgress?> = _loadingProgress.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var activeFetchJob: Job? = null

    fun fetchAddonSubtitles(
        type: String,
        videoId: String,
        fallbackVideoId: (suspend () -> String?)? = null,
    ) {
        activeFetchJob?.cancel()
        _isLoading.value = true
        _loadingProgress.value = null
        _error.value = null
        _addonSubtitles.value = emptyList()
        activeFetchJob = scope.launch {
            try {
                AddonRepository.initialize()
                val addonState = withTimeoutOrNull(3_000L) {
                    AddonRepository.uiState.first { state ->
                        state.addons.enabledAddons().none { it.manifest == null && it.isRefreshing }
                    }
                } ?: AddonRepository.uiState.value
                val hasSubtitleAddons = addonState.addons.enabledAddons().any { addon ->
                    addon.manifest?.resources?.any { it.name.equals("subtitles", true) || it.name.equals("subtitle", true) } == true
                }
                if (!hasSubtitleAddons) {
                    _error.value = getString(Res.string.player_no_subtitle_addons)
                    return@launch
                }
                val publish: (List<AddonSubtitle>) -> Unit = { subs ->
                    _addonSubtitles.update { current -> (current + subs).distinctBy { it.url to it.language } }
                }
                val results = searchAddonSubtitles(type, videoId, ::noteProgress, publish)
                if (results.isEmpty()) {
                    fallbackVideoId?.invoke()?.takeUnless { it == videoId }?.let { mapped ->
                        searchAddonSubtitles(type, mapped, ::noteProgress, publish)
                    }
                }
                if (_addonSubtitles.value.isEmpty()) {
                    _error.value = getString(Res.string.compose_player_no_subtitles_found)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _error.value = getString(Res.string.player_subtitle_search_failed)
            } finally {
                if (isActive) _isLoading.value = false
            }
        }
    }

    /**
     * Searches every enabled subtitle addon for a video and returns all results. Used both by the
     * live player fetch and by the downloader (so downloads can save addon-sourced subtitles, which
     * anime streams never carry inline). [onBatch] is invoked per-addon as results arrive, for
     * callers that want to stream them in.
     */
    suspend fun searchAddonSubtitles(
        type: String,
        videoId: String,
        onProgress: (total: Int, finishedAddon: String?) -> Unit = { _, _ -> },
        onBatch: (List<AddonSubtitle>) -> Unit = {},
    ): List<AddonSubtitle> {
        val requestType = canonicalSubtitleType(type)
        val addons = AddonRepository.uiState.value.addons.enabledAddons()
        val subtitleAddons = addons.filter { addon ->
            val manifest = addon.manifest ?: return@filter false
            manifest.resources.any { it.isCompatibleSubtitleResource(requestType, videoId) }
        }
        if (subtitleAddons.isEmpty()) return emptyList()

        onProgress(subtitleAddons.size, null)
        return supervisorScope {
            subtitleAddons.map { addon ->
                async {
                    val manifest = addon.manifest ?: return@async emptyList<AddonSubtitle>()
                    val subtitleUrl = buildAddonResourceUrl(
                        manifestUrl = manifest.transportUrl,
                        resource = "subtitles",
                        type = requestType,
                        id = videoId,
                    )

                    try {
                        val response = withTimeoutOrNull(10_000L) {
                            withContext(Dispatchers.Default) {
                                fetchAddonResponseText(subtitleUrl)
                            }
                        } ?: return@async emptyList<AddonSubtitle>()

                        val parsed = json.parseToJsonElement(response).jsonObject
                        val subtitlesArray = parsed["subtitles"]?.jsonArray
                            ?: return@async emptyList<AddonSubtitle>()

                        val addonSubs = mutableListOf<AddonSubtitle>()
                        for (element in subtitlesArray) {
                            val obj = element as? JsonObject ?: continue
                            val id = obj.stringValue("id")
                                ?: "${manifest.id}_${addonSubs.size}"
                            val url = obj.stringValue("url") ?: continue
                            val rawLang = obj.subtitleLanguage() ?: "unknown"
                            val normalizedLang = normalizeLanguageCode(rawLang) ?: rawLang

                            addonSubs.add(
                                AddonSubtitle(
                                    id = id,
                                    url = url,
                                    language = normalizedLang,
                                    display = getString(
                                        Res.string.player_addon_subtitle_display_format,
                                        getLanguageLabelForCode(rawLang),
                                        addon.displayTitle,
                                    ),
                                    addonName = addon.displayTitle,
                                )
                            )
                        }

                        if (addonSubs.isNotEmpty()) {
                            onBatch(addonSubs)
                        }
                        addonSubs
                    } catch (error: Throwable) {
                        if (error is CancellationException) throw error
                        emptyList()
                    } finally {
                        onProgress(subtitleAddons.size, addon.displayTitle)
                    }
                }
            }.awaitAll().flatten()
        }
    }

    private fun noteProgress(total: Int, finishedAddon: String?) {
        _loadingProgress.update { progress ->
            if (finishedAddon == null || progress == null) SubtitleLoadingProgress(total = total)
            else progress.copy(completed = progress.completed + 1, addonName = finishedAddon)
        }
    }

    fun clear() {
        activeFetchJob?.cancel()
        _loadingProgress.value = null
        _addonSubtitles.value = emptyList()
        _isLoading.value = false
        _error.value = null
    }
}

internal data class SubtitleLoadingProgress(
    val total: Int,
    val completed: Int = 0,
    val addonName: String? = null,
)

private fun canonicalSubtitleType(type: String): String =
    if (type.equals("tv", ignoreCase = true)) "series" else type.lowercase()

private fun JsonObject.subtitleLanguage(): String? =
    stringValue("lang")
        ?: stringValue("language")
        ?: stringValue("languageCode")
        ?: stringValue("locale")
        ?: stringValue("label")

private fun JsonObject.stringValue(name: String): String? =
    (this[name] as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotBlank() }

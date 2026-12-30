package com.nuvio.app.features.watchprogress

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class StoredContinueWatchingPreferences(
    val isVisible: Boolean = true,
    val style: ContinueWatchingSectionStyle = ContinueWatchingSectionStyle.Card,
    val upNextFromFurthestEpisode: Boolean = true,
    @SerialName("use_episode_thumbnails_in_cw")
    val useEpisodeThumbnails: Boolean = true,
    @SerialName("show_unaired_next_up")
    val showUnairedNextUp: Boolean = true,
    @SerialName("blur_continue_watching_next_up")
    val blurNextUp: Boolean = false,
    val dismissedNextUpKeys: Set<String> = emptySet(),
    /**
     * Series removed from Continue Watching outright, as opposed to a single seed being dismissed.
     *
     * Needed because deleting an in-progress entry is exactly what lets the watched-history-derived
     * Next Up card for the same episode appear: seed-scoped dismissal cannot express "this show is
     * gone" when the seed it would use does not exist yet.
     */
    @SerialName("dismissed_next_up_content_ids")
    val dismissedNextUpContentIds: Set<String> = emptySet(),
    val showResumePromptOnLaunch: Boolean = true,
    @SerialName("sort_mode")
    val sortMode: ContinueWatchingSortMode = ContinueWatchingSortMode.DEFAULT,
    @SerialName("show_premieres")
    val showPremieres: Boolean = false,
    @SerialName("click_action")
    val clickAction: ContinueWatchingClickAction = ContinueWatchingClickAction.STREAM,
)

object ContinueWatchingPreferencesRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow(ContinueWatchingPreferencesUiState())
    val uiState: StateFlow<ContinueWatchingPreferencesUiState> = _uiState.asStateFlow()

    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun clearLocalState() {
        hasLoaded = false
        _uiState.value = ContinueWatchingPreferencesUiState()
    }

    internal fun applyFromSync(
        isVisible: Boolean,
        style: ContinueWatchingSectionStyle,
        upNextFromFurthestEpisode: Boolean,
        useEpisodeThumbnails: Boolean = true,
        showUnairedNextUp: Boolean = true,
        blurNextUp: Boolean = false,
        dismissedNextUpKeys: Set<String>,
    ) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(
            isVisible = isVisible,
            style = style,
            upNextFromFurthestEpisode = upNextFromFurthestEpisode,
            useEpisodeThumbnails = useEpisodeThumbnails,
            showUnairedNextUp = showUnairedNextUp,
            blurNextUp = blurNextUp,
            dismissedNextUpKeys = dismissedNextUpKeys
                .map(String::trim)
                .filter(String::isNotBlank)
                .toSet(),
        )
        persist()
    }

    private fun loadFromDisk() {
        hasLoaded = true

        val payload = ContinueWatchingPreferencesStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) {
            _uiState.value = ContinueWatchingPreferencesUiState()
            return
        }

        val stored = runCatching {
            json.decodeFromString<StoredContinueWatchingPreferences>(payload)
        }.getOrNull()

        _uiState.value = if (stored != null) {
            ContinueWatchingPreferencesUiState(
                isVisible = stored.isVisible,
                style = stored.style,
                upNextFromFurthestEpisode = stored.upNextFromFurthestEpisode,
                useEpisodeThumbnails = stored.useEpisodeThumbnails,
                showUnairedNextUp = stored.showUnairedNextUp,
                blurNextUp = stored.blurNextUp,
                dismissedNextUpKeys = stored.dismissedNextUpKeys,
                dismissedNextUpContentIds = stored.dismissedNextUpContentIds,
                showResumePromptOnLaunch = stored.showResumePromptOnLaunch,
                sortMode = stored.sortMode,
                clickAction = stored.clickAction,
                showPremieres = stored.showPremieres,
            )
        } else {
            ContinueWatchingPreferencesUiState()
        }
    }

    fun setVisible(isVisible: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(isVisible = isVisible)
        persist()
    }

    fun setStyle(style: ContinueWatchingSectionStyle) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(style = style)
        persist()
    }

    fun setUpNextFromFurthestEpisode(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(upNextFromFurthestEpisode = enabled)
        persist()
    }

    fun setUseEpisodeThumbnails(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(useEpisodeThumbnails = enabled)
        persist()
    }

    fun setShowUnairedNextUp(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(showUnairedNextUp = enabled)
        persist()
    }

    fun setBlurNextUp(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(blurNextUp = enabled)
        persist()
    }

    fun addDismissedNextUpKey(key: String) {
        ensureLoaded()
        val normalizedKey = key.trim()
        if (normalizedKey.isBlank()) return
        val current = _uiState.value.dismissedNextUpKeys
        if (normalizedKey in current) return
        _uiState.value = _uiState.value.copy(dismissedNextUpKeys = current + normalizedKey)
        persist()
    }

    fun setShowResumePromptOnLaunch(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(showResumePromptOnLaunch = enabled)
        persist()
    }

    fun setSortMode(mode: ContinueWatchingSortMode) {
        ensureLoaded()
        if (_uiState.value.sortMode == mode) return
        _uiState.value = _uiState.value.copy(sortMode = mode)
        persist()
    }

    /** Removes a whole series from Continue Watching until new progress for it is recorded. */
    fun addDismissedNextUpContent(contentId: String) {
        ensureLoaded()
        val normalizedContentId = contentId.trim()
        if (normalizedContentId.isBlank()) return
        val current = _uiState.value.dismissedNextUpContentIds
        if (normalizedContentId in current) return
        _uiState.value = _uiState.value.copy(dismissedNextUpContentIds = current + normalizedContentId)
        persist()
    }

    fun setShowPremieres(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.showPremieres == enabled) return
        _uiState.value = _uiState.value.copy(showPremieres = enabled)
        persist()
    }

    fun setClickAction(action: ContinueWatchingClickAction) {
        ensureLoaded()
        if (_uiState.value.clickAction == action) return
        _uiState.value = _uiState.value.copy(clickAction = action)
        persist()
    }

    fun removeDismissedNextUpKeysForContent(contentId: String) {
        ensureLoaded()
        val normalizedContentId = contentId.trim()
        if (normalizedContentId.isBlank()) return
        val prefix = "$normalizedContentId|"
        val filtered = _uiState.value.dismissedNextUpKeys.filterNot { it.startsWith(prefix) }.toSet()
        // Playing the show again is an explicit signal the user wants it back, so the content-level
        // removal is lifted here too. This is called from every series progress write.
        val filteredContentIds = _uiState.value.dismissedNextUpContentIds - normalizedContentId
        if (
            filtered == _uiState.value.dismissedNextUpKeys &&
            filteredContentIds == _uiState.value.dismissedNextUpContentIds
        ) {
            return
        }
        _uiState.value = _uiState.value.copy(
            dismissedNextUpKeys = filtered,
            dismissedNextUpContentIds = filteredContentIds,
        )
        persist()
    }

    private fun persist() {
        ContinueWatchingPreferencesStorage.savePayload(
            json.encodeToString(
                StoredContinueWatchingPreferences(
                    isVisible = _uiState.value.isVisible,
                    style = _uiState.value.style,
                    upNextFromFurthestEpisode = _uiState.value.upNextFromFurthestEpisode,
                    useEpisodeThumbnails = _uiState.value.useEpisodeThumbnails,
                    showUnairedNextUp = _uiState.value.showUnairedNextUp,
                    blurNextUp = _uiState.value.blurNextUp,
                    dismissedNextUpKeys = _uiState.value.dismissedNextUpKeys,
                    dismissedNextUpContentIds = _uiState.value.dismissedNextUpContentIds,
                    showResumePromptOnLaunch = _uiState.value.showResumePromptOnLaunch,
                    sortMode = _uiState.value.sortMode,
                    clickAction = _uiState.value.clickAction,
                    showPremieres = _uiState.value.showPremieres,
                ),
            ),
        )
    }
}

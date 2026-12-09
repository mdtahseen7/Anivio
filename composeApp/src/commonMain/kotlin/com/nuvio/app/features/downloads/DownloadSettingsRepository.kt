package com.nuvio.app.features.downloads

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class DownloadSettingsUiState(
    val defaultServerAddonName: String? = null,
    val removeWatchedEpisodes: Boolean = false,
)

object DownloadSettingsRepository {
    private val _uiState = MutableStateFlow(DownloadSettingsUiState())
    val uiState: StateFlow<DownloadSettingsUiState> = _uiState

    private var loadedProfileId: Int? = null
    fun ensureLoaded() {
        if (loadedProfileId == ProfileRepository.activeProfileId) return
        loadFromDisk()
    }

    private fun loadFromDisk() {
        loadedProfileId = ProfileRepository.activeProfileId
        _uiState.value = DownloadSettingsUiState(
            defaultServerAddonName = DownloadSettingsStorage.loadDefaultServerAddonName(),
            removeWatchedEpisodes = DownloadSettingsStorage.loadRemoveWatchedEpisodes(),
        )
    }

    fun onProfileChanged() = loadFromDisk()

    fun setDefaultServerAddonName(name: String?) {
        ensureLoaded()
        if (_uiState.value.defaultServerAddonName == name) return
        DownloadSettingsStorage.saveDefaultServerAddonName(name)
        _uiState.value = _uiState.value.copy(defaultServerAddonName = name)
    }

    fun setRemoveWatchedEpisodes(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.removeWatchedEpisodes == enabled) return
        DownloadSettingsStorage.saveRemoveWatchedEpisodes(enabled)
        _uiState.value = _uiState.value.copy(removeWatchedEpisodes = enabled)
    }
}

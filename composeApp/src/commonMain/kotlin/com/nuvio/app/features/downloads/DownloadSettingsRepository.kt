package com.nuvio.app.features.downloads

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class DownloadSettingsUiState(
    val defaultServerAddonName: String? = null,
    val removeWatchedEpisodes: Boolean = false,
    /** False as long as the app may not save there, whatever the user chose. */
    val saveToPublicFolder: Boolean = false,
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
            saveToPublicFolder = loadSaveToPublicFolder(),
        )
    }

    /** On unless the user turned it off, wherever the app is allowed to save there. */
    private fun loadSaveToPublicFolder(): Boolean =
        PublicDownloadsFolder.access() == PublicFolderAccess.Available &&
            DownloadSettingsStorage.loadSaveToPublicFolder() != false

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

    fun setSaveToPublicFolder(enabled: Boolean) {
        ensureLoaded()
        DownloadSettingsStorage.saveSaveToPublicFolder(enabled)
        refreshPublicFolderAccess()
    }

    /** The permission can change in the phone's settings while the app is open. */
    fun refreshPublicFolderAccess() {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(saveToPublicFolder = loadSaveToPublicFolder())
    }
}

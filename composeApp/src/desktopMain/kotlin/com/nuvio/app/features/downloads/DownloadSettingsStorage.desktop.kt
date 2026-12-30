package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadSettingsStorage {
    private const val keyDefaultServer = "default_download_server"
    private val store = DesktopStorage.store("nuvio_download_settings")

    actual fun loadDefaultServerAddonName(): String? =
        store.getString(ProfileScopedKey.of(keyDefaultServer))

    actual fun saveDefaultServerAddonName(name: String?) {
        store.putString(ProfileScopedKey.of(keyDefaultServer), name?.takeIf { it.isNotBlank() })
    }

    actual fun loadRemoveWatchedEpisodes(): Boolean =
        store.getBoolean(ProfileScopedKey.of("remove_watched_downloaded_episodes")) ?: false

    actual fun saveRemoveWatchedEpisodes(enabled: Boolean) {
        store.putBoolean(ProfileScopedKey.of("remove_watched_downloaded_episodes"), enabled)
    }

    actual fun loadSaveToPublicFolder(): Boolean? =
        store.getBoolean(ProfileScopedKey.of("save_downloads_to_public_folder"))

    actual fun saveSaveToPublicFolder(enabled: Boolean) {
        store.putBoolean(ProfileScopedKey.of("save_downloads_to_public_folder"), enabled)
    }
}

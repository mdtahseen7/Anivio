package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object DownloadSettingsStorage {
    private const val keyDefaultServer = "default_download_server"
    private const val keyRemoveWatched = "remove_watched_downloaded_episodes"
    private const val keyPublicFolder = "save_downloads_to_public_folder"

    actual fun loadDefaultServerAddonName(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(keyDefaultServer))

    actual fun saveDefaultServerAddonName(name: String?) {
        val key = ProfileScopedKey.of(keyDefaultServer)
        if (name.isNullOrBlank()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(name, forKey = key)
        }
    }

    actual fun loadRemoveWatchedEpisodes(): Boolean =
        NSUserDefaults.standardUserDefaults.boolForKey(ProfileScopedKey.of(keyRemoveWatched))

    actual fun saveRemoveWatchedEpisodes(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = ProfileScopedKey.of(keyRemoveWatched))
    }

    actual fun loadSaveToPublicFolder(): Boolean? {
        val key = ProfileScopedKey.of(keyPublicFolder)
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(key) == null) null else defaults.boolForKey(key)
    }

    actual fun saveSaveToPublicFolder(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = ProfileScopedKey.of(keyPublicFolder))
    }
}

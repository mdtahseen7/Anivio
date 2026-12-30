package com.nuvio.app.features.downloads

internal expect object DownloadSettingsStorage {
    fun loadDefaultServerAddonName(): String?
    fun saveDefaultServerAddonName(name: String?)
    fun loadRemoveWatchedEpisodes(): Boolean
    fun saveRemoveWatchedEpisodes(enabled: Boolean)

    /** Null until the user has chosen. */
    fun loadSaveToPublicFolder(): Boolean?
    fun saveSaveToPublicFolder(enabled: Boolean)
}

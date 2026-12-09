package com.nuvio.app.features.downloads

import com.nuvio.app.features.profiles.ProfileRepository

internal expect object DownloadsStorage {
    fun loadPayload(profileId: Int = ProfileRepository.activeProfileId): String?
    fun savePayload(payload: String)
    fun loadMangaPayload(): String?
    fun saveMangaPayload(payload: String)
}

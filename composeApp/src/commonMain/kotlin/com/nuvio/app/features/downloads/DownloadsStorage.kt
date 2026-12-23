package com.nuvio.app.features.downloads

import com.nuvio.app.features.profiles.ProfileRepository

internal expect object DownloadsStorage {
    fun loadPayload(profileId: Int = ProfileRepository.activeProfileId): String?
    fun savePayload(payload: String)

    /** Like [savePayload], but returns only once the payload is on disk. False when it couldn't be written. */
    fun savePayloadNow(payload: String): Boolean
    fun loadMangaPayload(): String?
    fun saveMangaPayload(payload: String)
}

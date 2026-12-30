package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"
    private const val mangaPayloadKey = "manga_downloads_payload"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey, profileId), null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.apply()
    }

    actual fun savePayloadNow(payload: String): Boolean =
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.commit()
            ?: false

    actual fun loadMangaPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(mangaPayloadKey), null)

    actual fun saveMangaPayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(mangaPayloadKey), payload)
            ?.apply()
    }
}

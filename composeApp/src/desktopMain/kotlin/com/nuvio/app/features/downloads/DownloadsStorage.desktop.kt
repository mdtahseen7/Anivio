package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private val store = DesktopStorage.store("nuvio_downloads")

    actual fun loadPayload(profileId: Int): String? =
        store.getString(ProfileScopedKey.of("downloads", profileId))

    actual fun savePayload(payload: String) {
        store.putString(ProfileScopedKey.of("downloads"), payload)
    }

    /** The store writes its file before it returns, so this is the same as [savePayload]. */
    actual fun savePayloadNow(payload: String): Boolean = runCatching { savePayload(payload) }.isSuccess

    actual fun loadMangaPayload(): String? = store.getString(ProfileScopedKey.of("manga_downloads"))

    actual fun saveMangaPayload(payload: String) {
        store.putString(ProfileScopedKey.of("manga_downloads"), payload)
    }
}

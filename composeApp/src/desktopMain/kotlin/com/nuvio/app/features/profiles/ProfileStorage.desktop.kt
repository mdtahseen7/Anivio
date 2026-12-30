package com.nuvio.app.features.profiles

import com.nuvio.app.core.storage.DesktopStorage

internal actual object ProfileStorage {
    private val store = DesktopStorage.store("nuvio_profiles")

    actual fun loadPayload(): String? = store.getString("profiles")

    actual fun savePayload(payload: String) {
        store.putString("profiles", payload)
    }

    actual fun loadLastSync(profileIndex: Int): String? = store.getString("last_sync_$profileIndex")

    actual fun saveLastSync(profileIndex: Int, payload: String) {
        store.putString("last_sync_$profileIndex", payload)
    }
}

package com.nuvio.app.features.profiles

import platform.Foundation.NSUserDefaults

actual object ProfileStorage {
    private const val payloadKey = "profile_payload"

    actual fun loadPayload(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey)

    actual fun savePayload(payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey)
    }

    actual fun loadLastSync(profileIndex: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey("profile_last_sync_$profileIndex")

    actual fun saveLastSync(profileIndex: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = "profile_last_sync_$profileIndex")
    }
}

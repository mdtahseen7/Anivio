package com.nuvio.app.features.anilist

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object AniListCacheStorage {
    private const val cooldownKey = "anilist_request_cooldown_until"

    actual fun loadCooldown(): Long =
        NSUserDefaults.standardUserDefaults.stringForKey(cooldownKey)?.toLongOrNull() ?: 0L

    actual fun saveCooldown(untilEpochMs: Long) {
        NSUserDefaults.standardUserDefaults.setObject(untilEpochMs.toString(), forKey = cooldownKey)
    }

    actual fun loadPayload(key: String, profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(key, profileId))

    actual fun savePayload(key: String, payload: String, profileId: Int) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = ProfileScopedKey.of(key, profileId))
    }

    actual fun removePayload(key: String, profileId: Int) {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(ProfileScopedKey.of(key, profileId))
    }
}

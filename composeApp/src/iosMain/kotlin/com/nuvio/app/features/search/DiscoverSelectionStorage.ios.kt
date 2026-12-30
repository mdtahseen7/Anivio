package com.nuvio.app.features.search

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

actual object DiscoverSelectionStorage {
    private const val catalogKey = "discover_catalog_key"
    private const val filterSelectionKeyPrefix = "discover_filters_"

    actual fun loadCatalogKey(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(catalogKey))

    actual fun saveCatalogKey(catalogKey: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            catalogKey,
            forKey = ProfileScopedKey.of(DiscoverSelectionStorage.catalogKey),
        )
    }

    actual fun loadFilterSelection(scope: String): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(filterSelectionKeyPrefix + scope))

    actual fun saveFilterSelection(scope: String, payload: String?) {
        val key = ProfileScopedKey.of(filterSelectionKeyPrefix + scope)
        if (payload == null) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
        }
    }
}

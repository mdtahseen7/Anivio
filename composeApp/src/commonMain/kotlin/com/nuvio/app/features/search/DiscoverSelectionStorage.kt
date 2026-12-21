package com.nuvio.app.features.search

internal expect object DiscoverSelectionStorage {
    fun loadCatalogKey(): String?
    fun saveCatalogKey(catalogKey: String)

    /** The encoded Discover filter selection for [scope] (a content mode), or null if none. */
    fun loadFilterSelection(scope: String): String?

    /** Stores [payload] for [scope]; null removes the entry. */
    fun saveFilterSelection(scope: String, payload: String?)
}

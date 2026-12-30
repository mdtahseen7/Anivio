package com.nuvio.app.features.player.skip

/** The downloaded skip times list, kept as one file outside the app's settings because of its size. */
internal expect object SkipTimesStorage {
    fun load(): String?
    fun save(text: String)
}

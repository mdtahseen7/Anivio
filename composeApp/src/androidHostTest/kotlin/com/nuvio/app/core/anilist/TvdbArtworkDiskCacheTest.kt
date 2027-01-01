package com.nuvio.app.core.anilist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvdbArtworkDiskCacheTest {
    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    @Test
    fun `artwork with a piece missing is asked for again the next day`() {
        val early = TvdbArtwork(backgroundUrl = "wide")
        TvdbArtworkDiskCache.put("910001", early, nowMs = day)

        assertEquals(early, TvdbArtworkDiskCache.get("910001", day + 23 * hour))
        assertNull(TvdbArtworkDiskCache.get("910001", day + 25 * hour))
        assertEquals(early, TvdbArtworkDiskCache.getStale("910001", day + 25 * hour), "kept for when TVDB is down")
        assertNull(TvdbArtworkDiskCache.getStale("910001", 32 * day))
    }

    @Test
    fun `a full set is kept for a month`() {
        val full = TvdbArtwork(posterUrl = "poster", backgroundUrl = "wide", clearLogoUrl = "logo")
        TvdbArtworkDiskCache.put("910002", full, nowMs = day)

        assertEquals(full, TvdbArtworkDiskCache.get("910002", 30 * day))
        assertNull(TvdbArtworkDiskCache.get("910002", 32 * day))
    }
}

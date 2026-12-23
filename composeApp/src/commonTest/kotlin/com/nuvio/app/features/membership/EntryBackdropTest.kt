package com.nuvio.app.features.membership

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EntryBackdropTest {
    private fun banner(id: Int) = ProfileBackgroundCatalogItem("anilist-banner-$id", "", landscapeImageUrl = "url-$id", assetVersion = 1)

    @Test
    fun takesTurnsAndFallsBackToTheOtherBanner() {
        val both = listOf(banner(1), banner(21519), banner(142770))
        assertEquals("url-142770", entryBannerUrl(both, turn = 0))
        assertEquals("url-21519", entryBannerUrl(both, turn = 1))
        assertEquals("url-21519", entryBannerUrl(listOf(banner(21519)), turn = 0))
        assertNull(entryBannerUrl(listOf(banner(1)), turn = 0))
    }
}

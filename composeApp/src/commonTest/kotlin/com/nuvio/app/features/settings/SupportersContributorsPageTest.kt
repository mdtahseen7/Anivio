package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class SupportersContributorsPageTest {
    @Test
    fun contributionCountsAreGroupedByThousands() {
        assertEquals("9", 9.grouped())
        assertEquals("999", 999.grouped())
        assertEquals("1,204", 1204.grouped())
        assertEquals("1,234,567", 1234567.grouped())
    }
}

package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class AppIconOptionTest {
    @Test
    fun primaryIconUsesPlatformDefault() {
        assertEquals(null, AppIconOption.ANIVIO.platformName)
        assertEquals(AppIconOption.ANIVIO, AppIconOption.fromPlatformName(null))
        assertEquals("AppIconAV", AppIconOption.AV.platformName)
        assertEquals("AppIconOriginal", AppIconOption.ORIGINAL.platformName)
    }

    @Test
    fun alternateIconNamesRoundTrip() {
        AppIconOption.entries.drop(1).forEach { icon ->
            assertEquals(icon, AppIconOption.fromPlatformName(icon.platformName))
        }
    }

    @Test
    fun catalogueContainsNewDefaultAndSixPreservedAlternatives() {
        assertEquals(8, AppIconOption.entries.size)
        assertEquals(AppIconOption.ANIVIO, AppIconOption.entries.first())
        assertEquals(7, AppIconOption.entries.count { it.platformName != null })
    }

    @Test
    fun unknownIconFallsBackToOriginal() {
        assertEquals(AppIconOption.ANIVIO, AppIconOption.fromPlatformName("UnknownIcon"))
    }
}

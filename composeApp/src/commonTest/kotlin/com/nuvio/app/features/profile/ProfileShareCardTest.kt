package com.nuvio.app.features.profile

import androidx.compose.ui.graphics.Color
import com.nuvio.app.core.ui.blurBackdropPixels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileShareCardTest {
    private val owner = ShareCardOwner("Kiri", avatarUrl = "anivio", color = Color.Blue, aniListAvatarUrl = "anilist")

    @Test
    fun pictureFollowsTheChoiceAndFallsBackToTheProfiles() {
        assertEquals("anivio", owner.pictureFor(ShareAvatarSource.ANIVIO))
        assertEquals("anilist", owner.pictureFor(ShareAvatarSource.ANILIST))
        assertEquals("anivio", owner.copy(aniListAvatarUrl = null).pictureFor(ShareAvatarSource.ANILIST))
        assertNull(owner.pictureFor(ShareAvatarSource.HIDDEN))
    }

    @Test
    fun longNamesShrinkUntilTheyWouldBeTooSmall() {
        assertEquals(38f, shareCardNameSize(120f))
        assertEquals(38f, shareCardNameSize(313f))
        assertTrue(shareCardNameSize(400f) in 28f..30f)
        assertEquals(20f, shareCardNameSize(2000f))
    }

    @Test
    fun aSmallerRadiusKeepsMoreOfThePicture() {
        fun edge(radius: Int?): Int {
            val pixels = IntArray(48 * 48) { if (it % 48 < 24) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            blurBackdropPixels(pixels, 48, 48, radius)
            return pixels[24 * 48 + 16] and 255
        }
        assertEquals(0, edge(1))
        assertTrue(edge(null) > 0)
    }
}

package com.nuvio.app.features.widget

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MangaPageTest {
    private val sizes = listOf(110f to 60f, 160f to 160f, 180f to 280f, 250f to 110f, 340f to 160f, 400f to 200f, 600f to 200f, 340f to 300f, 340f to 380f, 620f to 420f)

    @Test
    fun `bigger widgets hold more episodes`() {
        assertEquals(1, MangaPage.capacity(110f, 60f))
        assertEquals(2, MangaPage.capacity(160f, 160f))
        assertEquals(3, MangaPage.capacity(340f, 160f))
        assertEquals(5, MangaPage.capacity(340f, 380f))
    }

    @Test
    fun `every panel stays on the page and keeps a usable size`() {
        for ((width, height) in sizes) for (count in 1..MangaPage.capacity(width, height)) {
            val panels = MangaPage.layout(width, height, count)
            assertEquals(count, panels.size, "$width x $height")
            for (panel in panels) {
                val where = "$count panels on $width x $height: $panel"
                assertTrue(panel.left >= 0f && panel.top >= 0f && panel.right <= width && panel.bottom <= height, where)
                assertTrue(panel.hitRight - panel.hitLeft >= 48f && panel.hitBottom - panel.hitTop >= 40f, where)
            }
        }
    }

    @Test
    fun `tap areas cover the page once`() {
        for ((width, height) in sizes) for (count in 1..MangaPage.capacity(width, height)) {
            val panels = MangaPage.layout(width, height, count)
            val covered = panels.sumOf { ((it.hitRight - it.hitLeft) * (it.hitBottom - it.hitTop)).toDouble() }
            assertEquals((width * height).toDouble(), covered, width * height * .001, "$count panels on $width x $height")
        }
    }

    @Test
    fun `a message has most of the page to itself`() {
        for ((width, height) in sizes) {
            val lead = MangaPage.messageLayout(width, height).first()
            assertTrue((lead.hitRight - lead.hitLeft) * (lead.hitBottom - lead.hitTop) >= width * height * .6f, "$width x $height")
        }
    }

    @Test
    fun `white words reach 7 to 1 on any colour of artwork`() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val veil = homeWidgetVeil(r, g, b)
            val under = .2126 * linear(r, 8, veil) + .7152 * linear(g, 8, veil) + .0722 * linear(b, 11, veil)
            assertTrue(1.05 / (under + .05) >= 7.0, "$r $g $b under $veil")
        }
    }

    private fun linear(value: Int, shade: Int, veil: Float): Double {
        val mixed = (value * (1 - veil) + shade * veil) / 255.0
        return if (mixed <= .04045) mixed / 12.92 else ((mixed + .055) / 1.055).pow(2.4)
    }
}

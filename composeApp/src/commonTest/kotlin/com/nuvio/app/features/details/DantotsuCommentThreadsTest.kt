package com.nuvio.app.features.details

import com.nuvio.app.core.ui.textVeilForLuminance
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class DantotsuCommentThreadsTest {
    private fun comment(id: Int, vararg replies: DantotsuComment) = DantotsuComment(
        id = id, userId = "", mediaId = 1, content = "", timestamp = "", username = "user$id",
        replies = replies.toList(), replyCount = replies.size,
    )

    private val root = comment(1, comment(2, comment(4)), comment(3))

    @Test
    fun `closed threads show no replies`() {
        assertTrue(commentThreadRows(root) { false }.isEmpty())
    }

    @Test
    fun `replies to replies follow their parent and name who they answer`() {
        assertEquals(listOf(2, 3), commentThreadRows(root) { it == 1 }.map { it.comment.id })
        val rows = commentThreadRows(root) { true }
        assertEquals(listOf(2, 4, 3), rows.map { it.comment.id })
        assertEquals(listOf(null, "user2", null), rows.map { it.replyingTo })
    }

    @Test
    fun `a reply at any depth can be found and changed`() {
        assertEquals(1, listOf(comment(9), root).threadOf(4)?.id)
        assertNull(listOf(comment(9), root).threadOf(77))
        val changed = root.updating(4) { it.copy(content = "hi") }
        assertEquals("hi", changed.replies[0].replies[0].content)
        assertEquals(root, root.updating(77) { it.copy(content = "hi") })
    }

    @Test
    fun `ages are short`() {
        val written = "2026-12-22T09:00:00.000Z"
        val start = Instant.parse(written).toEpochMilliseconds()
        fun after(minutes: Long) = commentAge(written, start + minutes * 60_000)
        assertEquals(
            listOf("now", "now", "12m", "2h", "6d", "3w", "2mo", "1y"),
            listOf(-5L, 0L, 12L, 125L, 6 * 1440L, 22 * 1440L, 65 * 1440L, 400 * 1440L).map(::after),
        )
        assertEquals("yesterday", commentAge("yesterday", start))
    }

    /** White text at the page's weakest strength must stay readable over the brightest artwork. */
    @Test
    fun `text stays readable over any artwork`() {
        fun linear(channel: Double) = if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        for (step in 0..100) {
            val art = step / 100.0
            // Middle of the page: the app's usual scrim is 0.46 there; it is weaker only behind the title.
            val background = art * (1 - 0.46) * (1 - textVeilForLuminance(linear(art).toFloat()))
            val secondary = 0.96 * 0.72 + background * 0.28
            val contrast = (linear(secondary) + 0.05) / (linear(background) + 0.05)
            assertTrue(contrast >= 4.5, "contrast $contrast at brightness $art")
        }
    }
}

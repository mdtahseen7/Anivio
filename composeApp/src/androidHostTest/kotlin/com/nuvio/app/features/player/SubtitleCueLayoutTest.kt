@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.text.Cue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SubtitleCueLayoutTest {
    private fun text(value: String) = Cue.Builder().setText(value).build()

    private fun at(value: String, line: Float) =
        text(value).buildUpon().setLine(line, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_END).build()

    private fun row(value: String, line: Float) =
        text(value).buildUpon().setLine(line, Cue.LINE_TYPE_NUMBER).build()

    private fun layout(vararg cues: Cue, lineHeight: Float = 0.06f) =
        stackSubtitleCues(cues.toList(), padding = 0.08f) {
            CueExtent(it.size.takeIf { size -> size > 0f } ?: 0.6f, lineHeight, 1 + it.text!!.count { c -> c == '\n' })
        }

    @Test
    fun simultaneousUnpositionedDialogueKeepsScriptOrderAndOriginalTimingInputs() {
        val first = text("Wait!")
        val second = text("Don't\ngo!")
        val third = text("Hey!")
        assertEquals("Wait!\nDon't\ngo!\nHey!", layout(first, second, third).single().text)
        assertSame(second, layout(second).single())
        assertEquals("Don't\ngo!", second.text)
    }

    @Test
    fun overlappingSrtLinesSeparateAgainAsEachSpeakerFinishes() {
        val cues = PlayerSubtitleCueParser.parseFromText(
            """
            1
            00:00:01,000 --> 00:00:03,000
            Where are you?

            2
            00:00:02,000 --> 00:00:04,000
            Over here!
            """.trimIndent(),
            "episode.srt",
        )
        fun atTime(ms: Long) = layout(*cues.filter { ms in it.startTimeMs until it.endTimeMs }
            .map { text(it.text) }.toTypedArray()).singleOrNull()?.text

        assertEquals("Where are you?", atTime(1000))
        assertEquals("Where are you?\nOver here!", atTime(2000))
        assertEquals("Over here!", atTime(3000))
        assertEquals(null, atTime(4000))
    }

    @Test
    fun overlappingDialogueDoesNotMoveTheSign() {
        val sign = at("Station", 0.12f)
        val result = layout(sign, at("Come on!", 0.89f), text("I'm coming!"))
        assertEquals(2, result.size)
        assertSame(sign, result.first())
        assertEquals("Come on!\nI'm coming!", result.last().text)
        assertEquals(Cue.DIMEN_UNSET, result.last().line)
    }

    @Test
    fun separateHorizontalSignBoxesAndVerticalCaptionsStayIndependent() {
        fun sign(x: Float) = at("Sign", 0.15f).buildUpon().setPosition(x)
            .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE).setSize(0.25f).build()
        val vertical = text("Vertical").buildUpon().setVerticalType(Cue.VERTICAL_TYPE_RL).build()
        val result = layout(sign(0.2f), sign(0.8f), vertical, text("A"), text("B"))
        assertEquals(4, result.size)
        assertSame(vertical, result[2])
        assertEquals("A\nB", result.last().text)
    }

    @Test
    fun webVttSignAndDefaultRowDoNotCollapseTogether() {
        val sign = row("Exit", 0f)
        val normalized = listOf(sign, row("Speech", -1f)).normalizeExternalVttPositions()
        val bottom = normalized.last()
        assertSame(sign, normalized.first())
        assertEquals(Cue.DIMEN_UNSET, bottom.line)
        val result = layout(sign, row("Other sign", 0f), bottom)
        assertEquals("Exit\nOther sign", result.first().text)
        assertEquals(0f, result.first().line)
        assertSame(bottom, result.last())
    }

    @Test
    fun externalWebVttRowsMoveTogetherAtHighOffsets() {
        val sign = row("Station", -10f)
        val normalized = listOf(sign, row("One", -1f), row("Two", -2f)).normalizeExternalVttPositions()
        val result = stackSubtitleCues(normalized, padding = 0.25f) { CueExtent(1f, 0.06f, 1) }
        assertSame(sign, result.first())
        assertEquals("One\nTwo", result.last().text)
    }

    @Test
    fun adjacentNumberedRowsStackInVisualOrder() {
        assertEquals("Top\nBottom", layout(row("Bottom", -1f), row("Top", -2f)).single().text)
    }

    @Test
    fun largerTextCanCollideEvenWithDistinctBaselines() {
        val a = at("A", 0.75f)
        val b = at("B", 0.86f)
        assertEquals(2, layout(a, b).size)
        assertEquals("A\nB", layout(a, b, lineHeight = 0.13f).single().text)
    }

    @Test
    fun expandedDialogueIsCheckedAgainstTheNextRow() {
        val result = layout(at("Above", 0.81f), text("One"), text("Two"))
        assertEquals("Above\nOne\nTwo", result.single().text)
    }
}

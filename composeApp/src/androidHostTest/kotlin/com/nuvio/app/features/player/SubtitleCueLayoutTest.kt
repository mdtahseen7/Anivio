@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubtitleCueLayoutTest {
    private class Metrics(private val lineHeight: Float = 0.06f, override val key: Any = lineHeight) : CueMetrics {
        override val padding = 0.08f
        override val dashPad = "~"
        override fun measure(cue: Cue) = CueExtent(
            width = cue.size.takeIf { it > 0f } ?: 0.6f,
            lineHeight = lineHeight,
            lines = 1 + cue.text!!.count { it == '\n' },
        )
    }

    private val metrics = Metrics()

    private fun text(value: String) = Cue.Builder().setText(value).build()

    private fun at(value: String, line: Float) =
        text(value).buildUpon().setLine(line, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_END).build()

    private fun row(value: String, line: Float) =
        text(value).buildUpon().setLine(line, Cue.LINE_TYPE_NUMBER).build()

    private fun timed(cue: Cue, startMs: Long, endMs: Long) =
        CuesWithTiming(listOf(cue), startMs * 1_000, (endMs - startMs) * 1_000)

    private fun List<CuesWithTiming>.timeline(vtt: Boolean = false) = SubtitleTimeline(toTimedCues(vtt))

    private fun SubtitleTimeline.at(ms: Long, metrics: CueMetrics = this@SubtitleCueLayoutTest.metrics) =
        layout(activeAt(ms * 1_000), metrics)

    private val Cue.words get() = text.toString()

    private fun assertBottomAt(expected: Float, cue: Cue) {
        assertEquals(Cue.LINE_TYPE_FRACTION, cue.lineType)
        assertEquals(Cue.ANCHOR_TYPE_END, cue.lineAnchor)
        assertTrue(abs(expected - cue.line) < 0.002f, "expected $expected, was ${cue.line}")
    }

    @Test
    fun fileKeepsEachSpeakerInPlaceWithADashFromTheStart() {
        val timeline = listOf(
            timed(text("you should be thinking\nabout your futures..."), 1000, 4000),
            timed(text("Are middle schoolers unstoppable?\nOf course not."), 2500, 6000),
        ).timeline()
        val first = timeline.at(1000).single()
        val both = timeline.at(3000)
        val second = timeline.at(5000).single()

        assertEquals("-you should be thinking~\nabout your futures...", first.words)
        assertEquals("-Are middle schoolers unstoppable?~\nOf course not.", second.words)
        assertBottomAt(0.80f, first)
        assertEquals(Cue.DIMEN_UNSET, second.line)
        assertSame(first, both[0])
        assertSame(second, both[1])
    }

    @Test
    fun filePlacesAreTheSameAfterSeekingStraightToThem() {
        val cues = listOf(timed(text("A"), 0, 3000), timed(text("B"), 1000, 6000), timed(text("C"), 5000, 9000))
        val played = cues.timeline().run { listOf(0L, 2000L, 4000L, 5500L).map { ms -> at(ms).map { it.words to it.line } }.last() }
        assertEquals(played, cues.timeline().at(5500).map { it.words to it.line })
    }

    @Test
    fun aLongExchangeDoesNotClimbTheScreen() {
        val timeline = List(12) { timed(text("Line $it"), it * 1000L, it * 1000L + 1500) }.timeline()
        for (ms in 0L..12_000L step 250) {
            val lines = timeline.at(ms).map { if (it.line == Cue.DIMEN_UNSET) 0.92f else it.line }
            assertTrue(lines.all { it > 0.85f }, "at $ms: $lines")
            assertEquals(lines.size, lines.distinct().size)
        }
    }

    @Test
    fun oneSpeakerIsLeftAlone() {
        val cue = text("Hello")
        assertSame(cue, listOf(timed(cue, 0, 1000), timed(text("Bye"), 1000, 2000)).timeline().at(500).single())
        assertSame(cue, LiveCueLayout().layout(listOf(cue), metrics).single())
    }

    @Test
    fun looselyTimedLinesOfOneSpeakerDoNotShareTheScreen() {
        val first = text("I was thinking")
        val second = text("about it.")
        val timeline = listOf(timed(first, 0, 2200), timed(second, 2000, 4000)).timeline()
        assertSame(first, timeline.at(1900).single())
        assertSame(second, timeline.at(2100).single())
    }

    @Test
    fun webVttMomentsBecomeOneCueEach() {
        val timeline = listOf(
            CuesWithTiming(listOf(row("A", -1f)), 0, 1_000_000),
            CuesWithTiming(listOf(row("A", -1f), row("B", -2f)), 1_000_000, 1_000_000),
            CuesWithTiming(listOf(row("B", -1f)), 2_000_000, 1_000_000),
        ).timeline(vtt = true)
        assertEquals(listOf(0L to 2_000_000L, 1_000_000L to 3_000_000L), timeline.cues.map { it.startUs to it.endUs })
        assertSame(timeline.at(500).single(), timeline.at(1500).first())
        assertSame(timeline.at(1500).last(), timeline.at(2500).single())
    }

    @Test
    fun liveCueStaysPutWhenTheNextSpeakerComesAndGoes() {
        val live = LiveCueLayout()
        val a = text("A")
        val b = text("B\nb")
        assertSame(a, live.layout(listOf(a), metrics).single())
        val both = live.layout(listOf(a, b), metrics)
        assertEquals(listOf("-A~", "-B~\nb"), both.map { it.words })
        assertEquals(Cue.DIMEN_UNSET, both[0].line)
        assertBottomAt(0.86f, both[1])
        assertSame(both[1], live.layout(listOf(b), metrics).single())
        // The free row at the bottom goes to whoever speaks next.
        val c = live.layout(listOf(b, text("C")), metrics)
        assertSame(both[1], c[0])
        assertEquals(Cue.DIMEN_UNSET, c[1].line)
    }

    @Test
    fun liveWebVttRowRenumberingDoesNotMoveACue() {
        val live = LiveCueLayout()
        live.layout(listOf(row("A", -1f)), metrics)
        val b = live.layout(listOf(row("A", -1f), row("B", -2f)), metrics)[1]
        assertSame(b, live.layout(listOf(row("B", -1f)), metrics).single())
    }

    @Test
    fun liveSpeakersWhoStartTogetherReadInScriptOrder() {
        val result = LiveCueLayout().layout(listOf(text("One"), text("Two"), text("Three")), metrics)
        assertBottomAt(0.80f, result[0])
        assertBottomAt(0.86f, result[1])
        assertEquals(Cue.DIMEN_UNSET, result[2].line)
    }

    @Test
    fun liveCuesAreLaidOutAgainOnlyWhenTheViewChanges() {
        val live = LiveCueLayout()
        live.layout(listOf(text("One"), text("Two")), metrics)
        assertEquals(null, live.relayout(metrics))
        assertBottomAt(0.80f, live.relayout(Metrics(lineHeight = 0.12f))!![0])
    }

    @Test
    fun dashesAreForSpeechOnly() {
        fun shown(vararg cues: Cue) = LiveCueLayout().layout(cues.toList(), metrics).map { it.words }
        assertEquals(listOf("[door creaks]", "Hello"), shown(text("[door creaks]"), text("Hello")))
        assertEquals(listOf("♪ la la", "Hello"), shown(text("♪ la la"), text("Hello")))
        assertEquals(listOf("Station", "Hello"), shown(at("Station", 0.12f), text("Hello")))
        assertEquals(listOf("What?!", "What?!"), shown(text("What?!"), text("What?!")))
        assertEquals(listOf("- Hi\n- Yo", "-Hello~"), shown(text("- Hi\n- Yo"), text("Hello")))
    }

    @Test
    fun speechMakesWayForASignAndTheSignKeepsItsSpot() {
        val sign = at("Station\nWest exit", 0.80f).buildUpon().setLineAnchor(Cue.ANCHOR_TYPE_START).build()
        val timeline = listOf(timed(sign, 0, 5000), timed(text("Come on!"), 1000, 2000)).timeline()
        assertSame(sign, timeline.at(500).single())
        val both = timeline.at(1500)
        assertSame(sign, both[0])
        assertEquals("Come on!", both[1].words)
        assertBottomAt(0.80f, both[1])
    }

    @Test
    fun separateSignsAndVerticalCaptionsStayIndependent() {
        fun sign(x: Float) = at("Sign", 0.15f).buildUpon().setPosition(x)
            .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE).setSize(0.25f).build()
        val vertical = text("Vertical").buildUpon().setVerticalType(Cue.VERTICAL_TYPE_RL).build()
        val cues = listOf(sign(0.2f), sign(0.8f), vertical)
        LiveCueLayout().layout(cues, metrics).forEachIndexed { index, cue -> assertSame(cues[index], cue) }
    }

    @Test
    fun signsSharingASpotReadInScriptOrder() {
        val cues = listOf(row("Exit", 0f), row("Other sign", 0f))
        for (result in listOf(
            LiveCueLayout().layout(cues, metrics),
            cues.map { timed(it, 0, 1000) }.timeline().at(500),
        )) {
            assertSame(cues[0], result[0])
            assertBottomAt(0.12f, result[1])
        }
    }

    @Test
    fun webVttSignAndDefaultRowStaySeparate() {
        val sign = row("Exit", 0f)
        val normalized = listOf(sign, row("Speech", -1f)).normalizeExternalVttPositions()
        assertSame(sign, normalized.first())
        assertEquals(Cue.DIMEN_UNSET, normalized.last().line)
    }

    @Test
    fun externalWebVttRowsMoveTogetherAtHighOffsets() {
        val sign = row("Station", -10f)
        val normalized = listOf(sign, row("One", -1f), row("Two", -2f)).normalizeExternalVttPositions()
        assertSame(sign, normalized.first())
        assertTrue(normalized.drop(1).all { it.line == Cue.DIMEN_UNSET })
    }
}

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.ui.SubtitleView
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun SubtitleStyleState.bottomPaddingFraction(): Float =
    SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION * 2f / 3f + (bottomOffset / 1000f).coerceIn(0f, 0.2f)

// Media3 numbers automatic WebVTT rows -1, -2, ... from the bottom. Move them
// together when applying the user's offset, leaving separate sign positions alone.
internal fun List<Cue>.normalizeExternalVttPositions(): List<Cue> {
    val rows = filter { it.isHorizontalText && it.lineType == Cue.LINE_TYPE_NUMBER && it.line < 0f }
        .mapTo(mutableSetOf()) { it.line }
    if (-1f !in rows) return this
    var lastRow = -1f
    while (lastRow - 1f in rows) lastRow--
    return map { cue ->
        if (cue.isHorizontalText && cue.lineType == Cue.LINE_TYPE_NUMBER && cue.line in lastRow..-1f) {
            cue.buildUpon().setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).setLineAnchor(Cue.TYPE_UNSET).build()
        } else cue
    }
}

private val Cue.isHorizontalText: Boolean
    get() = !text.isNullOrBlank() && verticalType == Cue.TYPE_UNSET

/** [rowEnds] holds the text offset where each painted row ends, in order. */
internal class CueExtent(
    val width: Float,
    val lineHeight: Float,
    val lines: Int,
    val rowEnds: List<Int> = emptyList(),
)

/** How the subtitle view paints cues right now. Placements are only valid while [key] stays the same. */
internal interface CueMetrics {
    val key: Any
    val padding: Float
    /** Blank text as wide as a dash, so a dash can hang left of a centred row without moving it. */
    val dashPad: String
    fun measure(cue: Cue): CueExtent
}

internal fun SubtitleView?.cueMetrics(style: SubtitleStyleState, scale: Float): CueMetrics {
    val view = this?.takeIf { it.width > 0 && it.height > 0 }
    val metricsKey = listOf(view?.width, view?.height, style, scale)
    if (view == null) {
        return object : CueMetrics {
            override val key = metricsKey
            override val padding = style.bottomPaddingFraction()
            override val dashPad = NO_BREAK_SPACE
            override fun measure(cue: Cue) =
                CueExtent(cue.size.takeIf { it > 0f } ?: 1f, 0.08f, 1 + cue.text!!.count { it == '\n' })
        }
    }
    return object : CueMetrics {
        // Match SubtitleView's fixed SP size and typeface, including picture-in-picture.
        private val paint by lazy {
            TextPaint().apply {
                textSize = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * scale, view.resources.displayMetrics,
                )
                typeface = style.fontFamily.toTypeface(style.bold)
            }
        }
        override val key = metricsKey
        override val padding = style.bottomPaddingFraction()
        override val dashPad by lazy {
            val dash = paint.measureText("-")
            // Layouts drop ordinary trailing spaces when centring a row, but keep these.
            val spaces = listOf(NO_BREAK_SPACE, "\u202F", "\u2007").filter { it == NO_BREAK_SPACE || paint.hasGlyph(it) }
            (spaces + spaces.flatMap { first -> spaces.map { first + it } })
                .minBy { abs(paint.measureText(it) - dash) }
        }

        override fun measure(cue: Cue): CueExtent {
            val gutter = (paint.textSize * 0.25f).roundToInt()
            val text = cue.text!!.toString()
            val fraction = cue.size.takeIf { it > 0f }?.coerceAtMost(1f) ?: 1f
            val available = ((view.width - gutter) * fraction).roundToInt().coerceAtLeast(1)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, available)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            val paintedWidth = if (cue.size != Cue.DIMEN_UNSET) available.toFloat()
                else (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f
            return CueExtent(
                width = (paintedWidth + gutter) / view.width,
                lineHeight = layout.height.toFloat() / view.height / layout.lineCount,
                lines = layout.lineCount,
                rowEnds = List(layout.lineCount) { layout.getLineEnd(it) },
            )
        }
    }
}

private const val NO_BREAK_SPACE = "\u00A0"
private const val EPSILON = 0.001f

/** Speech in the usual place, which may move up for other speech. Everything else is a sign and keeps its spot. */
private val Cue.isBottomSpeech: Boolean
    get() = isHorizontalText && when {
        line == Cue.DIMEN_UNSET -> true
        lineType == Cue.LINE_TYPE_NUMBER -> line < 0f
        else -> lineAnchor == Cue.ANCHOR_TYPE_END && line >= 0.85f
    }

/** Whether this can be one of two speakers told apart by a dash: not a sound, a song or a sign. */
private val Cue.isSpeaker: Boolean
    get() {
        if (!isBottomSpeech) return false
        if (position != Cue.DIMEN_UNSET && abs(position - 0.5f) > EPSILON) return false
        if (textAlignment != null && textAlignment != Layout.Alignment.ALIGN_CENTER) return false
        val text = text!!.trim()
        if (text.first() in "♪♫" || (text.first() in "[(（" && text.last() in "])）")) return false
        // Right-to-left rows carry their own direction marks, which a leading dash would break.
        return text.none {
            Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
        }
    }

private fun Cue.sharesScreenWithSpeaker(other: Cue) =
    isSpeaker && other.isSpeaker && text.toString() != other.text.toString()

/**
 * Puts a "-" in front of what one of two speakers says, once, not on every row. The rows break where they
 * did without it and the first one gets matching blank space on the right, so the words don't shift.
 * The view removes embedded styling, so plain text loses nothing here.
 */
private fun Cue.withSpeakerDash(metrics: CueMetrics): Cue {
    val text = text!!.toString()
    if (text.trimStart().first() in "-‐‑–—") return this
    var start = 0
    val rows = (metrics.measure(this).rowEnds.ifEmpty { listOf(text.length) })
        .map { end -> text.substring(start, end).also { start = end } }
        .joinToString("\n") { it.trimEnd() }
    val firstRow = rows.substringBefore('\n')
    return buildUpon().setText("-" + firstRow.trimStart() + metrics.dashPad + rows.substring(firstRow.length)).build()
}

private data class TextBlock(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: TextBlock) = left < other.right - EPSILON && right > other.left + EPSILON &&
        top < other.bottom - EPSILON && bottom > other.top + EPSILON

    /** The nearest free spot. Speech only ever goes up, never below the height chosen in settings. */
    fun clearOf(taken: List<TextBlock>, upOnly: Boolean): TextBlock {
        if (taken.none { it.overlaps(this) }) return this
        val height = bottom - top
        return taken.flatMap { listOf(it.bottom, it.top - height) }
            .filter { it > -EPSILON && it + height < 1f + EPSILON && (!upOnly || it < top) }
            .map { copy(top = it, bottom = it + height) }
            .filter { spot -> taken.none { it.overlaps(spot) } }
            // Below wins a tie, so signs sharing a spot read in script order.
            .minByOrNull { abs(it.top - top) - if (it.top > top) EPSILON else 0f }
            ?: this
    }
}

private fun Cue.block(extent: CueExtent, padding: Float): TextBlock {
    val w = extent.width.coerceIn(0f, 1f)
    val h = (extent.lineHeight * extent.lines).coerceIn(0f, 1f)
    val x = when {
        position == Cue.DIMEN_UNSET -> (1f - w) / 2
        positionAnchor == Cue.ANCHOR_TYPE_END -> position - w
        positionAnchor == Cue.ANCHOR_TYPE_MIDDLE -> position - w / 2
        else -> position
    }.coerceIn(0f, 1f - w)
    val y = when {
        line == Cue.DIMEN_UNSET -> 1f - padding - h
        lineType == Cue.LINE_TYPE_NUMBER && line < 0f -> 1f + (line + 1f) * extent.lineHeight - h
        lineType == Cue.LINE_TYPE_NUMBER -> line * extent.lineHeight
        lineAnchor == Cue.ANCHOR_TYPE_END -> line - h
        lineAnchor == Cue.ANCHOR_TYPE_MIDDLE -> line - h / 2
        else -> line
    }.coerceIn(0f, 1f - h)
    return TextBlock(x, y, x + w, y + h)
}

/** A cue with its place on screen. [block] is null for pictures and vertical text, which are left alone. */
private class PlacedCue(val source: Cue, val cue: Cue, val block: TextBlock?, val dashed: Boolean) {
    fun withDash(metrics: CueMetrics): PlacedCue {
        val dashedCue = cue.withSpeakerDash(metrics)
        val extent = metrics.measure(dashedCue)
        val height = extent.lineHeight * extent.lines
        return PlacedCue(source, dashedCue, block?.let { it.copy(top = it.bottom - height) }, dashed = true)
    }
}

private fun Cue.place(taken: List<TextBlock>, dashed: Boolean, metrics: CueMetrics): PlacedCue {
    if (!isHorizontalText) return PlacedCue(this, this, null, dashed = false)
    val shown = if (dashed) withSpeakerDash(metrics) else this
    val wanted = shown.block(metrics.measure(shown), metrics.padding)
    val block = wanted.clearOf(taken, upOnly = isBottomSpeech)
    val placed = if (block === wanted) shown else shown.buildUpon()
        .setLine(block.bottom, Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(Cue.ANCHOR_TYPE_END)
        .build()
    return PlacedCue(this, placed, block, dashed)
}

/** Whether these are the same cue. The rows media3 gives automatic WebVTT cues change as others come and go. */
private fun Cue.isSameAs(other: Cue): Boolean =
    text?.toString() == other.text?.toString() && bitmap === other.bitmap &&
        (line == other.line || (hasAutomaticRow && other.hasAutomaticRow)) &&
        lineType == other.lineType && lineAnchor == other.lineAnchor &&
        position == other.position && positionAnchor == other.positionAnchor &&
        size == other.size && verticalType == other.verticalType

private val Cue.hasAutomaticRow: Boolean
    get() = lineType == Cue.LINE_TYPE_NUMBER && line < 0f

/**
 * Lays out the cues of a track that is read as it plays. What comes next is unknown, so a cue keeps the
 * place it got when it appeared, and speech that starts later goes above it.
 */
internal class LiveCueLayout {
    private var key: Any? = null
    private var current: List<Cue> = emptyList()
    private var placed: List<PlacedCue> = emptyList()

    fun layout(cues: List<Cue>, metrics: CueMetrics): List<Cue> {
        val held = if (key == metrics.key) placed.toMutableList() else mutableListOf()
        key = metrics.key
        current = cues
        val result = arrayOfNulls<PlacedCue>(cues.size)
        cues.forEachIndexed { index, cue ->
            val match = held.indexOfFirst { it.source.isSameAs(cue) }
            if (match >= 0) result[index] = held.removeAt(match)
        }
        val dashed = cues.map { cue -> cues.any { it.sharesScreenWithSpeaker(cue) } }
        for (index in cues.indices) {
            val slot = result[index]
            if (slot != null && dashed[index] && !slot.dashed) result[index] = slot.withDash(metrics)
        }
        fun place(index: Int) {
            result[index] = cues[index].place(result.mapNotNull { it?.block }, dashed[index], metrics)
        }
        val (speech, signs) = cues.indices.filter { result[it] == null }.partition { cues[it].isBottomSpeech }
        signs.forEach(::place)
        // From the bottom row up, so speakers who start together read in script order.
        speech.sortedWith(
            compareByDescending<Int> { cues[it].block(metrics.measure(cues[it]), metrics.padding).bottom }
                .thenByDescending { it }
        ).forEach(::place)
        placed = result.map { it!! }
        return placed.map { it.cue }
    }

    /** The current cues laid out again, or null if they still fit the view as it is now. */
    fun relayout(metrics: CueMetrics): List<Cue>? =
        if (current.isEmpty() || key == metrics.key) null else layout(current, metrics)
}

internal class TimedCue(val cue: Cue, val startUs: Long, var endUs: Long) {
    fun overlaps(other: TimedCue) = startUs < other.endUs && other.startUs < endUs
}

/** A line that outlasts the start of the next by this much or less is loose timing, not two speakers. */
private const val LOOSE_OVERLAP_US = 250_000L
private const val MIN_TRIMMED_US = 500_000L

/**
 * One entry per cue, in script order. Some parsers instead return a list per moment, repeating a cue each
 * time another one starts or ends while it is up.
 */
internal fun List<CuesWithTiming>.toTimedCues(automaticVttRows: Boolean = false): List<TimedCue> {
    val result = ArrayList<TimedCue>(size)
    var ongoing = emptyList<TimedCue>()
    for (group in this) {
        val startUs = group.startTimeUs
        val endUs = when {
            group.endTimeUs != C.TIME_UNSET -> group.endTimeUs
            group.durationUs != C.TIME_UNSET -> startUs + group.durationUs
            else -> Long.MAX_VALUE
        }
        val continuing = ongoing.filterTo(mutableListOf()) { it.endUs == startUs }
        ongoing = ongoing.filter { it.endUs > startUs }
        for (cue in if (automaticVttRows) group.cues.normalizeExternalVttPositions() else group.cues) {
            val match = continuing.indexOfFirst { it.cue.isSameAs(cue) }
            val timed = if (match >= 0) continuing.removeAt(match).also { it.endUs = endUs }
                else TimedCue(cue, startUs, endUs).also { result += it }
            ongoing = ongoing + timed
        }
    }
    for ((index, cue) in result.withIndex()) {
        if (!cue.cue.isBottomSpeech) continue
        val next = (index + 1 until result.size).asSequence().map(result::get)
            .takeWhile { it.startUs < cue.endUs }
            .firstOrNull { cue.endUs - it.startUs <= LOOSE_OVERLAP_US && it.endUs > cue.endUs && it.cue.isBottomSpeech }
        if (next != null && next.startUs - cue.startUs >= MIN_TRIMMED_US) cue.endUs = next.startUs
    }
    return result
}

/**
 * Lays out the cues of a whole subtitle file. Knowing what comes next, speech gets its dash and leaves room
 * for the next speaker below it from the moment it appears, so nothing on screen has to change later.
 */
internal class SubtitleTimeline(val cues: List<TimedCue>) {
    private var key: Any? = null
    private val styled = HashMap<Int, Cue?>()
    private val placed = HashMap<Int, PlacedCue>()

    fun activeAt(positionUs: Long): List<Int> {
        val active = ArrayList<Int>(4)
        for ((index, cue) in cues.withIndex()) {
            if (cue.startUs > positionUs) break
            if (positionUs < cue.endUs) active += index
        }
        return active
    }

    /** [style] returns the cue as it should be shown, or null to leave it out. */
    fun layout(active: List<Int>, metrics: CueMetrics, style: (Cue) -> Cue? = { it }): List<Cue> {
        if (key != metrics.key) {
            key = metrics.key
            styled.clear()
            placed.clear()
        }
        return active.mapNotNull { place(it, metrics, style, depth = 0)?.cue }
    }

    private fun place(index: Int, metrics: CueMetrics, style: (Cue) -> Cue?, depth: Int): PlacedCue? {
        placed[index]?.let { return it }
        fun shown(other: Int) = styled.getOrPut(other) { style(cues[other].cue) }
        val cue = shown(index) ?: return null
        val others = if (!cue.isHorizontalText) emptyList() else cues.indices.asSequence()
            .takeWhile { cues[it].startUs < cues[index].endUs }
            .filter { it != index && cues[it].overlaps(cues[index]) && shown(it)?.isHorizontalText == true }
            .toList()
        // Speech makes way for signs and for speech after it, signs for signs before them. This order never
        // loops, and gives a cue the same place whichever moment it is first asked for.
        val taken = if (depth >= MAX_CHAIN) emptyList() else others.filter {
            val otherIsSpeech = shown(it)!!.isBottomSpeech
            if (cue.isBottomSpeech) !otherIsSpeech || it > index else !otherIsSpeech && it < index
        }.mapNotNull { place(it, metrics, style, depth + 1)?.block }
        val dashed = others.any { shown(it)!!.sharesScreenWithSpeaker(cue) }
        return cue.place(taken, dashed, metrics).also { placed[index] = it }
    }

    private companion object {
        const val MAX_CHAIN = 24
    }
}

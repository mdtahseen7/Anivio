@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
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

internal fun SubtitleView?.layoutSubtitleCues(
    cues: List<Cue>,
    style: SubtitleStyleState,
    scale: Float,
): List<Cue> {
    if (cues.size < 2 || cues.count { it.isHorizontalText } < 2) return cues
    val padding = style.bottomPaddingFraction()
    if (this == null || height <= 0 || width <= 0) {
        return stackSubtitleCues(cues, padding) { cue ->
            CueExtent(cue.size.takeIf { it > 0f } ?: 1f, 0.08f, 1 + cue.text!!.count { it == '\n' })
        }
    }
    // Match SubtitleView's fixed SP size and typeface, including picture-in-picture.
    val paint = TextPaint().apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * scale, resources.displayMetrics)
        typeface = style.fontFamily.toTypeface(style.bold)
    }
    val gutter = (paint.textSize * 0.25f).roundToInt()
    return stackSubtitleCues(cues, padding) { cue ->
        val text = cue.text!!.toString()
        val fraction = cue.size.takeIf { it > 0f }?.coerceAtMost(1f) ?: 1f
        val available = ((width - gutter) * fraction).roundToInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, available)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val paintedWidth = if (cue.size != Cue.DIMEN_UNSET) available.toFloat()
            else (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f
        CueExtent((paintedWidth + gutter) / width, layout.height.toFloat() / height / layout.lineCount, layout.lineCount)
    }
}

internal data class CueExtent(val width: Float, val lineHeight: Float, val lines: Int)

private data class TextBlock(val cue: Cue, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun overlaps(other: TextBlock) =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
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
    // Allow for outlines and rounding at adjacent row boundaries.
    val gap = extent.lineHeight * 0.08f
    return TextBlock(this, x, y - gap, x + w, y + h + gap)
}

// The canvas draws each cue independently, even when both lines are unset.
// One multiline layout guarantees separate baselines as the text wraps. Recheck
// each new block because it can grow into a third cue. Never mutate timed cues.
internal fun stackSubtitleCues(
    cues: List<Cue>,
    padding: Float,
    measure: (Cue) -> CueExtent,
): List<Cue> {
    val output = cues.toMutableList()
    val blocks = cues.map { if (it.isHorizontalText) it.block(measure(it), padding) else null }.toMutableList()
    for (i in blocks.indices.reversed()) {
        var block = blocks[i] ?: continue
        while (true) {
            val j = (i + 1 until blocks.size).firstOrNull { blocks[it]?.overlaps(block) == true } ?: break
            val other = blocks.removeAt(j)!!
            output.removeAt(j)
            // Equal anchors retain script order even when one speaker wraps onto several lines.
            val sameRow = block.cue.line == other.cue.line && block.cue.lineType == other.cue.lineType
            val upper = if (sameRow || block.top <= other.top) block else other
            val lower = if (upper === block) other else block
            val anchor = when {
                block.cue.line == Cue.DIMEN_UNSET -> block.cue
                other.cue.line == Cue.DIMEN_UNSET -> other.cue
                lower.bottom + upper.top > 1f -> lower.cue
                else -> upper.cue
            }
            val first = upper.cue.text!!
            val second = lower.cue.text!!
            val text = if (first is Spanned || second is Spanned) {
                SpannableStringBuilder(first).append('\n').append(second)
            } else {
                "$first\n$second"
            }
            val merged = anchor.buildUpon().setText(text).build()
            output[i] = merged
            block = merged.block(measure(merged), padding)
            blocks[i] = block
        }
    }
    return output
}

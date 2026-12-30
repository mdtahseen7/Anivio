package com.nuvio.app.features.widget

import kotlin.math.pow

/** One panel's subject. */
internal sealed interface HomeWidgetPanel {
    val contentId: String
    val title: String

    data class Resume(val item: HomeWidgetResumeItem) : HomeWidgetPanel {
        override val contentId get() = item.contentId
        override val title get() = item.title
    }

    data class Release(val release: HomeWidgetRelease, val isToday: Boolean) : HomeWidgetPanel {
        override val contentId get() = release.contentId
        override val title get() = release.title
    }
}

/**
 * Picks what goes into [capacity] panels, most useful first: what is being watched, today's episodes
 * that are out, today's still to come, more to continue, and on a quiet day the next one to air.
 */
internal fun homeWidgetPanels(content: HomeWidgetContent, capacity: Int, nowMs: Long): List<HomeWidgetPanel> {
    if (content.access != HomeWidgetAccess.Open || capacity <= 0) return emptyList()
    val lead = content.resume.firstOrNull()
    val today = content.today
        .filterNot { release -> lead != null && lead.contentId == release.contentId && lead.episode == release.episode }
    // The newest first: with room for one, that is the episode the user has not heard about yet.
    val out = today.filter { it.isOut(nowMs) }.sortedByDescending { it.airAtMs }
    val coming = today.filterNot { it.isOut(nowMs) }.sortedBy { it.airAtMs }
    val leadPanel = listOfNotNull(lead?.let(HomeWidgetPanel::Resume))
    val todayPanels = (out + coming).map { HomeWidgetPanel.Release(it, isToday = true) }
    val shownShows = (leadPanel + todayPanels.take(capacity)).mapTo(mutableSetOf()) { it.contentId }
    val more = content.resume.drop(1).filterNot { it.contentId in shownShows }.map(HomeWidgetPanel::Resume)
    val next = content.next?.takeIf { today.isEmpty() }?.let { HomeWidgetPanel.Release(it, isToday = false) }
    val rest = if (next == null) more else more.take((capacity - leadPanel.size - 1).coerceAtLeast(0)) + next
    return (leadPanel + todayPanels + rest).take(capacity)
}

internal data class PagePoint(val x: Float, val y: Float)

/** A slanted panel, clockwise from its top left corner, and the box that answers taps on it. */
internal data class PagePanel(
    val corners: List<PagePoint>,
    val hitLeft: Float,
    val hitTop: Float,
    val hitRight: Float,
    val hitBottom: Float,
) {
    val left: Float get() = corners.minOf { it.x }
    val top: Float get() = corners.minOf { it.y }
    val right: Float get() = corners.maxOf { it.x }
    val bottom: Float get() = corners.maxOf { it.y }
}

/** Splits a widget into the panels of a manga page. All sizes are in dp. */
internal object MangaPage {
    private const val GUTTER = 5f
    private const val SMALL_WIDTH = 250f
    private const val LARGE_HEIGHT = 250f
    private const val TWO_ROWS_HEIGHT = 330f
    private const val STACK_HEIGHT = 130f

    /** How many panels fit without the titles getting cramped. */
    fun capacity(width: Float, height: Float): Int = when {
        width < SMALL_WIDTH -> when {
            height < STACK_HEIGHT -> 1
            height < LARGE_HEIGHT -> 2
            else -> 3
        }
        height < LARGE_HEIGHT -> if (width >= 500f) 4 else 3
        height < TWO_ROWS_HEIGHT -> 3
        else -> 5
    }

    fun layout(width: Float, height: Float, count: Int): List<PagePanel> {
        if (count <= 0) return emptyList()
        val rows: List<Row> = when {
            count == 1 -> listOf(Row(1f, 1))
            width < SMALL_WIDTH -> stack(count)
            height < LARGE_HEIGHT -> listOf(Row(1f, count))
            count == 2 -> listOf(Row(.6f, 1), Row(.4f, 1))
            count == 3 -> listOf(Row(.58f, 1), Row(.42f, 2))
            count == 4 -> listOf(Row(.46f, 1), Row(.27f, 1), Row(.27f, 2))
            else -> listOf(Row(.47f, 1), Row(.275f, 2), Row(.255f, 2))
        }
        return page(width, height, rows)
    }

    /** A page with something to say instead of episodes: the first panel has room for the words. */
    fun messageLayout(width: Float, height: Float): List<PagePanel> = page(
        width,
        height,
        when {
            width < SMALL_WIDTH -> listOf(Row(1f, 1))
            height < LARGE_HEIGHT -> listOf(Row(1f, 2, lead = .8f))
            else -> listOf(Row(.68f, 1), Row(.32f, 2))
        },
    )

    /** [lead] is how much of a two panel row the first one takes, where that matters. */
    private data class Row(val share: Float, val panels: Int, val lead: Float? = null)

    private fun stack(count: Int): List<Row> =
        if (count == 2) listOf(Row(.6f, 1), Row(.4f, 1)) else listOf(Row(.44f, 1), Row(.28f, 1), Row(.28f, 1))

    private fun page(width: Float, height: Float, rows: List<Row>): List<PagePanel> {
        val tilt = (width * .045f).coerceAtMost(16f)
        // Each seam between rows leans the other way from the one above it.
        val seams = mutableListOf<Pair<Float, Float>>()
        var y = 0f
        rows.dropLast(1).forEachIndexed { index, row ->
            y += row.share * height
            val lean = if (index % 2 == 0) tilt else -tilt * .6f
            seams += (y + lean) to (y - lean)
        }
        val single = rows.size == 1
        return buildList {
            rows.forEachIndexed { index, row ->
                val above = seams.getOrNull(index - 1)
                val below = seams.getOrNull(index)
                fun topAt(x: Float) = above?.let { lerp(it.first, it.second, x / width) + GUTTER / 2 } ?: 0f
                fun bottomAt(x: Float) = below?.let { lerp(it.first, it.second, x / width) - GUTTER / 2 } ?: height
                val cuts = cuts(width, height, row, single, leansRight = index % 2 == 1 || single)
                for (column in 0 until row.panels) {
                    val start = cuts.getOrNull(column - 1)
                    val end = cuts.getOrNull(column)
                    val topLeft = start?.let { it.top + GUTTER / 2 } ?: 0f
                    val bottomLeft = start?.let { it.bottom + GUTTER / 2 } ?: 0f
                    val topRight = end?.let { it.top - GUTTER / 2 } ?: width
                    val bottomRight = end?.let { it.bottom - GUTTER / 2 } ?: width
                    val middle = width / 2
                    add(
                        PagePanel(
                            corners = listOf(
                                PagePoint(topLeft, topAt(topLeft)),
                                PagePoint(topRight, topAt(topRight)),
                                PagePoint(bottomRight, bottomAt(bottomRight)),
                                PagePoint(bottomLeft, bottomAt(bottomLeft)),
                            ),
                            hitLeft = start?.let { (it.top + it.bottom) / 2 } ?: 0f,
                            hitTop = above?.let { topAt(middle) - GUTTER / 2 } ?: 0f,
                            hitRight = end?.let { (it.top + it.bottom) / 2 } ?: width,
                            hitBottom = below?.let { bottomAt(middle) + GUTTER / 2 } ?: height,
                        ),
                    )
                }
            }
        }
    }

    private data class Cut(val top: Float, val bottom: Float)

    private fun cuts(width: Float, height: Float, row: Row, single: Boolean, leansRight: Boolean): List<Cut> {
        val panels = row.panels
        if (panels < 2) return emptyList()
        // Alone in its row, the panel being watched is wider than the ones beside it.
        val shares = when {
            row.lead != null -> listOf(row.lead, 1 - row.lead)
            !single -> if (leansRight) listOf(.56f, .44f) else listOf(.44f, .56f)
            panels == 2 -> listOf(.58f, .42f)
            panels == 3 -> listOf(.40f, .30f, .30f)
            else -> listOf(.34f, .22f, .22f, .22f)
        }
        val slant = (if (single) height * .14f else 28f).coerceAtMost(30f) * if (leansRight) 1f else -1f
        var x = 0f
        return shares.dropLast(1).map { share ->
            x += share * width
            Cut(top = x + slant / 2, bottom = x - slant / 2)
        }
    }

    private fun lerp(from: Float, to: Float, at: Float) = from + (to - from) * at
}

/**
 * How strongly the near-black veil has to cover a picture of this colour for white words on it to
 * reach a contrast of about 7 to 1, and never less than a light tint.
 */
internal fun homeWidgetVeil(red: Int, green: Int, blue: Int): Float {
    var alpha = MIN_VEIL
    while (alpha < MAX_VEIL && relativeLuminance(red, green, blue, alpha) > MAX_LUMINANCE_UNDER_TEXT) alpha += .03f
    return alpha.coerceAtMost(MAX_VEIL)
}

private fun relativeLuminance(red: Int, green: Int, blue: Int, veil: Float): Float {
    fun channel(value: Int, shade: Int): Float {
        val mixed = (value * (1 - veil) + shade * veil) / 255f
        return if (mixed <= .04045f) mixed / 12.92f else ((mixed + .055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }
    return .2126f * channel(red, 8) + .7152f * channel(green, 8) + .0722f * channel(blue, 11)
}

private const val MIN_VEIL = .34f
private const val MAX_VEIL = .9f
private const val MAX_LUMINANCE_UNDER_TEXT = .1f

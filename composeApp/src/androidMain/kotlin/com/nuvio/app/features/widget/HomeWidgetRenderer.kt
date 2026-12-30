package com.nuvio.app.features.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import androidx.appcompat.content.res.AppCompatResources
import com.nuvio.app.R
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_episode_code_episode_only
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.home_continue_watching_hours_minutes_left
import nuvio.composeapp.generated.resources.home_continue_watching_minutes_left
import nuvio.composeapp.generated.resources.home_widget_all_watched
import nuvio.composeapp.generated.resources.home_widget_follows_nothing
import nuvio.composeapp.generated.resources.home_widget_incognito
import nuvio.composeapp.generated.resources.home_widget_locked
import nuvio.composeapp.generated.resources.home_widget_name
import nuvio.composeapp.generated.resources.home_widget_not_ready
import nuvio.composeapp.generated.resources.home_widget_nothing_today
import nuvio.composeapp.generated.resources.home_widget_out_now
import nuvio.composeapp.generated.resources.home_widget_up_next
import org.jetbrains.compose.resources.getString

/** A finished page, and which part of it is which episode. */
internal class HomeWidgetDrawing(
    val bitmap: Bitmap,
    val widthDp: Float,
    val heightDp: Float,
    val description: String,
    val panels: List<Panel>,
) {
    class Panel(val layout: PagePanel, val subject: HomeWidgetPanel, val description: String)
}

/**
 * Draws the widget as a manga page.
 *
 * The page is one picture because a widget's own views can neither be slanted nor use the app's
 * typeface. What each panel says is repeated as a description on the view that takes its taps.
 */
internal class HomeWidgetRenderer(
    private val context: Context,
    private val artwork: HomeWidgetArtworkStore,
    private val nowMs: Long,
    private val zone: ZoneId,
) {
    /** Pictures this page wanted and did not have. */
    val missingArtwork = mutableSetOf<String>()

    private val bold = typeface("jetbrains_sans_bold.ttf")
    private val semibold = typeface("jetbrains_sans_semibold.ttf")
    private val timeFormat = DateFormat.getTimeFormat(context)

    suspend fun draw(content: HomeWidgetContent, widthDp: Float, heightDp: Float, scale: Float): HomeWidgetDrawing {
        val bitmap = Bitmap.createBitmap(
            max(1, (widthDp * scale).roundToInt()),
            max(1, (heightDp * scale).roundToInt()),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(PAGE_COLOR)
        canvas.scale(scale, scale)

        val subjects = homeWidgetPanels(content, MangaPage.capacity(widthDp, heightDp), nowMs)
        val message = if (subjects.isEmpty()) message(content) else null
        val panels = if (message != null) {
            drawMessage(canvas, message, widthDp, heightDp, scale)
            emptyList()
        } else {
            MangaPage.layout(widthDp, heightDp, subjects.size).zip(subjects).mapIndexed { index, (layout, subject) ->
                val caption = caption(subject)
                drawPanel(canvas, layout, subject, caption, widthDp, heightDp, isLead = index == 0, scale)
                HomeWidgetDrawing.Panel(layout, subject, "${subject.title}, $caption")
            }
        }
        roundCorners(canvas, widthDp, heightDp, scale)
        return HomeWidgetDrawing(bitmap, widthDp, heightDp, message ?: getString(Res.string.home_widget_name), panels)
    }

    private suspend fun message(content: HomeWidgetContent): String = getString(
        when (content.access) {
            HomeWidgetAccess.NotReady -> Res.string.home_widget_not_ready
            HomeWidgetAccess.Locked -> Res.string.home_widget_locked
            HomeWidgetAccess.Incognito -> Res.string.home_widget_incognito
            HomeWidgetAccess.Open -> when (content.todayStatus) {
                HomeWidgetToday.AllWatched -> Res.string.home_widget_all_watched
                HomeWidgetToday.FollowsNothing -> Res.string.home_widget_follows_nothing
                HomeWidgetToday.Nothing, HomeWidgetToday.Episodes -> Res.string.home_widget_nothing_today
                HomeWidgetToday.Unknown -> Res.string.home_widget_not_ready
            }
        },
    )

    private suspend fun caption(subject: HomeWidgetPanel): String = when (subject) {
        is HomeWidgetPanel.Resume -> {
            val item = subject.item
            val state = when {
                item.isNextUp -> getString(Res.string.home_widget_up_next)
                item.durationMs > 0L && item.positionMs > 0L -> timeLeft(item.durationMs - item.positionMs)
                else -> null
            }
            listOfNotNull(episodeCode(item.displaySeason, item.episode), state).joinToString(CAPTION_SEPARATOR)
        }
        is HomeWidgetPanel.Release -> {
            val release = subject.release
            val time = when {
                release.isOut(nowMs) -> getString(Res.string.home_widget_out_now)
                subject.isToday -> timeFormat.format(Date(release.airAtMs))
                else -> "${day(release.airAtMs)} ${timeFormat.format(Date(release.airAtMs))}"
            }
            listOfNotNull(episodeCode(null, release.episode), time).joinToString(CAPTION_SEPARATOR)
        }
    }

    /** Worded as on Home's own cards. */
    private suspend fun timeLeft(remainingMs: Long): String {
        val minutes = (remainingMs / 60_000L).coerceAtLeast(1L)
        return if (minutes >= 60L) {
            getString(Res.string.home_continue_watching_hours_minutes_left, minutes / 60L, minutes % 60L)
        } else {
            getString(Res.string.home_continue_watching_minutes_left, minutes)
        }
    }

    private suspend fun episodeCode(season: Int?, episode: Int?): String? = when {
        episode == null -> null
        season != null -> getString(Res.string.compose_player_episode_code_full, season, episode)
        else -> getString(Res.string.compose_player_episode_code_episode_only, episode)
    }

    private fun day(epochMs: Long): String {
        val locale = context.resources.configuration.locales[0]
        val pattern = DateFormat.getBestDateTimePattern(locale, "EEE")
        return java.time.format.DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(epochMs).atZone(zone))
    }

    // region Panels

    private fun drawPanel(
        canvas: Canvas,
        layout: PagePanel,
        subject: HomeWidgetPanel,
        caption: String,
        pageWidth: Float,
        pageHeight: Float,
        isLead: Boolean,
        scale: Float,
    ) {
        val bounds = RectF(layout.left, layout.top, layout.right, layout.bottom)
        val panel = Bitmap.createBitmap(
            max(1, ceil(bounds.width() * scale).toInt()),
            max(1, ceil(bounds.height() * scale).toInt()),
            Bitmap.Config.ARGB_8888,
        )
        val panelCanvas = Canvas(panel)
        panelCanvas.scale(scale, scale)
        panelCanvas.translate(-bounds.left, -bounds.top)

        val text = layOutText(layout, subject, caption, isLead, pageHeight, scale)
        val picture = artworkFor(subject, bounds.width() / bounds.height())
        if (picture != null) {
            drawCovering(panelCanvas, picture, bounds)
        } else {
            drawBlankPanel(panelCanvas, bounds, subject.contentId)
        }
        val waits = subject is HomeWidgetPanel.Release && !subject.release.isOut(nowMs)
        if (waits) panelCanvas.drawColor(Color.argb(56, 6, 6, 8))
        darkenBehindText(panelCanvas, panel, bounds, text.top, scale)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            pathEffect = CornerPathEffect(PANEL_CORNER)
            shader = BitmapShader(panel, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(1 / scale, 1 / scale); postTranslate(bounds.left, bounds.top) })
            }
        }
        canvas.drawPath(outline(layout, pageWidth, pageHeight), fill)
        text.draw(canvas)
    }

    /** Sides that lie on the edge of the widget run past it, so only the inner corners are rounded. */
    private fun outline(layout: PagePanel, pageWidth: Float, pageHeight: Float): Path {
        val points = layout.corners.map { point ->
            PagePoint(
                x = when {
                    point.x <= EDGE -> point.x - OVERSHOOT
                    point.x >= pageWidth - EDGE -> point.x + OVERSHOOT
                    else -> point.x
                },
                y = when {
                    point.y <= EDGE -> point.y - OVERSHOOT
                    point.y >= pageHeight - EDGE -> point.y + OVERSHOOT
                    else -> point.y
                },
            )
        }
        return Path().apply {
            moveTo(points[0].x, points[0].y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
    }

    /** A wide panel wants the backdrop and a tall one the poster; either will do for the other. */
    private fun artworkFor(subject: HomeWidgetPanel, aspect: Float): Bitmap? {
        val (poster, backdrop) = when (subject) {
            is HomeWidgetPanel.Resume -> subject.item.poster to subject.item.backdrop
            is HomeWidgetPanel.Release -> subject.release.poster to subject.release.backdrop
        }
        val wanted = (if (aspect >= WIDE_PANEL) listOf(backdrop, poster) else listOf(poster, backdrop))
            .mapNotNull { url -> url?.takeIf { it.startsWith("http") } }
        val usable = wanted.firstOrNull { !artwork.hasFailedRecently(it) } ?: return null
        artwork.load(usable)?.let { return it }
        missingArtwork += usable
        return wanted.firstNotNullOfOrNull(artwork::load)
    }

    /** Fills [bounds] without stretching. Faces sit high on a poster, so a crop keeps its upper part. */
    private fun drawCovering(canvas: Canvas, picture: Bitmap, bounds: RectF) {
        val zoom = max(bounds.width() / picture.width, bounds.height() / picture.height)
        val width = bounds.width() / zoom
        val height = bounds.height() / zoom
        val left = (picture.width - width) / 2
        val top = (picture.height - height) * if (picture.height > picture.width) .22f else .4f
        val source = Rect(left.toInt(), top.toInt(), (left + width).roundToInt(), (top + height).roundToInt())
        canvas.drawBitmap(picture, source, bounds, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    private fun drawBlankPanel(canvas: Canvas, bounds: RectF, seed: String) {
        // Spread out, because the ids of two shows can differ by a single digit.
        val hue = (seed.hashCode() * 137).mod(360).toFloat()
        val paint = Paint().apply {
            shader = LinearGradient(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                Color.HSVToColor(floatArrayOf(hue, .42f, .30f)), Color.HSVToColor(floatArrayOf((hue + 30) % 360, .5f, .12f)),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(bounds, paint)
    }

    /**
     * Softens and darkens the picture under the words, as much as this picture needs. Artwork can be
     * white, or full of lettering of its own, and the words have to stand out from both.
     */
    private fun darkenBehindText(canvas: Canvas, panel: Bitmap, bounds: RectF, textTop: Float, scale: Float) {
        val fadeStart = max(bounds.top, textTop - FADE_LENGTH)
        val solidFrom = max(fadeStart + 1f, textTop - 2f)
        val small = shrunk(panel)
        val soft = smoothed(small)
        val area = RectF(bounds.left, fadeStart, bounds.right, bounds.bottom)

        canvas.saveLayer(area, null)
        canvas.drawBitmap(soft, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
        val mask = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(0f, fadeStart, 0f, solidFrom, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        }
        // Everything in the layer, as its edge can fall inside a row of pixels.
        canvas.drawPaint(mask)
        canvas.restore()

        val veil = veilAlpha(small, from = ((solidFrom - bounds.top) / bounds.height()).coerceIn(0f, 1f))
        val shade = Paint().apply {
            shader = LinearGradient(
                0f, fadeStart, 0f, solidFrom,
                Color.argb(0, 8, 8, 11), Color.argb((veil * 255).roundToInt(), 8, 8, 11),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(area, shade)
    }

    /** A few dozen pixels across, which is enough to blur from and to judge brightness by. */
    private fun shrunk(panel: Bitmap): Bitmap {
        var small = panel
        while (min(small.width, small.height) > SOFT_SHORT_SIDE * 2) {
            small = Bitmap.createScaledBitmap(small, max(1, small.width / 2), max(1, small.height / 2), true)
        }
        return small
    }

    /** Doubling it back up in steps smooths what one large step would leave as blocks. */
    private fun smoothed(small: Bitmap): Bitmap {
        var soft = small
        repeat(3) { soft = Bitmap.createScaledBitmap(soft, soft.width * 2, soft.height * 2, true) }
        return soft
    }

    private fun veilAlpha(small: Bitmap, from: Float): Float {
        val firstRow = (from * small.height).toInt().coerceIn(0, small.height - 1)
        val pixels = IntArray(small.width * (small.height - firstRow))
        small.getPixels(pixels, 0, small.width, 0, firstRow, small.width, small.height - firstRow)
        // The brightest twentieth decides, so one white patch under a word counts.
        val brightest = pixels.sortedBy(::luminance).let { it[it.lastIndex - it.size / 20] }
        return homeWidgetVeil(Color.red(brightest), Color.green(brightest), Color.blue(brightest))
    }

    private fun luminance(color: Int): Float =
        .299f * Color.red(color) + .587f * Color.green(color) + .114f * Color.blue(color)

    // endregion
    // region Words

    private inner class PanelText(
        val left: Float,
        val top: Float,
        val title: StaticLayout,
        val caption: StaticLayout,
        val progress: Float?,
        val barWidth: Float,
        val playAt: PagePoint?,
        val scale: Float,
    ) {
        fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(left, top)
            canvas.scale(1 / scale, 1 / scale)
            title.draw(canvas)
            canvas.translate(0f, title.height + CAPTION_GAP * scale)
            caption.draw(canvas)
            canvas.restore()
            if (progress != null) {
                val y = top + (title.height + caption.height) / scale + CAPTION_GAP + BAR_GAP
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
                canvas.drawRoundRect(RectF(left, y, left + barWidth, y + BAR_HEIGHT), BAR_HEIGHT / 2, BAR_HEIGHT / 2, paint)
                paint.color = Color.WHITE
                val done = max(BAR_HEIGHT, barWidth * progress.coerceIn(0f, 1f))
                canvas.drawRoundRect(RectF(left, y, left + done, y + BAR_HEIGHT), BAR_HEIGHT / 2, BAR_HEIGHT / 2, paint)
            }
            playAt?.let { drawPlayButton(canvas, it) }
        }
    }

    private fun layOutText(
        layout: PagePanel,
        subject: HomeWidgetPanel,
        caption: String,
        isLead: Boolean,
        pageHeight: Float,
        scale: Float,
    ): PanelText {
        val height = layout.bottom - layout.top
        val width = layout.right - layout.left
        val isBig = isLead && width >= 300f && height >= 150f
        val sidePadding = if (isLead || layout.left <= EDGE) 18f else 11f
        // The widget's own rounded corners take more room at its bottom edge than a seam does.
        val bottomPadding = if (layout.bottom >= pageHeight - EDGE) 15f else 10f
        val progress = (subject as? HomeWidgetPanel.Resume)?.item
            ?.takeIf { !it.isNextUp && it.progress > 0f }?.progress

        // Where the lowest line of words can start and end between two slanted sides.
        val (topLeft, topRight, bottomRight, bottomLeft) = layout.corners
        fun leftAt(y: Float) = along(topLeft, bottomLeft, y)
        fun rightAt(y: Float) = along(topRight, bottomRight, y)
        val floor = min(bottomLeft.y, bottomRight.y).let { lowest -> if (width >= 300f) (bottomLeft.y + bottomRight.y) / 2 else lowest }
        val textBottom = floor - bottomPadding
        val guess = textBottom - 48f
        val left = max(leftAt(textBottom), leftAt(guess)) + sidePadding
        val right = min(rightAt(textBottom), rightAt(guess)) - 9f
        val playSpace = if (isBig) PLAY_SIZE + 14f else 0f
        val available = max(40f, right - left - playSpace)

        val titleSize = when {
            isBig -> 25f
            isLead && width >= 150f -> 18f
            width >= 170f -> 16f
            else -> 14f
        }
        val maxLines = if (height >= 92f) 2 else 1
        val titleLayout = fitTitle(subject.title, titleSize, available, maxLines, scale)
        val captionLayout = fitCaption(caption, if (isBig) 13f else 11.5f, available, scale)
        val barSpace = if (progress != null) BAR_GAP + BAR_HEIGHT else 0f
        val blockHeight = (titleLayout.height + captionLayout.height) / scale + CAPTION_GAP + barSpace
        val top = textBottom - blockHeight
        val playX = right - PLAY_SIZE / 2 - 6f
        // The seam under the button can be higher than it is under the words.
        val seam = bottomLeft.y + (bottomRight.y - bottomLeft.y) * ((playX + PLAY_SIZE / 2 - bottomLeft.x) / (bottomRight.x - bottomLeft.x)).coerceIn(0f, 1f)
        val playY = min(top + (blockHeight - barSpace) / 2, seam - bottomPadding - PLAY_SIZE / 2)
        return PanelText(
            left = left,
            top = top,
            title = titleLayout,
            caption = captionLayout,
            progress = progress,
            barWidth = if (isBig) min(available, width * .5f) else available * .82f,
            playAt = if (isBig) PagePoint(playX, playY) else null,
            scale = scale,
        )
    }

    private fun along(from: PagePoint, to: PagePoint, y: Float): Float =
        if (to.y == from.y) from.x else from.x + (to.x - from.x) * ((y - from.y) / (to.y - from.y)).coerceIn(0f, 1f)

    /** Anime titles run long: a smaller size is tried before anything is cut off. */
    private fun fitTitle(title: String, size: Float, width: Float, maxLines: Int, scale: Float): StaticLayout {
        var layout = lines(title, bold, size, Color.WHITE, width, maxLines, scale)
        for (step in listOf(.9f, .8f)) {
            val last = layout.lineCount - 1
            val fits = layout.getEllipsisCount(last) == 0 && !breaksWord(title, layout)
            if (fits) break
            layout = lines(title, bold, size * step, Color.WHITE, width, maxLines, scale)
        }
        return layout
    }

    /** Neither the episode nor its time may be cut off, so in a narrow panel each gets its own line. */
    private fun fitCaption(caption: String, size: Float, width: Float, scale: Float): StaticLayout {
        for (step in listOf(1f, .93f)) {
            val layout = lines(caption, semibold, size * step, CAPTION_COLOR, width, 1, scale)
            if (layout.lineCount == 0 || layout.getEllipsisCount(0) == 0) return layout
        }
        return lines(caption.replace(CAPTION_SEPARATOR, "\n"), semibold, size, CAPTION_COLOR, width, 2, scale)
    }

    private fun breaksWord(text: String, layout: StaticLayout): Boolean =
        (0 until layout.lineCount - 1).any { line ->
            val end = layout.getLineEnd(line)
            end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit() && text[end].code < 0x2E80
        }

    private fun lines(
        text: String,
        typeface: Typeface,
        size: Float,
        color: Int,
        width: Float,
        maxLines: Int,
        scale: Float,
        balanced: Boolean = false,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = size * scale
            this.color = color
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, (width * scale).toInt()))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, .94f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setBreakStrategy(if (balanced) Layout.BREAK_STRATEGY_BALANCED else Layout.BREAK_STRATEGY_SIMPLE)
            .build()
    }

    private fun drawPlayButton(canvas: Canvas, center: PagePoint) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(center.x, center.y, PLAY_SIZE / 2, paint)
        paint.color = Color.rgb(12, 12, 14)
        paint.pathEffect = CornerPathEffect(2.5f)
        canvas.drawPath(
            Path().apply {
                moveTo(center.x - 5.8f, center.y - 8.6f)
                lineTo(center.x + 9f, center.y)
                lineTo(center.x - 5.8f, center.y + 8.6f)
                close()
            },
            paint,
        )
    }

    /** With nothing to list, the page keeps its panels, empty but for the mark, and says why. */
    private fun drawMessage(canvas: Canvas, message: String, widthDp: Float, heightDp: Float, scale: Float) {
        val panels = MangaPage.messageLayout(widthDp, heightDp)
        panels.forEachIndexed { index, layout ->
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                pathEffect = CornerPathEffect(PANEL_CORNER)
                shader = LinearGradient(
                    layout.left, layout.top, layout.right, layout.bottom,
                    BLANK_PANELS[index % BLANK_PANELS.size], Color.rgb(15, 14, 20), Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(outline(layout, widthDp, heightDp), fill)
        }
        val padding = 18f
        val (_, _, bottomRight, bottomLeft) = panels.first().corners
        val textBottom = min(bottomLeft.y, bottomRight.y) - padding + 2f
        val textWidth = bottomRight.x - padding * 1.6f
        val text = lines(message, bold, if (widthDp >= 250f) 17f else 14f, Color.WHITE, textWidth, 3, scale, balanced = true)
        canvas.save()
        canvas.translate(padding, textBottom - text.height / scale)
        canvas.scale(1 / scale, 1 / scale)
        text.draw(canvas)
        canvas.restore()
        val room = textBottom - padding - text.height / scale
        if (room >= 34f) {
            // The launcher icon's drawing, which has a wide empty border around the mark.
            val size = min(150f, room * 2.1f)
            AppCompatResources.getDrawable(context, R.drawable.ic_launcher_anivio_foreground)?.let { mark ->
                val inset = size * .29f
                mark.setBounds(0, 0, 1000, 1000)
                canvas.save()
                canvas.translate(padding - inset, padding - size * .33f)
                canvas.scale(size / 1000f, size / 1000f)
                mark.draw(canvas)
                canvas.restore()
            }
        }
    }

    // endregion

    private fun roundCorners(canvas: Canvas, widthDp: Float, heightDp: Float, scale: Float) {
        val radius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) /
                context.resources.displayMetrics.density
        } else {
            DEFAULT_CORNER
        }
        val outside = Path().apply {
            addRoundRect(RectF(0f, 0f, widthDp, heightDp), radius, radius, Path.Direction.CW)
            fillType = Path.FillType.INVERSE_WINDING
        }
        canvas.drawPath(outside, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
    }

    private fun typeface(file: String): Typeface =
        runCatching {
            Typeface.createFromAsset(context.assets, "composeResources/nuvio.composeapp.generated.resources/font/$file")
        }.getOrDefault(Typeface.DEFAULT_BOLD)

    private companion object {
        val PAGE_COLOR = Color.rgb(6, 6, 8)
        val CAPTION_COLOR = Color.argb(224, 255, 255, 255)
        val BLANK_PANELS = listOf(Color.rgb(38, 32, 54), Color.rgb(48, 28, 32), Color.rgb(28, 38, 44))
        const val CAPTION_SEPARATOR = " · "
        const val PANEL_CORNER = 4f
        const val DEFAULT_CORNER = 24f
        const val EDGE = .5f
        const val OVERSHOOT = 12f
        const val WIDE_PANEL = 1.15f
        const val FADE_LENGTH = 34f
        const val SOFT_SHORT_SIDE = 12
        const val CAPTION_GAP = 2f
        const val BAR_GAP = 7f
        const val BAR_HEIGHT = 3.5f
        const val PLAY_SIZE = 44f
    }
}

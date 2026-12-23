package com.nuvio.app.features.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import co.touchlab.kermit.Logger
import com.nuvio.app.R
import com.nuvio.app.features.settings.AppIconPlatform
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** Draws every placed widget from the stored snapshot, and arranges the next redraw. */
internal object HomeWidgetUpdater {
    const val ACTION_REDRAW = "com.anivio.app.widget.REDRAW"
    private const val ACTION_OPEN = "com.anivio.app.widget.OPEN"
    private const val EXTRA_TAP = "anivio_widget_tap"

    /** Launchers refuse a widget whose pictures add up to more than 1.5 screens; stay well inside. */
    private const val MAX_BITMAP_SCREENS = 1.1f

    private val log = Logger.withTag("HomeWidget")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val requested = AtomicInteger()
    private var drawn = 0
    private val json = Json { ignoreUnknownKeys = true }

    /** Requests that arrive while a page is being drawn, as during a resize, share the next one. */
    fun redraw(context: Context, onFinished: () -> Unit = {}) {
        val appContext = context.applicationContext
        val request = requested.incrementAndGet()
        scope.launch {
            try {
                mutex.withLock {
                    if (request > drawn) {
                        drawn = requested.get()
                        drawAll(appContext)
                    }
                }
            } catch (error: Exception) {
                log.e(error) { "Could not draw the home screen widget" }
            } finally {
                onFinished()
            }
        }
    }

    /**
     * Cleans up after the last widget. Android can report its removal late, when a new widget is
     * already in place, and that one keeps its pictures.
     */
    fun stop(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            mutex.withLock {
                if (placedWidgetIds(appContext).isNotEmpty()) return@withLock
                (appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(redrawIntent(appContext))
                HomeWidgetArtworkWorker.cancel(appContext)
                HomeWidgetArtworkStore(appContext).clear()
            }
        }
    }

    /** The tap an intent carries, or null for one that did not come from the widget. */
    fun tapFrom(intent: Intent): HomeWidgetTap? {
        if (intent.action?.startsWith(ACTION_OPEN) != true) return null
        return intent.getStringExtra(EXTRA_TAP)?.let { payload ->
            runCatching { json.decodeFromString(HomeWidgetTap.serializer(), payload) }.getOrNull()
        }
    }

    private suspend fun drawAll(context: Context) {
        val widgetIds = placedWidgetIds(context)
        if (widgetIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val content = homeWidgetContent(
            snapshot = decodeHomeWidgetSnapshot(HomeWidgetStorage.load(context)),
            nowMs = now,
            dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli(),
            dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        val artwork = HomeWidgetArtworkStore(context)
        val renderer = HomeWidgetRenderer(context, artwork, now, zone)
        val manager = AppWidgetManager.getInstance(context)
        for (widgetId in widgetIds) {
            val views = views(context, renderer, content, widgetSizes(context, manager.getAppWidgetOptions(widgetId)))
            manager.updateAppWidget(widgetId, views)
        }
        artwork.keepOnly(content.artworkUrls())
        if (renderer.missingArtwork.isNotEmpty()) HomeWidgetArtworkWorker.enqueue(context, renderer.missingArtwork)
        scheduleRedraw(context, content.changesAtMs)
    }

    private sealed interface WidgetSizes {
        val all: List<SizeF>

        /** Android 12 and later name every size the launcher will use. */
        data class Exact(override val all: List<SizeF>) : WidgetSizes

        /** Before that, there is one for each way the phone can be held. */
        data class ByOrientation(val portrait: SizeF, val landscape: SizeF) : WidgetSizes {
            override val all get() = listOf(portrait, landscape)
        }
    }

    private fun widgetSizes(context: Context, options: Bundle): WidgetSizes {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            sizes.orEmpty().filter { it.width > 0f && it.height > 0f }.distinct()
                .takeIf { it.isNotEmpty() }
                ?.let { return WidgetSizes.Exact(it) }
        }
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val fallback = SizeF(DEFAULT_WIDTH_DP, DEFAULT_HEIGHT_DP)
        val portrait = if (minWidth > 0 && maxHeight > 0) SizeF(minWidth.toFloat(), maxHeight.toFloat()) else fallback
        val landscape = if (maxWidth > 0 && minHeight > 0) SizeF(maxWidth.toFloat(), minHeight.toFloat()) else portrait
        return WidgetSizes.ByOrientation(portrait, landscape)
    }

    private suspend fun views(
        context: Context,
        renderer: HomeWidgetRenderer,
        content: HomeWidgetContent,
        sizes: WidgetSizes,
    ): RemoteViews {
        val metrics = context.resources.displayMetrics
        val pixels = sizes.all.distinct().sumOf { (it.width * it.height * metrics.density * metrics.density).toDouble() }
        val budget = metrics.widthPixels.toDouble() * metrics.heightPixels * MAX_BITMAP_SCREENS
        val scale = metrics.density * if (pixels > budget) kotlin.math.sqrt(budget / pixels).toFloat() else 1f
        val drawn = sizes.all.distinct().associateWith { size ->
            views(context, renderer.draw(content, size.width, size.height, scale), content.profileId, metrics.density)
        }
        return when (sizes) {
            is WidgetSizes.Exact ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RemoteViews(drawn) else drawn.values.first()
            is WidgetSizes.ByOrientation -> {
                val portrait = drawn.getValue(sizes.portrait)
                if (sizes.landscape == sizes.portrait) portrait else RemoteViews(drawn.getValue(sizes.landscape), portrait)
            }
        }
    }

    private fun views(context: Context, page: HomeWidgetDrawing, profileId: Int, density: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.home_widget)
        views.setImageViewBitmap(R.id.home_widget_page, page.bitmap)
        views.setContentDescription(R.id.home_widget_page, page.description)
        views.setOnClickPendingIntent(R.id.home_widget_page, openIntent(context, tap = null))
        PANEL_IDS.forEachIndexed { index, (slot, hit) ->
            val panel = page.panels.getOrNull(index)
            views.setViewVisibility(slot, if (panel == null) View.GONE else View.VISIBLE)
            if (panel == null) return@forEachIndexed
            views.setViewPadding(
                slot,
                (panel.layout.hitLeft * density).toInt(),
                (panel.layout.hitTop * density).toInt(),
                ((page.widthDp - panel.layout.hitRight) * density).toInt().coerceAtLeast(0),
                ((page.heightDp - panel.layout.hitBottom) * density).toInt().coerceAtLeast(0),
            )
            views.setContentDescription(hit, panel.description)
            val tap = when (val subject = panel.subject) {
                is HomeWidgetPanel.Resume -> subject.item.toTap(profileId)
                is HomeWidgetPanel.Release -> subject.release.toTap(profileId)
            }
            views.setOnClickPendingIntent(hit, openIntent(context, tap))
        }
        return views
    }

    private fun openIntent(context: Context, tap: HomeWidgetTap?): PendingIntent {
        val payload = tap?.let { json.encodeToString(HomeWidgetTap.serializer(), it) }
        val intent = Intent().apply {
            component = AppIconPlatform.currentLauncherComponent(context)
            // Extras do not tell two pending intents apart, the action does.
            action = if (payload == null) ACTION_OPEN else "$ACTION_OPEN:${tap.profileId}:${tap.contentType}:${tap.videoId}"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (payload != null) putExtra(EXTRA_TAP, payload)
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Does not wake the phone: nobody is looking at the widget while the screen is off. */
    private fun scheduleRedraw(context: Context, atMs: Long) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarms.set(AlarmManager.RTC, atMs + 1_000L, redrawIntent(context))
    }

    private fun redrawIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, HomeWidgetProvider::class.java).setAction(ACTION_REDRAW),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private val PANEL_IDS = listOf(
        R.id.home_widget_slot_1 to R.id.home_widget_hit_1,
        R.id.home_widget_slot_2 to R.id.home_widget_hit_2,
        R.id.home_widget_slot_3 to R.id.home_widget_hit_3,
        R.id.home_widget_slot_4 to R.id.home_widget_hit_4,
        R.id.home_widget_slot_5 to R.id.home_widget_hit_5,
    )
    private const val DEFAULT_WIDTH_DP = 330f
    private const val DEFAULT_HEIGHT_DP = 170f
}

private fun HomeWidgetContent.artworkUrls(): Set<String> = buildSet {
    resume.forEach { addAll(listOfNotNull(it.poster, it.backdrop)) }
    today.forEach { addAll(listOfNotNull(it.poster, it.backdrop)) }
    next?.let { addAll(listOfNotNull(it.poster, it.backdrop)) }
}

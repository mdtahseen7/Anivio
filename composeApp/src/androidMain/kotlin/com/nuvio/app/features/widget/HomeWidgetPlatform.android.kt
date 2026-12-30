package com.nuvio.app.features.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

internal actual object HomeWidgetPlatform {
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual val isSupported: Boolean = true

    actual fun isPlaced(): Boolean = appContext?.let(::placedWidgetIds)?.isNotEmpty() == true

    actual fun loadSnapshot(): String? = appContext?.let(HomeWidgetStorage::load)

    actual fun publishSnapshot(payload: String) {
        val context = appContext ?: return
        HomeWidgetStorage.save(context, payload)
        HomeWidgetUpdater.redraw(context)
    }

    /** The widget opens the launcher icon in use, so it has to follow when that changes. */
    fun onAppIconChanged() {
        appContext?.let(HomeWidgetUpdater::redraw)
    }
}

internal fun placedWidgetIds(context: Context): IntArray =
    runCatching {
        AppWidgetManager.getInstance(context)
            ?.getAppWidgetIds(ComponentName(context, HomeWidgetProvider::class.java))
    }.getOrNull() ?: IntArray(0)

/** Readable without starting any of the app, which is how a launcher asks for a redraw. */
internal object HomeWidgetStorage {
    const val PREFERENCES_NAME = "anivio_home_widget"
    private const val SNAPSHOT_KEY = "snapshot"

    fun load(context: Context): String? = preferences(context).getString(SNAPSHOT_KEY, null)

    fun save(context: Context, payload: String) {
        preferences(context).edit().putString(SNAPSHOT_KEY, payload).apply()
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}

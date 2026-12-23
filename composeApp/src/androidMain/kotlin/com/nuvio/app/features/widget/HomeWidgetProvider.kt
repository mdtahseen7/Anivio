package com.nuvio.app.features.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** The "Today and Continue Watching" widget. */
class HomeWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // Air times and the day itself move with the clock, the time zone and the language.
            HomeWidgetUpdater.ACTION_REDRAW,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> redraw(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onEnabled(context: Context) = HomeWidgetPublisher.onWidgetPlaced()

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = redraw(context)

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) = redraw(context)

    override fun onDisabled(context: Context) {
        HomeWidgetUpdater.stop(context)
    }

    private fun redraw(context: Context) {
        val pending = goAsync()
        HomeWidgetUpdater.redraw(context) { pending.finish() }
    }
}

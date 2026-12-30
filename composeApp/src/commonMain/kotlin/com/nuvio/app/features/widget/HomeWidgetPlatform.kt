package com.nuvio.app.features.widget

/** The home screen widget's side of the app: where its snapshot lives and who redraws it. */
internal expect object HomeWidgetPlatform {
    val isSupported: Boolean

    /** Whether the user has put the widget on a home screen. Nothing is downloaded for it otherwise. */
    fun isPlaced(): Boolean

    fun loadSnapshot(): String?

    /** Stores the snapshot and redraws every placed widget. */
    fun publishSnapshot(payload: String)
}

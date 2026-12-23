package com.nuvio.app.features.widget

/** The home screen widget is Android only. */
internal actual object HomeWidgetPlatform {
    actual val isSupported: Boolean = false

    actual fun isPlaced(): Boolean = false

    actual fun loadSnapshot(): String? = null

    actual fun publishSnapshot(payload: String) = Unit
}

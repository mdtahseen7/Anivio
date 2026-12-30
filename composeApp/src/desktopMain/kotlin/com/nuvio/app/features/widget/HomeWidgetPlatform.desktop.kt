package com.nuvio.app.features.widget

/** There is no home screen widget on a computer. The Start menu and taskbar only open the app. */
internal actual object HomeWidgetPlatform {
    actual val isSupported: Boolean = false

    actual fun isPlaced(): Boolean = false

    actual fun loadSnapshot(): String? = null

    actual fun publishSnapshot(payload: String) = Unit
}

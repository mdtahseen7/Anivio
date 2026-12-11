package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import com.nuvio.app.features.player.EnterImmersivePlayerMode

@Composable
internal actual fun MangaReaderScreenMode(keepAwake: Boolean) {
    EnterImmersivePlayerMode(keepScreenAwake = false)
    val view = LocalView.current
    if (keepAwake) {
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
    }
}

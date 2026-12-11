package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import com.nuvio.app.features.player.EnterImmersivePlayerMode

@Composable
internal actual fun MangaReaderScreenMode(keepAwake: Boolean) {
    EnterImmersivePlayerMode(keepScreenAwake = keepAwake)
}

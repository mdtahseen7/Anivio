package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** What sheets and dialogs draw behind themselves. The app sets it to the profile's banner. */
internal val LocalPopupArtwork = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * The blurred artwork behind a sheet or dialog: [artwork] when it is about one title, or else the app's own.
 * It is a little lighter than a page with the same artwork, so that the popup stands out from the page under it.
 */
@Composable
internal fun PopupBackdrop(modifier: Modifier = Modifier, artwork: String? = null) {
    val colors = MaterialTheme.nuvio.colors
    Box(modifier.background(colors.surfaceSheet)) {
        if (artwork.isNullOrBlank()) {
            LocalPopupArtwork.current?.invoke()
        } else {
            val image = rememberArtworkBackdrop(artwork)
            val veil = remember(image) { image?.let(::textVeilFor) ?: 0f }
            ArtworkBackdrop(image = image, veil = { veil })
        }
        Box(Modifier.fillMaxSize().background(colors.textPrimary.copy(alpha = 0.06f)))
    }
}

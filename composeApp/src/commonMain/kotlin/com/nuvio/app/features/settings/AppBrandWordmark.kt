package com.nuvio.app.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getDrawableResourceBytes
import org.jetbrains.compose.resources.rememberResourceEnvironment
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_logo_av_wordmark

/**
 * Shared AV + ANIVIO PNG lockup. Theme tint keeps the transparent artwork readable on both
 * light and dark surfaces; callers with a fixed-color surface can supply their own tint.
 *
 * The caller sets the height and the width follows from the artwork's aspect ratio — the source is
 * cropped to its ink, so the height the caller asks for is the height the logo actually occupies
 * with no invisible padding above or below.
 */
@Composable
internal fun AppBrandWordmark(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MaterialTheme.nuvio.colors.textPrimary,
) {
    val environment = rememberResourceEnvironment()
    val bitmap by produceState(BrandWordmarkCache.bitmap, environment) {
        value = BrandWordmarkCache.lock.withLock {
            BrandWordmarkCache.bitmap ?: withContext(Dispatchers.Default) {
                getDrawableResourceBytes(environment, Res.drawable.app_logo_av_wordmark).decodeToImageBitmap()
            }.also { BrandWordmarkCache.bitmap = it }
        }
    }
    val artwork = bitmap
    if (artwork == null) {
        Spacer(modifier.aspectRatio(2328f / 480f, matchHeightConstraintsFirst = true))
        return
    }
    Image(
        painter = remember(artwork) { BitmapPainter(artwork) },
        colorFilter = ColorFilter.tint(tint),
        contentDescription = contentDescription,
        // Fit rather than FillBounds: a wordmark stretched off its aspect ratio looks broken, and the
        // parent in the settings footer constrains height only.
        contentScale = ContentScale.Fit,
        modifier = modifier.wrapContentWidth(),
    )
}

private object BrandWordmarkCache {
    val lock = Mutex()
    var bitmap by mutableStateOf<ImageBitmap?>(null)
}

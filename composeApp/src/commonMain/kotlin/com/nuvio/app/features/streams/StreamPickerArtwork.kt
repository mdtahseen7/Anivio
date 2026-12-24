package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size

/** [url] loaded only [blocks] pixels wide. Drawn large without smoothing, each pixel is a square. */
@Composable
internal fun rememberTinyArtwork(url: String, blocks: Int): Any {
    val context = LocalPlatformContext.current
    return remember(context, url, blocks) {
        ImageRequest.Builder(context)
            .data(url)
            .size(Size(blocks, Dimension.Undefined))
            .precision(Precision.EXACT)
            // Its own key, so the full picture is never swapped for the tiny one.
            .memoryCacheKey("$url#$blocks")
            .build()
    }
}

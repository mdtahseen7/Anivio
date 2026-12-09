package com.nuvio.app.features.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image

internal actual suspend fun readLocalSeekPreview(uri: String, positionMs: Long): ImageBitmap? = null

internal actual fun decodeSeekPreviewImage(bytes: ByteArray): ImageBitmap? {
    val image = Image.makeFromEncoded(bytes)
    if (image.width <= 0 || image.height <= 0 || image.width.toLong() * image.height > SeekPreviewMaxSpritePixels) {
        image.close()
        return null
    }
    return try {
        Bitmap.makeFromImage(image).asComposeImageBitmap()
    } finally {
        image.close()
    }
}

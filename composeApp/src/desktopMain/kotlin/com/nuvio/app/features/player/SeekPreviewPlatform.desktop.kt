package com.nuvio.app.features.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import java.util.Base64
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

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

private const val SeekPreviewEncodedWidth = 296

internal actual fun encodeSeekPreview(image: SeekPreviewImage): String? = runCatching {
    val tile = image.tile ?: SeekPreviewTile(0, 0, image.bitmap.width, image.bitmap.height)
    val width = tile.width.coerceAtMost(SeekPreviewEncodedWidth)
    val height = (tile.height.toLong() * width / tile.width).toInt().coerceAtLeast(1)
    Surface.makeRasterN32Premul(width, height).use { surface ->
        Image.makeFromBitmap(image.bitmap.asSkiaBitmap()).use { sprite ->
            surface.canvas.drawImageRect(
                sprite,
                Rect.makeXYWH(tile.x.toFloat(), tile.y.toFloat(), tile.width.toFloat(), tile.height.toFloat()),
                Rect.makeWH(width.toFloat(), height.toFloat()),
                SamplingMode.LINEAR,
                null,
                true,
            )
        }
        surface.makeImageSnapshot().use { picture ->
            picture.encodeToData(EncodedImageFormat.JPEG, 82)?.use { "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(it.bytes) }
        }
    }
}.getOrNull()

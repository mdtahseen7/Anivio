@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

internal actual suspend fun readLocalSeekPreview(uri: String, positionMs: Long): ImageBitmap? = withContext(Dispatchers.Default) {
    val url = NSURL.URLWithString(uri)?.takeIf { it.scheme == "file" } ?: return@withContext null
    val asset = AVURLAsset(url, null)
    val generator = AVAssetImageGenerator(asset)
    generator.appliesPreferredTrackTransform = true
    generator.maximumSize = CGSizeMake(SeekPreviewLocalWidth.toDouble(), SeekPreviewLocalWidth.toDouble())
    val frame = generator.copyCGImageAtTime(CMTimeMake(positionMs, 1_000), actualTime = null, error = null)
        ?: return@withContext null
    try {
        val data = UIImageJPEGRepresentation(UIImage.imageWithCGImage(frame), 0.85) ?: return@withContext null
        if (data.length == 0uL) return@withContext null
        val bytes = ByteArray(data.length.toInt())
        bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        decodeSeekPreviewImage(bytes)
    } finally {
        CGImageRelease(frame)
    }
}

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

internal actual fun encodeSeekPreview(image: SeekPreviewImage): String? = null

package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual suspend fun readLocalSeekPreview(uri: String, positionMs: Long): ImageBitmap? = withContext(Dispatchers.IO) {
    val path = Uri.parse(uri).takeIf { it.scheme.equals("file", ignoreCase = true) }?.path ?: return@withContext null
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(path)
        val positionUs = positionMs * 1_000L
        val sourceWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val sourceHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        val frame = if (Build.VERSION.SDK_INT >= 27 && sourceWidth != null && sourceHeight != null && sourceWidth > 0 && sourceHeight > 0) {
            val height = (sourceHeight.toLong() * SeekPreviewLocalWidth / sourceWidth).toInt().coerceIn(1, SeekPreviewLocalWidth * 2)
            retriever.getScaledFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SeekPreviewLocalWidth, height)
        } else {
            retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } ?: return@withContext null
        if (frame.width <= SeekPreviewLocalWidth) return@withContext frame.asImageBitmap()
        val targetHeight = (frame.height.toLong() * SeekPreviewLocalWidth / frame.width).toInt().coerceAtLeast(1)
        val resized = Bitmap.createScaledBitmap(frame, SeekPreviewLocalWidth, targetHeight, true)
        if (resized !== frame) frame.recycle()
        resized.asImageBitmap()
    } finally {
        retriever.release()
    }
}

internal actual fun decodeSeekPreviewImage(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
        bounds.outWidth.toLong() * bounds.outHeight > SeekPreviewMaxSpritePixels
    ) return null
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}

internal actual fun encodeSeekPreview(image: SeekPreviewImage): String? = null

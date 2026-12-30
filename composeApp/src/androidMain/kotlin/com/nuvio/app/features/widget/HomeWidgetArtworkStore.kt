package com.nuvio.app.features.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

/** Pictures the widget has downloaded, already cut down to widget size. */
internal class HomeWidgetArtworkStore(context: Context) {
    private val directory = File(context.filesDir, "home_widget_artwork")

    fun load(url: String): Bitmap? = file(url).takeIf { it.length() > 0L }?.let { BitmapFactory.decodeFile(it.path) }

    fun has(url: String): Boolean = file(url).length() > 0L

    /** A picture that could not be read is not asked for again until tomorrow. */
    fun hasFailedRecently(url: String): Boolean =
        failure(url).let { it.exists() && System.currentTimeMillis() - it.lastModified() in 0L..RETRY_AFTER_MS }

    fun markFailed(url: String) {
        directory.mkdirs()
        failure(url).apply { writeText("") }.setLastModified(System.currentTimeMillis())
    }

    /** Returns false for data that is not a picture. */
    fun save(url: String, data: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SHORT_SIDE_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        val ratio = SHORT_SIDE_PX.toFloat() / minOf(decoded.width, decoded.height)
        val sized = if (ratio >= 1f) {
            decoded
        } else {
            Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).toInt().coerceAtLeast(1), (decoded.height * ratio).toInt().coerceAtLeast(1), true)
        }
        directory.mkdirs()
        val target = file(url)
        // Written aside first, so a redraw never reads half a picture.
        val partial = File(directory, "${target.name}.part")
        partial.outputStream().use { sized.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        failure(url).delete()
        return partial.renameTo(target)
    }

    fun keepOnly(urls: Set<String>) {
        val names = urls.mapTo(mutableSetOf(), ::name)
        directory.listFiles().orEmpty().forEach { if (it.name.substringBefore('.') !in names) it.delete() }
    }

    fun clear() {
        directory.deleteRecursively()
    }

    private fun file(url: String) = File(directory, name(url))

    private fun failure(url: String) = File(directory, "${name(url)}.failed")

    private fun name(url: String): String =
        MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SHORT_SIDE_PX = 640
        const val JPEG_QUALITY = 88
        const val RETRY_AFTER_MS = 24 * 60 * 60_000L
    }
}

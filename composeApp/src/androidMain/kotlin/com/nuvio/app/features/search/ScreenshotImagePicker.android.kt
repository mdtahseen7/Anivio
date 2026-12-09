package com.nuvio.app.features.search

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberScreenshotImagePicker(onImage: (ByteArray?) -> Unit): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val latestCallback = rememberUpdatedState(onImage)
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val image = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                            val longest = maxOf(info.size.width, info.size.height)
                            if (longest > ScreenshotSearchMaxSide) {
                                decoder.setTargetSize(
                                    (info.size.width.toLong() * ScreenshotSearchMaxSide / longest).toInt().coerceAtLeast(1),
                                    (info.size.height.toLong() * ScreenshotSearchMaxSide / longest).toInt().coerceAtLeast(1),
                                )
                            }
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                        options.inJustDecodeBounds = false
                        options.inSampleSize = 1
                        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > ScreenshotSearchMaxSide) {
                            options.inSampleSize *= 2
                        }
                        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                            ?: return@runCatching null
                    }
                    ByteArrayOutputStream().use { output ->
                        if (bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) output.toByteArray() else null
                    }
                }.getOrNull()
            }
            latestCallback.value(image)
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

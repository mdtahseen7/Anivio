package com.nuvio.app.features.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberScreenshotImagePicker(onImage: (ByteArray?) -> Unit): () -> Unit {
    val callback = rememberUpdatedState(onImage)
    val scope = rememberCoroutineScope()
    return {
        val picker = JFileChooser().apply { fileFilter = FileNameExtensionFilter("Images", "png", "jpg", "jpeg", "bmp", "gif") }
        if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            val file = picker.selectedFile
            scope.launch {
                val image = withContext(Dispatchers.IO) {
                    runCatching {
                        val source = ImageIO.read(file) ?: return@runCatching null
                        val scale = (ScreenshotSearchMaxSide.toDouble() / maxOf(source.width, source.height)).coerceAtMost(1.0)
                        val width = (source.width * scale).toInt().coerceAtLeast(1)
                        val height = (source.height * scale).toInt().coerceAtLeast(1)
                        val resized = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                        resized.createGraphics().let { graphics ->
                            try {
                                graphics.drawImage(source, 0, 0, width, height, null)
                            } finally {
                                graphics.dispose()
                            }
                        }
                        ByteArrayOutputStream().use { output ->
                            if (ImageIO.write(resized, "jpeg", output)) output.toByteArray() else null
                        }
                    }.getOrNull()
                }
                callback.value(image)
            }
        }
    }
}

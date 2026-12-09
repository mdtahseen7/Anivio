package com.nuvio.app.features.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Places the preview over the video so showing it never moves the seek bar. */
@Composable
internal fun SeekPreviewAnchor(
    preview: SeekPreviewImage?,
    positionMs: Long,
    durationMs: Long,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        content()
        if (preview != null && durationMs > 0L) {
            Layout(
                modifier = Modifier.matchParentSize(),
                content = { SeekPreviewCard(preview, positionMs) },
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val card = measurables.single().measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxHeight = 112.dp.roundToPx()),
                )
                val fraction = (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
                val x = (width * fraction - card.width / 2.0).roundToInt().coerceIn(0, width - card.width)
                layout(width, height) {
                    card.place(x, -card.height - 4.dp.roundToPx())
                }
            }
        }
    }
}

@Composable
private fun SeekPreviewCard(preview: SeekPreviewImage, positionMs: Long) {
    val shape = RoundedCornerShape(10.dp)
    val tile = preview.tile
    val bitmap = preview.bitmap
    val sourceOffset = IntOffset(tile?.x ?: 0, tile?.y ?: 0)
    val sourceSize = IntSize(tile?.width ?: bitmap.width, tile?.height ?: bitmap.height)
    Box(
        modifier = Modifier.width(148.dp)
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val scale = minOf(size.width / sourceSize.width, size.height / sourceSize.height)
            val width = (sourceSize.width * scale).roundToInt().coerceAtLeast(1)
            val height = (sourceSize.height * scale).roundToInt().coerceAtLeast(1)
            drawImage(
                image = bitmap,
                srcOffset = sourceOffset,
                srcSize = sourceSize,
                dstOffset = IntOffset((size.width.roundToInt() - width) / 2, (size.height.roundToInt() - height) / 2),
                dstSize = IntSize(width, height),
            )
        }
        Text(
            text = formatPlaybackTime(positionMs),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 5.dp)
                .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

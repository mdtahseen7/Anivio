package com.nuvio.app.features.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nuvio.app.core.ui.AnivioMarkAspectRatio
import com.nuvio.app.core.ui.drawAnivioMark
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberAnivioMarkShapes

/**
 * The アニ mark, the same drawing as the launcher icon and the splash.
 *
 * The caller sets the height and the width follows. The mark is cropped to its ink, so that height is
 * what it takes up on screen. [tint] colours the letters; the play wedge is always red.
 */
@Composable
internal fun AppBrandMark(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MaterialTheme.nuvio.colors.textPrimary,
) {
    val shapes = rememberAnivioMarkShapes()
    Canvas(
        modifier
            .aspectRatio(AnivioMarkAspectRatio, matchHeightConstraintsFirst = true)
            .then(
                if (contentDescription == null) Modifier
                else Modifier.semantics { this.contentDescription = contentDescription },
            ),
    ) {
        drawAnivioMark(shapes, tint)
    }
}

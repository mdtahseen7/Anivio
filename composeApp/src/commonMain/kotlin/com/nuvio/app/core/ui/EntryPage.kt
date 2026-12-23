package com.nuvio.app.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/** The way into the app: one picture behind every step, sharp at the top and fading into the page. */
@Composable
internal fun EntryArtwork(
    url: String?,
    /** True on a page with nothing written over the picture itself. */
    open: Boolean,
    modifier: Modifier = Modifier,
) {
    val page = MaterialTheme.nuvio.colors.background
    val dim by animateFloatAsState(if (open) 0f else 0.42f, tween(420), label = "entry_artwork_dim")
    Box(modifier.fillMaxSize().background(page).background(entryGlow)) {
        // Banners are wide and short, so filling the whole page with one would only blur it.
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.6f)) {
            Crossfade(url, animationSpec = tween(420), label = "entry_artwork") { model ->
                if (model != null) {
                    AsyncImage(model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.50f),
                        0.22f to Color.Black.copy(alpha = 0.10f),
                        0.50f to page.copy(alpha = 0.30f),
                        0.82f to page.copy(alpha = 0.88f),
                        1f to page,
                    ),
                ),
            )
        }
    }
}

/** Content fades out above the buttons pinned below it instead of being cut off by a line. */
internal fun Modifier.fadeAboveButtons(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - 28.dp.toPx(), endY = size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** Headings inside these pages, one step below the page's own title. */
internal val entryHeadingStyle: TextStyle
    @Composable get() = MaterialTheme.typography.headlineLarge.copy(fontSize = 22.sp, lineHeight = 28.sp)

/** Shows through until the picture has loaded, and when there is none. */
private val entryGlow = Brush.verticalGradient(0f to Color(0xFF241A3D), 0.6f to Color.Transparent)

/** The アニ mark with its first [parts] of three drawn in, the rest still to come. */
@Composable
internal fun AnivioStepMark(parts: Int, modifier: Modifier = Modifier) {
    val shapes = rememberAnivioMarkShapes()
    val white = MaterialTheme.nuvio.colors.textPrimary
    Box(modifier.aspectRatio(AnivioMarkAspectRatio, matchHeightConstraintsFirst = true)) {
        if (parts < AnivioMarkParts) {
            // One layer, so the parts' overlapping outlines don't show.
            Canvas(Modifier.fillMaxSize().alpha(0.24f)) { drawAnivioMark(shapes, white, wedgeColor = white) }
        }
        repeat(AnivioMarkParts) { index ->
            val shown by animateFloatAsState(if (index < parts) 1f else 0f, tween(420), label = "entry_mark_part")
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = shown }) {
                drawAnivioMark(shapes, white, parts = index..index)
            }
        }
    }
}

@Composable
internal fun EntryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val colors = MaterialTheme.nuvio.colors
    val content = if (filled) colors.background else colors.textPrimary
    Box(
        modifier.fillMaxWidth()
            .alpha(if (enabled || busy) 1f else 0.5f)
            .clip(CircleShape)
            .background(if (filled) colors.textPrimary else openPageFrosted)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            NuvioLoadingIndicator(color = content, size = 22.dp)
        } else {
            Text(
                text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun EntryTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.nuvio.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun EntryField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.textPrimary),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { field ->
            Row(
                Modifier.clip(CircleShape).background(openPageFrosted).heightIn(min = 56.dp)
                    .padding(start = 22.dp, end = if (trailing == null) 22.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = openPageDetailColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                trailing?.invoke()
            }
        },
    )
}

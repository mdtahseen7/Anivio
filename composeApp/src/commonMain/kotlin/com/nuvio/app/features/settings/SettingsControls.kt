package com.nuvio.app.features.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted

/** A few short values to pick from, wrapping onto more lines when they don't fit on one. */
@Composable
internal fun SettingsChoices(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = { content() },
    )
}

@Composable
internal fun SettingsChoice(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Box(
        Modifier
            .alpha(if (enabled) 1f else tokens.opacity.medium)
            .clip(CircleShape)
            .background(if (selected) tokens.colors.textPrimary else openPageFrosted)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.nuvioTypeScale.bodySm,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) tokens.colors.background else tokens.colors.textPrimary,
            maxLines = 1,
        )
    }
}

/** One of a few looks to pick from, each with a small drawing of it. */
@Composable
internal fun SettingsPictureChoice(
    title: String,
    description: String,
    selected: Boolean,
    pictureHeight: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    picture: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier
            // Square at the bottom, where a rounded corner would cut into the text.
            .clip(RoundedCornerShape(topStart = NuvioTokens.Radius.md, topEnd = NuvioTokens.Radius.md))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(pictureHeight)
                .clip(tokens.shapes.compactCard)
                .background(openPageFrosted)
                .then(
                    if (selected) Modifier.border(2.dp, tokens.colors.textPrimary, tokens.shapes.compactCard) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            picture()
        }
        Text(
            text = title,
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = description, style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor)
    }
}

/** A few lines of text on a page, for a summary or for a list with nothing in it. */
@Composable
internal fun SettingsMessage(title: String, message: String, isTablet: Boolean, hint: String? = null) {
    SettingsBlock(isTablet) { SettingsBlockText(title, message, hint) }
}

/** A small action written out as plain text, such as the reset beside a group's name. */
@Composable
internal fun SettingsTextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .clip(MaterialTheme.nuvio.shapes.compactCard)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        style = MaterialTheme.nuvioTypeScale.bodySm,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
}

/** See-through until its row is picked up, then solid so that the rows it passes over don't show through. */
@Composable
internal fun SettingsDraggableSurface(isDragging: Boolean, content: @Composable () -> Unit) {
    val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp)
    Surface(
        color = if (isDragging) MaterialTheme.nuvio.colors.surface else Color.Transparent,
        contentColor = MaterialTheme.nuvio.colors.textPrimary,
        shape = MaterialTheme.nuvio.shapes.compactCard,
        shadowElevation = elevation,
        content = content,
    )
}

/** Softens the ends of a list that scrolls inside the page, where no box shows where it stops. */
internal fun Modifier.fadeScrollEdges(listState: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val fade = 24.dp.toPx()
        if (listState.canScrollBackward) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = fade), blendMode = BlendMode.DstIn)
        }
        if (listState.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade),
                blendMode = BlendMode.DstIn,
            )
        }
    }

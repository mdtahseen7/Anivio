package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cd_selected
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NuvioModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.nuvio.colors.textPrimary,
    shape: Shape = RoundedCornerShape(topStart = NuvioTokens.Space.s28, topEnd = NuvioTokens.Space.s28),
    showDragHandle: Boolean = true,
    fullHeight: Boolean = false,
    /** A picture of the title the sheet is about. Without one the sheet takes the profile's banner. */
    artwork: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (usesNativeNuvioBottomSheet) {
        NuvioNativeModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            containerColor = MaterialTheme.nuvio.colors.surfaceSheet,
            contentColor = contentColor,
            showDragHandle = showDragHandle,
            fullHeight = fullHeight,
            content = content,
        )
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            modifier = modifier,
            containerColor = MaterialTheme.nuvio.colors.surfaceSheet,
            contentColor = contentColor,
            scrimColor = Color.Black.copy(alpha = 0.6f),
            shape = shape,
            // The handle is the one part of the sheet that is drawn under the rest, so it brings the artwork.
            dragHandle = { SheetBackdropAndHandle(showDragHandle, artwork) },
            content = { CompositionLocalProvider(LocalOnBackdrop provides true) { content() } },
        )
    }
}

/** Takes up only the handle's own space. The artwork reaches over the whole sheet, which cuts it to its shape. */
@Composable
private fun SheetBackdropAndHandle(showHandle: Boolean, artwork: String?) {
    val screenHeight = LocalWindowInfo.current.containerSize.height
    Layout(
        content = {
            PopupBackdrop(artwork = artwork)
            if (showHandle) NuvioBottomSheetDragHandle()
        },
    ) { measurables, constraints ->
        val backdrop = measurables[0].measure(Constraints.fixed(constraints.maxWidth, screenHeight.coerceAtLeast(1)))
        val handle = measurables.getOrNull(1)?.measure(Constraints())
        val width = handle?.width ?: 0
        layout(width, handle?.height ?: 0) {
            backdrop.place(-(constraints.maxWidth - width) / 2, 0)
            handle?.place(0, 0)
        }
    }
}

internal val SheetPadding = 20.dp

@Composable
internal fun SheetTitle(title: String, detail: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(start = SheetPadding, end = SheetPadding, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
    }
}

/** The mark on the chosen row of a sheet. */
@Composable
internal fun SheetCheck() {
    Icon(Icons.Rounded.Check, stringResource(Res.string.cd_selected), tint = MaterialTheme.nuvio.colors.textPrimary)
}

@Composable
fun NuvioBottomSheetActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = SheetPadding, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s20),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.colors.textPrimary,
                modifier = Modifier.size(NuvioTokens.Icon.md),
            )
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailingContent?.invoke(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
suspend fun dismissNuvioBottomSheet(
    sheetState: SheetState,
    onDismiss: () -> Unit,
) {
    if (usesNativeNuvioBottomSheet) {
        dismissNativeNuvioBottomSheet()
    } else if (sheetState.isVisible) {
        sheetState.hide()
    }
    onDismiss()
}

@Composable
private fun NuvioBottomSheetDragHandle() {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .padding(top = NuvioTokens.Space.s10, bottom = NuvioTokens.Space.s6)
            .size(width = NuvioTokens.Space.s56 - NuvioTokens.Space.s2, height = NuvioTokens.Space.s5)
            .clip(tokens.shapes.chip)
            .background(tokens.colors.textPrimary.copy(alpha = 0.4f)),
    )
}

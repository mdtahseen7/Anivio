package com.nuvio.app.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.SheetPadding
import com.nuvio.app.core.ui.SheetTitle
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_ok
import nuvio.composeapp.generated.resources.settings_appearance_app_icon_android_confirmation_message
import nuvio.composeapp.generated.resources.settings_appearance_app_icon_android_confirmation_title
import nuvio.composeapp.generated.resources.settings_appearance_app_icon_change_failed
import nuvio.composeapp.generated.resources.settings_appearance_app_icon_sheet_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AppIconPicker(
    isTablet: Boolean,
    state: AppIconSettingsState,
    onSelected: (AppIconOption) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmationIcon by remember { mutableStateOf<AppIconOption?>(null) }
    val requestSelection: (AppIconOption) -> Unit = { icon ->
        if (icon != state.selected) {
            if (AppIconPlatform.requiresCloseConfirmation) {
                confirmationIcon = icon
            } else {
                onSelected(icon)
            }
        }
    }

    if (isTablet) {
        AppIconPickerDialog(
            state = state,
            onSelected = requestSelection,
            onDismiss = onDismiss,
        )
    } else {
        AppIconPickerBottomSheet(
            state = state,
            onSelected = requestSelection,
            onDismiss = onDismiss,
        )
    }

    confirmationIcon?.let { icon ->
        NuvioStatusModal(
            title = stringResource(Res.string.settings_appearance_app_icon_android_confirmation_title),
            message = stringResource(
                Res.string.settings_appearance_app_icon_android_confirmation_message,
                stringResource(icon.labelResource),
            ),
            isVisible = true,
            confirmText = stringResource(Res.string.action_ok),
            dismissText = stringResource(Res.string.action_cancel),
            onConfirm = {
                confirmationIcon = null
                onSelected(icon)
            },
            onDismiss = { confirmationIcon = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppIconPickerBottomSheet(
    state: AppIconSettingsState,
    onSelected: (AppIconOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    fun dismiss() {
        scope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = ::dismiss,
        sheetState = sheetState,
    ) {
        SheetTitle(stringResource(Res.string.settings_appearance_app_icon_sheet_title))
        AppIconChoices(state = state, columns = 2, onSelected = onSelected, modifier = Modifier.padding(horizontal = SheetPadding))
    }
}

@Composable
private fun AppIconPickerDialog(
    state: AppIconSettingsState,
    onSelected: (AppIconOption) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.settings_appearance_app_icon_sheet_title)) {
        AppIconChoices(state = state, columns = 3, onSelected = onSelected, modifier = Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun AppIconChoices(
    state: AppIconSettingsState,
    columns: Int,
    onSelected: (AppIconOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (state.changeFailed) {
            Text(
                text = stringResource(Res.string.settings_appearance_app_icon_change_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.nuvio.colors.danger,
            )
        }
        AppIconOption.entries.chunked(columns).forEach { rowIcons ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowIcons.forEach { icon ->
                    AppIconChoice(
                        icon = icon,
                        selected = state.selected == icon,
                        pending = state.pending == icon,
                        enabled = state.pending == null,
                        onClick = { onSelected(icon) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - rowIcons.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AppIconChoice(
    icon: AppIconOption,
    selected: Boolean,
    pending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    Column(
        modifier
            .clip(MaterialTheme.nuvio.shapes.compactCard)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            // The ring stands clear of the icon, so it never reads as part of the icon's own drawing.
            Box(
                Modifier
                    .border(2.dp, if (selected) colors.textPrimary else Color.Transparent, RoundedCornerShape(24.dp))
                    .padding(6.dp),
            ) {
                AppIconThumbnail(icon = icon, modifier = Modifier.size(84.dp).alpha(if (pending) 0.4f else 1f))
            }
            if (pending) CircularProgressIndicator(Modifier.size(28.dp), color = colors.textPrimary, strokeWidth = 3.dp)
        }
        Text(
            text = stringResource(icon.labelResource),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) colors.textPrimary else openPageDetailColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
internal fun AppIconThumbnail(
    icon: AppIconOption,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    cornerRadius: Dp = 18.dp,
) {
    val tokens = MaterialTheme.nuvio
    Image(
        painter = painterResource(icon.previewResource),
        contentDescription = contentDescription,
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(cornerRadius))
            .border(
                width = tokens.borders.hairline,
                color = tokens.colors.borderSubtle,
                shape = RoundedCornerShape(cornerRadius),
            ),
        contentScale = ContentScale.Fit,
    )
}

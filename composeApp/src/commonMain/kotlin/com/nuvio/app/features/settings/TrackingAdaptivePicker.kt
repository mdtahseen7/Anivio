package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.SheetPadding
import com.nuvio.app.core.ui.SheetTitle
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import org.jetbrains.compose.resources.stringResource

internal data class TrackingPickerOption<T>(
    val value: T,
    val title: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val unavailableReason: String? = null,
)

@Composable
internal fun <T> TrackingAdaptivePicker(
    isTablet: Boolean,
    title: String,
    subtitle: String,
    selectedValue: T,
    options: List<TrackingPickerOption<T>>,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    if (isTablet) {
        TrackingPickerDialog(
            title = title,
            subtitle = subtitle,
            selectedValue = selectedValue,
            options = options,
            onSelected = onSelected,
            onDismiss = onDismiss,
        )
    } else {
        TrackingPickerBottomSheet(
            title = title,
            subtitle = subtitle,
            selectedValue = selectedValue,
            options = options,
            onSelected = onSelected,
            onDismiss = onDismiss,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> TrackingPickerBottomSheet(
    title: String,
    subtitle: String,
    selectedValue: T,
    options: List<TrackingPickerOption<T>>,
    onSelected: (T) -> Unit,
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
        SheetTitle(title, subtitle)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = SheetPadding)) {
            TrackingPickerOptions(selectedValue, options) { value ->
                onSelected(value)
                dismiss()
            }
        }
    }
}

@Composable
private fun <T> TrackingPickerDialog(
    title: String,
    subtitle: String,
    selectedValue: T,
    options: List<TrackingPickerOption<T>>,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(onDismissRequest = onDismiss, title = title, message = subtitle) {
        DialogOptions {
            TrackingPickerOptions(selectedValue, options) { value ->
                onSelected(value)
                onDismiss()
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_close), onClick = onDismiss) }
    }
}

@Composable
private fun <T> TrackingPickerOptions(selectedValue: T, options: List<TrackingPickerOption<T>>, onSelected: (T) -> Unit) {
    options.forEach { option ->
        DialogOption(
            text = option.title,
            selected = option.value == selectedValue,
            onClick = { onSelected(option.value) },
            description = listOfNotNull(option.description, option.unavailableReason)
                .filter(String::isNotBlank).joinToString("\n").ifBlank { null },
            enabled = option.enabled,
        )
    }
}

package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioCircularGlassButton
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.content.ContentMode
import com.nuvio.app.features.home.ContentModeTitle
import com.nuvio.app.features.home.ContentModeToggle
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The settings row that opens the choice of what sits above Home. */
@Composable
internal fun HomeTopBarSettingsRow(isTablet: Boolean) {
    val style by ThemeSettingsRepository.homeTopBarStyle.collectAsStateWithLifecycle()
    var showSheet by remember { mutableStateOf(false) }
    SettingsNavigationRow(
        title = stringResource(Res.string.home_top_bar_setting),
        description = stringResource(style.labelRes),
        isTablet = isTablet,
        onClick = { showSheet = true },
    )
    if (showSheet) {
        HomeTopBarSettingsSheet(
            selectedStyle = style,
            onStyleSelected = ThemeSettingsRepository::setHomeTopBarStyle,
            onDismiss = { showSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBarSettingsSheet(
    selectedStyle: HomeTopBarStyle,
    onStyleSelected: (HomeTopBarStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = {
        scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) }
    }
    NuvioModalBottomSheet(onDismissRequest = dismiss, sheetState = sheetState) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Text(
                    text = stringResource(Res.string.home_top_bar_setting),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
                HomeTopBarPreview(selectedStyle)
            }
            item {
                Column(Modifier.selectableGroup()) {
                    HomeTopBarStyle.entries.forEach { style ->
                        NuvioBottomSheetActionRow(
                            title = stringResource(style.labelRes),
                            onClick = { onStyleSelected(style) },
                            modifier = Modifier.semantics {
                                role = Role.RadioButton
                                selected = style == selectedStyle
                            },
                            trailingContent = {
                                if (style == selectedStyle) {
                                    Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                        )
                    }
                }
            }
            item {
                NuvioPrimaryButton(
                    text = stringResource(Res.string.action_done),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    onClick = dismiss,
                )
            }
        }
    }
}

/** The real bar on a stand-in for Home's artwork. Its switch works, but only here. */
@Composable
private fun HomeTopBarPreview(style: HomeTopBarStyle) {
    val tokens = MaterialTheme.nuvio
    var mode by remember { mutableStateOf(ContentMode.Anime) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.fillMaxWidth().height(156.dp).clip(tokens.shapes.card)
                .background(tokens.colors.surfaceCard)
                .background(
                    Brush.linearGradient(
                        listOf(tokens.colors.accent.copy(alpha = 0.7f), tokens.colors.accent.copy(alpha = 0.2f), tokens.colors.surfacePopover),
                    ),
                ),
        ) {
            when (style) {
                HomeTopBarStyle.BUTTONS -> {
                    val corner = Modifier.padding(16.dp)
                    NuvioCircularGlassButton({}, corner.align(Alignment.TopStart), size = 48.dp) {
                        Icon(Icons.Rounded.Notifications, null, Modifier.size(24.dp), tint = Color.White)
                    }
                    ContentModeToggle(mode, { mode = it }, Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
                    NuvioCircularGlassButton({}, corner.align(Alignment.TopEnd), size = 48.dp) {
                        Icon(painterResource(Res.drawable.sidebar_search), null, Modifier.size(24.dp), tint = Color.White)
                    }
                }
                HomeTopBarStyle.TITLE ->
                    ContentModeTitle(mode, { mode = it }, visible = true, modifier = Modifier.padding(top = 16.dp))
            }
        }
        Text(
            text = stringResource(
                when (style) {
                    HomeTopBarStyle.BUTTONS -> Res.string.home_top_bar_preview_buttons
                    HomeTopBarStyle.TITLE -> Res.string.home_top_bar_preview_title
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

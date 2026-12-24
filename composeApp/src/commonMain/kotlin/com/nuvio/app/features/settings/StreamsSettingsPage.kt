package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.streams.STREAM_BADGE_IMPORT_LIMIT
import com.nuvio.app.features.streams.StreamBadgeChip
import com.nuvio.app.features.streams.StreamBadgeChipSize
import com.nuvio.app.features.streams.StreamBadgeFilter
import com.nuvio.app.features.streams.StreamBadgeImport
import com.nuvio.app.features.streams.StreamBadgeImportResult
import com.nuvio.app.features.streams.StreamBadgePlacement
import com.nuvio.app.features.streams.StreamBadgeRules
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_import
import nuvio.composeapp.generated.resources.settings_fusion_badge_group_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_other_group_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_action
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_count
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_empty
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_active
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_inactive
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_label
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_status_summary
import nuvio.composeapp.generated.resources.settings_fusion_badge_urls_imported
import nuvio.composeapp.generated.resources.settings_fusion_badges_empty
import nuvio.composeapp.generated.resources.settings_fusion_badges_summary
import nuvio.composeapp.generated.resources.settings_stream_badge_position_bottom
import nuvio.composeapp.generated.resources.settings_stream_badge_position_dialog_description
import nuvio.composeapp.generated.resources.settings_stream_badge_position_dialog_title
import nuvio.composeapp.generated.resources.settings_stream_badge_position_title
import nuvio.composeapp.generated.resources.settings_stream_badge_position_top
import nuvio.composeapp.generated.resources.settings_stream_badge_urls_description
import nuvio.composeapp.generated.resources.settings_stream_badge_urls_title
import nuvio.composeapp.generated.resources.settings_stream_badges_section
import nuvio.composeapp.generated.resources.settings_stream_size_badges_description
import nuvio.composeapp.generated.resources.settings_stream_size_badges_title
import nuvio.composeapp.generated.resources.settings_stream_addon_logo_title
import nuvio.composeapp.generated.resources.settings_stream_addon_logo_description
import nuvio.composeapp.generated.resources.settings_stream_display_section
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.streamsSettingsContent(isTablet: Boolean) {
    item {
        val currentSettings by remember {
            StreamBadgeSettingsRepository.ensureLoaded()
            StreamBadgeSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val currentRules = currentSettings.rules
        var showBadgeImportDialog by rememberSaveable { mutableStateOf(false) }
        var showBadgePositionDialog by rememberSaveable { mutableStateOf(false) }
        val badgePlacementLabel = streamBadgePlacementLabel(currentSettings.badgePlacement)

        SettingsSection(
            title = stringResource(Res.string.settings_stream_badges_section),
            isTablet = isTablet,
        ) {
            SettingsGroup {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_stream_size_badges_title),
                    description = stringResource(Res.string.settings_stream_size_badges_description),
                    checked = currentSettings.showFileSizeBadges,
                    isTablet = isTablet,
                    onCheckedChange = StreamBadgeSettingsRepository::setShowFileSizeBadges,
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_stream_badge_position_title),
                    description = badgePlacementLabel,
                    isTablet = isTablet,
                    onClick = { showBadgePositionDialog = true },
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_stream_badge_urls_title),
                    description = badgeRulesPreview(currentRules),
                    isTablet = isTablet,
                    onClick = { showBadgeImportDialog = true },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        SettingsSection(
            title = stringResource(Res.string.settings_stream_display_section),
            isTablet = isTablet,
        ) {
            SettingsGroup {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_stream_addon_logo_title),
                    description = stringResource(Res.string.settings_stream_addon_logo_description),
                    checked = currentSettings.showAddonLogo,
                    isTablet = isTablet,
                    onCheckedChange = StreamBadgeSettingsRepository::setShowAddonLogo,
                )
            }
        }

        if (showBadgeImportDialog) {
            BadgeUrlManagerDialog(
                currentRules = currentRules,
                onDismiss = { showBadgeImportDialog = false },
            )
        }

        if (showBadgePositionDialog) {
            StreamBadgePositionDialog(
                selectedPlacement = currentSettings.badgePlacement,
                onPlacementSelected = { placement ->
                    StreamBadgeSettingsRepository.setBadgePlacement(placement)
                    showBadgePositionDialog = false
                },
                onDismiss = { showBadgePositionDialog = false },
            )
        }
    }
}

@Composable
private fun streamBadgePlacementLabel(placement: StreamBadgePlacement): String =
    when (placement) {
        StreamBadgePlacement.TOP -> stringResource(Res.string.settings_stream_badge_position_top)
        StreamBadgePlacement.BOTTOM -> stringResource(Res.string.settings_stream_badge_position_bottom)
    }

@Composable
private fun badgeRulesPreview(rules: StreamBadgeRules): String {
    val normalizedRules = rules.normalized()
    return if (normalizedRules.hasImport) {
        stringResource(
            Res.string.settings_fusion_badges_summary,
            normalizedRules.imports.size,
            STREAM_BADGE_IMPORT_LIMIT,
            normalizedRules.enabledFilterCount,
        )
    } else {
        stringResource(Res.string.settings_fusion_badges_empty)
    }
}

@Composable
private fun StreamBadgePositionDialog(
    selectedPlacement: StreamBadgePlacement,
    onPlacementSelected: (StreamBadgePlacement) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_stream_badge_position_dialog_title),
        message = stringResource(Res.string.settings_stream_badge_position_dialog_description),
    ) {
        DialogOptions {
            StreamBadgePlacement.entries.forEach { placement ->
                DialogOption(
                    text = streamBadgePlacementLabel(placement),
                    selected = placement == selectedPlacement,
                    onClick = { onPlacementSelected(placement) },
                )
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
        }
    }
}

@Composable
private fun BadgeUrlManagerDialog(
    currentRules: StreamBadgeRules,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    val imports = currentRules.normalized().imports
    var draftUrl by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isImporting by rememberSaveable { mutableStateOf(false) }
    var previewImport by remember { mutableStateOf<StreamBadgeImport?>(null) }

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_stream_badge_urls_title),
        message = stringResource(Res.string.settings_stream_badge_urls_description, STREAM_BADGE_IMPORT_LIMIT),
    ) {
        OutlinedTextField(
            value = draftUrl,
            onValueChange = {
                draftUrl = it
                errorMessage = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.settings_fusion_badge_url_label)) },
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            enabled = !isImporting,
            colors = settingsTextFieldColors(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    Res.string.settings_fusion_badge_urls_imported,
                    imports.size,
                    STREAM_BADGE_IMPORT_LIMIT,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = openPageDetailColor,
                modifier = Modifier.weight(1f),
            )
            DialogButton(
                text = stringResource(Res.string.action_import),
                onClick = {
                    scope.launch {
                        isImporting = true
                        errorMessage = null
                        when (val result = StreamBadgeSettingsRepository.importStreamBadgeRulesFromUrl(draftUrl)) {
                            is StreamBadgeImportResult.Success -> {
                                draftUrl = ""
                                isImporting = false
                            }
                            is StreamBadgeImportResult.Error -> {
                                errorMessage = result.message
                                isImporting = false
                            }
                        }
                    }
                },
                style = DialogButtonStyle.Primary,
                enabled = draftUrl.isNotBlank(),
                loading = isImporting,
            )
        }
        errorMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }

        if (imports.isEmpty()) {
            Text(
                text = stringResource(Res.string.settings_fusion_badges_empty),
                style = MaterialTheme.typography.bodySmall,
                color = openPageDetailColor,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
            ) {
                items(
                    items = imports,
                    key = { import -> import.sourceUrl },
                ) { import ->
                    BadgeUrlRow(
                        import = import,
                        showActiveChoice = imports.size > 1,
                        enabled = !isImporting,
                        onActivate = {
                            StreamBadgeSettingsRepository.setActiveStreamBadgeRulesSource(import.sourceUrl)
                        },
                        onPreview = { previewImport = import },
                        onDelete = {
                            StreamBadgeSettingsRepository.deleteStreamBadgeRulesSource(import.sourceUrl)
                            if (previewImport?.sourceUrl.equals(import.sourceUrl, ignoreCase = true)) {
                                previewImport = null
                            }
                        },
                    )
                }
            }
        }
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                enabled = !isImporting,
            )
        }
    }

    previewImport?.let { import ->
        BadgePreviewDialog(
            import = import,
            onDismiss = { previewImport = null },
        )
    }
}

@Composable
private fun BadgeUrlRow(
    import: StreamBadgeImport,
    showActiveChoice: Boolean,
    enabled: Boolean,
    onActivate: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.compactCard)
                .then(
                    if (showActiveChoice) {
                        Modifier.selectable(
                            selected = import.isActive,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = onActivate,
                        )
                    } else {
                        Modifier
                    },
                )
                .heightIn(min = NuvioTokens.Space.s48),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s16),
        ) {
            Text(
                text = import.sourceUrl,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showActiveChoice && import.isActive) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(tokens.icons.md),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
        ) {
            val status = if (import.isActive) {
                stringResource(Res.string.settings_fusion_badge_url_active)
            } else {
                stringResource(Res.string.settings_fusion_badge_url_inactive)
            }
            Text(
                text = stringResource(
                    Res.string.settings_fusion_badge_url_status_summary,
                    status,
                    import.enabledFilterCount,
                    import.groups.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = openPageDetailColor,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = enabled,
                onClick = onPreview,
                colors = ButtonDefaults.textButtonColors(contentColor = tokens.colors.textPrimary),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(tokens.icons.sm),
                )
                Spacer(modifier = Modifier.width(NuvioTokens.Space.s4))
                Text(text = stringResource(Res.string.settings_fusion_badge_preview_action), maxLines = 1)
            }
            IconButton(
                enabled = enabled,
                onClick = onDelete,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(Res.string.action_delete),
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BadgePreviewDialog(
    import: StreamBadgeImport,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sections = badgePreviewSections(import)
    val badgeCount = sections.sumOf { it.filters.size }

    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.settings_fusion_badge_preview_title)) {
        Text(
            text = import.sourceUrl,
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(Res.string.settings_fusion_badge_preview_count, badgeCount),
            style = MaterialTheme.typography.bodySmall,
            color = openPageDetailColor,
        )
        if (sections.isEmpty()) {
            Text(
                text = stringResource(Res.string.settings_fusion_badge_preview_empty),
                style = MaterialTheme.typography.bodySmall,
                color = openPageDetailColor,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.railGap),
            ) {
                items(
                    items = sections,
                    key = { section -> section.id },
                ) { section ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                    ) {
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s5),
                            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s5),
                        ) {
                            section.filters.forEach { filter ->
                                StreamBadgeChip(
                                    imageURL = filter.imageURL,
                                    name = filter.name,
                                    tagColor = filter.tagColor,
                                    tagStyle = filter.tagStyle,
                                    borderColor = filter.borderColor,
                                    size = StreamBadgeChipSize.PREVIEW,
                                )
                            }
                        }
                    }
                }
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_close), onClick = onDismiss)
        }
    }
}

private data class BadgePreviewSection(
    val id: String,
    val title: String,
    val filters: List<StreamBadgeFilter>,
)

@Composable
private fun badgePreviewSections(import: StreamBadgeImport): List<BadgePreviewSection> {
    val filters = import.filters.filter { it.imageURL.isNotBlank() }
    if (filters.isEmpty()) return emptyList()

    val filtersByGroupId = filters.groupBy { it.groupId }
    val usedGroupIds = mutableSetOf<String>()
    val sections = mutableListOf<BadgePreviewSection>()
    import.groups.forEachIndexed { index, group ->
        val groupFilters = filtersByGroupId[group.id].orEmpty()
        if (groupFilters.isNotEmpty()) {
            usedGroupIds += group.id
            val fallbackTitle = stringResource(Res.string.settings_fusion_badge_group_title, index + 1)
            sections += BadgePreviewSection(
                id = group.id.ifBlank { "group-$index" },
                title = group.name.ifBlank { fallbackTitle },
                filters = groupFilters,
            )
        }
    }

    val ungroupedFilters = filters.filter { it.groupId !in usedGroupIds }
    if (ungroupedFilters.isNotEmpty()) {
        sections += BadgePreviewSection(
            id = "other",
            title = stringResource(Res.string.settings_fusion_badge_other_group_title),
            filters = ungroupedFilters,
        )
    }
    return sections
}

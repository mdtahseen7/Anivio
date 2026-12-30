package com.nuvio.app.features.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The part of the settings about the folder that other apps can read. Null where there is no such folder. */
internal class PublicFolderSettings(
    val enabled: Boolean,
    val onEnabledChange: (Boolean) -> Unit,
    /** Finished downloads that are still in the app's own storage. */
    val waitingCount: Int,
    val moves: PublicMovesUiState,
    val onMove: () -> Unit,
) {
    val offersMove: Boolean get() = enabled && waitingCount > 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadSettingsSheet(
    serverNames: List<String>,
    currentServerName: String?,
    onSelectServer: (String?) -> Unit,
    removeWatchedEpisodes: Boolean,
    onRemoveWatchedEpisodesChange: (Boolean) -> Unit,
    publicFolder: PublicFolderSettings?,
    onDismiss: () -> Unit,
) {
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        DownloadSettingsContent(
            serverNames, currentServerName, onSelectServer, removeWatchedEpisodes, onRemoveWatchedEpisodesChange, publicFolder,
        )
    }
}

@Composable
internal fun DownloadSettingsContent(
    serverNames: List<String>,
    currentServerName: String?,
    onSelectServer: (String?) -> Unit,
    removeWatchedEpisodes: Boolean,
    onRemoveWatchedEpisodesChange: (Boolean) -> Unit,
    publicFolder: PublicFolderSettings?,
) {
    val colors = MaterialTheme.nuvio.colors
    var serversOpen by remember { mutableStateOf(false) }
    val automatic = stringResource(Res.string.download_default_server_none)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 20.dp)) {
        Text(
            stringResource(Res.string.downloads_settings), Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.textPrimary,
        )
        SettingRow(
            icon = Icons.Rounded.Dns,
            title = stringResource(Res.string.download_default_server),
            description = currentServerName?.takeIf(String::isNotBlank) ?: automatic,
            modifier = Modifier.clickable { serversOpen = !serversOpen },
        ) {
            Icon(if (serversOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = colors.textSecondary)
        }
        AnimatedVisibility(serversOpen) {
            Column {
                (listOf<String?>(null) + serverNames).forEach { name ->
                    val selected = if (name == null) currentServerName.isNullOrBlank() else name == currentServerName
                    ServerChoice(name ?: automatic, selected) {
                        onSelectServer(name)
                        serversOpen = false
                    }
                }
            }
        }
        SwitchRow(
            icon = Icons.Rounded.AutoDelete,
            title = stringResource(Res.string.downloads_remove_watched_episodes),
            description = stringResource(Res.string.downloads_remove_watched_short),
            checked = removeWatchedEpisodes,
            onCheckedChange = onRemoveWatchedEpisodesChange,
        )
        if (publicFolder != null) {
            SwitchRow(
                icon = Icons.Rounded.FolderOpen,
                title = stringResource(Res.string.downloads_public_folder),
                description = stringResource(Res.string.downloads_public_folder_short),
                checked = publicFolder.enabled,
                onCheckedChange = publicFolder.onEnabledChange,
            )
            if (publicFolder.offersMove) MoveRow(publicFolder)
        }
    }
}

/** Offers to move the downloads that are still in the app's own storage, and shows how that goes. */
@Composable
private fun MoveRow(folder: PublicFolderSettings) {
    val colors = MaterialTheme.nuvio.colors
    val moves = folder.moves
    val moving = moves.movingCount > 0
    SettingRow(
        icon = Icons.AutoMirrored.Rounded.DriveFileMove,
        title = if (moving) {
            stringResource(Res.string.downloads_public_folder_moving, moves.movingCount)
        } else {
            pluralStringResource(Res.plurals.downloads_public_folder_move, folder.waitingCount, folder.waitingCount)
        },
        description = when {
            moving -> stringResource(Res.string.downloads_public_folder_moving_description)
            moves.problem == PublicMoveProblem.StorageFull -> stringResource(Res.string.downloads_public_folder_storage_full)
            moves.problem == PublicMoveProblem.Failed -> stringResource(Res.string.downloads_public_folder_failed)
            else -> stringResource(Res.string.downloads_public_folder_move_short)
        },
        isError = !moving && moves.problem != null,
        modifier = Modifier.clickable(enabled = !moving, onClick = folder.onMove),
    ) {
        if (moving) CircularProgressIndicator(Modifier.size(22.dp), color = colors.textPrimary, strokeWidth = 2.dp)
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    SettingRow(
        icon = icon,
        title = title,
        description = description,
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textMuted,
                uncheckedTrackColor = colors.borderDefault,
            ),
        )
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    trailing: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = colors.textSecondary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Text(
                description, style = MaterialTheme.nuvioTypeScale.bodySm,
                color = if (isError) MaterialTheme.colorScheme.error else colors.textSecondary,
            )
        }
        trailing()
    }
}

@Composable
private fun ServerChoice(name: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(start = 62.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.textPrimary else colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = colors.textPrimary)
    }
}

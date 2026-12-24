package com.nuvio.app.features.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.settings.SettingsIcons
import com.nuvio.app.features.settings.SettingsRowSpace
import com.nuvio.app.features.settings.settingsRowPadding
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugins_badge_providers
import nuvio.composeapp.generated.resources.plugins_cd_delete_repo
import nuvio.composeapp.generated.resources.plugins_cd_refresh_repo
import nuvio.composeapp.generated.resources.plugins_repo_version
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OfficialRepositoryBadge() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = MaterialTheme.nuvio.colors.textPrimary)
        Text(
            "Official",
            style = MaterialTheme.nuvioTypeScale.bodySm,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
    }
}

/** A row's name and the grey line under it. */
@Composable
internal fun RowText(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    titleMaxLines: Int = 2,
    detailMaxLines: Int = Int.MAX_VALUE,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
            maxLines = detailMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun RepositoryRow(
    title: String,
    details: String,
    official: Boolean,
    errorMessage: String?,
    actions: @Composable RowScope.() -> Unit,
) {
    val sidePadding = settingsRowPadding(isTablet = false)
    Column(Modifier.fillMaxWidth().padding(vertical = SettingsRowSpace)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = sidePadding, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RowText(title = title, detail = details)
                if (official) OfficialRepositoryBadge()
            }
            actions()
        }
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                modifier = Modifier.padding(start = sidePadding, end = sidePadding, top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun RepositoryActions(onRefresh: () -> Unit, onRemove: () -> Unit, refreshing: Boolean = false) {
    if (refreshing) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            NuvioLoadingIndicator(size = 18.dp)
        }
    } else {
        NuvioIconActionButton(
            icon = SettingsIcons.Update,
            contentDescription = stringResource(Res.string.plugins_cd_refresh_repo),
            onClick = onRefresh,
        )
    }
    NuvioIconActionButton(
        icon = SettingsIcons.Trash,
        contentDescription = stringResource(Res.string.plugins_cd_delete_repo),
        tint = MaterialTheme.colorScheme.error,
        onClick = onRemove,
    )
}

@Composable
internal fun OfficialRepositoryCard(
    repository: OfficialPluginRepository,
    actionLabel: String,
    onAction: (() -> Unit)?,
    busy: Boolean = false,
    enabled: Boolean = true,
    installed: PluginRepositoryItem? = null,
    onRefresh: ((String) -> Unit)? = null,
    onRemove: ((String) -> Unit)? = null,
) {
    val about = if (repository.manga) "Chapter and page sources" else "Episode and movie sources"
    RepositoryRow(
        title = repository.displayName,
        details = if (installed == null) about else buildString {
            append(about)
            append('\n')
            append(
                listOfNotNull(
                    installed.version?.let { stringResource(Res.string.plugins_repo_version, it) },
                    stringResource(Res.string.plugins_badge_providers, installed.scraperCount),
                ).joinToString(" · "),
            )
        },
        official = true,
        errorMessage = installed?.errorMessage,
    ) {
        if (onAction != null) {
            TextButton(onClick = onAction, enabled = enabled && !busy) {
                if (busy) {
                    NuvioLoadingIndicator(modifier = Modifier.padding(end = 8.dp), size = 14.dp)
                }
                Text(
                    actionLabel,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled && !busy) MaterialTheme.nuvio.colors.textPrimary else openPageDetailColor,
                )
            }
        } else if (installed != null && onRefresh != null && onRemove != null) {
            RepositoryActions(
                onRefresh = { onRefresh(installed.manifestUrl) },
                onRemove = { onRemove(installed.manifestUrl) },
                refreshing = installed.isRefreshing,
            )
        } else {
            Text(
                text = actionLabel,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                color = openPageDetailColor,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

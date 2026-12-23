package com.nuvio.app.features.plugins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioInfoBadge
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.plugins.runtime.PluginRuntime
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugins_badge_disabled
import nuvio.composeapp.generated.resources.plugins_badge_enabled
import nuvio.composeapp.generated.resources.plugins_badge_providers
import nuvio.composeapp.generated.resources.plugins_badge_refreshing
import nuvio.composeapp.generated.resources.plugins_badge_repos
import nuvio.composeapp.generated.resources.plugins_button_install_repo
import nuvio.composeapp.generated.resources.plugins_button_installing
import nuvio.composeapp.generated.resources.plugins_button_test_provider
import nuvio.composeapp.generated.resources.plugins_button_testing
import nuvio.composeapp.generated.resources.plugins_cd_delete_repo
import nuvio.composeapp.generated.resources.plugins_cd_refresh_repo
import nuvio.composeapp.generated.resources.plugins_empty_providers
import nuvio.composeapp.generated.resources.plugins_enable_globally_desc
import nuvio.composeapp.generated.resources.plugins_enable_globally_title
import nuvio.composeapp.generated.resources.plugins_error_enter_repo_url
import nuvio.composeapp.generated.resources.plugins_group_by_repo_desc
import nuvio.composeapp.generated.resources.plugins_group_by_repo_title
import nuvio.composeapp.generated.resources.plugins_input_manifest_placeholder
import nuvio.composeapp.generated.resources.plugins_message_installed
import nuvio.composeapp.generated.resources.plugins_provider_disabled_by_repo
import nuvio.composeapp.generated.resources.plugins_provider_downloading
import nuvio.composeapp.generated.resources.plugins_provider_download_failed
import nuvio.composeapp.generated.resources.plugins_provider_installed
import nuvio.composeapp.generated.resources.plugins_provider_no_description
import nuvio.composeapp.generated.resources.plugins_provider_not_installed
import nuvio.composeapp.generated.resources.plugins_provider_version
import nuvio.composeapp.generated.resources.plugins_repo_fallback_label
import nuvio.composeapp.generated.resources.plugins_repo_version
import nuvio.composeapp.generated.resources.plugins_section_add_repo
import nuvio.composeapp.generated.resources.plugins_section_installed_repos
import nuvio.composeapp.generated.resources.plugins_section_overview
import nuvio.composeapp.generated.resources.plugins_section_providers
import nuvio.composeapp.generated.resources.plugins_test_error_title
import nuvio.composeapp.generated.resources.plugins_test_failed
import nuvio.composeapp.generated.resources.plugins_test_results_count
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableColumn

private enum class PluginContentFilter { ALL, ANIME, TORRENTS, HENTAI, MANGA }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsSettingsPageContent(
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) {
        PluginRepository.initialize()
    }

    val uiState by PluginRepository.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current

    var repositoryUrl by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var isAdding by remember { mutableStateOf(false) }
    var installingOfficial by remember { mutableStateOf<OfficialPluginRepository?>(null) }
    var officialMessage by remember { mutableStateOf<String?>(null) }

    var testingScraperId by remember { mutableStateOf<String?>(null) }
    val testResults = remember { mutableStateMapOf<String, List<PluginRuntimeResult>>() }

    var configuringScraper by remember { mutableStateOf<PluginScraper?>(null) }
    var configuringLayout by remember { mutableStateOf<String?>(null) }
    var expandedScraperId by rememberSaveable { mutableStateOf<String?>(null) }
    var providerFilter by rememberSaveable { mutableStateOf(PluginContentFilter.ALL) }
    var showPluginSettings by rememberSaveable { mutableStateOf(false) }
    var adultConfirmed by rememberSaveable { mutableStateOf(false) }
    var askAge by rememberSaveable { mutableStateOf(false) }
    var showManifestUrl by rememberSaveable { mutableStateOf(false) }

    val sortedRepos = remember(uiState.repositories) {
        uiState.repositories.sortedBy { it.name.lowercase() }
    }
    // Each official repository has its own card, so the list below it only holds the rest.
    val officialRepos = remember(sortedRepos) {
        OfficialPluginRepository.entries.mapNotNull { entry ->
            sortedRepos.firstOrNull { officialPluginRepositoryFor(it.manifestUrl) == entry }?.let { entry to it }
        }.toMap()
    }
    val otherRepos = remember(sortedRepos, officialRepos) { sortedRepos - officialRepos.values.toSet() }
    val repositoryNameByUrl = remember(sortedRepos) {
        sortedRepos.associate { it.manifestUrl to it.name }
    }
    val sortedScrapers = remember(uiState.scrapers, repositoryNameByUrl, providerFilter) {
        // Repositories sort by name, but providers inside a repo keep the user's own
        // order — that order is what the manga server dropdown and stream
        // resolution follow.
        val orderById = uiState.scrapers.mapIndexed { index, scraper -> scraper.id to index }.toMap()
        uiState.scrapers.sortedWith(
            compareBy<PluginScraper>(
                { repositoryNameByUrl[it.repositoryUrl]?.lowercase() ?: it.repositoryUrl.lowercase() },
                { orderById[it.id] ?: Int.MAX_VALUE },
            ),
        ).filter { scraper ->
            when (providerFilter) {
                PluginContentFilter.ALL -> true
                PluginContentFilter.ANIME -> !scraper.manga && scraper.group == ProviderGroup.Anime
                PluginContentFilter.TORRENTS -> !scraper.manga && scraper.group == ProviderGroup.Torrents
                PluginContentFilter.HENTAI -> !scraper.manga && scraper.group == ProviderGroup.Hentai
                PluginContentFilter.MANGA -> scraper.manga
            }
        }
    }
    // One group per repository, keeping the saved provider order regardless of enabled state.
    val scrapersByRepo = remember(sortedScrapers) {
        sortedScrapers.groupBy { it.repositoryUrl }
    }

    val repoFallbackLabel = stringResource(Res.string.plugins_repo_fallback_label)
    val testFailedDefault = stringResource(Res.string.plugins_test_failed)
    val testErrorTitle = stringResource(Res.string.plugins_test_error_title)
    val installedTemplate = stringResource(Res.string.plugins_message_installed)
    val enterRepoUrlError = stringResource(Res.string.plugins_error_enter_repo_url)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NuvioSurfaceCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Providers", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${sortedScrapers.size} providers · ${sortedRepos.size} repositories",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (sortedRepos.isNotEmpty()) {
                        NuvioIconActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Update all plugins",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = { PluginRepository.refreshAll() },
                        )
                    }
                    NuvioIconActionButton(
                        icon = Icons.Rounded.Settings,
                        contentDescription = "Plugin settings",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { showPluginSettings = !showPluginSettings },
                    )
                    NuvioIconActionButton(
                        icon = Icons.Rounded.Link,
                        contentDescription = "Plugin manifest URL",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { showManifestUrl = !showManifestUrl },
                    )
                }
            }
            if (showPluginSettings) {
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))
                PluginToggleRow(
                    title = stringResource(Res.string.plugins_enable_globally_title),
                    description = stringResource(Res.string.plugins_enable_globally_desc),
                    checked = uiState.pluginsEnabled,
                    onCheckedChange = PluginRepository::setPluginsEnabled,
                )
                Spacer(modifier = Modifier.height(10.dp))
                PluginToggleRow(
                    title = stringResource(Res.string.plugins_group_by_repo_title),
                    description = stringResource(Res.string.plugins_group_by_repo_desc),
                    checked = uiState.groupStreamsByRepository,
                    onCheckedChange = PluginRepository::setGroupStreamsByRepository,
                )
            }
            if (showManifestUrl) {
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))
                NuvioInputField(
                    value = repositoryUrl,
                    onValueChange = { repositoryUrl = it; message = null },
                    placeholder = stringResource(Res.string.plugins_input_manifest_placeholder),
                )
                Spacer(modifier = Modifier.height(12.dp))
                NuvioPrimaryButton(
                    text = if (isAdding) stringResource(Res.string.plugins_button_installing)
                    else stringResource(Res.string.plugins_button_install_repo),
                    enabled = repositoryUrl.isNotBlank() && !isAdding && installingOfficial == null,
                    onClick = {
                        val requested = repositoryUrl.trim()
                        if (requested.isBlank()) {
                            message = enterRepoUrlError
                            return@NuvioPrimaryButton
                        }
                        isAdding = true
                        message = null
                        coroutineScope.launch {
                            when (val result = PluginRepository.addRepository(requested)) {
                                is AddPluginRepositoryResult.Success -> {
                                    repositoryUrl = ""
                                    message = installedTemplate.replace("%1\$s", result.repository.name)
                                }
                                is AddPluginRepositoryResult.Error -> message = result.message
                            }
                            isAdding = false
                        }
                    },
                )
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }

        NuvioSectionLabel("Official repositories")
        OfficialPluginRepository.entries.forEach { entry ->
            val installed = officialRepos[entry]
            OfficialRepositoryCard(
                repository = entry,
                installed = installed,
                onRefresh = { url -> PluginRepository.refreshRepository(url, pushAfterRefresh = true) },
                onRemove = { url -> PluginRepository.removeRepository(url) },
                actionLabel = when {
                    installingOfficial == entry -> "Installing…"
                    installed != null -> "Installed"
                    else -> "Install"
                },
                busy = installingOfficial == entry,
                enabled = installingOfficial == null && !isAdding,
                onAction = if (installed != null) null else {
                    {
                        installingOfficial = entry
                        officialMessage = null
                        coroutineScope.launch {
                            try {
                                officialMessage = when (val result = PluginRepository.addRepository(entry.manifestUrl)) {
                                    is AddPluginRepositoryResult.Success -> "Repository installed. Enable the providers you want to use below."
                                    is AddPluginRepositoryResult.Error -> result.message
                                }
                            } finally {
                                installingOfficial = null
                            }
                        }
                    }
                },
            )
        }
        officialMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (otherRepos.isNotEmpty()) {
            NuvioSectionLabel("Other repositories")
            otherRepos.forEach { repo ->
                NuvioSurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = repo.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            repo.version?.let { version ->
                                Text(
                                    text = stringResource(Res.string.plugins_repo_version, version),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NuvioIconActionButton(
                                icon = Icons.Rounded.Refresh,
                                contentDescription = stringResource(Res.string.plugins_cd_refresh_repo),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = { PluginRepository.refreshRepository(repo.manifestUrl, pushAfterRefresh = true) },
                            )
                            NuvioIconActionButton(
                                icon = Icons.Rounded.Delete,
                                contentDescription = stringResource(Res.string.plugins_cd_delete_repo),
                                tint = MaterialTheme.colorScheme.error,
                                onClick = { PluginRepository.removeRepository(repo.manifestUrl) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (officialPluginRepositoryFor(repo.manifestUrl) != null) {
                            OfficialRepositoryBadge()
                        }
                        NuvioInfoBadge(text = stringResource(Res.string.plugins_badge_providers, repo.scraperCount))
                        if (repo.isRefreshing) {
                            NuvioInfoBadge(text = stringResource(Res.string.plugins_badge_refreshing))
                        }
                    }
                    repo.errorMessage?.let { errorMessage ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        NuvioSectionLabel("Providers")
        NuvioSurfaceCard {
            Text(
                text = "Choose the providers Anivio can use to find streams and chapters.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ProviderFilterChips(
            selected = providerFilter,
            onSelected = { providerFilter = it },
        )
        if (sortedScrapers.isEmpty()) {
            NuvioSurfaceCard {
                Text(
                    text = stringResource(Res.string.plugins_empty_providers),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            scrapersByRepo.forEach { (repoUrl, scrapers) ->
                val repositoryName = repositoryNameByUrl[repoUrl]
                    ?: repoUrl.fallbackRepositoryLabel(repoFallbackLabel)
                NuvioSurfaceCard {
                    Text(
                        text = repositoryName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (officialPluginRepositoryFor(repoUrl) != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OfficialRepositoryBadge()
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val groups = if (scrapers.all { it.manga }) listOf(null to scrapers) else scrapers.inGroups()
                    groups.forEachIndexed { index, (group, members) ->
                        val closed = group == ProviderGroup.Hentai && !adultConfirmed && members.none { it.enabled }
                        if (group != null) {
                            if (index > 0) Spacer(modifier = Modifier.height(20.dp))
                            ProviderGroupHeader(group, members, closed, onShow = { askAge = true })
                            if (!closed) Spacer(modifier = Modifier.height(10.dp))
                        }
                        if (closed) return@forEachIndexed
                        key(group) {
                            ReorderableColumn(
                                list = members,
                                onSettle = { from, to ->
                                    if (from != to) {
                                        PluginRepository.moveScraperTo(members[from].id, members[to].id)
                                    }
                                },
                                onMove = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) { _, scraper, isDragging ->
                                key(scraper.id) {
                                    ReorderableItem {
                                        val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp)
                                        Surface(
                                            color = MaterialTheme.nuvio.colors.surface,
                                            shadowElevation = elevation,
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            ProviderRow(
                                                modifier = Modifier.longPressDraggableHandle(
                                                    onDragStarted = {
                                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                ),
                                                scraper = scraper,
                                                results = testResults[scraper.id],
                                                detailsExpanded = expandedScraperId == scraper.id,
                                                onToggleDetails = {
                                                    if (!isDragging) {
                                                        expandedScraperId = if (expandedScraperId == scraper.id) null else scraper.id
                                                    }
                                                },
                                                isTesting = testingScraperId == scraper.id,
                                                testEnabled = !scraper.manga && scraper.enabled && scraper.code.isNotBlank(),
                                                onTest = {
                                                    testingScraperId = scraper.id
                                                    coroutineScope.launch {
                                                        PluginRepository.testScraper(scraper.id)
                                                            .onSuccess { testResults[scraper.id] = it }
                                                            .onFailure { error ->
                                                                testResults[scraper.id] = listOf(
                                                                    PluginRuntimeResult(
                                                                        title = testErrorTitle,
                                                                        name = error.message ?: testFailedDefault,
                                                                        url = "about:error",
                                                                    ),
                                                                )
                                                            }
                                                        testingScraperId = null
                                                    }
                                                },
                                                onToggle = { PluginRepository.toggleScraper(scraper.id, it) },
                                                onConfigure = if (scraper.hasSettings && scraper.enabled && scraper.code.isNotBlank()) {
                                                    {
                                                        coroutineScope.launch {
                                                            val layout = PluginRuntime.getPluginSettingsLayout(scraper.code, scraper.id)
                                                            if (layout != null) {
                                                                configuringScraper = scraper
                                                                configuringLayout = layout
                                                            }
                                                        }
                                                    }
                                                } else null,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (askAge) {
        AdultProvidersSheet(onConfirm = { adultConfirmed = true }, onDismiss = { askAge = false })
    }

    if (configuringScraper != null && configuringLayout != null) {
        PluginSettingsDialog(
            scraperId = configuringScraper!!.id,
            scraperName = configuringScraper!!.name,
            layoutJson = configuringLayout!!,
            onDismiss = {
                configuringScraper = null
                configuringLayout = null
            }
        )
    }

}

@Composable
private fun ProviderGroupHeader(group: ProviderGroup, providers: List<PluginScraper>, closed: Boolean, onShow: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(group.title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = buildString {
                if (group == ProviderGroup.Hentai) append("18+, ")
                val on = providers.count { it.enabled }
                append(if (on == 0) "all off" else "$on on")
            },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (closed) TextButton(onClick = onShow) { Text("Show") }
    }
}

@Composable
private fun ProviderFilterChips(
    selected: PluginContentFilter,
    onSelected: (PluginContentFilter) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PluginContentFilter.entries.forEach { filter ->
            androidx.compose.material3.Surface(
                modifier = Modifier.clickable { onSelected(filter) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = if (selected == filter) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = filter.name.lowercase().replaceFirstChar(Char::uppercase),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun PluginToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ProviderRow(
    modifier: Modifier = Modifier,
    scraper: PluginScraper,
    results: List<PluginRuntimeResult>?,
    detailsExpanded: Boolean,
    onToggleDetails: () -> Unit,
    isTesting: Boolean,
    testEnabled: Boolean,
    onTest: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onConfigure: (() -> Unit)?,
) {
    val visibleResults = results.orEmpty()
    var actionsExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleDetails),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = scraper.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = scraper.description.ifBlank {
                        stringResource(Res.string.plugins_provider_no_description)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = { actionsExpanded = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Provider actions")
                    }
                    DropdownMenu(
                        expanded = actionsExpanded,
                        onDismissRequest = { actionsExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(if (detailsExpanded) "Hide details" else "Show details")
                            },
                            onClick = {
                                actionsExpanded = false
                                onToggleDetails()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.plugins_button_test_provider)) },
                            onClick = { actionsExpanded = false; onTest() },
                            enabled = testEnabled && !isTesting,
                        )
                        onConfigure?.let { configure ->
                            DropdownMenuItem(
                                text = { Text("Configure") },
                                onClick = { actionsExpanded = false; configure() },
                            )
                        }
                    }
                }
                Switch(
                    checked = scraper.enabled,
                    onCheckedChange = onToggle,
                    enabled = scraper.manifestEnabled && !scraper.isInstalling,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NuvioInfoBadge(
                text = when {
                    scraper.isInstalling -> stringResource(Res.string.plugins_provider_downloading)
                    scraper.code.isBlank() -> stringResource(Res.string.plugins_provider_not_installed)
                    else -> stringResource(Res.string.plugins_provider_installed)
                },
            )
        }
        scraper.downloadErrorMessage?.let { errorMessage ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.plugins_provider_download_failed, errorMessage),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        AnimatedVisibility(visible = detailsExpanded) {
            Column {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NuvioInfoBadge(text = scraper.supportedTypes.joinToString(" | "))
                    NuvioInfoBadge(text = stringResource(Res.string.plugins_provider_version, scraper.version))
                    if (!scraper.manifestEnabled) {
                        NuvioInfoBadge(text = stringResource(Res.string.plugins_provider_disabled_by_repo))
                    }
                }
            }
        }

        AnimatedVisibility(visible = detailsExpanded && visibleResults.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(Res.string.plugins_test_results_count, visibleResults.size),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            visibleResults.take(8).forEach { result ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = result.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = result.url,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

private fun String.fallbackRepositoryLabel(fallback: String): String {
    val withoutQuery = substringBefore("?")
    val withoutManifest = withoutQuery.removeSuffix("/manifest.json")
    val host = withoutManifest.substringAfter("://", withoutManifest).substringBefore('/')
    return host.ifBlank {
        withoutManifest.substringAfterLast('/').ifBlank { fallback }
    }
}

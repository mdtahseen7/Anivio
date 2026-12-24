package com.nuvio.app.features.plugins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.plugins.runtime.PluginRuntime
import com.nuvio.app.features.settings.SettingsGroupSpace
import com.nuvio.app.features.settings.SettingsRowSpace
import com.nuvio.app.features.settings.SettingsBlock
import com.nuvio.app.features.settings.SettingsChoice
import com.nuvio.app.features.settings.SettingsChoices
import com.nuvio.app.features.settings.SettingsDraggableSurface
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsIcons
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitch
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.features.settings.SettingsTextAction
import com.nuvio.app.features.settings.settingsRowPadding
import com.nuvio.app.features.settings.settingsTextFieldColors
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugins_badge_providers
import nuvio.composeapp.generated.resources.plugins_badge_refreshing
import nuvio.composeapp.generated.resources.plugins_button_install_repo
import nuvio.composeapp.generated.resources.plugins_button_installing
import nuvio.composeapp.generated.resources.plugins_button_test_provider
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
import nuvio.composeapp.generated.resources.plugins_test_error_title
import nuvio.composeapp.generated.resources.plugins_test_failed
import nuvio.composeapp.generated.resources.plugins_test_results_count
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableColumn

private enum class PluginContentFilter { ALL, ANIME, TORRENTS, HENTAI, MANGA }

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
        verticalArrangement = Arrangement.spacedBy(SettingsGroupSpace),
    ) {
        SettingsGroup {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = settingsRowPadding(isTablet = false), end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RowText(
                    title = "Providers",
                    detail = "${sortedScrapers.size} providers · ${sortedRepos.size} repositories",
                    modifier = Modifier.weight(1f),
                )
                if (sortedRepos.isNotEmpty()) {
                    NuvioIconActionButton(
                        icon = SettingsIcons.Update,
                        contentDescription = "Update all plugins",
                        onClick = { PluginRepository.refreshAll() },
                    )
                }
                NuvioIconActionButton(
                    icon = SettingsIcons.Advanced,
                    contentDescription = "Plugin settings",
                    onClick = { showPluginSettings = !showPluginSettings },
                )
                NuvioIconActionButton(
                    icon = SettingsIcons.Link,
                    contentDescription = "Plugin manifest URL",
                    onClick = { showManifestUrl = !showManifestUrl },
                )
            }
            if (showPluginSettings) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.plugins_enable_globally_title),
                    description = stringResource(Res.string.plugins_enable_globally_desc),
                    checked = uiState.pluginsEnabled,
                    isTablet = false,
                    onCheckedChange = PluginRepository::setPluginsEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(Res.string.plugins_group_by_repo_title),
                    description = stringResource(Res.string.plugins_group_by_repo_desc),
                    checked = uiState.groupStreamsByRepository,
                    isTablet = false,
                    onCheckedChange = PluginRepository::setGroupStreamsByRepository,
                )
            }
            if (showManifestUrl) {
                SettingsBlock(isTablet = false, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = repositoryUrl,
                        onValueChange = { repositoryUrl = it; message = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MaterialTheme.nuvio.shapes.compactCard,
                        placeholder = { Text(stringResource(Res.string.plugins_input_manifest_placeholder)) },
                        colors = settingsTextFieldColors(),
                    )
                    EntryButton(
                        text = if (isAdding) stringResource(Res.string.plugins_button_installing)
                        else stringResource(Res.string.plugins_button_install_repo),
                        enabled = repositoryUrl.isNotBlank() && !isAdding && installingOfficial == null,
                        onClick = {
                            val requested = repositoryUrl.trim()
                            if (requested.isBlank()) {
                                message = enterRepoUrlError
                                return@EntryButton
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
                    message?.let { DetailText(it) }
                }
            }
        }

        SettingsSection(title = "Official repositories", isTablet = false) {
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
            officialMessage?.let { SettingsBlock(isTablet = false) { DetailText(it) } }
        }

        if (otherRepos.isNotEmpty()) {
            SettingsSection(title = "Other repositories", isTablet = false) {
                otherRepos.forEach { repo ->
                    RepositoryRow(
                        title = repo.name,
                        details = listOfNotNull(
                            repo.version?.let { stringResource(Res.string.plugins_repo_version, it) },
                            stringResource(Res.string.plugins_badge_providers, repo.scraperCount),
                            if (repo.isRefreshing) stringResource(Res.string.plugins_badge_refreshing) else null,
                        ).joinToString(" · "),
                        official = officialPluginRepositoryFor(repo.manifestUrl) != null,
                        errorMessage = repo.errorMessage,
                    ) {
                        RepositoryActions(
                            onRefresh = { PluginRepository.refreshRepository(repo.manifestUrl, pushAfterRefresh = true) },
                            onRemove = { PluginRepository.removeRepository(repo.manifestUrl) },
                        )
                    }
                }
            }
        }

        SettingsSection(title = "Providers", isTablet = false) {
            SettingsBlock(isTablet = false, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DetailText("Choose the providers Anivio can use to find streams and chapters.")
                ProviderFilterChoices(
                    selected = providerFilter,
                    onSelected = { providerFilter = it },
                )
                if (sortedScrapers.isEmpty()) {
                    DetailText(stringResource(Res.string.plugins_empty_providers))
                }
            }
        }
        scrapersByRepo.forEach { (repoUrl, scrapers) ->
            val repositoryName = repositoryNameByUrl[repoUrl]
                ?: repoUrl.fallbackRepositoryLabel(repoFallbackLabel)
            SettingsGroup {
                Row(
                    modifier = Modifier.padding(horizontal = settingsRowPadding(isTablet = false)),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = repositoryName,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (officialPluginRepositoryFor(repoUrl) != null) OfficialRepositoryBadge()
                }
                val groups = if (scrapers.all { it.manga }) listOf(null to scrapers) else scrapers.inGroups()
                groups.forEachIndexed { index, (group, members) ->
                    val closed = group == ProviderGroup.Hentai && !adultConfirmed && members.none { it.enabled }
                    if (group != null) {
                        Spacer(modifier = Modifier.height(if (index > 0) 16.dp else 8.dp))
                        ProviderGroupHeader(group, members, closed, onShow = { askAge = true })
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
                        ) { _, scraper, isDragging ->
                            key(scraper.id) {
                                ReorderableItem {
                                    SettingsDraggableSurface(isDragging) {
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
private fun DetailText(text: String, modifier: Modifier = Modifier) {
    Text(text = text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
}

@Composable
private fun ProviderGroupHeader(group: ProviderGroup, providers: List<PluginScraper>, closed: Boolean, onShow: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = settingsRowPadding(isTablet = false)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.title,
            style = MaterialTheme.nuvioTypeScale.bodySm,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = buildString {
                if (group == ProviderGroup.Hentai) append("18+, ")
                val on = providers.count { it.enabled }
                append(if (on == 0) "all off" else "$on on")
            },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.nuvioTypeScale.bodySm,
            color = openPageDetailColor,
        )
        if (closed) SettingsTextAction("Show", onClick = onShow)
    }
}

@Composable
private fun ProviderFilterChoices(
    selected: PluginContentFilter,
    onSelected: (PluginContentFilter) -> Unit,
) {
    SettingsChoices {
        PluginContentFilter.entries.forEach { filter ->
            SettingsChoice(
                label = filter.name.lowercase().replaceFirstChar(Char::uppercase),
                selected = selected == filter,
                onClick = { onSelected(filter) },
            )
        }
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
    val sidePadding = settingsRowPadding(isTablet = false)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.nuvio.shapes.compactCard)
                .clickable(onClick = onToggleDetails)
                .padding(horizontal = sidePadding, vertical = SettingsRowSpace),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                RowText(
                    title = scraper.name,
                    detail = scraper.description.ifBlank {
                        stringResource(Res.string.plugins_provider_no_description)
                    },
                    titleMaxLines = 1,
                    detailMaxLines = 2,
                )
                Text(
                    text = when {
                        scraper.isInstalling -> stringResource(Res.string.plugins_provider_downloading)
                        scraper.code.isBlank() -> stringResource(Res.string.plugins_provider_not_installed)
                        else -> stringResource(Res.string.plugins_provider_installed)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = openPageDetailColor,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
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
            SettingsSwitch(
                checked = scraper.enabled,
                onCheckedChange = onToggle,
                enabled = scraper.manifestEnabled && !scraper.isInstalling,
            )
        }
        scraper.downloadErrorMessage?.let { errorMessage ->
            Text(
                text = stringResource(Res.string.plugins_provider_download_failed, errorMessage),
                modifier = Modifier.padding(start = sidePadding, end = sidePadding, bottom = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        AnimatedVisibility(visible = detailsExpanded) {
            DetailText(
                text = listOfNotNull(
                    scraper.supportedTypes.joinToString(" | "),
                    stringResource(Res.string.plugins_provider_version, scraper.version),
                    if (scraper.manifestEnabled) null else stringResource(Res.string.plugins_provider_disabled_by_repo),
                ).joinToString(" · "),
                modifier = Modifier.padding(start = sidePadding, end = sidePadding, bottom = 14.dp),
            )
        }

        AnimatedVisibility(visible = detailsExpanded && visibleResults.isNotEmpty()) {
            Column(
                modifier = Modifier.padding(start = sidePadding, end = sidePadding, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.plugins_test_results_count, visibleResults.size),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                visibleResults.take(8).forEach { result ->
                    RowText(title = result.title, detail = result.url, titleMaxLines = 1, detailMaxLines = 2)
                }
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

package com.nuvio.app.features.addons

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.settings.SettingsGroupSpace
import com.nuvio.app.features.settings.SettingsRowSpace
import com.nuvio.app.features.settings.SettingsBlock
import com.nuvio.app.features.settings.SettingsChoice
import com.nuvio.app.features.settings.SettingsChoices
import com.nuvio.app.features.settings.SettingsIcons
import com.nuvio.app.features.settings.SettingsMessage
import com.nuvio.app.features.settings.SettingsPageEdge
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitch
import com.nuvio.app.features.settings.settingsRowPadding
import com.nuvio.app.features.settings.settingsTextFieldColors
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun AddonsScreen(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
) {
    NuvioScreen(modifier = modifier, horizontalPadding = SettingsPageEdge) {
        stickyHeader {
            NuvioScreenHeader(
                title = title ?: stringResource(Res.string.addon_title),
                onBack = onBack,
            ) {
            }
        }
        item {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.nuvio.colors.textPrimary) {
                AddonsSettingsPageContent()
            }
        }
    }
}

@Composable
internal fun AddonsSettingsPageContent(
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) {
        AddonRepository.initialize()
    }

    val uiState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val coroutineScope = rememberCoroutineScope()
    var addonUrl by rememberSaveable { mutableStateOf("") }
    var formMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var installModalState by remember { mutableStateOf<AddonInstallModalState?>(null) }
    var addonPendingDeletionUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedProviderType by rememberSaveable { mutableStateOf<String?>(null) }
    val enterAddonUrlMessage = stringResource(Res.string.addons_error_enter_url)
    val usePersonalMediaCopy = AppFeaturePolicy.personalMediaAddonCopyEnabled

    val overview = remember(uiState.addons) { uiState.addons.toOverview() }
    val providerTypes = remember(uiState.addons) { uiState.addons.contentTypes() }
    LaunchedEffect(providerTypes) {
        if (selectedProviderType !in providerTypes) {
            selectedProviderType = providerTypes.firstOrNull()
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SettingsGroupSpace),
    ) {
        AddonsSection(stringResource(Res.string.addons_section_overview)) {
            AddonsOverview(overview = overview)
        }

        AddonsSection(stringResource(Res.string.addons_section_add_addon)) {
            AddAddonForm(
                addonUrl = addonUrl,
                formMessage = formMessage,
                usePersonalMediaCopy = usePersonalMediaCopy,
                onAddonUrlChange = {
                    addonUrl = it
                    formMessage = null
                },
                onAddClick = {
                    val requestedUrl = addonUrl.trim()
                    if (requestedUrl.isBlank()) {
                        formMessage = enterAddonUrlMessage
                        return@AddAddonForm
                    }

                    formMessage = null
                    installModalState = AddonInstallModalState.Checking
                    coroutineScope.launch {
                        val result = AddonRepository.addAddon(requestedUrl)
                        installModalState = when (result) {
                            is AddAddonResult.Success -> {
                                addonUrl = ""
                                AddonInstallModalState.Success(result.manifest.name)
                            }

                            is AddAddonResult.Error -> {
                                AddonInstallModalState.Error(result.message)
                            }
                        }
                    }
                },
            )
        }

        if (providerTypes.isNotEmpty()) {
            AddonsSection(stringResource(Res.string.addons_section_provider_priority)) {
                ProviderPriority(
                    providerTypes = providerTypes,
                    selectedType = selectedProviderType ?: providerTypes.first(),
                    addons = AddonRepository.addonsForContentType(
                        selectedProviderType ?: providerTypes.first(),
                    ),
                    onTypeSelected = { selectedProviderType = it },
                    onMoveUp = { index ->
                        AddonRepository.movePreferredAddon(
                            selectedProviderType ?: providerTypes.first(),
                            index,
                            index - 1,
                        )
                    },
                    onMoveDown = { index ->
                        AddonRepository.movePreferredAddon(
                            selectedProviderType ?: providerTypes.first(),
                            index,
                            index + 1,
                        )
                    },
                )
            }
        }

        AddonsSection(stringResource(Res.string.addons_section_installed)) {
            if (uiState.addons.isEmpty()) {
                EmptyState(usePersonalMediaCopy = usePersonalMediaCopy)
            } else {
                val lastIndex = uiState.addons.lastIndex
                uiState.addons.forEachIndexed { index, addon ->
                    val manifest = addon.manifest
                    val behaviorHints = manifest?.behaviorHints
                    val showConfigureAction = behaviorHints?.configurable == true || behaviorHints?.configurationRequired == true
                    val configureUrl = addon.manifestUrl.toConfigureUrl()
                    InstalledAddon(
                        addon = addon,
                        onMoveUpClick = if (index > 0) {
                            { AddonRepository.moveAddon(index, index - 1) }
                        } else {
                            null
                        },
                        onMoveDownClick = if (index < lastIndex) {
                            { AddonRepository.moveAddon(index, index + 1) }
                        } else {
                            null
                        },
                        onRefreshClick = {
                            AddonRepository.refreshAddon(
                                manifestUrl = addon.manifestUrl,
                                forceRefresh = true,
                            )
                        },
                        onTestClick = { AddonRepository.testAddon(addon.manifestUrl) },
                        onClearCacheClick = { AddonRepository.clearAddonCache(addon.manifestUrl) },
                        onEnabledChange = { enabled ->
                            AddonRepository.setAddonEnabled(addon.manifestUrl, enabled)
                        },
                        onConfigureClick = if (showConfigureAction && !configureUrl.isNullOrBlank()) {
                            {
                                runCatching {
                                    uriHandler.openUri(configureUrl)
                                }
                            }
                        } else {
                            null
                        },
                        onDeleteClick = { addonPendingDeletionUrl = addon.manifestUrl },
                    )
                }
            }
        }
    }

    val pendingDeletionUrl = addonPendingDeletionUrl
    if (pendingDeletionUrl != null) {
        NuvioStatusModal(
            title = stringResource(Res.string.addons_delete_confirm_title),
            message = stringResource(Res.string.action_delete_confirm_message),
            isVisible = true,
            confirmText = stringResource(Res.string.action_yes),
            dismissText = stringResource(Res.string.action_no),
            onConfirm = {
                AddonRepository.removeAddon(pendingDeletionUrl)
                addonPendingDeletionUrl = null
            },
            onDismiss = { addonPendingDeletionUrl = null },
        )
    }

    val modalState = installModalState
    if (modalState != null) {
        val modalTitle = when (modalState) {
            AddonInstallModalState.Checking -> stringResource(Res.string.addons_modal_checking_title)
            is AddonInstallModalState.Success -> stringResource(Res.string.addons_modal_success_title)
            is AddonInstallModalState.Error -> stringResource(Res.string.addons_modal_failure_title)
        }
        val modalMessage = when (modalState) {
            AddonInstallModalState.Checking -> stringResource(Res.string.addons_modal_checking_message)
            is AddonInstallModalState.Success -> stringResource(
                Res.string.addons_modal_success_message,
                modalState.addonName,
            )
            is AddonInstallModalState.Error -> modalState.reason
        }
        val modalConfirmText = when (modalState) {
            AddonInstallModalState.Checking -> stringResource(Res.string.addon_installing)
            is AddonInstallModalState.Success -> stringResource(Res.string.action_done)
            is AddonInstallModalState.Error -> stringResource(Res.string.action_close)
        }
        NuvioStatusModal(
            title = modalTitle,
            message = modalMessage,
            isVisible = true,
            isBusy = modalState.isBusy,
            confirmText = modalConfirmText,
            onConfirm = {
                if (!modalState.isBusy) {
                    installModalState = null
                }
            },
        )
    }
}

@Composable
private fun AddonsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    SettingsSection(title = title, isTablet = false, content = content)
}

@Composable
private fun AddonsOverview(overview: AddonOverview) {
    SettingsBlock(isTablet = false) {
        Row(Modifier.fillMaxWidth()) {
            OverviewStat(
                value = overview.totalAddons.toString(),
                label = stringResource(Res.string.addons_overview_addons),
                modifier = Modifier.weight(1f),
            )
            OverviewStat(
                value = overview.activeAddons.toString(),
                label = stringResource(Res.string.addons_overview_active),
                modifier = Modifier.weight(1f),
            )
            OverviewStat(
                value = overview.totalCatalogs.toString(),
                label = stringResource(Res.string.addons_overview_catalogs),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun OverviewStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
        )
    }
}

@Composable
private fun AddAddonForm(
    addonUrl: String,
    formMessage: String?,
    usePersonalMediaCopy: Boolean,
    onAddonUrlChange: (String) -> Unit,
    onAddClick: () -> Unit,
) {
    SettingsBlock(isTablet = false, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = addonUrl,
            onValueChange = onAddonUrlChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.nuvio.shapes.compactCard,
            placeholder = {
                Text(
                    stringResource(
                        if (usePersonalMediaCopy) {
                            Res.string.addons_appstore_input_placeholder
                        } else {
                            Res.string.addons_input_placeholder
                        },
                    ),
                )
            },
            colors = settingsTextFieldColors(),
        )
        EntryButton(
            text = stringResource(
                if (usePersonalMediaCopy) {
                    Res.string.addons_appstore_install_button
                } else {
                    Res.string.addons_install_button
                },
            ),
            enabled = addonUrl.isNotBlank(),
            onClick = onAddClick,
        )
        if (usePersonalMediaCopy) {
            Text(
                text = stringResource(Res.string.addons_appstore_add_description),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
        formMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ProviderPriority(
    providerTypes: List<String>,
    selectedType: String,
    addons: List<ManagedAddon>,
    onTypeSelected: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
) {
    SettingsMessage(
        title = stringResource(Res.string.addons_provider_priority_title),
        message = stringResource(Res.string.addons_provider_priority_description),
        isTablet = false,
    )
    SettingsBlock(isTablet = false) {
        SettingsChoices {
            providerTypes.forEach { type ->
                SettingsChoice(
                    label = type.replaceFirstChar(Char::uppercase),
                    selected = type == selectedType,
                    onClick = { onTypeSelected(type) },
                )
            }
        }
        if (addons.isEmpty()) {
            Text(
                text = stringResource(Res.string.addons_provider_priority_empty),
                modifier = Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
    }
    addons.forEachIndexed { index, addon ->
        ProviderPriorityRow(
            addon = addon,
            isFirst = index == 0,
            isLast = index == addons.lastIndex,
            onMoveUp = { onMoveUp(index) },
            onMoveDown = { onMoveDown(index) },
        )
    }
}

@Composable
private fun ProviderPriorityRow(
    addon: ManagedAddon,
    isFirst: Boolean,
    isLast: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = settingsRowPadding(isTablet = false), end = 4.dp, top = SettingsRowSpace, bottom = SettingsRowSpace),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AddonLogo(addon.manifest?.logoUrl)
        Spacer(modifier = Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = addon.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.nuvio.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = addon.healthStatus.label(),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
        IconButton(enabled = !isFirst, onClick = onMoveUp) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(Res.string.addons_move_up))
        }
        IconButton(enabled = !isLast, onClick = onMoveDown) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(Res.string.addons_move_down))
        }
    }
}

private sealed interface AddonInstallModalState {
    val isBusy: Boolean

    data object Checking : AddonInstallModalState {
        override val isBusy: Boolean = true
    }

    data class Success(
        val addonName: String,
    ) : AddonInstallModalState {
        override val isBusy: Boolean = false
    }

    data class Error(
        val reason: String,
    ) : AddonInstallModalState {
        override val isBusy: Boolean = false
    }
}

@Composable
private fun EmptyState(
    usePersonalMediaCopy: Boolean,
) {
    SettingsMessage(
        title = stringResource(
            if (usePersonalMediaCopy) {
                Res.string.addons_appstore_empty_title
            } else {
                Res.string.addons_empty_title
            },
        ),
        message = stringResource(
            if (usePersonalMediaCopy) {
                Res.string.addons_appstore_empty_subtitle
            } else {
                Res.string.addons_empty_subtitle
            },
        ),
        isTablet = false,
    )
}

@Composable
private fun InstalledAddon(
    addon: ManagedAddon,
    onMoveUpClick: (() -> Unit)?,
    onMoveDownClick: (() -> Unit)?,
    onRefreshClick: () -> Unit,
    onTestClick: () -> Unit,
    onClearCacheClick: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onConfigureClick: (() -> Unit)?,
    onDeleteClick: () -> Unit,
) {
    val manifest = addon.manifest
    var detailsExpanded by rememberSaveable(addon.manifestUrl) { mutableStateOf(false) }
    var actionsExpanded by remember { mutableStateOf(false) }
    val sidePadding = settingsRowPadding(isTablet = false)

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.nuvio.shapes.compactCard)
                .clickable { detailsExpanded = !detailsExpanded }
                .padding(horizontal = sidePadding, vertical = SettingsRowSpace),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AddonLogo(manifest?.logoUrl)
            Spacer(modifier = Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = addon.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                manifest?.version?.let { version ->
                    Text(
                        text = stringResource(Res.string.addons_version_format, version),
                        style = MaterialTheme.typography.bodyMedium,
                        color = openPageDetailColor,
                    )
                }
                Text(
                    text = if (detailsExpanded) "Hide" else "Details",
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.nuvioTypeScale.bodySm,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box {
                IconButton(onClick = { actionsExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Addon actions")
                }
                DropdownMenu(
                    expanded = actionsExpanded,
                    onDismissRequest = { actionsExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.addons_test_provider)) },
                        onClick = { actionsExpanded = false; onTestClick() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.addons_refresh)) },
                        onClick = { actionsExpanded = false; onRefreshClick() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.addons_clear_cache)) },
                        onClick = { actionsExpanded = false; onClearCacheClick() },
                    )
                    onConfigureClick?.let { onConfigure ->
                        DropdownMenuItem(
                            text = { Text("Configure") },
                            onClick = { actionsExpanded = false; onConfigure() },
                        )
                    }
                    onMoveUpClick?.let { onMoveUp ->
                        DropdownMenuItem(
                            text = { Text("Move up") },
                            onClick = { actionsExpanded = false; onMoveUp() },
                        )
                    }
                    onMoveDownClick?.let { onMoveDown ->
                        DropdownMenuItem(
                            text = { Text("Move down") },
                            onClick = { actionsExpanded = false; onMoveDown() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = { actionsExpanded = false; onDeleteClick() },
                    )
                }
            }
            SettingsSwitch(checked = addon.enabled, onCheckedChange = onEnabledChange)
        }

        AnimatedVisibility(visible = detailsExpanded) {
            Column(
                modifier = Modifier.padding(start = sidePadding, end = sidePadding, top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = listOfNotNull(
                        addon.healthStatus.label(),
                        manifest?.let { stringResource(Res.string.addons_badge_resources, it.resources.size) },
                        manifest?.let { stringResource(Res.string.addons_badge_catalogs, it.catalogs.size) },
                        if (manifest?.behaviorHints?.configurable == true) stringResource(Res.string.addons_badge_configurable) else null,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                )
                when {
                    addon.isRefreshing -> {
                        Text(
                            text = stringResource(Res.string.addons_loading_manifest_details),
                            style = MaterialTheme.typography.bodyMedium,
                            color = openPageDetailColor,
                        )
                    }

                    addon.errorMessage != null && manifest == null -> {
                        Text(
                            text = addon.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    manifest != null -> {
                        manifest.description.takeIf { it.isNotBlank() }?.let { description ->
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = openPageDetailColor,
                            )
                        }
                        Text(
                            text = manifestSummary(manifest),
                            style = MaterialTheme.typography.bodyMedium,
                            color = openPageDetailColor,
                        )

                        addon.errorMessage?.let { staleError ->
                            Text(
                                text = staleError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        addon.lastFailureReason?.let { lastFailure ->
                            Text(
                                text = stringResource(Res.string.addons_last_failure, lastFailure),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddonHealthStatus.label(): String = when (this) {
    AddonHealthStatus.Healthy -> stringResource(Res.string.addons_badge_healthy)
    AddonHealthStatus.Checking -> stringResource(Res.string.addons_badge_refreshing)
    AddonHealthStatus.Failed -> stringResource(Res.string.addons_badge_failed)
    AddonHealthStatus.Disabled -> stringResource(Res.string.addons_badge_disabled)
    AddonHealthStatus.Unavailable -> stringResource(Res.string.addons_badge_unavailable)
}

@Composable
private fun AddonLogo(imageUrl: String?) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(MaterialTheme.nuvio.shapes.compactCard)
            .background(openPageFrosted),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = SettingsIcons.Extension,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.nuvio.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun manifestSummary(manifest: AddonManifest): String {
    val resources = manifest.resources.joinToString(separator = ", ") { it.name }
    val types = manifest.types.joinToString(separator = " / ") { it.replaceFirstChar(Char::uppercase) }
    return buildString {
        append(types)
        append(" • ")
        append(resources)
        if (manifest.idPrefixes.isNotEmpty()) {
            append(" • ")
            append(stringResource(Res.string.addons_summary_id_rules, manifest.idPrefixes.size))
        }
        if (manifest.behaviorHints.p2p) {
            append(" • P2P")
        }
    }
}

private fun String.toConfigureUrl(): String {
    val base = substringBefore("?").trimEnd('/')
    return if (base.endsWith("/manifest.json")) {
        base.removeSuffix("/manifest.json") + "/configure"
    } else {
        "$base/configure"
    }
}

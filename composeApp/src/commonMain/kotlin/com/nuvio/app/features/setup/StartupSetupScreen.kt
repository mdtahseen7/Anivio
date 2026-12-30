package com.nuvio.app.features.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.isDesktop
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.AnivioStepMark
import com.nuvio.app.core.ui.EntryArtwork
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.EntryField
import com.nuvio.app.core.ui.EntryTextButton
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.entryHeadingStyle
import com.nuvio.app.core.ui.fadeAboveButtons
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.membership.rememberEntryBackdropUrl
import com.nuvio.app.features.plugins.AddPluginRepositoryResult
import com.nuvio.app.features.plugins.AdultProvidersSheet
import com.nuvio.app.features.plugins.OfficialPluginRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginRepositoryItem
import com.nuvio.app.features.plugins.PluginScraper
import com.nuvio.app.features.plugins.ProviderGroup
import com.nuvio.app.features.plugins.inGroups
import com.nuvio.app.features.plugins.officialPluginRepositoryFor
import com.nuvio.app.features.tmdb.TmdbKeyCheck
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.launch

private enum class SetupStep { Welcome, Sources, Artwork }

@Composable
internal fun StartupSetupScreen(profileId: Int, onFinish: () -> Unit) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.nuvio.colors
    val pluginsAvailable = AppFeaturePolicy.pluginsEnabled
    val pluginState by PluginRepository.uiState.collectAsStateWithLifecycle()
    val addonState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val tmdbSettings by TmdbSettingsRepository.uiState.collectAsStateWithLifecycle()
    var step by rememberSaveable(profileId) { mutableStateOf(SetupStep.Welcome) }
    var ready by remember(profileId) { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var installingUrl by remember { mutableStateOf<String?>(null) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var showCustom by rememberSaveable { mutableStateOf(false) }
    var addingAddon by rememberSaveable { mutableStateOf(!pluginsAvailable) }
    var customUrl by rememberSaveable { mutableStateOf("") }
    var tmdbKey by remember { mutableStateOf("") }
    var checkingKey by remember { mutableStateOf(false) }
    var tmdbError by remember { mutableStateOf<String?>(null) }
    val focusManager = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    LaunchedEffect(step) { scrollState.scrollTo(0) }
    LaunchedEffect(profileId) {
        SyncManager.awaitFullProfilePull(profileId)
        if (pluginsAvailable) PluginRepository.initialize()
        AddonRepository.initialize()
        TmdbSettingsRepository.ensureLoaded()
        ready = true
    }

    fun goBack() {
        when (step) {
            SetupStep.Welcome -> onFinish()
            SetupStep.Sources -> step = SetupStep.Welcome
            SetupStep.Artwork -> step = SetupStep.Sources
        }
    }

    fun installSource(url: String, addon: Boolean) {
        if (installing || !ready) return
        focusManager.clearFocus()
        installing = true
        installingUrl = url
        sourceError = null
        scope.launch {
            try {
                if (addon) {
                    when (val result = AddonRepository.addAddon(url)) {
                        is AddAddonResult.Success -> customUrl = ""
                        is AddAddonResult.Error -> sourceError = result.message
                    }
                } else {
                    when (val result = PluginRepository.addRepository(url)) {
                        is AddPluginRepositoryResult.Success -> {
                            if (showCustom && url == customUrl.trim()) customUrl = ""
                        }
                        is AddPluginRepositoryResult.Error -> sourceError = result.message
                    }
                }
            } finally {
                installing = false
                installingUrl = null
            }
        }
    }

    PlatformBackHandler(enabled = !installing && !checkingKey, onBack = ::goBack)
    val busy = installing || checkingKey
    val officialSets = OfficialPluginRepository.entries.map { entry ->
        entry to pluginState.repositories.firstOrNull { officialPluginRepositoryFor(it.manifestUrl) == entry }
    }
    val otherSets = pluginState.repositories - officialSets.mapNotNull { it.second }.toSet()
    val hasAnimeSource = (pluginsAvailable && pluginState.pluginsEnabled &&
        pluginState.scrapers.any { !it.manga && it.enabled && it.code.isNotBlank() }) ||
        addonState.addons.any { addon ->
            addon.enabled && addon.manifest?.resources.orEmpty().any { it.name == "stream" }
        }

    Box(Modifier.fillMaxSize()) {
        EntryArtwork(
            url = rememberEntryBackdropUrl(),
            open = step == SetupStep.Welcome,
        )
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            // The picture gets the top of the page until there are providers to list.
            val hasProviders = step == SetupStep.Sources && pluginState.scrapers.isNotEmpty()
            val picture by animateDpAsState(
                if (hasProviders) 12.dp else (maxHeight * 0.13f).coerceAtLeast(12.dp),
                tween(320),
                label = "setup_picture",
            )
            val pageHeight = maxHeight
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 10.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (step != SetupStep.Welcome) {
                        IconButton(onClick = ::goBack, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (step != SetupStep.Artwork) {
                        TextButton(onClick = onFinish, enabled = !installing) {
                            Text(
                                if (step == SetupStep.Welcome) "Browse first" else "Skip setup",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
                AnimatedContent(
                    targetState = step,
                    transitionSpec = { fadeIn(tween(240, delayMillis = 90)) togetherWith fadeOut(tween(120)) },
                    modifier = Modifier.weight(1f).fadeAboveButtons(scrollState),
                    label = "startup setup step",
                ) { current ->
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                            .padding(start = 22.dp, end = 22.dp, bottom = 16.dp)
                            .then(if (current == SetupStep.Welcome) Modifier.heightIn(min = pageHeight - 56.dp - 104.dp) else Modifier),
                        verticalArrangement = if (current == SetupStep.Welcome) Arrangement.Bottom else Arrangement.Top,
                    ) {
                        if (current != SetupStep.Welcome) Spacer(Modifier.height(picture))
                        SetupHeading(current, hasProviders)
                        when (current) {
                            SetupStep.Welcome -> Unit
                            SetupStep.Sources -> {
                                if (!ready) {
                                    Row(
                                        Modifier.padding(top = 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        NuvioLoadingIndicator(size = 16.dp)
                                        Text("Checking your saved settings…", style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                                    }
                                }
                                if (pluginsAvailable) {
                                    if (ready && !pluginState.pluginsEnabled) {
                                        ProviderSetHeader("Providers are off", "None of them are used until you turn them on") {
                                            SetPill("Turn on", onClick = { PluginRepository.setPluginsEnabled(true) })
                                        }
                                    }
                                    officialSets.forEach { (entry, installed) ->
                                        ProviderSet(
                                            title = if (entry.manga) "Read" else "Watch",
                                            detail = if (entry.manga) (if (isDesktop) "Manga chapters, for the Android reader" else "Manga chapters") else "Anime episodes and movies",
                                            installed = installed,
                                            providers = pluginState.scrapers,
                                            grouped = !entry.manga,
                                            enabled = ready && !installing,
                                            busy = installingUrl == entry.manifestUrl,
                                            onGet = { installSource(entry.manifestUrl, addon = false) },
                                        )
                                    }
                                    otherSets.forEach { repository ->
                                        ProviderSet(
                                            title = repository.name,
                                            detail = "Added by URL",
                                            installed = repository,
                                            providers = pluginState.scrapers,
                                            grouped = pluginState.scrapers.any { it.repositoryUrl == repository.manifestUrl && !it.manga },
                                            enabled = ready && !installing,
                                        )
                                    }
                                }
                                val addons = addonState.addons.filter { it.enabled }
                                if (addons.isNotEmpty()) {
                                    ProviderSetHeader("Add-ons", addons.joinToString { it.displayTitle })
                                }
                                Spacer(Modifier.height(28.dp))
                                SetPill(
                                    if (showCustom) "Hide URL setup" else "Add by URL",
                                    onClick = { showCustom = !showCustom },
                                    enabled = ready && !installing,
                                )
                                if (showCustom) {
                                    if (pluginsAvailable) {
                                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ChoicePill("Plugin repo", !addingAddon, !installing) { addingAddon = false; sourceError = null }
                                            ChoicePill("Add-on", addingAddon, !installing) { addingAddon = true; sourceError = null }
                                        }
                                    }
                                    EntryField(
                                        value = customUrl,
                                        onValueChange = { customUrl = it; sourceError = null },
                                        placeholder = "Manifest URL",
                                        modifier = Modifier.padding(vertical = 12.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    )
                                    SetPill(
                                        "Install from URL",
                                        onClick = { installSource(customUrl.trim(), addingAddon) },
                                        filled = true,
                                        enabled = ready && !installing && customUrl.isNotBlank(),
                                        busy = installing && installingUrl == customUrl.trim(),
                                    )
                                }
                                sourceError?.let { ErrorText(it) }
                            }
                            SetupStep.Artwork -> {
                                EntryField(
                                    value = tmdbKey,
                                    onValueChange = { tmdbKey = it; tmdbError = null },
                                    placeholder = "TMDB API key (v3)",
                                    modifier = Modifier.padding(top = 26.dp),
                                    enabled = !checkingKey,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                )
                                tmdbError?.let { ErrorText(it) }
                                Spacer(Modifier.height(14.dp))
                                SetPill("Get a TMDB key", onClick = { uriHandler.openUri("https://www.themoviedb.org/settings/api") })
                            }
                        }
                    }
                }
                Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 12.dp)) {
                    when (step) {
                        SetupStep.Welcome -> EntryButton("Set up playback", onClick = { step = SetupStep.Sources })
                        SetupStep.Sources -> EntryButton(
                            "Continue",
                            onClick = { if (tmdbSettings.hasApiKey) onFinish() else step = SetupStep.Artwork },
                            filled = hasAnimeSource || pluginState.scrapers.any { it.manga && it.enabled },
                            enabled = !installing,
                        )
                        SetupStep.Artwork -> {
                            EntryButton(
                                "Test & save",
                                enabled = ready && tmdbKey.isNotBlank(),
                                busy = checkingKey,
                                onClick = {
                                    val key = tmdbKey.trim()
                                    checkingKey = true
                                    tmdbError = null
                                    scope.launch {
                                        try {
                                            when (TmdbService.checkApiKey(key)) {
                                                TmdbKeyCheck.Valid -> {
                                                    TmdbSettingsRepository.setApiKey(key)
                                                    TmdbSettingsRepository.setEnabled(true)
                                                    tmdbKey = ""
                                                    onFinish()
                                                }
                                                TmdbKeyCheck.Rejected -> tmdbError = "TMDB rejected this key. Check that you copied the v3 API key."
                                                TmdbKeyCheck.Unavailable -> tmdbError = "Couldn’t reach TMDB. Try again or skip this step."
                                            }
                                        } finally {
                                            checkingKey = false
                                        }
                                    }
                                },
                            )
                            EntryTextButton("Finish without TMDB", onClick = onFinish, enabled = !checkingKey)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupHeading(step: SetupStep, hasProviders: Boolean) {
    AnivioStepMark(parts = step.ordinal + 1, modifier = Modifier.height(if (step == SetupStep.Welcome) 58.dp else 46.dp))
    Text(
        when (step) {
            SetupStep.Welcome -> "Welcome to Anivio"
            SetupStep.Sources -> "Pick your sources"
            SetupStep.Artwork -> "More detail for every title"
        },
        modifier = Modifier.padding(top = 16.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
    Text(
        when {
            step == SetupStep.Welcome -> "Two quick steps, then something to watch."
            step == SetupStep.Artwork -> "Optional. A free TMDB key adds artwork, logos and episode info."
            hasProviders -> "Tap the providers you want. White ones are on."
            else -> "Get a set, then tap the providers you want."
        },
        modifier = Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = openPageDetailColor,
    )
}

/** One repository: a button to get it, then its providers to tap on and off. */
@Composable
private fun ProviderSet(
    title: String,
    detail: String,
    installed: PluginRepositoryItem?,
    providers: List<PluginScraper>,
    grouped: Boolean,
    enabled: Boolean,
    busy: Boolean = false,
    onGet: () -> Unit = {},
) {
    val listed = remember(providers, installed?.manifestUrl) {
        providers.filter { it.repositoryUrl == installed?.manifestUrl && it.manifestEnabled }.sortedBy { it.name.lowercase() }
    }
    ProviderSetHeader(
        title = title,
        detail = when {
            busy -> "Getting providers…"
            installed == null -> detail
            listed.isNotEmpty() -> if (grouped) detail else onCount(listed)
            installed.isRefreshing -> "Loading providers…"
            installed.errorMessage != null -> installed.errorMessage
            else -> "This set has no providers right now."
        },
    ) {
        when {
            installed == null -> SetPill("Get", onClick = onGet, filled = true, enabled = enabled, busy = busy)
            listed.isEmpty() && !installed.isRefreshing -> SetPill(
                "Try again",
                onClick = { PluginRepository.refreshRepository(installed.manifestUrl) },
                enabled = enabled,
            )
        }
    }
    if (listed.isEmpty()) return
    if (!grouped) {
        Spacer(Modifier.height(12.dp))
        ProviderPills(listed)
        return
    }
    var adultConfirmed by rememberSaveable { mutableStateOf(false) }
    var askAge by rememberSaveable { mutableStateOf(false) }
    listed.inGroups().forEach { (group, members) ->
        val closed = group == ProviderGroup.Hentai && !adultConfirmed && members.none { it.enabled }
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp, bottom = if (closed) 0.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                group.title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
            Text(
                if (group == ProviderGroup.Hentai) "18+, ${onCount(members)}" else onCount(members),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
            if (closed) SetPill("Show", onClick = { askAge = true }, locked = true)
        }
        if (!closed) ProviderPills(members)
    }
    if (askAge) AdultProvidersSheet(onConfirm = { adultConfirmed = true }, onDismiss = { askAge = false })
}

private fun onCount(providers: List<PluginScraper>): String =
    providers.count { it.enabled }.let { if (it == 0) "all off" else "$it on" }

@Composable
private fun ProviderSetHeader(title: String, detail: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = entryHeadingStyle,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
        }
        action()
    }
}

/** How many providers a long list shows before the rest are asked for. The ones that are on always show. */
private const val PROVIDERS_SHOWN = 10

@Composable
private fun ProviderPills(providers: List<PluginScraper>) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll || providers.size <= PROVIDERS_SHOWN + 2) providers
    else providers.filterIndexed { index, provider -> index < PROVIDERS_SHOWN || provider.enabled }
    FlowRow(
        Modifier.fillMaxWidth().animateContentSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEach { ProviderPill(it) }
        if (shown.size < providers.size) {
            Box(
                Modifier.clip(CircleShape).clickable(role = Role.Button) { showAll = true }
                    .heightIn(min = 40.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${providers.size - shown.size} more",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = openPageDetailColor,
                )
            }
        }
    }
    val failed = providers.filter { it.downloadErrorMessage != null }
    if (failed.isNotEmpty()) ErrorText("Couldn’t turn on ${failed.joinToString { it.name }}. Tap to try again.")
}

@Composable
private fun ProviderPill(provider: PluginScraper) {
    val colors = MaterialTheme.nuvio.colors
    val content = when {
        provider.enabled -> colors.background
        provider.downloadErrorMessage != null -> MaterialTheme.colorScheme.error
        else -> colors.textPrimary
    }
    Row(
        Modifier.clip(CircleShape)
            .background(if (provider.enabled) colors.textPrimary else openPageFrosted)
            .toggleable(
                value = provider.enabled,
                enabled = !provider.isInstalling,
                role = Role.Switch,
                onValueChange = { PluginRepository.toggleScraper(provider.id, it) },
            )
            .heightIn(min = 40.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (provider.isInstalling) NuvioLoadingIndicator(color = content, size = 14.dp)
        Text(provider.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = content)
    }
}

@Composable
private fun ChoicePill(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) =
    SetPill(label, onClick = onClick, filled = selected, enabled = enabled)

@Composable
private fun SetPill(
    label: String,
    onClick: () -> Unit,
    filled: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    locked: Boolean = false,
) {
    val colors = MaterialTheme.nuvio.colors
    val content = if (filled && !busy) colors.background else colors.textPrimary
    Row(
        Modifier.alpha(if (enabled || busy) 1f else 0.5f).clip(CircleShape)
            .background(if (filled && !busy) colors.textPrimary else openPageFrosted)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .heightIn(min = 42.dp).widthIn(min = 64.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (locked) Icon(Icons.Rounded.Lock, contentDescription = null, tint = content, modifier = Modifier.size(15.dp))
        if (busy) {
            NuvioLoadingIndicator(color = content, size = 18.dp)
        } else {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = content)
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 10.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

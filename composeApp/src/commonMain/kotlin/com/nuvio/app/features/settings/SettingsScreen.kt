package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.core.ui.isLiquidGlassNativeTabBarSupported
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListAuthUiState
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.debrid.DebridSettings
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsUiState
import com.nuvio.app.features.home.HomeCatalogSettingsItem
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.mal.MalAuthSettings
import com.nuvio.app.features.mal.MalAuthUiState
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsUiState
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.player.AndroidLibmpvVideoOutput
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsUiState
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesUiState
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_page_root
import org.jetbrains.compose.resources.stringResource

private fun SettingsPage.isEnabledByPolicy(): Boolean =
    when (this) {
        SettingsPage.About -> AppFeaturePolicy.aboutPageEnabled
        else -> true
    }

@Composable
private fun settingsPageTitles(): Map<SettingsPage, String> {
    val titles = mutableMapOf<SettingsPage, String>()
    for (page in SettingsPage.entries) {
        titles[page] = stringResource(page.titleRes)
    }
    return titles
}

@Composable
private fun watchPartyRow(onClick: () -> Unit): (() -> Unit)? {
    val available by PartyRepository.available.collectAsStateWithLifecycle()
    return onClick.takeIf { available }
}

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    rootActionRequests: Flow<Unit> = emptyFlow(),
    initialPageName: String = SettingsPage.Root.name,
    requestedPageName: String? = null,
    onRequestedPageConsumed: () -> Unit = {},
    rootActionsEnabled: Boolean = true,
    onNavigatePage: ((pageName: String, title: String) -> Unit)? = null,
    onExternalBack: (() -> Unit)? = null,
    showInternalHeader: Boolean = true,
    onSwitchProfile: (() -> Unit)? = null,
    onWatchPartyClick: () -> Unit = {},
    onHomescreenClick: () -> Unit = {},
    onMetaScreenClick: () -> Unit = {},
    onContinueWatchingClick: () -> Unit = {},
    onAddonsClick: () -> Unit = {},
    onPluginsClick: () -> Unit = {},
    onDownloadsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onAboutClick: () -> Unit = {},
    onPrivacyPolicyClick: () -> Unit = {},
    onLicensesAttributionsClick: () -> Unit = {},
    onCheckForUpdatesClick: (() -> Unit)? = null,
    onTestUpdateBannerClick: (() -> Unit)? = null,
    onCollectionsClick: () -> Unit = {},
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val watchPartyRowClick = watchPartyRow(onWatchPartyClick)
        val playerSettingsUiState by remember {
            PlayerSettingsRepository.ensureLoaded()
            PlayerSettingsRepository.uiState
        }.collectAsStateWithLifecycle()

        val selectedTheme by remember {
            ThemeSettingsRepository.ensureLoaded()
            ThemeSettingsRepository.selectedTheme
        }.collectAsStateWithLifecycle()
        val amoledEnabled by remember { ThemeSettingsRepository.amoledEnabled }.collectAsStateWithLifecycle()
        val liquidGlassNativeTabBarEnabled by remember {
            ThemeSettingsRepository.liquidGlassNativeTabBarEnabled
        }.collectAsStateWithLifecycle()
        val useNativeNavigation = LocalUseNativeNavigation.current
        val liquidGlassNativeTabBarSupported = remember(useNativeNavigation) {
            !useNativeNavigation && isLiquidGlassNativeTabBarSupported()
        }
        val selectedAppLanguage by remember { ThemeSettingsRepository.selectedAppLanguage }.collectAsStateWithLifecycle()
        val navBarStyle by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
        val appIconState by remember {
            AppIconRepository.ensureLoaded()
            AppIconRepository.state
        }.collectAsStateWithLifecycle()
        val appIconScope = rememberCoroutineScope()
        val onAppIconSelected: (AppIconOption) -> Unit = { icon ->
            appIconScope.launch { AppIconRepository.select(icon) }
        }
        val tmdbSettings by remember {
            TmdbSettingsRepository.ensureLoaded()
            TmdbSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val mdbListSettings by remember {
            MdbListSettingsRepository.ensureLoaded()
            MdbListSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val debridSettings by remember {
            DebridSettingsRepository.ensureLoaded()
            DebridSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val aniListAuthUiState by remember {
            AniListAuthRepository.ensureLoaded()
            AniListAuthRepository.uiState
        }.collectAsStateWithLifecycle()
        val malAuthUiState by remember {
            MalAuthSettings.ensureLoaded()
            MalAuthSettings.uiState
        }.collectAsStateWithLifecycle()
        val trackingSettingsUiState by remember {
            TrackingSettingsRepository.ensureLoaded()
            TrackingSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val incognitoModeEnabled by remember {
            IncognitoModeRepository.ensureLoaded()
            IncognitoModeRepository.enabled
        }.collectAsStateWithLifecycle()
        val addonsUiState by remember {
            AddonRepository.initialize()
            AddonRepository.uiState
        }.collectAsStateWithLifecycle()
        val homescreenCatalogRefreshKey = remember(addonsUiState.addons) {
            val enabledAddons = addonsUiState.addons.enabledAddons()
            val allManifestsSettled = enabledAddons.isNotEmpty() &&
                enabledAddons.none { it.isRefreshing }
            if (!allManifestsSettled) return@remember emptyList<String>()
            enabledAddons.mapNotNull { addon ->
                val manifest = addon.manifest ?: return@mapNotNull null
                buildString {
                    append(manifest.transportUrl)
                    append(':')
                    append(manifest.catalogs.joinToString(separator = ",") { catalog ->
                        "${catalog.type}:${catalog.id}:${catalog.extra.count { it.isRequired }}"
                    })
                }
            }
        }
        val homescreenSettingsUiState by remember {
            HomeCatalogSettingsRepository.snapshot()
            HomeCatalogSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val collections by CollectionRepository.collections.collectAsStateWithLifecycle()
        val metaScreenSettingsUiState by remember {
            MetaScreenSettingsRepository.ensureLoaded()
            MetaScreenSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val continueWatchingPreferencesUiState by remember {
            ContinueWatchingPreferencesRepository.ensureLoaded()
            ContinueWatchingPreferencesRepository.uiState
        }.collectAsStateWithLifecycle()
        val posterCardStyleUiState by remember {
            PosterCardStyleRepository.ensureLoaded()
            PosterCardStyleRepository.uiState
        }.collectAsStateWithLifecycle()
        val episodeReleaseNotificationsUiState by remember {
            EpisodeReleaseNotificationsRepository.ensureLoaded()
            EpisodeReleaseNotificationsRepository.uiState
        }.collectAsStateWithLifecycle()
        val profileSettingsState by remember {
            ProfileRepository.state
        }.collectAsStateWithLifecycle()

        LaunchedEffect(homescreenCatalogRefreshKey) {
            if (homescreenCatalogRefreshKey.isEmpty()) return@LaunchedEffect
            HomeCatalogSettingsRepository.syncCatalogs(addonsUiState.addons.enabledAddons())
        }

        LaunchedEffect(Unit) {
            CollectionRepository.initialize()
        }

        LaunchedEffect(collections) {
            HomeCatalogSettingsRepository.syncCollections(collections)
        }

        val initialPage = remember(initialPageName) {
            runCatching { SettingsPage.valueOf(initialPageName) }
                .getOrDefault(SettingsPage.Root)
                .takeIf { it.isEnabledByPolicy() }
                ?: SettingsPage.Root
        }
        var currentPage by rememberSaveable(initialPageName) { mutableStateOf(initialPage.name) }
        val scrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val pageTitles = settingsPageTitles()
        val page = remember(currentPage) {
            runCatching { SettingsPage.valueOf(currentPage) }
                .getOrDefault(SettingsPage.Root)
                .takeIf { it.isEnabledByPolicy() }
                ?: SettingsPage.Root
        }
        val previousPage = page.previousPage()

        fun openPage(targetPage: SettingsPage) {
            if (!targetPage.isEnabledByPolicy()) return
            val externalNavigator = onNavigatePage
            if (externalNavigator == null) {
                currentPage = targetPage.name
                return
            }
            if (targetPage == SettingsPage.Root && onExternalBack != null) {
                onExternalBack()
                return
            }
            externalNavigator(
                targetPage.name,
                pageTitles.getValue(targetPage),
            )
        }

        fun navigateBack() {
            val parentPage = previousPage ?: run {
                // At the root page there's no parent to pop to; exit back to whoever opened us
                // (e.g. the Profile screen) when an external-back handler was supplied.
                onExternalBack?.invoke()
                return
            }
            if (onNavigatePage != null && onExternalBack != null) {
                onExternalBack()
            } else {
                currentPage = parentPage.name
            }
        }

        val openHomescreen = if (onNavigatePage != null) {
            { openPage(SettingsPage.Homescreen) }
        } else {
            onHomescreenClick
        }
        val openMetaScreen = if (onNavigatePage != null) {
            { openPage(SettingsPage.MetaScreen) }
        } else {
            onMetaScreenClick
        }
        val openContinueWatching = if (onNavigatePage != null) {
            { openPage(SettingsPage.ContinueWatching) }
        } else {
            onContinueWatchingClick
        }
        val openAddons = if (onNavigatePage != null) {
            { openPage(SettingsPage.Addons) }
        } else {
            onAddonsClick
        }
        val openPlugins = if (onNavigatePage != null) {
            { openPage(SettingsPage.Plugins) }
        } else {
            onPluginsClick
        }
        val openAccount = if (onNavigatePage != null) {
            { openPage(SettingsPage.Account) }
        } else {
            onAccountClick
        }
        val openAbout = if (onNavigatePage != null) {
            { openPage(SettingsPage.About) }
        } else {
            onAboutClick
        }
        val openPrivacyPolicy = if (onNavigatePage != null) {
            { openPage(SettingsPage.PrivacyPolicy) }
        } else {
            onPrivacyPolicyClick
        }
        val openLicensesAttributions = if (onNavigatePage != null) {
            { openPage(SettingsPage.LicensesAttributions) }
        } else {
            onLicensesAttributionsClick
        }

        LaunchedEffect(page, currentPage) {
            if (page.name != currentPage) {
                currentPage = page.name
            }
        }

        LaunchedEffect(rootActionRequests, rootActionsEnabled, page) {
            rootActionRequests.collect {
                if (!rootActionsEnabled) return@collect
                val pageToOpen = page.previousPage()
                if (pageToOpen != null) {
                    navigateBack()
                } else {
                    scrollToTopRequests.tryEmit(Unit)
                }
            }
        }

        LaunchedEffect(requestedPageName, rootActionsEnabled) {
            val requestedPage = requestedPageName ?: return@LaunchedEffect
            val targetPage = runCatching { SettingsPage.valueOf(requestedPage) }.getOrNull()
            if (targetPage == null || !targetPage.isEnabledByPolicy()) {
                onRequestedPageConsumed()
                return@LaunchedEffect
            }
            if (!rootActionsEnabled) return@LaunchedEffect
            openPage(targetPage)
            onRequestedPageConsumed()
        }

        PlatformBackHandler(
            enabled = if (previousPage != null) {
                rootActionsEnabled || onExternalBack != null
            } else {
                onExternalBack != null
            },
            onBack = ::navigateBack,
        )

        // The page's own search takes the corner that the app's search button floats over.
        LocalNuvioNavBarScrollState.current?.let { navBar ->
            DisposableEffect(navBar) {
                navBar.settingsShown = true
                onDispose { navBar.settingsShown = false }
            }
        }

        if (page != SettingsPage.ProfileCustomization) SettingsBackdrop()
        if (page == SettingsPage.ProfileCustomization) {
            com.nuvio.app.features.profiles.ProfileEditScreen(
                profile = profileSettingsState.activeProfile,
                onBack = ::navigateBack,
                onSaved = ::navigateBack,
                showHeader = showInternalHeader,
            )
        } else if (maxWidth >= 768.dp) {
            TabletSettingsScreen(
                page = page,
                scrollToTopRequests = scrollToTopRequests,
                onPageChange = ::openPage,
                onNavigateBack = ::navigateBack,
                showInternalHeader = showInternalHeader,
                canExitToParent = onExternalBack != null,
                showLoadingOverlay = playerSettingsUiState.showLoadingOverlay,
                holdToSpeedEnabled = playerSettingsUiState.holdToSpeedEnabled,
                holdToSpeedValue = playerSettingsUiState.holdToSpeedValue,
                touchGesturesEnabled = playerSettingsUiState.touchGesturesEnabled,
                preferredAudioLanguage = playerSettingsUiState.preferredAudioLanguage,
                secondaryPreferredAudioLanguage = playerSettingsUiState.secondaryPreferredAudioLanguage,
                preferredSubtitleLanguage = playerSettingsUiState.preferredSubtitleLanguage,
                secondaryPreferredSubtitleLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
                streamReuseLastLinkEnabled = playerSettingsUiState.streamReuseLastLinkEnabled,
                streamReuseLastLinkCacheHours = playerSettingsUiState.streamReuseLastLinkCacheHours,
                androidPlaybackEngine = playerSettingsUiState.androidPlaybackEngine,
                androidLibmpvVideoOutput = playerSettingsUiState.androidLibmpvVideoOutput,
                androidLibmpvHardwareDecodingEnabled = playerSettingsUiState.androidLibmpvHardwareDecodingEnabled,
                androidLibmpvYuv420pEnabled = playerSettingsUiState.androidLibmpvYuv420pEnabled,
                decoderPriority = playerSettingsUiState.decoderPriority,
                mapDV7ToHevc = playerSettingsUiState.mapDV7ToHevc,
                tunnelingEnabled = playerSettingsUiState.tunnelingEnabled,
                useLibass = playerSettingsUiState.useLibass,
                libassRenderScale = playerSettingsUiState.libassRenderScale,
                rememberLastProfileEnabled = profileSettingsState.rememberLastProfileEnabled,
                selectedTheme = selectedTheme,
                onThemeSelected = ThemeSettingsRepository::setTheme,
                amoledEnabled = amoledEnabled,
                onAmoledToggle = ThemeSettingsRepository::setAmoled,
                liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                onLiquidGlassNativeTabBarToggle = ThemeSettingsRepository::setLiquidGlassNativeTabBar,
                appIconState = appIconState,
                onAppIconSelected = onAppIconSelected,
                onAppIconFailureDismissed = AppIconRepository::clearFailure,
                selectedAppLanguage = selectedAppLanguage,
                onAppLanguageSelected = ThemeSettingsRepository::setAppLanguage,
                navBarStyle = navBarStyle,
                onNavBarStyleSelected = ThemeSettingsRepository::setNavBarStyle,
                episodeReleaseNotificationsUiState = episodeReleaseNotificationsUiState,
                tmdbSettings = tmdbSettings,
                mdbListSettings = mdbListSettings,
                debridSettings = debridSettings,
                aniListAuthUiState = aniListAuthUiState,
                malAuthUiState = malAuthUiState,
                trackingSettingsUiState = trackingSettingsUiState,
                incognitoModeEnabled = incognitoModeEnabled,
                onIncognitoModeChanged = IncognitoModeRepository::setEnabled,
                dataSaverEnabled = playerSettingsUiState.dataSaverEnabled,
                homescreenHeroEnabled = homescreenSettingsUiState.heroEnabled,
                homescreenShowCatalogType = homescreenSettingsUiState.showCatalogType,
                homescreenHideUnreleasedContent = homescreenSettingsUiState.hideUnreleasedContent,
                homescreenItems = homescreenSettingsUiState.items,
                metaScreenSettingsUiState = metaScreenSettingsUiState,
                continueWatchingPreferencesUiState = continueWatchingPreferencesUiState,
                posterCardStyleUiState = posterCardStyleUiState,
                onSwitchProfile = onSwitchProfile,
                onWatchPartyClick = watchPartyRowClick,
                onDownloadsClick = onDownloadsClick,
                onAboutClick = openAbout,
                onPrivacyPolicyClick = openPrivacyPolicy,
                onLicensesAttributionsClick = openLicensesAttributions,
                onCheckForUpdatesClick = onCheckForUpdatesClick,
                onTestUpdateBannerClick = onTestUpdateBannerClick,
                onCollectionsClick = onCollectionsClick,
            )
        } else {
            MobileSettingsScreen(
                page = page,
                scrollToTopRequests = scrollToTopRequests,
                onPageChange = ::openPage,
                onNavigateBack = ::navigateBack,
                showLoadingOverlay = playerSettingsUiState.showLoadingOverlay,
                holdToSpeedEnabled = playerSettingsUiState.holdToSpeedEnabled,
                holdToSpeedValue = playerSettingsUiState.holdToSpeedValue,
                touchGesturesEnabled = playerSettingsUiState.touchGesturesEnabled,
                preferredAudioLanguage = playerSettingsUiState.preferredAudioLanguage,
                secondaryPreferredAudioLanguage = playerSettingsUiState.secondaryPreferredAudioLanguage,
                preferredSubtitleLanguage = playerSettingsUiState.preferredSubtitleLanguage,
                secondaryPreferredSubtitleLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
                streamReuseLastLinkEnabled = playerSettingsUiState.streamReuseLastLinkEnabled,
                streamReuseLastLinkCacheHours = playerSettingsUiState.streamReuseLastLinkCacheHours,
                androidPlaybackEngine = playerSettingsUiState.androidPlaybackEngine,
                androidLibmpvVideoOutput = playerSettingsUiState.androidLibmpvVideoOutput,
                androidLibmpvHardwareDecodingEnabled = playerSettingsUiState.androidLibmpvHardwareDecodingEnabled,
                androidLibmpvYuv420pEnabled = playerSettingsUiState.androidLibmpvYuv420pEnabled,
                decoderPriority = playerSettingsUiState.decoderPriority,
                mapDV7ToHevc = playerSettingsUiState.mapDV7ToHevc,
                tunnelingEnabled = playerSettingsUiState.tunnelingEnabled,
                useLibass = playerSettingsUiState.useLibass,
                libassRenderScale = playerSettingsUiState.libassRenderScale,
                rememberLastProfileEnabled = profileSettingsState.rememberLastProfileEnabled,
                selectedTheme = selectedTheme,
                onThemeSelected = ThemeSettingsRepository::setTheme,
                amoledEnabled = amoledEnabled,
                onAmoledToggle = ThemeSettingsRepository::setAmoled,
                liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                onLiquidGlassNativeTabBarToggle = ThemeSettingsRepository::setLiquidGlassNativeTabBar,
                appIconState = appIconState,
                onAppIconSelected = onAppIconSelected,
                onAppIconFailureDismissed = AppIconRepository::clearFailure,
                selectedAppLanguage = selectedAppLanguage,
                onAppLanguageSelected = ThemeSettingsRepository::setAppLanguage,
                navBarStyle = navBarStyle,
                onNavBarStyleSelected = ThemeSettingsRepository::setNavBarStyle,
                episodeReleaseNotificationsUiState = episodeReleaseNotificationsUiState,
                tmdbSettings = tmdbSettings,
                mdbListSettings = mdbListSettings,
                debridSettings = debridSettings,
                aniListAuthUiState = aniListAuthUiState,
                malAuthUiState = malAuthUiState,
                trackingSettingsUiState = trackingSettingsUiState,
                incognitoModeEnabled = incognitoModeEnabled,
                onIncognitoModeChanged = IncognitoModeRepository::setEnabled,
                dataSaverEnabled = playerSettingsUiState.dataSaverEnabled,
                homescreenHeroEnabled = homescreenSettingsUiState.heroEnabled,
                homescreenShowCatalogType = homescreenSettingsUiState.showCatalogType,
                homescreenHideUnreleasedContent = homescreenSettingsUiState.hideUnreleasedContent,
                homescreenItems = homescreenSettingsUiState.items,
                metaScreenSettingsUiState = metaScreenSettingsUiState,
                continueWatchingPreferencesUiState = continueWatchingPreferencesUiState,
                posterCardStyleUiState = posterCardStyleUiState,
                onSwitchProfile = onSwitchProfile,
                onWatchPartyClick = watchPartyRowClick,
                onHomescreenClick = openHomescreen,
                onMetaScreenClick = openMetaScreen,
                onContinueWatchingClick = openContinueWatching,
                onAddonsClick = openAddons,
                onPluginsClick = openPlugins,
                onDownloadsClick = onDownloadsClick,
                onAccountClick = openAccount,
                onAboutClick = openAbout,
                onPrivacyPolicyClick = openPrivacyPolicy,
                onLicensesAttributionsClick = openLicensesAttributions,
                onCheckForUpdatesClick = onCheckForUpdatesClick,
                onTestUpdateBannerClick = onTestUpdateBannerClick,
                onCollectionsClick = onCollectionsClick,
            )
        }
    }
}

@Composable
private fun MobileSettingsScreen(
    page: SettingsPage,
    scrollToTopRequests: Flow<Unit>,
    onPageChange: (SettingsPage) -> Unit,
    onNavigateBack: () -> Unit,
    showLoadingOverlay: Boolean,
    holdToSpeedEnabled: Boolean,
    holdToSpeedValue: Float,
    touchGesturesEnabled: Boolean,
    preferredAudioLanguage: String,
    secondaryPreferredAudioLanguage: String?,
    preferredSubtitleLanguage: String,
    secondaryPreferredSubtitleLanguage: String?,
    streamReuseLastLinkEnabled: Boolean,
    streamReuseLastLinkCacheHours: Int,
    androidPlaybackEngine: AndroidPlaybackEngine,
    androidLibmpvVideoOutput: AndroidLibmpvVideoOutput,
    androidLibmpvHardwareDecodingEnabled: Boolean,
    androidLibmpvYuv420pEnabled: Boolean,
    decoderPriority: Int,
    mapDV7ToHevc: Boolean,
    tunnelingEnabled: Boolean,
    useLibass: Boolean,
    libassRenderScale: String,
    rememberLastProfileEnabled: Boolean,
    selectedTheme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit,
    amoledEnabled: Boolean,
    onAmoledToggle: (Boolean) -> Unit,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    onLiquidGlassNativeTabBarToggle: (Boolean) -> Unit,
    appIconState: AppIconSettingsState,
    onAppIconSelected: (AppIconOption) -> Unit,
    onAppIconFailureDismissed: () -> Unit,
    selectedAppLanguage: AppLanguage,
    onAppLanguageSelected: (AppLanguage) -> Unit,
    navBarStyle: NavBarStyle,
    onNavBarStyleSelected: (NavBarStyle) -> Unit,
    episodeReleaseNotificationsUiState: EpisodeReleaseNotificationsUiState,
    tmdbSettings: TmdbSettings,
    mdbListSettings: MdbListSettings,
    debridSettings: DebridSettings,
    aniListAuthUiState: AniListAuthUiState,
    malAuthUiState: MalAuthUiState,
    trackingSettingsUiState: TrackingSettingsUiState,
    incognitoModeEnabled: Boolean,
    onIncognitoModeChanged: (Boolean) -> Unit,
    dataSaverEnabled: Boolean,
    homescreenHeroEnabled: Boolean,
    homescreenShowCatalogType: Boolean,
    homescreenHideUnreleasedContent: Boolean,
    homescreenItems: List<HomeCatalogSettingsItem>,
    metaScreenSettingsUiState: MetaScreenSettingsUiState,
    continueWatchingPreferencesUiState: ContinueWatchingPreferencesUiState,
    posterCardStyleUiState: PosterCardStyleUiState,
    onSwitchProfile: (() -> Unit)? = null,
    onWatchPartyClick: (() -> Unit)? = null,
    onHomescreenClick: () -> Unit = {},
    onMetaScreenClick: () -> Unit = {},
    onContinueWatchingClick: () -> Unit = {},
    onAddonsClick: () -> Unit = {},
    onPluginsClick: () -> Unit = {},
    onDownloadsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onAboutClick: () -> Unit = {},
    onPrivacyPolicyClick: () -> Unit = {},
    onLicensesAttributionsClick: () -> Unit = {},
    onCheckForUpdatesClick: (() -> Unit)? = null,
    onTestUpdateBannerClick: (() -> Unit)? = null,
    onCollectionsClick: () -> Unit = {},
) {
    val saveableStateHolder = rememberSaveableStateHolder()
    saveableStateHolder.SaveableStateProvider(page.name) {
        if (page == SettingsPage.SupportersContributors) {
            SupportersContributorsPage(onBack = onNavigateBack)
            return@SaveableStateProvider
        }
        val search = rememberSettingsSearchState()
        val listState = rememberLazyListState()
        val searchListState = rememberLazyListState()
        val searchEntries = settingsSearchEntries(
            pluginsEnabled = AppFeaturePolicy.pluginsEnabled,
            aboutPageEnabled = AppFeaturePolicy.aboutPageEnabled,
            accountDeletionEnabled = AppFeaturePolicy.accountDeletionEnabled,
            personalMediaAddonCopyEnabled = AppFeaturePolicy.personalMediaAddonCopyEnabled,
            liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
            switchProfileAvailable = onSwitchProfile != null,
            checkForUpdatesAvailable = onCheckForUpdatesClick != null,
        )

        fun openSearchTarget(target: SettingsSearchTarget) {
            when (target) {
                is SettingsSearchTarget.Page -> when (target.page) {
                    SettingsPage.Account -> onAccountClick()
                    SettingsPage.About -> {
                        if (AppFeaturePolicy.aboutPageEnabled) {
                            onAboutClick()
                        }
                    }
                    SettingsPage.PrivacyPolicy -> onPrivacyPolicyClick()
                    SettingsPage.LicensesAttributions -> onLicensesAttributionsClick()
                    SettingsPage.ContinueWatching -> onContinueWatchingClick()
                    SettingsPage.Addons -> onAddonsClick()
                    SettingsPage.Plugins -> {
                        if (AppFeaturePolicy.pluginsEnabled) {
                            onPluginsClick()
                        }
                    }
                    SettingsPage.Homescreen -> onHomescreenClick()
                    SettingsPage.MetaScreen -> onMetaScreenClick()
                    else -> onPageChange(target.page)
                }
                SettingsSearchTarget.Downloads -> onDownloadsClick()
                SettingsSearchTarget.Collections -> onCollectionsClick()
                SettingsSearchTarget.SwitchProfile -> onSwitchProfile?.invoke()
                SettingsSearchTarget.CheckForUpdates -> onCheckForUpdatesClick?.invoke()
            }
        }

        LaunchedEffect(scrollToTopRequests) {
            scrollToTopRequests.collect {
                listState.animateScrollToItem(0)
            }
        }

        PlatformBackHandler(enabled = search.active, onBack = search::close)
        SettingsPageList(
            listState = if (search.hasQuery) searchListState else listState,
            header = {
                if (search.active) {
                    SettingsSearchHeader(search)
                } else {
                    OpenPageHeader(title = stringResource(page.titleRes), onBack = onNavigateBack, titleMaxLines = 2) {
                        SettingsHeaderActions(
                            onWatchPartyClick = onWatchPartyClick.takeIf { page == SettingsPage.Root },
                            onSearchClick = search::open,
                        )
                    }
                }
            },
        ) {
            if (search.hasQuery) {
                settingsSearchResults(search.query, searchEntries, isTablet = false, onTargetClick = ::openSearchTarget)
                return@SettingsPageList
            }
            when (page) {
                SettingsPage.Root,
                SettingsPage.YourSpace,
                SettingsPage.WatchSettings,
                SettingsPage.Personalize,
                SettingsPage.Services,
                SettingsPage.SystemSettings,
                SettingsPage.Anivio,
                SettingsPage.AboutSettings -> {
                    settingsRootContent(
                        isTablet = false,
                        sectionPage = page,
                        onSectionClick = onPageChange,
                        incognitoModeEnabled = incognitoModeEnabled,
                        onIncognitoModeChanged = onIncognitoModeChanged,
                        dataSaverEnabled = dataSaverEnabled,
                        onDataSaverChanged = PlayerSettingsRepository::setDataSaverEnabled,
                        onAboutClick = onAboutClick,
                        onPrivacyPolicyClick = onPrivacyPolicyClick,
                        onLicensesAttributionsClick = onLicensesAttributionsClick,
                        onCheckForUpdatesClick = onCheckForUpdatesClick,
                        onTestUpdateBannerClick = onTestUpdateBannerClick,
                        onDownloadsClick = onDownloadsClick,
                        onAccountClick = onAccountClick,
                        onSwitchProfileClick = onSwitchProfile,
                        onWatchPartyClick = onWatchPartyClick,
                        showAboutPage = AppFeaturePolicy.aboutPageEnabled,
                    )
                }
                SettingsPage.ProfileCustomization -> Unit
                SettingsPage.ProfileSharing -> profileSharingSettingsContent(isTablet = false)
                SettingsPage.Account -> accountSettingsContent(
                    isTablet = false,
                    onPageClick = onPageChange,
                )
                SettingsPage.About -> {
                    if (AppFeaturePolicy.aboutPageEnabled) {
                        aboutContent(isTablet = false)
                    }
                }
                SettingsPage.SupportersContributors -> Unit
                SettingsPage.PrivacyPolicy -> privacyPolicyContent(
                    isTablet = false,
                )
                SettingsPage.LicensesAttributions -> licensesAttributionsContent(
                    isTablet = false,
                )
                SettingsPage.Playback -> playbackSettingsHubContent(isTablet = false, onPageClick = onPageChange)
                SettingsPage.PlaybackPlayer,
                SettingsPage.PlaybackLanguages,
                SettingsPage.PlaybackSubtitles,
                SettingsPage.PlaybackStreams,
                SettingsPage.PlaybackAutoPlay,
                SettingsPage.PlaybackVideo,
                SettingsPage.PlaybackBuffer,
                SettingsPage.PlaybackSkip,
                SettingsPage.PlaybackUpNext,
                SettingsPage.PlaybackP2p -> playbackSettingsContent(
                    isTablet = false,
                    activePage = page,
                    showLoadingOverlay = showLoadingOverlay,
                    holdToSpeedEnabled = holdToSpeedEnabled,
                    holdToSpeedValue = holdToSpeedValue,
                    touchGesturesEnabled = touchGesturesEnabled,
                    preferredAudioLanguage = preferredAudioLanguage,
                    secondaryPreferredAudioLanguage = secondaryPreferredAudioLanguage,
                    preferredSubtitleLanguage = preferredSubtitleLanguage,
                    secondaryPreferredSubtitleLanguage = secondaryPreferredSubtitleLanguage,
                    streamReuseLastLinkEnabled = streamReuseLastLinkEnabled,
                    streamReuseLastLinkCacheHours = streamReuseLastLinkCacheHours,
                    androidPlaybackEngine = androidPlaybackEngine,
                    androidLibmpvVideoOutput = androidLibmpvVideoOutput,
                    androidLibmpvHardwareDecodingEnabled = androidLibmpvHardwareDecodingEnabled,
                    androidLibmpvYuv420pEnabled = androidLibmpvYuv420pEnabled,
                    decoderPriority = decoderPriority,
                    mapDV7ToHevc = mapDV7ToHevc,
                    tunnelingEnabled = tunnelingEnabled,
                    useLibass = useLibass,
                    libassRenderScale = libassRenderScale,
                )
                SettingsPage.Streams -> streamsSettingsContent(
                    isTablet = false,
                )
                SettingsPage.Reader -> readerSettingsContent(
                    isTablet = false,
                )
                SettingsPage.Appearance,
                SettingsPage.Layout -> appearanceSettingsContent(
                    isTablet = false,
                    layoutOnly = page == SettingsPage.Layout,
                    selectedTheme = selectedTheme,
                    onThemeSelected = onThemeSelected,
                    amoledEnabled = amoledEnabled,
                    onAmoledToggle = onAmoledToggle,
                    liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                    liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                    onLiquidGlassNativeTabBarToggle = onLiquidGlassNativeTabBarToggle,
                    appIconState = appIconState,
                    onAppIconSelected = onAppIconSelected,
                    onAppIconFailureDismissed = onAppIconFailureDismissed,
                    selectedAppLanguage = selectedAppLanguage,
                    onAppLanguageSelected = onAppLanguageSelected,
                    selectedNavBarStyle = navBarStyle,
                    onNavBarStyleSelected = onNavBarStyleSelected,
                    onHomescreenClick = onHomescreenClick,
                    onMetaScreenClick = onMetaScreenClick,
                    onStreamsClick = { onPageChange(SettingsPage.Streams) },
                    onCollectionsClick = onCollectionsClick,
                    onContinueWatchingClick = onContinueWatchingClick,
                    onPosterCustomizationClick = { onPageChange(SettingsPage.PosterCustomization) },
                )
                SettingsPage.Advanced -> advancedSettingsContent(
                    isTablet = false,
                    rememberLastProfileEnabled = rememberLastProfileEnabled,
                )
                SettingsPage.Notifications -> notificationsSettingsContent(
                    isTablet = false,
                    uiState = episodeReleaseNotificationsUiState,
                )
                SettingsPage.ContinueWatching -> continueWatchingSettingsContent(
                    isTablet = false,
                    isVisible = continueWatchingPreferencesUiState.isVisible,
                    style = continueWatchingPreferencesUiState.style,
                    upNextFromFurthestEpisode = continueWatchingPreferencesUiState.upNextFromFurthestEpisode,
                    useEpisodeThumbnails = continueWatchingPreferencesUiState.useEpisodeThumbnails,
                    showUnairedNextUp = continueWatchingPreferencesUiState.showUnairedNextUp,
                    blurNextUp = continueWatchingPreferencesUiState.blurNextUp,
                    showResumePromptOnLaunch = continueWatchingPreferencesUiState.showResumePromptOnLaunch,
                    sortMode = continueWatchingPreferencesUiState.sortMode,
                    clickAction = continueWatchingPreferencesUiState.clickAction,
                    showPremieres = continueWatchingPreferencesUiState.showPremieres,
                )
                SettingsPage.PosterCustomization -> posterCustomizationSettingsContent(
                    isTablet = false,
                    uiState = posterCardStyleUiState,
                )
                SettingsPage.ContentDiscovery -> contentDiscoveryContent(
                    isTablet = false,
                    showPluginsEntry = AppFeaturePolicy.pluginsEnabled,
                    onAddonsClick = onAddonsClick,
                    onPluginsClick = onPluginsClick,
                )
                SettingsPage.Addons -> addonsSettingsContent()
                SettingsPage.Plugins -> if (AppFeaturePolicy.pluginsEnabled) pluginsSettingsContent() else addonsSettingsContent()
                SettingsPage.Homescreen -> homescreenSettingsContent(
                    isTablet = false,
                    heroEnabled = homescreenHeroEnabled,
                    showCatalogType = homescreenShowCatalogType,
                    hideUnreleasedContent = homescreenHideUnreleasedContent,
                    items = homescreenItems,
                )
                SettingsPage.MetaScreen -> metaScreenSettingsContent(
                    isTablet = false,
                    uiState = metaScreenSettingsUiState,
                )
                SettingsPage.Integrations -> integrationsContent(
                    isTablet = false,
                    onTmdbClick = { onPageChange(SettingsPage.TmdbEnrichment) },
                    onMdbListClick = { onPageChange(SettingsPage.MdbListRatings) },
                    onDebridClick = { onPageChange(SettingsPage.Debrid) },
                )
                SettingsPage.TmdbEnrichment -> tmdbSettingsContent(
                    isTablet = false,
                    settings = tmdbSettings,
                )
                SettingsPage.MdbListRatings -> mdbListSettingsContent(
                    isTablet = false,
                    settings = mdbListSettings,
                )
                SettingsPage.Debrid -> debridSettingsContent(
                    isTablet = false,
                    settings = debridSettings,
                )
                SettingsPage.TraktAuthentication -> trackingSettingsContent(
                    isTablet = false,
                    aniListUiState = aniListAuthUiState,
                    malUiState = malAuthUiState,
                    settingsUiState = trackingSettingsUiState,
                )
            }
        }
    }
}

@Composable
private fun TabletSettingsScreen(
    page: SettingsPage,
    scrollToTopRequests: Flow<Unit>,
    onPageChange: (SettingsPage) -> Unit,
    onNavigateBack: () -> Unit,
    showInternalHeader: Boolean,
    canExitToParent: Boolean,
    showLoadingOverlay: Boolean,
    holdToSpeedEnabled: Boolean,
    holdToSpeedValue: Float,
    touchGesturesEnabled: Boolean,
    preferredAudioLanguage: String,
    secondaryPreferredAudioLanguage: String?,
    preferredSubtitleLanguage: String,
    secondaryPreferredSubtitleLanguage: String?,
    streamReuseLastLinkEnabled: Boolean,
    streamReuseLastLinkCacheHours: Int,
    androidPlaybackEngine: AndroidPlaybackEngine,
    androidLibmpvVideoOutput: AndroidLibmpvVideoOutput,
    androidLibmpvHardwareDecodingEnabled: Boolean,
    androidLibmpvYuv420pEnabled: Boolean,
    decoderPriority: Int,
    mapDV7ToHevc: Boolean,
    tunnelingEnabled: Boolean,
    useLibass: Boolean,
    libassRenderScale: String,
    rememberLastProfileEnabled: Boolean,
    selectedTheme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit,
    amoledEnabled: Boolean,
    onAmoledToggle: (Boolean) -> Unit,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    onLiquidGlassNativeTabBarToggle: (Boolean) -> Unit,
    appIconState: AppIconSettingsState,
    onAppIconSelected: (AppIconOption) -> Unit,
    onAppIconFailureDismissed: () -> Unit,
    selectedAppLanguage: AppLanguage,
    onAppLanguageSelected: (AppLanguage) -> Unit,
    navBarStyle: NavBarStyle,
    onNavBarStyleSelected: (NavBarStyle) -> Unit,
    episodeReleaseNotificationsUiState: EpisodeReleaseNotificationsUiState,
    tmdbSettings: TmdbSettings,
    mdbListSettings: MdbListSettings,
    debridSettings: DebridSettings,
    aniListAuthUiState: AniListAuthUiState,
    malAuthUiState: MalAuthUiState,
    trackingSettingsUiState: TrackingSettingsUiState,
    incognitoModeEnabled: Boolean,
    onIncognitoModeChanged: (Boolean) -> Unit,
    dataSaverEnabled: Boolean,
    homescreenHeroEnabled: Boolean,
    homescreenShowCatalogType: Boolean,
    homescreenHideUnreleasedContent: Boolean,
    homescreenItems: List<HomeCatalogSettingsItem>,
    metaScreenSettingsUiState: MetaScreenSettingsUiState,
    continueWatchingPreferencesUiState: ContinueWatchingPreferencesUiState,
    posterCardStyleUiState: PosterCardStyleUiState,
    onSwitchProfile: (() -> Unit)? = null,
    onWatchPartyClick: (() -> Unit)? = null,
    onDownloadsClick: () -> Unit = {},
    onAboutClick: () -> Unit = {},
    onPrivacyPolicyClick: () -> Unit = {},
    onLicensesAttributionsClick: () -> Unit = {},
    onCheckForUpdatesClick: (() -> Unit)? = null,
    onTestUpdateBannerClick: (() -> Unit)? = null,
    onCollectionsClick: () -> Unit = {},
) {
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.General.name) }
    val activeCategory = SettingsCategory.valueOf(selectedCategory)
    val statusBarPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topOffset = max(statusBarPadding + 24.dp, 48.dp) + 64.dp

    LaunchedEffect(page) {
        if (page.opensInlineOnTablet) {
            selectedCategory = page.category.name
        }
    }

    fun openInlinePage(page: SettingsPage) {
        selectedCategory = page.category.name
        onPageChange(page)
    }

    val saveableStateHolder = rememberSaveableStateHolder()

    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(top = topOffset, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(Res.string.compose_settings_page_root),
                modifier = Modifier.padding(start = 28.dp, end = 24.dp, bottom = 16.dp).heightIn(min = 48.dp).wrapContentHeight(),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.nuvio.colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            SettingsProfileHeader(onSwitchProfile, Modifier.padding(bottom = 16.dp))
            Column(Modifier.selectableGroup()) {
                SettingsCategory.entries.forEach { category ->
                    SettingsSidebarItem(
                        label = stringResource(category.labelRes),
                        icon = category.icon,
                        selected = category == activeCategory,
                        onClick = {
                            selectedCategory = category.name
                            if (page != SettingsPage.Root) {
                                onPageChange(SettingsPage.Root)
                            }
                        },
                    )
                }
            }
        }

        saveableStateHolder.SaveableStateProvider(page.name) {
            if (page == SettingsPage.SupportersContributors) {
                SupportersContributorsPage(onBack = onNavigateBack, topPadding = topOffset)
                return@SaveableStateProvider
            }
            val search = rememberSettingsSearchState()
            val searchEntries = settingsSearchEntries(
                pluginsEnabled = AppFeaturePolicy.pluginsEnabled,
                aboutPageEnabled = AppFeaturePolicy.aboutPageEnabled,
                accountDeletionEnabled = AppFeaturePolicy.accountDeletionEnabled,
                personalMediaAddonCopyEnabled = AppFeaturePolicy.personalMediaAddonCopyEnabled,
                liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                switchProfileAvailable = onSwitchProfile != null,
                checkForUpdatesAvailable = onCheckForUpdatesClick != null,
            )

            fun openSearchTarget(target: SettingsSearchTarget) {
                when (target) {
                    is SettingsSearchTarget.Page -> {
                        if (target.page.isEnabledByPolicy()) {
                            openInlinePage(target.page)
                        }
                    }
                    SettingsSearchTarget.Downloads -> onDownloadsClick()
                    SettingsSearchTarget.Collections -> onCollectionsClick()
                    SettingsSearchTarget.SwitchProfile -> onSwitchProfile?.invoke()
                    SettingsSearchTarget.CheckForUpdates -> onCheckForUpdatesClick?.invoke()
                }
            }

            val listState = rememberLazyListState()
            val searchListState = rememberLazyListState()
            val bottomOverlayPadding = LocalNuvioBottomNavigationOverlayPadding.current
            LaunchedEffect(scrollToTopRequests) {
                scrollToTopRequests.collect {
                    listState.animateScrollToItem(0)
                }
            }
            PlatformBackHandler(enabled = search.active, onBack = search::close)
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.nuvio.colors.textPrimary) {
                LazyColumn(
                    state = if (search.hasQuery) searchListState else listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        top = topOffset,
                        end = 40.dp,
                        bottom = 40.dp + bottomOverlayPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(SettingsGroupSpace),
                ) {
                    item(key = "settings-header") {
                        if (search.active) {
                            SettingsSearchHeader(search, belowStatusBar = false)
                        } else {
                            TabletPageHeader(
                                title = when {
                                    !showInternalHeader -> ""
                                    page == SettingsPage.Root -> stringResource(activeCategory.labelRes)
                                    else -> stringResource(page.titleRes)
                                },
                                showBack = showInternalHeader && (page.previousPage() != null || canExitToParent),
                                onBack = onNavigateBack,
                            ) {
                                SettingsHeaderActions(
                                    onWatchPartyClick = onWatchPartyClick.takeIf { page == SettingsPage.Root },
                                    onSearchClick = search::open,
                                )
                            }
                        }
                    }
                    if (search.hasQuery) {
                        settingsSearchResults(search.query, searchEntries, isTablet = true, onTargetClick = ::openSearchTarget)
                        return@LazyColumn
                    }
                    when (page) {
                        SettingsPage.Root,
                        SettingsPage.YourSpace,
                        SettingsPage.WatchSettings,
                        SettingsPage.Personalize,
                        SettingsPage.Services,
                        SettingsPage.SystemSettings,
                        SettingsPage.Anivio,
                        SettingsPage.AboutSettings -> {
                            settingsRootContent(
                                isTablet = true,
                                sectionPage = page,
                                onSectionClick = ::openInlinePage,
                                incognitoModeEnabled = incognitoModeEnabled,
                                onIncognitoModeChanged = onIncognitoModeChanged,
                                dataSaverEnabled = dataSaverEnabled,
                                onDataSaverChanged = PlayerSettingsRepository::setDataSaverEnabled,
                                onAboutClick = { openInlinePage(SettingsPage.About) },
                                onPrivacyPolicyClick = { openInlinePage(SettingsPage.PrivacyPolicy) },
                                onLicensesAttributionsClick = { openInlinePage(SettingsPage.LicensesAttributions) },
                                onCheckForUpdatesClick = onCheckForUpdatesClick,
                                onTestUpdateBannerClick = onTestUpdateBannerClick,
                                onDownloadsClick = onDownloadsClick,
                                onAccountClick = { openInlinePage(SettingsPage.Account) },
                                onSwitchProfileClick = onSwitchProfile,
                                onWatchPartyClick = onWatchPartyClick,
                                showAccountSection = activeCategory == SettingsCategory.Account,
                                showGeneralSection = activeCategory == SettingsCategory.General,
                                showAboutSection = activeCategory == SettingsCategory.About,
                                showAdvancedSection = activeCategory == SettingsCategory.Advanced,
                                showAboutPage = AppFeaturePolicy.aboutPageEnabled,
                            )
                        }
                        SettingsPage.ProfileCustomization -> Unit
                        SettingsPage.ProfileSharing -> profileSharingSettingsContent(isTablet = true)
                        SettingsPage.Account -> accountSettingsContent(
                            isTablet = true,
                            onPageClick = ::openInlinePage,
                        )
                        SettingsPage.About -> {
                            if (AppFeaturePolicy.aboutPageEnabled) {
                                aboutContent(isTablet = true)
                            }
                        }
                        SettingsPage.SupportersContributors -> Unit
                        SettingsPage.PrivacyPolicy -> privacyPolicyContent(
                            isTablet = true,
                        )
                        SettingsPage.LicensesAttributions -> licensesAttributionsContent(
                            isTablet = true,
                        )
                        SettingsPage.Playback -> playbackSettingsHubContent(isTablet = true, onPageClick = ::openInlinePage)
                        SettingsPage.PlaybackPlayer,
                        SettingsPage.PlaybackLanguages,
                        SettingsPage.PlaybackSubtitles,
                        SettingsPage.PlaybackStreams,
                        SettingsPage.PlaybackAutoPlay,
                        SettingsPage.PlaybackVideo,
                        SettingsPage.PlaybackBuffer,
                        SettingsPage.PlaybackSkip,
                        SettingsPage.PlaybackUpNext,
                        SettingsPage.PlaybackP2p -> playbackSettingsContent(
                            isTablet = true,
                            activePage = page,
                            showLoadingOverlay = showLoadingOverlay,
                            holdToSpeedEnabled = holdToSpeedEnabled,
                            holdToSpeedValue = holdToSpeedValue,
                            touchGesturesEnabled = touchGesturesEnabled,
                            preferredAudioLanguage = preferredAudioLanguage,
                            secondaryPreferredAudioLanguage = secondaryPreferredAudioLanguage,
                            preferredSubtitleLanguage = preferredSubtitleLanguage,
                            secondaryPreferredSubtitleLanguage = secondaryPreferredSubtitleLanguage,
                            streamReuseLastLinkEnabled = streamReuseLastLinkEnabled,
                            streamReuseLastLinkCacheHours = streamReuseLastLinkCacheHours,
                            androidPlaybackEngine = androidPlaybackEngine,
                            androidLibmpvVideoOutput = androidLibmpvVideoOutput,
                            androidLibmpvHardwareDecodingEnabled = androidLibmpvHardwareDecodingEnabled,
                            androidLibmpvYuv420pEnabled = androidLibmpvYuv420pEnabled,
                            decoderPriority = decoderPriority,
                            mapDV7ToHevc = mapDV7ToHevc,
                            tunnelingEnabled = tunnelingEnabled,
                            useLibass = useLibass,
                            libassRenderScale = libassRenderScale,
                        )
                        SettingsPage.Streams -> streamsSettingsContent(
                            isTablet = true,
                        )
                        SettingsPage.Reader -> readerSettingsContent(
                            isTablet = true,
                        )
                        SettingsPage.Appearance,
                        SettingsPage.Layout -> appearanceSettingsContent(
                            isTablet = true,
                            layoutOnly = page == SettingsPage.Layout,
                            selectedTheme = selectedTheme,
                            onThemeSelected = onThemeSelected,
                            amoledEnabled = amoledEnabled,
                            onAmoledToggle = onAmoledToggle,
                            liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                            liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                            onLiquidGlassNativeTabBarToggle = onLiquidGlassNativeTabBarToggle,
                            appIconState = appIconState,
                            onAppIconSelected = onAppIconSelected,
                            onAppIconFailureDismissed = onAppIconFailureDismissed,
                            selectedAppLanguage = selectedAppLanguage,
                            onAppLanguageSelected = onAppLanguageSelected,
                            selectedNavBarStyle = navBarStyle,
                            onNavBarStyleSelected = onNavBarStyleSelected,
                            onHomescreenClick = { openInlinePage(SettingsPage.Homescreen) },
                            onMetaScreenClick = { openInlinePage(SettingsPage.MetaScreen) },
                            onStreamsClick = { openInlinePage(SettingsPage.Streams) },
                            onCollectionsClick = onCollectionsClick,
                            onContinueWatchingClick = { openInlinePage(SettingsPage.ContinueWatching) },
                            onPosterCustomizationClick = { openInlinePage(SettingsPage.PosterCustomization) },
                        )
                        SettingsPage.Advanced -> advancedSettingsContent(
                            isTablet = true,
                            rememberLastProfileEnabled = rememberLastProfileEnabled,
                        )
                        SettingsPage.Notifications -> notificationsSettingsContent(
                            isTablet = true,
                            uiState = episodeReleaseNotificationsUiState,
                        )
                        SettingsPage.ContinueWatching -> continueWatchingSettingsContent(
                            isTablet = true,
                            isVisible = continueWatchingPreferencesUiState.isVisible,
                            style = continueWatchingPreferencesUiState.style,
                            upNextFromFurthestEpisode = continueWatchingPreferencesUiState.upNextFromFurthestEpisode,
                            useEpisodeThumbnails = continueWatchingPreferencesUiState.useEpisodeThumbnails,
                            showUnairedNextUp = continueWatchingPreferencesUiState.showUnairedNextUp,
                            blurNextUp = continueWatchingPreferencesUiState.blurNextUp,
                            showResumePromptOnLaunch = continueWatchingPreferencesUiState.showResumePromptOnLaunch,
                            sortMode = continueWatchingPreferencesUiState.sortMode,
                            clickAction = continueWatchingPreferencesUiState.clickAction,
                            showPremieres = continueWatchingPreferencesUiState.showPremieres,
                        )
                        SettingsPage.PosterCustomization -> posterCustomizationSettingsContent(
                            isTablet = true,
                            uiState = posterCardStyleUiState,
                        )
                        SettingsPage.ContentDiscovery -> contentDiscoveryContent(
                            isTablet = true,
                            showPluginsEntry = AppFeaturePolicy.pluginsEnabled,
                            onAddonsClick = { openInlinePage(SettingsPage.Addons) },
                            onPluginsClick = { openInlinePage(SettingsPage.Plugins) },
                        )
                        SettingsPage.Addons -> addonsSettingsContent()
                        SettingsPage.Plugins -> if (AppFeaturePolicy.pluginsEnabled) pluginsSettingsContent() else addonsSettingsContent()
                        SettingsPage.Homescreen -> homescreenSettingsContent(
                            isTablet = true,
                            heroEnabled = homescreenHeroEnabled,
                            showCatalogType = homescreenShowCatalogType,
                            hideUnreleasedContent = homescreenHideUnreleasedContent,
                            items = homescreenItems,
                        )
                        SettingsPage.MetaScreen -> metaScreenSettingsContent(
                            isTablet = true,
                            uiState = metaScreenSettingsUiState,
                        )
                        SettingsPage.Integrations -> integrationsContent(
                            isTablet = true,
                            onTmdbClick = { onPageChange(SettingsPage.TmdbEnrichment) },
                            onMdbListClick = { onPageChange(SettingsPage.MdbListRatings) },
                            onDebridClick = { onPageChange(SettingsPage.Debrid) },
                        )
                        SettingsPage.TmdbEnrichment -> tmdbSettingsContent(
                            isTablet = true,
                            settings = tmdbSettings,
                        )
                        SettingsPage.MdbListRatings -> mdbListSettingsContent(
                            isTablet = true,
                            settings = mdbListSettings,
                        )
                        SettingsPage.Debrid -> debridSettingsContent(
                            isTablet = true,
                            settings = debridSettings,
                        )
                        SettingsPage.TraktAuthentication -> trackingSettingsContent(
                            isTablet = true,
                            aniListUiState = aniListAuthUiState,
                            malUiState = malAuthUiState,
                            settingsUiState = trackingSettingsUiState,
                        )
                    }
                }
            }
        }
    }
}

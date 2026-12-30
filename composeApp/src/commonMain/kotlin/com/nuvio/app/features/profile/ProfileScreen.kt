package com.nuvio.app.features.profile

import com.nuvio.app.core.ui.wheelScrolls
import com.nuvio.app.isDesktop
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.DisposableEffect
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.fadeUnderHeader
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.anilist.AniListAnimeStatistics
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.ProfileMeshBackground
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListStatisticsRepository
import com.nuvio.app.features.anilist.NotificationsBellIcon
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.membership.ProfileBackgroundRepository
import com.nuvio.app.features.membership.ProfileBackgroundSelection
import com.nuvio.app.features.membership.resolveProfileBackground
import com.nuvio.app.features.profile.components.CLOCK_AVATAR_SIZE
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.profile.components.WatchClock
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.ProfileBackgroundAppearanceRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.SupporterProfileLabel
import com.nuvio.app.features.profiles.parseHexColor
import com.nuvio.app.features.profiles.profileBackgroundOverlayAlpha
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Profile dashboard: identity, activity heatmap, lifetime totals and watch-habit analytics.
 */
@Composable
fun ProfileScreen(
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenStats: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    topChromePadding: Dp? = null,
) {
    val uiState by ProfileStatsRepository.uiState.collectAsStateWithLifecycle()
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val activeProfile = profileState.activeProfile
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val memberAccess by remember {
        MemberAccessRepository.ensureStarted()
        MemberAccessRepository.access
    }.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        ProfileBackgroundRepository.ensureLoaded()
        ProfileStatsRepository.start()
        AniListAuthRepository.ensureLoaded()
        AniListStatisticsRepository.refresh()
        AvatarRepository.refreshAvatars()
    }
    LaunchedEffect(activeProfile?.profileIndex) {
        activeProfile?.profileIndex?.let(ProfileBackgroundAppearanceRepository::ensureLoaded)
    }

    var showShareCard by rememberSaveable { mutableStateOf(false) }

    val aniListConnected by AniListAuthRepository.isAuthenticated.collectAsStateWithLifecycle()
    val aniStats by AniListStatisticsRepository.uiState.collectAsStateWithLifecycle()

    // Keeps the place on the profile while the share page is open.
    val pages = rememberSaveableStateHolder()
    if (showShareCard) {
        ProfileShareScreen(stats = uiState.stats, onBack = { showShareCard = false }, modifier = modifier)
    } else {
        pages.SaveableStateProvider("profile") {
            ProfilePage(
                uiState = uiState,
                name = activeProfile?.name?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.profile_you),
                taste = aniStats.statistics?.anime?.takeIf { uiState.aniListConnected },
                backdrop = { ProfilePageBackdrop() },
                avatar = {
                    ActiveProfileMiniAvatar(profile = activeProfile, avatars = avatars, selected = false, size = CLOCK_AVATAR_SIZE)
                },
                supporterLabel = { SupporterProfileLabel(memberAccess.tier, openPageDetailColor) },
                onBack = onBack,
                onOpenSettings = onOpenSettings,
                onOpenNotifications = onOpenNotifications.takeIf { aniListConnected },
                onShare = { showShareCard = true },
                onOpenStats = onOpenStats,
                modifier = modifier,
                topPadding = topChromePadding,
            )
        }
    }
}

/** The page itself. Its opening is a clock: the avatar inside a day's ring of bars, one for every half hour. */
@Composable
internal fun ProfilePage(
    uiState: ProfileStatsUiState,
    name: String,
    taste: AniListAnimeStatistics?,
    backdrop: @Composable () -> Unit,
    avatar: @Composable () -> Unit,
    supporterLabel: @Composable () -> Unit,
    onBack: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
    onOpenNotifications: (() -> Unit)?,
    onShare: () -> Unit,
    onOpenStats: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Where the page starts, when it isn't right under the status bar. */
    topPadding: Dp? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    val stats = uiState.stats
    val listState = rememberLazyListState()
    // The Settings button takes the corner that the app's search button floats over.
    LocalNuvioNavBarScrollState.current?.let { navBar ->
        DisposableEffect(navBar) {
            navBar.profilePageShown = true
            onDispose { navBar.profilePageShown = false }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().wheelScrolls(listState)) {
        backdrop()
        // A PC window has room for the clock and the totals beside the activity.
        val sideBySide = isDesktop && maxWidth >= 980.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = if (sideBySide) 1180.dp else 720.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().then(if (topPadding != null) Modifier.padding(top = topPadding) else Modifier.statusBarsPadding())
                    .padding(start = 8.dp, end = if (onBack == null) 16.dp else OpenPagePadding, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), tint = colors.textPrimary)
                    }
                }
                Spacer(Modifier.weight(1f))
                // Beside the bell, Share is in a pill. Alone, it is a round button like the one in the corner.
                Row(
                    Modifier.clip(CircleShape).background(openPageFrosted)
                        .padding(horizontal = if (onOpenNotifications != null) 4.dp else 0.dp),
                ) {
                    if (onOpenNotifications != null) {
                        IconButton(onOpenNotifications) { NotificationsBellIcon(tint = colors.textPrimary) }
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Rounded.IosShare, stringResource(Res.string.profile_share), tint = colors.textPrimary)
                    }
                }
                if (onOpenSettings != null) {
                    IconButton(onOpenSettings, Modifier.clip(CircleShape).background(openPageFrosted)) {
                        Icon(Icons.Rounded.Settings, stringResource(Res.string.compose_settings_page_root), tint = colors.textPrimary)
                    }
                }
            }
            if (!uiState.isReady) {
                Box(Modifier.fillMaxWidth().padding(vertical = 160.dp), contentAlignment = Alignment.Center) { NuvioLoadingIndicator() }
            } else if (sideBySide) {
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(0.42f).fillMaxHeight().verticalScroll(rememberScrollState())
                            .padding(bottom = nuvioSafeBottomPadding(24.dp)),
                    ) {
                        ProfileClock(stats.hourHistogram, name, avatar, supporterLabel)
                        Totals(stats.totals, uiState.aniListConnected)
                    }
                    LazyColumn(
                        Modifier.weight(0.58f).fillMaxHeight().fadeUnderHeader(listState),
                        state = listState,
                        contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(24.dp)),
                    ) { profileDetails(stats, taste, onOpenStats) }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().fadeUnderHeader(listState),
                    state = listState,
                    contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(24.dp)),
                ) {
                    item("clock") { ProfileClock(stats.hourHistogram, name, avatar, supporterLabel) }
                    item("totals") { Totals(stats.totals, uiState.aniListConnected) }
                    profileDetails(stats, taste, onOpenStats)
                }
            }
        }
    }
}

@Composable
private fun ProfileClock(
    hours: List<Int>,
    name: String,
    avatar: @Composable () -> Unit,
    supporterLabel: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        WatchClock(hours, avatar = avatar)
        Text(
            name, Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, lineHeight = 44.sp),
            fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        supporterLabel()
    }
}

private fun LazyListScope.profileDetails(stats: ProfileStats, taste: AniListAnimeStatistics?, onOpenStats: (() -> Unit)?) {
    item("activity") {
        val weeks = (stats.heatmap.size + 6) / 7
        SectionHeading(
            stringResource(Res.string.profile_activity),
            if (weeks > 0) stringResource(Res.string.profile_last_weeks, weeks) else null,
        )
        ActivityGrid(stats.heatmap.map { it.intensity }, Modifier.padding(horizontal = OpenPagePadding))
    }
    item("week") { WeekBars(stats.weekdayHistogram) }
    if (taste != null && taste.genres.isNotEmpty()) item("taste") { Taste(taste) }
    if (onOpenStats != null) {
        item("stats") {
            Row(
                Modifier.padding(top = 16.dp).fillMaxWidth().clickable(role = Role.Button, onClick = onOpenStats)
                    .padding(horizontal = OpenPagePadding, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.profile_detailed_stats), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary,
                )
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.nuvio.colors.textPrimary)
            }
        }
    }
}

/** The profile's own banner, blurred over the whole page, or its colors when it has none. */
@Composable
internal fun ProfilePageBackdrop() {
    val profile = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile
    val access by MemberAccessRepository.access.collectAsStateWithLifecycle()
    val catalog by ProfileBackgroundRepository.catalog.collectAsStateWithLifecycle()
    val brightness by ProfileBackgroundAppearanceRepository.brightness.collectAsStateWithLifecycle()
    val url = when (val selection = profile?.let { resolveProfileBackground(it, access.entitlements) }) {
        is ProfileBackgroundSelection.Custom -> selection.url
        is ProfileBackgroundSelection.Catalog -> catalog.firstOrNull { it.id == selection.id }?.landscapeImageUrl
        null -> null
    }
    val image = rememberArtworkBackdrop(url)
    if (image != null) {
        val veil = remember(image) { textVeilFor(image) }
        ArtworkBackdrop(image = image, veil = { maxOf(veil, profileBackgroundOverlayAlpha(brightness) * 0.6f) })
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ProfileMeshBackground(
                profileColor = remember(profile?.avatarColorHex) { profile?.avatarColorHex?.let(::parseHexColor) ?: Color(0xFF1E88E5) },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
    }
}

@Composable
internal fun SectionHeading(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = OpenPagePadding, top = 30.dp, bottom = 14.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
    }
}

/** A number with what it counts under it. */
@Composable
internal fun BigNumber(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 28.sp, lineHeight = 34.sp),
            fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1,
        )
        Text(label, style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Totals(totals: ProfileTotals, aniListConnected: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 26.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row {
            BigNumber(groupThousands(totals.episodesWatched.toLong()), stringResource(Res.string.profile_episodes), Modifier.weight(1f))
            BigNumber(formatDaysCompact(totals.minutesWatched / 1440.0), stringResource(Res.string.profile_days), Modifier.weight(1f))
            BigNumber(groupThousands(totals.seriesCompleted.toLong()), stringResource(Res.string.profile_completed), Modifier.weight(1f))
        }
        Row {
            BigNumber(groupThousands(totals.seriesTouched.toLong()), stringResource(Res.string.profile_series), Modifier.weight(1f))
            BigNumber(groupThousands(totals.activeDays.toLong()), stringResource(Res.string.profile_active_days), Modifier.weight(1f))
            BigNumber("${(totals.completionRate * 100).toInt()}%", stringResource(Res.string.profile_completion), Modifier.weight(1f))
        }
        if (!aniListConnected) {
            Text(
                stringResource(Res.string.profile_connect_anilist), Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor, textAlign = TextAlign.Center,
            )
        }
    }
}

/** One column for each week, oldest first, with today outlined. */
@Composable
private fun ActivityGrid(intensities: List<Int>, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        intensities.chunked(7).forEachIndexed { week, days ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEachIndexed { day, intensity ->
                    val today = week * 7 + day == intensities.lastIndex
                    Box(
                        Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(4.dp))
                            .background(ink.copy(alpha = if (intensity <= 0) 0.1f else (0.22f + 0.19f * intensity).coerceAtMost(1f)))
                            .then(if (today) Modifier.border(1.5.dp, ink, RoundedCornerShape(4.dp)) else Modifier),
                    )
                }
            }
        }
    }
}

private val WEEKDAYS = listOf(
    Res.string.profile_monday, Res.string.profile_tuesday, Res.string.profile_wednesday, Res.string.profile_thursday,
    Res.string.profile_friday, Res.string.profile_saturday, Res.string.profile_sunday,
)

@Composable
private fun WeekBars(histogram: List<Int>) {
    val colors = MaterialTheme.nuvio.colors
    val most = histogram.maxOrNull() ?: 0
    val peak = if (most > 0) histogram.indexOf(most) else -1
    SectionHeading(
        stringResource(Res.string.profile_week),
        WEEKDAYS.getOrNull(peak)?.let { stringResource(Res.string.profile_week_peak, stringResource(it)) },
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding), verticalAlignment = Alignment.Bottom) {
        histogram.forEachIndexed { index, count ->
            Column(
                Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val share = if (most > 0) count.toFloat() / most else 0f
                Box(
                    Modifier.size(16.dp, 16.dp + 66.dp * share).clip(CircleShape)
                        .background(if (index == peak) ClockLight else colors.textPrimary.copy(alpha = 0.42f)),
                )
                Text(
                    WEEKDAYS.getOrNull(index)?.let { stringResource(it) }.orEmpty().take(1),
                    style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary.copy(alpha = if (index == peak) 1f else 0.8f),
                )
            }
        }
    }
}

@Composable
private fun Taste(anime: AniListAnimeStatistics) {
    val colors = MaterialTheme.nuvio.colors
    val genres = anime.genres.sortedByDescending { it.count }.take(5)
    val most = genres.maxOf { it.count }.coerceAtLeast(1)
    SectionHeading(stringResource(Res.string.profile_taste))
    Column(Modifier.padding(horizontal = OpenPagePadding), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        genres.forEach { genre ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    genre.genre.orEmpty(), Modifier.width(118.dp), style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(colors.textPrimary.copy(alpha = 0.14f))) {
                    Box(
                        Modifier.fillMaxWidth(genre.count.toFloat() / most).fillMaxHeight().clip(CircleShape).background(colors.textPrimary),
                    )
                }
                Text(
                    "${genre.count}", Modifier.width(44.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = colors.textPrimary, textAlign = TextAlign.End, maxLines = 1,
                )
            }
        }
    }
    val studio = anime.studios.maxByOrNull { it.count }?.studio?.name
    FlowRow(
        Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (studio != null) StatPill(stringResource(Res.string.profile_top_studio, studio))
        if (anime.meanScore > 0) StatPill(stringResource(Res.string.profile_mean_score, oneDecimal(anime.meanScore)))
    }
}

@Composable
internal fun StatPill(text: String, count: Int? = null) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    Row(
        Modifier.clip(CircleShape).background(openPageFrosted).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(text, style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold, color = ink)
        if (count != null) {
            Text("$count", style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.6f))
        }
    }
}

internal fun formatDaysCompact(days: Double): String =
    if (days >= 10 || days == 0.0) groupThousands(days.toLong()) else oneDecimal(days)

/** 1284 as "1,284". */
internal fun groupThousands(value: Long): String =
    value.toString().reversed().chunked(3).joinToString(",").reversed()

/** Common-safe one-decimal formatter (no java.util / String.format). */
internal fun oneDecimal(value: Double): String {
    val scaled = kotlin.math.round(value * 10).toLong()
    val whole = scaled / 10
    val frac = kotlin.math.abs(scaled % 10)
    return "$whole.$frac"
}

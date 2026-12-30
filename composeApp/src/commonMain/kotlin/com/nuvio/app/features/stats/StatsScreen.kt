package com.nuvio.app.features.stats

import com.nuvio.app.core.ui.wheelScrolls
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.anilist.AniListAnimeStatistics
import com.nuvio.app.core.anilist.AniListScoreStat
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListConnectionMode
import com.nuvio.app.features.anilist.AniListStatisticsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profile.BigNumber
import com.nuvio.app.features.profile.ProfilePageBackdrop
import com.nuvio.app.features.profile.SectionHeading
import com.nuvio.app.features.profile.StatPill
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.profile.groupThousands
import com.nuvio.app.features.profile.oneDecimal
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.random.Random

private enum class StatsSource { ANILIST, ANIVIO }

/**
 * Top-level stats screen. A segmented toggle switches between AniList stats (fetched from AniList's
 * server-computed `User.statistics`) and Anivio stats (from the
 * local watched/library repositories).
 */
@Composable
fun StatsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    topChromePadding: Dp? = null,
) {
    val statsState by AniListStatisticsRepository.uiState.collectAsStateWithLifecycle()
    val aniListAuth by remember {
        AniListAuthRepository.ensureLoaded()
        AniListAuthRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val libraryState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()

    var sourceName by rememberSaveable { mutableStateOf(StatsSource.ANILIST.name) }
    val source = remember(sourceName) {
        runCatching { StatsSource.valueOf(sourceName) }.getOrDefault(StatsSource.ANILIST)
    }

    val aniListConnected = aniListAuth.mode == AniListConnectionMode.CONNECTED
    LaunchedEffect(aniListConnected) {
        if (aniListConnected) AniListStatisticsRepository.refresh()
    }
    val profile = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    PlatformBackHandler(enabled = true, onBack = onBack)

    StatsPage(
        anilist = statsState.statistics?.anime,
        connected = aniListConnected,
        loading = statsState.isLoading,
        error = statsState.errorMessage,
        anivio = AnivioStats(
            watched = watchedState.items.size,
            movies = watchedState.items.count { it.type == "movie" },
            saved = libraryState.sections.flatMap { it.items }.distinctBy { it.id }.size,
        ),
        showAniList = source == StatsSource.ANILIST,
        onShowAniList = { sourceName = (if (it) StatsSource.ANILIST else StatsSource.ANIVIO).name },
        backdrop = { ProfilePageBackdrop() },
        avatar = { ActiveProfileMiniAvatar(profile = profile, avatars = avatars, selected = false, size = HILL_AVATAR_SIZE) },
        onBack = onBack,
        modifier = modifier,
        topPadding = topChromePadding,
    )
}

/** What Anivio itself knows, without AniList. */
internal data class AnivioStats(val watched: Int, val movies: Int, val saved: Int)

@Composable
internal fun StatsPage(
    anilist: AniListAnimeStatistics?,
    connected: Boolean,
    loading: Boolean,
    error: String?,
    anivio: AnivioStats,
    showAniList: Boolean,
    onShowAniList: (Boolean) -> Unit,
    backdrop: @Composable () -> Unit,
    avatar: @Composable () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp? = null,
) {
    val listState = rememberLazyListState()
    Box(modifier.fillMaxSize().wheelScrolls(listState)) {
        backdrop()
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize()) {
            OpenPageHeader(title = stringResource(Res.string.stats_title), onBack = onBack, alwaysShowBack = true, topPadding = topPadding)
            OpenPageTabs(
                labels = listOf(stringResource(Res.string.stats_source_anilist), stringResource(Res.string.stats_source_anivio)),
                selectedIndex = if (showAniList) 0 else 1,
                onSelected = { onShowAniList(it == 0) },
            )
            LazyColumn(
                Modifier.fillMaxSize().fadeUnderHeader(listState),
                state = listState,
                contentPadding = PaddingValues(top = 16.dp, bottom = nuvioSafeBottomPadding(24.dp)),
            ) {
                when {
                    !showAniList -> anivioStats(anivio)
                    !connected -> item(key = "disconnected") { StatsMessage(stringResource(Res.string.stats_connect_anilist)) }
                    anilist != null && anilist.count > 0 -> aniListStats(anilist, avatar)
                    loading -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 96.dp), Alignment.Center) { NuvioLoadingIndicator() }
                    }
                    else -> item(key = "empty") { StatsMessage(error ?: stringResource(Res.string.stats_empty)) }
                }
            }
        }
    }
}

private fun LazyListScope.aniListStats(stats: AniListAnimeStatistics, avatar: @Composable () -> Unit) {
    item(key = "scores") {
        val hill = scoreHill(stats.scores)
        if (hill.any { it > 0 }) ScoreHill(hill, stats.meanScore, avatar)
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 18.dp)) {
            BigNumber(groupThousands(stats.count.toLong()), stringResource(Res.string.stats_titles), Modifier.weight(1f))
            BigNumber(groupThousands(stats.episodesWatched.toLong()), stringResource(Res.string.stats_episodes), Modifier.weight(1f))
            BigNumber(oneDecimal(stats.minutesWatched / 1440.0), stringResource(Res.string.stats_days), Modifier.weight(1f))
        }
    }
    if (stats.formats.isNotEmpty()) item(key = "formats") {
        SectionHeading(stringResource(Res.string.stats_section_formats))
        ShareBar(stats.formats.map { prettyFormat(it.format) to it.count })
    }
    if (stats.statuses.isNotEmpty()) item(key = "statuses") {
        SectionHeading(stringResource(Res.string.stats_section_status))
        ShareBar(stats.statuses.map { prettyStatus(it.status) to it.count })
    }
    // The last 12 years, oldest first.
    val years = stats.releaseYears.mapNotNull { year -> year.releaseYear?.let { it to year.count } }.sortedBy { it.first }.takeLast(12)
    if (years.isNotEmpty()) item(key = "years") {
        SectionHeading(stringResource(Res.string.stats_section_release_years))
        YearBars(years)
    }
    if (stats.genres.isNotEmpty()) item(key = "genres") {
        SectionHeading(stringResource(Res.string.stats_section_genres))
        GenreWords(stats.genres.sortedByDescending { it.count }.take(8).map { it.genre.orEmpty() to it.count })
    }
    if (stats.tags.isNotEmpty()) item(key = "tags") {
        SectionHeading(stringResource(Res.string.stats_section_tags))
        FlowRow(
            Modifier.padding(horizontal = OpenPagePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { stats.tags.take(8).forEach { StatPill(it.tag?.name.orEmpty(), it.count) } }
    }
    if (stats.studios.isNotEmpty()) item(key = "studios") {
        SectionHeading(stringResource(Res.string.stats_section_studios))
        Column(Modifier.padding(horizontal = OpenPagePadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            stats.studios.take(8).forEach { studio ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        studio.studio?.name.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        pluralStringResource(Res.plurals.stats_titles_count, studio.count, studio.count),
                        style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.anivioStats(stats: AnivioStats) {
    if (stats.watched == 0 && stats.saved == 0) {
        item(key = "anivio-empty") { StatsMessage(stringResource(Res.string.stats_empty)) }
        return
    }
    item(key = "anivio") {
        val series = stats.watched - stats.movies
        Column(Modifier.padding(horizontal = OpenPagePadding)) {
            Text(
                groupThousands(stats.watched.toLong()),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 64.sp, lineHeight = 70.sp),
                fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1,
            )
            Text(stringResource(Res.string.stats_watched_items), style = MaterialTheme.typography.bodyLarge, color = openPageDetailColor)
        }
        if (stats.watched > 0) {
            Spacer(Modifier.height(24.dp))
            ShareBar(
                listOf(
                    stringResource(Res.string.stats_series_watched) to series,
                    stringResource(Res.string.stats_movies_watched) to stats.movies,
                ).filter { it.second > 0 },
            )
        }
        Row(Modifier.padding(horizontal = OpenPagePadding, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            StatPill(stringResource(Res.string.stats_saved_items), stats.saved)
        }
    }
}

private const val HILL_AVATAR_SIZE = 44

/** How many titles got each score, from 10 to 100 in steps of ten. */
internal fun scoreHill(scores: List<AniListScoreStat>): List<Int> {
    val steps = IntArray(10)
    for (score in scores) {
        if (score.score > 0) steps[(score.score / 10f).roundToInt().coerceIn(1, 10) - 1] += score.count
    }
    return steps.toList()
}

private val HILL_STARS = Random(77).let { random ->
    List(26) { Offset(random.nextFloat(), random.nextFloat() * 0.62f) to 0.15f + random.nextFloat() * 0.4f }
}

/** The scores as a hill in the clock's light, with the person standing on the score they give most. */
@Composable
private fun ScoreHill(counts: List<Int>, meanScore: Double, avatar: @Composable () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val most = counts.max().coerceAtLeast(1)
    val peak = counts.indexOf(most)
    val description = stringResource(
        Res.string.stats_scores_description,
        counts.mapIndexedNotNull { index, count -> if (count > 0) "${(index + 1) * 10}: $count" else null }.joinToString(", "),
    )
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(272.dp)) {
            val step = (maxWidth - OpenPagePadding * 2) / counts.size
            val summit = 208.dp
            Canvas(Modifier.fillMaxSize()) {
                HILL_STARS.forEach { (place, alpha) ->
                    drawCircle(Color.White, 0.9.dp.toPx(), Offset(place.x * size.width, place.y * size.height), alpha)
                }
                val end = size.width
                fun x(index: Int) = OpenPagePadding.toPx() + step.toPx() * (index + 0.5f)
                fun y(count: Float) = size.height - summit.toPx() * count / most - 3.dp.toPx()
                val outline = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(0f, y(counts.first() * 0.5f))
                    val points = buildList {
                        counts.forEachIndexed { index, count -> add(Offset(x(index), y(count.toFloat()))) }
                        add(Offset(end, y(counts.last() * 0.6f)))
                    }
                    var last = Offset(0f, y(counts.first() * 0.5f))
                    for (point in points) {
                        val middle = (last.x + point.x) / 2
                        cubicTo(middle, last.y, middle, point.y, point.x, point.y)
                        last = point
                    }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(
                    outline,
                    Brush.verticalGradient(
                        0f to ClockLight, 0.45f to ClockLight.copy(alpha = 0.5f), 1f to ClockLight.copy(alpha = 0.08f),
                        startY = size.height - summit.toPx(), endY = size.height,
                    ),
                )
            }
            Box(
                Modifier.align(Alignment.BottomStart)
                    .offset(x = OpenPagePadding + step * (peak + 0.5f) - (HILL_AVATAR_SIZE / 2).dp, y = -(summit - 4.dp)),
            ) { avatar() }
            counts.forEachIndexed { index, count ->
                // Only where the hill is tall enough to hold the number.
                val height = summit * (count.toFloat() / most)
                if (height >= 34.dp) {
                    Text(
                        "$count",
                        Modifier.align(Alignment.BottomStart).offset(x = OpenPagePadding + step * index, y = -(height - 32.dp)).width(step),
                        style = MaterialTheme.nuvioTypeScale.labelSm, textAlign = TextAlign.Center, maxLines = 1,
                        color = if (count * 10 >= most * 6) colors.background else colors.textPrimary,
                    )
                }
            }
            // The number keeps to the side the hill leaves free.
            Column(
                Modifier.align(if (peak >= 4) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = OpenPagePadding),
                horizontalAlignment = if (peak >= 4) Alignment.Start else Alignment.End,
            ) {
                Text(
                    if (meanScore == meanScore.toLong().toDouble()) "${meanScore.toLong()}" else oneDecimal(meanScore),
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 60.sp, lineHeight = 64.sp),
                    fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 1,
                )
                Text(
                    stringResource(Res.string.stats_your_mean_score), style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = OpenPagePadding, top = 8.dp)) {
            counts.indices.forEach { index ->
                Text(
                    "${(index + 1) * 10}", Modifier.weight(1f), style = MaterialTheme.nuvioTypeScale.bodySm,
                    color = openPageDetailColor, textAlign = TextAlign.Center, maxLines = 1,
                )
            }
        }
    }
}

private val SHARE_ALPHAS = listOf(1f, 0.62f, 0.42f, 0.29f, 0.2f)

/** One bar cut into parts of a whole, biggest first, with each part named under it. */
@Composable
private fun ShareBar(parts: List<Pair<String, Int>>) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val shown = parts.filter { it.second > 0 }.sortedByDescending { it.second }
    if (shown.isEmpty()) return
    fun tint(index: Int) = ink.copy(alpha = SHARE_ALPHAS.getOrElse(index) { 0.14f })
    Column(Modifier.padding(horizontal = OpenPagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { index, (_, count) ->
                Box(Modifier.weight(count.toFloat()).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tint(index)))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEachIndexed { index, (label, count) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(tint(index)))
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                    Text(groupThousands(count.toLong()), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = ink)
                }
            }
        }
    }
}

@Composable
private fun YearBars(years: List<Pair<Int, Int>>) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val most = years.maxOf { it.second }.coerceAtLeast(1)
    val peak = years.indexOfFirst { it.second == most }
    Row(Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding), verticalAlignment = Alignment.Bottom) {
        years.forEachIndexed { index, (year, count) ->
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$year: $count" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (index == peak) Text("$count", style = MaterialTheme.nuvioTypeScale.labelSm, color = ink, maxLines = 1)
                Box(
                    Modifier.size(12.dp, 12.dp + 80.dp * (count.toFloat() / most)).clip(RoundedCornerShape(5.dp))
                        .background(if (index == peak) ClockLight else ink.copy(alpha = 0.42f)),
                )
                Text(
                    year.toString().takeLast(2), style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor, maxLines = 1,
                )
            }
        }
    }
}

/** Genres as words, bigger the more of them there is. */
@Composable
private fun GenreWords(genres: List<Pair<String, Int>>) {
    val ink = MaterialTheme.nuvio.colors.textPrimary
    val most = genres.maxOf { it.second }.coerceAtLeast(1)
    FlowRow(
        Modifier.padding(horizontal = OpenPagePadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        genres.forEach { (genre, count) ->
            val share = count.toFloat() / most
            val size = 17 + 18 * share
            Row(Modifier.alpha(0.62f + 0.38f * share)) {
                Text(
                    genre, style = MaterialTheme.typography.headlineLarge.copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp),
                    fontWeight = FontWeight.Bold, color = ink, maxLines = 1,
                )
                Text(
                    "$count", Modifier.padding(start = 4.dp, top = 2.dp), style = MaterialTheme.nuvioTypeScale.bodySm,
                    color = openPageDetailColor, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatsMessage(text: String) {
    Text(
        text, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 72.dp),
        style = MaterialTheme.typography.bodyLarge, color = openPageDetailColor, textAlign = TextAlign.Center,
    )
}

private fun prettyStatus(status: String?): String =
    status?.lowercase()?.replaceFirstChar { it.uppercase() }?.replace('_', ' ') ?: "—"

private fun prettyFormat(format: String?): String = when (format) {
    "TV", "OVA", "ONA" -> format
    "TV_SHORT" -> "TV short"
    else -> prettyStatus(format)
}

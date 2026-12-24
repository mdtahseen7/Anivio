package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.anime.AnimeEpisodeIds
import com.nuvio.app.features.anime.AnimeSeason
import com.nuvio.app.features.anime.label
import com.nuvio.app.features.anime.rememberAnimeEpisodeAnnotations
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.components.notOutYetLabel
import com.nuvio.app.features.details.isReleasedBy
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.compose_player_episode_code_episode_only
import nuvio.composeapp.generated.resources.compose_player_no_episodes_available
import nuvio.composeapp.generated.resources.compose_player_panel_episodes
import nuvio.composeapp.generated.resources.compose_player_panel_streams
import nuvio.composeapp.generated.resources.compose_player_playing
import nuvio.composeapp.generated.resources.details_episode_dub
import nuvio.composeapp.generated.resources.details_episode_filler
import nuvio.composeapp.generated.resources.details_episode_sub
import nuvio.composeapp.generated.resources.episodes_cd_watched
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PlayerEpisodesPanel(
    visible: Boolean,
    episodes: List<MetaVideo>,
    parentMetaType: String,
    parentMetaId: String,
    currentSeason: Int?,
    currentEpisode: Int?,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    blurUnwatchedEpisodes: Boolean,
    episodeStreamsState: EpisodeStreamsPanelState,
    onSeasonSelected: (Int) -> Unit,
    onEpisodeSelected: (MetaVideo) -> Unit,
    onEpisodeStreamFilterSelected: (String?) -> Unit,
    onEpisodeStreamSelected: (StreamItem, MetaVideo) -> Unit,
    onBackToEpisodes: () -> Unit,
    onReloadEpisodeStreams: () -> Unit,
    onDismiss: () -> Unit,
    animeEpisodeIds: AnimeEpisodeIds? = null,
    /** The seasons to choose from when each is a title of its own; [parentMetaId] is the chosen one. */
    animeSeasons: List<AnimeSeason> = emptyList(),
    isLoadingSeason: Boolean = false,
    onAnimeSeasonSelected: (AnimeSeason) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val showStreams = episodeStreamsState.showStreams && episodeStreamsState.selectedEpisode != null
    val panelTitle = stringResource(
        if (showStreams) Res.string.compose_player_panel_streams else Res.string.compose_player_panel_episodes,
    )
    PlayerSidePanel(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize().playerListPanelPadding().semantics { paneTitle = panelTitle }) {
            if (showStreams) {
                EpisodeStreamsPanelContent(
                    state = episodeStreamsState,
                    onFilterSelected = onEpisodeStreamFilterSelected,
                    onStreamSelected = onEpisodeStreamSelected,
                    onBack = onBackToEpisodes,
                    onReload = onReloadEpisodeStreams,
                    onDismiss = onDismiss,
                )
            } else {
                EpisodesListPanelContent(
                    episodes = episodes,
                    animeEpisodeIds = animeEpisodeIds,
                    animeSeasons = animeSeasons,
                    isLoadingSeason = isLoadingSeason,
                    onAnimeSeasonSelected = onAnimeSeasonSelected,
                    parentMetaType = parentMetaType,
                    parentMetaId = parentMetaId,
                    currentSeason = currentSeason,
                    currentEpisode = currentEpisode,
                    progressByVideoId = progressByVideoId,
                    watchedKeys = watchedKeys,
                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                    onSeasonSelected = onSeasonSelected,
                    onEpisodeSelected = onEpisodeSelected,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

data class EpisodeStreamsPanelState(
    val showStreams: Boolean = false,
    val selectedEpisode: MetaVideo? = null,
    val streamsUiState: StreamsUiState = StreamsUiState(),
)

@Composable
private fun ColumnScope.EpisodesListPanelContent(
    episodes: List<MetaVideo>,
    animeEpisodeIds: AnimeEpisodeIds?,
    animeSeasons: List<AnimeSeason>,
    isLoadingSeason: Boolean,
    onAnimeSeasonSelected: (AnimeSeason) -> Unit,
    parentMetaType: String,
    parentMetaId: String,
    currentSeason: Int?,
    currentEpisode: Int?,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    blurUnwatchedEpisodes: Boolean,
    onSeasonSelected: (Int) -> Unit,
    onEpisodeSelected: (MetaVideo) -> Unit,
    onDismiss: () -> Unit,
) {
    val groupedEpisodes = remember(episodes) {
        episodes
            .filter { it.season != null || it.episode != null }
            .groupBy { it.season?.coerceAtLeast(0) ?: 0 }
    }
    val availableSeasons = remember(groupedEpisodes) {
        groupedEpisodes.keys.filter { it > 0 }.sorted() + groupedEpisodes.keys.filter { it == 0 }
    }
    var selectedSeason by remember(currentSeason, availableSeasons) {
        mutableIntStateOf(
            when {
                currentSeason != null && currentSeason in availableSeasons -> currentSeason
                availableSeasons.isNotEmpty() -> availableSeasons.first()
                else -> 1
            },
        )
    }
    val seasonEpisodes = remember(groupedEpisodes, selectedSeason) {
        (groupedEpisodes[selectedSeason] ?: emptyList()).sortedBy { it.episode ?: 0 }
    }
    val episodeListState = rememberLazyListState()
    val visibleEpisodeNumbers by remember(episodeListState, seasonEpisodes, animeEpisodeIds) {
        derivedStateOf {
            episodeListState.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                seasonEpisodes.getOrNull(item.index)?.let { animeEpisodeIds?.episodeNumber(it) }
            }
        }
    }
    val annotations = rememberAnimeEpisodeAnnotations(animeEpisodeIds, visibleEpisodeNumbers)
    var positionedEpisodeList by remember(parentMetaId, selectedSeason) { mutableStateOf(false) }

    LaunchedEffect(selectedSeason, seasonEpisodes, currentSeason, currentEpisode) {
        if (seasonEpisodes.isEmpty()) return@LaunchedEffect
        val currentIndex = if (selectedSeason == currentSeason && currentEpisode != null) {
            seasonEpisodes.indexOfFirst { it.season == currentSeason && it.episode == currentEpisode }
        } else {
            -1
        }
        val targetIndex = currentIndex.takeIf { it >= 0 } ?: 0
        if (positionedEpisodeList) episodeListState.animateScrollToItem(targetIndex)
        else {
            episodeListState.scrollToItem(targetIndex)
            positionedEpisodeList = true
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val wordsModifier = Modifier.weight(1f).padding(end = 8.dp)
        if (animeSeasons.size > 1) {
            PlayerPanelWords(
                words = animeSeasons.map { PlayerPanelWord(it.label()) },
                selectedIndex = animeSeasons.indexOfFirst { it.id == parentMetaId },
                onSelected = { index -> onAnimeSeasonSelected(animeSeasons[index]) },
                modifier = wordsModifier,
            )
        } else {
            PlayerPanelWords(
                words = availableSeasons.map { season ->
                    PlayerPanelWord(
                        if (season == 0) {
                            stringResource(Res.string.episodes_specials)
                        } else {
                            val displaySeason = episodes.firstOrNull { it.season == season }?.seasonForDisplay ?: season
                            stringResource(Res.string.episodes_season, displaySeason)
                        },
                    )
                },
                selectedIndex = availableSeasons.indexOf(selectedSeason),
                onSelected = { index ->
                    selectedSeason = availableSeasons[index]
                    onSeasonSelected(selectedSeason)
                },
                modifier = wordsModifier,
            )
        }
        PlayerPanelIconButton(Icons.Rounded.Close, stringResource(Res.string.action_close), onDismiss)
    }

    if (seasonEpisodes.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoadingSeason) {
                NuvioLoadingIndicator()
            } else {
                Text(
                    text = stringResource(Res.string.compose_player_no_episodes_available),
                    color = openPageDetailColor,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        return
    }

    LazyColumn(
        state = episodeListState,
        modifier = Modifier.weight(1f).fadeUnderHeader(episodeListState),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
    ) {
        itemsIndexed(
            items = seasonEpisodes,
            key = { index, episode -> "${episode.season}:${episode.episode}:${episode.id}#$index" },
        ) { _, episode ->
            val isCurrent = episode.season == currentSeason && episode.episode == currentEpisode
            val progress = progressByVideoId[
                buildPlaybackVideoId(
                    parentMetaId = parentMetaId,
                    seasonNumber = episode.season,
                    episodeNumber = episode.episode,
                    fallbackVideoId = episode.id,
                ),
            ]
            val isWatched = progress?.isEffectivelyCompleted == true ||
                WatchingState.isEpisodeWatched(
                    watchedKeys = watchedKeys,
                    metaType = parentMetaType,
                    metaId = parentMetaId,
                    episode = episode,
                )
            EpisodeRow(
                episode = annotations.annotate(animeEpisodeIds, episode),
                isCurrent = isCurrent,
                isWatched = isWatched,
                progress = progress?.takeUnless { it.isEffectivelyCompleted }?.progressFraction ?: 0f,
                blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                onClick = { onEpisodeSelected(episode) },
            )
        }
    }
}

/** An episode with no box: its number over a still that fades into the dark on both sides, then what it is about. */
@Composable
private fun EpisodeRow(
    episode: MetaVideo,
    isCurrent: Boolean,
    isWatched: Boolean,
    progress: Float,
    blurUnwatchedEpisodes: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val type = MaterialTheme.nuvioTypeScale
    val playing = stringResource(Res.string.compose_player_playing)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .semantics { if (isCurrent) stateDescription = playing }
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(StillWidth + StillStart).height(StillHeight)) {
            AsyncImage(
                model = episode.thumbnail,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(StillWidth, StillHeight)
                    .fadeStillSides()
                    .then(if (blurUnwatchedEpisodes && !isWatched) Modifier.blur(NuvioTokens.Space.s18) else Modifier),
                contentScale = ContentScale.Crop,
            )
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 24.dp, bottom = 4.dp)
                        .size(width = 96.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(colors.textPrimary.copy(alpha = 0.35f)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).clip(CircleShape).background(ClockLight))
                }
            }
            episode.episode?.let { number ->
                EpisodeNumber(episode, number, if (isCurrent) ClockLight else colors.textPrimary, Modifier.align(Alignment.CenterStart))
            }
        }

        Column(
            modifier = Modifier.weight(1f).padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = episode.title,
                    modifier = Modifier.weight(1f),
                    color = colors.textPrimary,
                    style = type.bodyLg,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(visible = isWatched, enter = fadeIn(), exit = fadeOut()) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.episodes_cd_watched),
                        tint = colors.textPrimary,
                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                    )
                }
            }
            val facts = episodeFacts(episode)
            if (isCurrent || facts.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isCurrent) {
                        Icon(Icons.Rounded.Equalizer, contentDescription = null, tint = ClockLight, modifier = Modifier.size(16.dp))
                        Text(playing, color = ClockLight, style = type.bodySm, fontWeight = FontWeight.SemiBold)
                    }
                    Text(facts, color = openPageDetailColor, style = type.bodySm, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            episode.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                Text(
                    text = overview,
                    color = openPageDetailColor,
                    style = type.bodySm,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val StillWidth = 150.dp
private val StillHeight = 86.dp
private val StillStart = 10.dp

@Composable
private fun EpisodeNumber(episode: MetaVideo, number: Int, color: Color, modifier: Modifier) {
    val spoken = playerEpisodeLabel(episode.seasonForDisplay ?: episode.season, number, null)
        ?: stringResource(Res.string.compose_player_episode_code_episode_only, number)
    Text(
        text = number.toString(),
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
        color = color,
        style = MaterialTheme.nuvioTypeScale.titleMd.copy(
            fontSize = when {
                number < 100 -> 40.sp
                number < 1000 -> 32.sp
                else -> 26.sp
            },
            lineHeight = 44.sp,
            shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), blurRadius = 18f),
        ),
        maxLines = 1,
    )
}

/** "Filler, Sub, Dub, 2026 October 26" */
@Composable
private fun episodeFacts(episode: MetaVideo): String {
    if (!episode.isReleasedBy(CurrentDateProvider.todayIsoDate())) return episode.notOutYetLabel()
    return listOfNotNull(
        if (episode.isFiller) stringResource(Res.string.details_episode_filler) else null,
        if (episode.hasSub == true) stringResource(Res.string.details_episode_sub) else null,
        if (episode.hasDub == true) stringResource(Res.string.details_episode_dub) else null,
        episode.released?.takeIf { it.isNotBlank() }?.let(::formatReleaseDateForDisplay),
    ).joinToString(", ")
}

private fun Modifier.fadeStillSides(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        // The side under the number fades further in.
        val ltr = layoutDirection == LayoutDirection.Ltr
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.4f to Color.Black,
                0.72f to Color.Black,
                1f to Color.Transparent,
                startX = if (ltr) 0f else size.width,
                endX = if (ltr) size.width else 0f,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun ColumnScope.EpisodeStreamsPanelContent(
    state: EpisodeStreamsPanelState,
    onFilterSelected: (String?) -> Unit,
    onStreamSelected: (StreamItem, MetaVideo) -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val episode = state.selectedEpisode ?: return
    PlayerSourcesHeader(
        label = playerEpisodeLabel(episode.seasonForDisplay ?: episode.season, episode.episode, episode.title) ?: episode.title,
        streamsUiState = state.streamsUiState,
        onFilterSelected = onFilterSelected,
        onReload = onReload,
        onDismiss = onDismiss,
        onBack = onBack,
    )
    PlayerStreamList(
        streamsUiState = state.streamsUiState,
        onStreamSelected = { stream -> onStreamSelected(stream, episode) },
        modifier = Modifier.weight(1f),
    )
}

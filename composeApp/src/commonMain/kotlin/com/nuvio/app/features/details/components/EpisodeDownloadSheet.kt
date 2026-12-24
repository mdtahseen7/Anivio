package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.isReleasedBy
import com.nuvio.app.features.details.metaVideoSeasonEpisodeComparator
import com.nuvio.app.features.details.normalizeSeasonNumber
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.details.seasonForDisplay
import com.nuvio.app.features.downloads.DownloadSettingsRepository
import com.nuvio.app.features.downloads.DownloadedSubtitle
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.httpDownloadBytes
import com.nuvio.app.features.downloads.saveStreamSubtitles
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.pluginContentId
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.streams.toStreamItem
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val STREAM_FETCH_TIMEOUT_MS = 25_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeDownloadSheet(
    meta: MetaDetails,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val downloadsUiState by remember {
        DownloadsRepository.refreshMissingFiles()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    remember {
        DownloadSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.ensureLoaded()
    }

    val downloadedVideoIds = remember(downloadsUiState) {
        downloadsUiState.availableItems.mapNotNullTo(mutableSetOf()) { it.videoId.takeIf { id -> id.isNotBlank() } }
    }

    val todayIsoDate = CurrentDateProvider.todayIsoDate()
    val groupedEpisodes = remember(meta.videos, todayIsoDate) {
        meta.videos
            .filter { (it.season != null || it.episode != null) && it.isReleasedBy(todayIsoDate) }
            .sortedWith(metaVideoSeasonEpisodeComparator)
            .groupBy { normalizeSeasonNumber(it.season) }
    }
    val seasons = remember(groupedEpisodes) { groupedEpisodes.keys.sortedBy(::seasonSortKey) }
    var selectedSeason by remember(meta.id) { mutableStateOf(seasons.firstOrNull() ?: 0) }
    val currentEpisodes = groupedEpisodes[selectedSeason].orEmpty()

    var selectedIds by remember(meta.id) { mutableStateOf(emptySet<String>()) }
    var downloading by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf<String?>(null) }

    fun videoIdFor(video: MetaVideo): String =
        buildPlaybackVideoId(meta.id, video.season, video.episode, video.id)
    val selectableEpisodes = currentEpisodes.filter { videoIdFor(it) !in downloadedVideoIds }
    val eligibleIds = remember(groupedEpisodes, downloadedVideoIds, meta.id) {
        groupedEpisodes.values.flatten()
            .map { videoIdFor(it) }
            .filterNot { it in downloadedVideoIds }
            .toSet()
    }
    val selectedCount = selectedIds.count { it in eligibleIds }

    NuvioModalBottomSheet(
        onDismissRequest = { if (!downloading) onDismiss() },
        sheetState = sheetState,
        fullHeight = true,
        artwork = meta.background ?: meta.poster,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.screenHorizontal),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(openPageFrosted),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = tokens.colors.accent)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.download_picker_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.colors.textPrimary,
                    )
                    Text(
                        text = meta.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.size(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        Res.string.download_picker_released_summary,
                        currentEpisodes.size,
                        currentEpisodes.count { videoIdFor(it) in downloadedVideoIds },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val allSelected = selectableEpisodes.isNotEmpty() &&
                    selectableEpisodes.all { videoIdFor(it) in selectedIds }
                Text(
                    text = if (allSelected) stringResource(Res.string.download_picker_clear_season)
                        else stringResource(Res.string.download_picker_select_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (downloading || selectableEpisodes.isEmpty()) tokens.colors.textMuted else tokens.colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !downloading && selectableEpisodes.isNotEmpty()) {
                            val ids = selectableEpisodes.map { videoIdFor(it) }
                            selectedIds = if (allSelected) selectedIds - ids.toSet() else selectedIds + ids
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }

            if (seasons.size > 1) {
                Spacer(Modifier.size(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    seasons.forEach { season ->
                        val label = if (season == 0) {
                            stringResource(Res.string.episodes_specials)
                        } else {
                            stringResource(Res.string.episodes_season, meta.seasonForDisplay(season) ?: season)
                        }
                        val active = season == selectedSeason
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) tokens.colors.background else tokens.colors.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (active) tokens.colors.accent else openPageFrosted)
                                .clickable(enabled = !downloading) { selectedSeason = season }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.size(12.dp))

            if (currentEpisodes.isEmpty()) {
                Text(
                    text = stringResource(Res.string.download_picker_no_released_episodes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(currentEpisodes, key = { "${it.season}:${it.episode}:${it.id}" }) { video ->
                        val vid = videoIdFor(video)
                        EpisodeDownloadRow(
                            video = video,
                            fallbackImage = meta.background ?: meta.poster,
                            selected = vid in selectedIds,
                            alreadyDownloaded = vid in downloadedVideoIds,
                            enabled = !downloading && vid !in downloadedVideoIds,
                            onToggle = {
                                selectedIds = if (vid in selectedIds) selectedIds - vid else selectedIds + vid
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.size(12.dp))

            val label = progressLabel
            if (downloading && label != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NuvioLoadingIndicator(modifier = Modifier.size(18.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Button(
                onClick = {
                    if (downloading) return@Button
                    val targets = groupedEpisodes.values.flatten().filter {
                        videoIdFor(it) in selectedIds && videoIdFor(it) !in downloadedVideoIds &&
                            it.isReleasedBy(CurrentDateProvider.todayIsoDate())
                    }
                    if (targets.isEmpty()) return@Button
                    downloading = true
                    scope.launch {
                        downloadEpisodes(
                            meta = meta,
                            episodes = targets,
                            onProgress = { progressLabel = it },
                        )
                        downloading = false
                        progressLabel = null
                        dismissNuvioBottomSheet(sheetState, onDismiss)
                    }
                },
                enabled = !downloading && selectedCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = nuvioSafeBottomPadding(12.dp)),
            ) {
                Text(
                    text = stringResource(
                        Res.string.download_picker_download_selected,
                        selectedCount,
                    ),
                )
            }
        }
    }
}

@Composable
private fun EpisodeDownloadRow(
    video: MetaVideo,
    fallbackImage: String?,
    selected: Boolean,
    alreadyDownloaded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val code = buildString {
        video.seasonForDisplay?.let { append("S").append(it).append(" ") }
        video.episode?.let { append("E").append(it) }
    }.trim()
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .clip(shape)
            .background(if (selected) openPageFrosted else Color.Transparent)
            .border(1.dp, if (selected) tokens.colors.accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), shape)
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(width = 76.dp, height = 58.dp).clip(RoundedCornerShape(9.dp))
                .background(openPageFrosted),
            contentAlignment = Alignment.Center,
        ) {
            (video.thumbnail ?: fallbackImage)?.let { image ->
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (code.isNotBlank()) {
                Text(code, style = MaterialTheme.typography.labelSmall, color = tokens.colors.accent)
            }
            Text(
                text = video.title.ifBlank { "Episode ${video.episode ?: ""}" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val supportingText = if (alreadyDownloaded) stringResource(Res.string.compose_player_downloaded)
                else video.released?.let(::formatReleaseDateForDisplay)
            if (supportingText != null) {
                Text(supportingText, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textSecondary)
            }
        }
        Icon(
            imageVector = when {
                alreadyDownloaded -> Icons.Rounded.DownloadDone
                selected -> Icons.Default.CheckCircle
                else -> Icons.Default.RadioButtonUnchecked
            },
            contentDescription = when {
                alreadyDownloaded -> stringResource(Res.string.compose_player_downloaded)
                selected -> "Selected"
                else -> stringResource(Res.string.download_picker_select_episode)
            },
            tint = if (selected || alreadyDownloaded) tokens.colors.accent else tokens.colors.textMuted,
            modifier = Modifier.size(22.dp),
        )
    }
}

private suspend fun downloadEpisodes(
    meta: MetaDetails,
    episodes: List<MetaVideo>,
    onProgress: (String) -> Unit,
) {
    val debrid = DebridSettingsRepository.snapshot()
    val installedAddonNames = AddonRepository.uiState.value.addons
        .enabledAddons()
        .map { it.displayTitle }
        .toSet()
    // Default download server is a locally-installed plugin (scraper). When one is selected, episodes
    // are fetched by running ONLY that plugin (never other plugins/addons). When unset, fall back to
    // loading from all sources and picking the first.
    val defaultPluginKey = DownloadSettingsRepository.uiState.value.defaultServerAddonName?.takeIf { it.isNotBlank() }
    val defaultScraper = defaultPluginKey?.let { key ->
        PluginRepository.uiState.value.scrapers.firstOrNull { it.enabled && (it.name == key || it.id == key) }
    }

    for (video in episodes) {
        val season = video.season
        val episode = video.episode
        onProgress(getString(Res.string.download_picker_fetching_streams))

        val videoId = buildPlaybackVideoId(meta.id, season, episode, video.id)
        val allStreams: List<StreamItem> = if (defaultScraper != null) {
            PluginRepository.executeScraper(
                scraper = defaultScraper,
                tmdbId = pluginContentId(videoId = videoId, season = season, episode = episode),
                mediaType = meta.type,
                season = season,
                episode = episode,
            ).fold(
                onSuccess = { results ->
                    results.map { result ->
                        result.toStreamItem(
                            scraper = defaultScraper,
                            addonName = defaultScraper.name,
                            addonId = "plugin:${defaultScraper.id}",
                            includeScraperNameInSubtitle = false,
                        )
                    }
                },
                onFailure = { emptyList() },
            )
        } else {
            PlayerStreamsRepository.loadEpisodeStreams(
                type = meta.type,
                videoId = videoId,
                season = season,
                episode = episode,
            )
            val finalState = withTimeoutOrNull(STREAM_FETCH_TIMEOUT_MS) {
                PlayerStreamsRepository.episodeStreamsState.first { state ->
                    !state.isAnyLoading && (state.groups.any { it.streams.isNotEmpty() } || state.emptyStateReason != null)
                }
            }
            finalState?.groups?.flatMap { it.streams }.orEmpty()
        }

        val picked: StreamItem? = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = allStreams,
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            // Streams are already scoped to the chosen plugin (or all sources), so no extra filtering.
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = installedAddonNames,
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = debrid.canResolvePlayableLinks,
            activeResolverProviderId = debrid.activeResolverProviderId,
        )

        if (picked == null) {
            NuvioToastController.show(
                getString(
                    Res.string.download_picker_no_stream_found,
                    season ?: 0,
                    episode ?: 0,
                ),
            )
            continue
        }

        val resolvedStream: StreamItem? = if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(picked)) {
            when (val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(picked, season, episode)) {
                is DirectDebridPlayableResult.Success -> resolved.stream
                else -> {
                    resolved.toastMessage()?.let { NuvioToastController.show(it) }
                    null
                }
            }
        } else {
            picked
        }

        if (resolvedStream == null) continue

        // Save subtitle tracks for offline playback: those the stream carries inline, plus any the
        // installed subtitle addons return (anime streams rarely carry subtitles inline).
        val downloadedSubtitles = saveStreamSubtitles(
            subtitles = resolvedStream.externalSubtitles,
            baseFileName = buildString {
                append(meta.id.filter { it.isLetterOrDigit() }.take(40))
                season?.let { append("_s").append(it) }
                episode?.let { append("_e").append(it) }
            },
            type = meta.type,
            videoId = videoId,
            hlsPlaylistUrl = resolvedStream.playableDirectUrl,
            hlsHeaders = resolvedStream.behaviorHints.proxyHeaders?.request.orEmpty(),
        )

        val result = DownloadsRepository.enqueueFromStream(
            contentType = meta.type,
            videoId = videoId,
            parentMetaId = meta.id,
            parentMetaType = meta.type,
            title = meta.name,
            logo = meta.logo,
            poster = meta.poster,
            background = meta.background,
            seasonNumber = season,
            episodeNumber = episode,
            episodeTitle = video.title,
            episodeThumbnail = video.thumbnail,
            stream = resolvedStream,
            subtitles = downloadedSubtitles,
        )
        NuvioToastController.show(result.toastMessage())
    }
    PlayerStreamsRepository.clearEpisodeStreams()
}

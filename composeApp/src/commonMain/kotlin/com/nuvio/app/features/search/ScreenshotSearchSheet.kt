package com.nuvio.app.features.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.anivio.AnivioClient
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.formatPlaybackTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScreenshotSearchSheet(onDismiss: () -> Unit, onOpen: (MetaPreview) -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var match by remember { mutableStateOf<ScreenshotMatch?>(null) }
    var message by remember { mutableStateOf<StringResource?>(null) }
    val pickImage = rememberScreenshotImagePicker { image ->
        if (!loading && !opening) {
            match = null
            message = null
            if (image == null || image.isEmpty()) {
                message = Res.string.screenshot_search_image_error
            } else {
                loading = true
                scope.launch {
                    try {
                        match = ScreenshotSearchRepository.search(image)
                        if (match == null) message = Res.string.screenshot_search_no_match
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: ScreenshotSearchLimitException) {
                        message = Res.string.screenshot_search_busy
                    } catch (_: Exception) {
                        message = Res.string.screenshot_search_error
                    } finally {
                        loading = false
                    }
                }
            }
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        val tokens = MaterialTheme.nuvio
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = tokens.spacing.screenHorizontal).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.screenshot_search_title), style = MaterialTheme.typography.titleLarge)
            val result = match
            val resultTitle = result?.anilist?.displayTitle
            when {
                loading -> NuvioLoadingIndicator()
                result != null && resultTitle != null -> {
                    Text(resultTitle, style = MaterialTheme.typography.titleMedium)
                    val episode = result.episodeLabel.takeIf(String::isNotBlank)?.let {
                        stringResource(Res.string.screenshot_search_episode, it)
                    }
                    val timestamp = result.timestampSeconds?.let { formatPlaybackTime(it * 1_000L) }
                    val details = listOfNotNull(episode, timestamp).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, color = tokens.colors.textSecondary)
                    Button(
                        enabled = !opening,
                        onClick = {
                            opening = true
                            scope.launch {
                                val id = result.anilist.id
                                val media = withTimeoutOrNull(3_000L) { AnivioClient.mediaByAniListIdOrNull(id) }
                                val type = if (media?.format == "MOVIE") "movie" else "series"
                                onDismiss()
                                onOpen(MetaPreview("anilist:$id", type, resultTitle, poster = media?.coverImage?.large))
                            }
                        },
                    ) {
                        Text(stringResource(Res.string.screenshot_search_open))
                    }
                }
                else -> Text(
                    stringResource(message ?: Res.string.screenshot_search_description),
                    color = tokens.colors.textSecondary,
                )
            }
            if (!loading && !opening) {
                if (result != null) {
                    TextButton(onClick = pickImage) { Text(stringResource(Res.string.screenshot_search_choose)) }
                } else {
                    Button(onClick = pickImage) { Text(stringResource(Res.string.screenshot_search_choose)) }
                }
            }
        }
    }
}

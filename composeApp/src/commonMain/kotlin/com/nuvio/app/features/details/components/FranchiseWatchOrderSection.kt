package com.nuvio.app.features.details.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.features.details.FranchiseEntry
import com.nuvio.app.features.details.FranchiseRelationKind
import com.nuvio.app.features.details.FranchiseWatchOrder
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.buildFranchiseWatchOrder
import com.nuvio.app.features.details.loadFranchiseWatchOrder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FranchiseWatchOrderSection(
    meta: MetaDetails,
    watchedKeys: Set<String>,
    showHeader: Boolean,
    onOpenMeta: ((MetaPreview) -> Unit)?,
): Boolean {
    val current = remember(meta.id, meta.name, meta.poster, meta.type, meta.status) {
        MetaPreview(id = meta.id, name = meta.name, poster = meta.poster, type = meta.type,
            airingStatus = meta.status?.uppercase()?.replace(' ', '_'))
    }
    val preview = remember(current, meta.franchiseRelations) {
        buildFranchiseWatchOrder(current, mapOf(current.id to meta.franchiseRelations))
    } ?: return false

    val fullyWatched by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val watched: (FranchiseEntry) -> Boolean = {
        WatchingState.isPosterWatched(watchedKeys, it.title, fullyWatched)
    }
    var showFull by remember(meta.id) { mutableStateOf(false) }
    val next = preview.nextUnwatched(watched)
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showHeader) {
                Text(
                    stringResource(Res.string.franchise_watch_order),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            preview.main.forEach { entry ->
                FranchiseTitleRow(entry, meta.id, next, watched(entry)) {
                    if (entry.title.id == meta.id) showFull = true else onOpenMeta?.invoke(entry.title)
                }
            }
            TextButton(onClick = { showFull = true }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(Res.string.franchise_view_full))
            }
        }
    }
    if (showFull) {
        FranchiseOrderSheet(meta, current, preview, watched, onDismiss = { showFull = false }) { item ->
            showFull = false
            onOpenMeta?.invoke(item)
        }
    }
    return true
}

private fun FranchiseWatchOrder.nextUnwatched(watched: (FranchiseEntry) -> Boolean): String? =
    main.firstOrNull { !watched(it) && it.title.airingStatus !in setOf("NOT_YET_RELEASED", "CANCELLED") }?.title?.id

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FranchiseOrderSheet(
    meta: MetaDetails,
    current: MetaPreview,
    preview: FranchiseWatchOrder,
    watched: (FranchiseEntry) -> Boolean,
    onDismiss: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
) {
    var loaded by remember(meta.id) { mutableStateOf<FranchiseWatchOrder?>(null) }
    var isLoading by remember(meta.id) { mutableStateOf(true) }
    LaunchedEffect(meta.id) {
        loaded = withTimeoutOrNull(10_000L) {
            runCatchingUnlessCancelled { loadFranchiseWatchOrder(current, meta.franchiseRelations) }.getOrNull()
        }
        isLoading = false
    }
    val order = loaded ?: preview
    val next = order.nextUnwatched(watched)
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 580.dp).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.franchise_watch_order), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) }
                }
                if (isLoading) {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        NuvioLoadingIndicator()
                    }
                } else if (loaded == null) {
                    Text(stringResource(Res.string.franchise_order_partial), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(order.main, key = { it.title.id }) { entry ->
                FranchiseTitleRow(entry, meta.id, next, watched(entry)) {
                    if (entry.title.id != meta.id) onOpenMeta(entry.title)
                }
            }
            if (order.extras.isNotEmpty()) {
                item { Text(stringResource(Res.string.franchise_optional), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium) }
                items(order.extras, key = { it.title.id }) { entry ->
                    FranchiseTitleRow(entry, meta.id, next, watched(entry)) { onOpenMeta(entry.title) }
                }
            }
        }
    }
}

@Composable
private fun FranchiseTitleRow(
    entry: FranchiseEntry,
    currentId: String,
    nextId: String?,
    watched: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        watched -> Res.string.franchise_watched
        entry.title.id == nextId -> Res.string.franchise_up_next
        entry.title.id == currentId -> Res.string.franchise_current
        else -> null
    }
    val kind = when (entry.extra) {
        FranchiseRelationKind.Recap -> Res.string.franchise_recap
        FranchiseRelationKind.SideStory -> Res.string.franchise_side_story
        FranchiseRelationKind.SpinOff -> Res.string.franchise_spin_off
        else -> if (entry.title.type == "movie") Res.string.franchise_movie else null
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        color = if (entry.title.id == nextId) colors.secondaryContainer else colors.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(entry.title.poster, null, Modifier.size(32.dp, 46.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(entry.title.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val subtitle = listOfNotNull(kind?.let { stringResource(it) }, status?.let { stringResource(it) })
                    .joinToString(" · ")
                if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

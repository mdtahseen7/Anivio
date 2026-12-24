package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.FranchiseRelationKind
import com.nuvio.app.features.details.FranchiseWatchOrder
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.buildFranchiseWatchOrder
import com.nuvio.app.features.details.loadFranchiseWatchOrder
import com.nuvio.app.features.details.toMetaPreview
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
    horizontalScrollPadding: Dp,
    onOpenMeta: ((MetaPreview) -> Unit)?,
): Boolean {
    val current = remember(meta) {
        meta.toMetaPreview().copy(airingStatus = meta.status?.uppercase()?.replace(' ', '_'))
    }
    val preview = remember(current, meta.franchiseRelations) {
        buildFranchiseWatchOrder(current, mapOf(current.id to meta.franchiseRelations))
    } ?: return false

    val fullyWatched by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    var showFull by remember(meta.id) { mutableStateOf(false) }
    val nextId = preview.nextUnwatchedId(watchedKeys, fullyWatched)
    Column(Modifier.fillMaxWidth()) {
        DetailPosterRailSection(
            title = stringResource(Res.string.franchise_watch_order),
            items = preview.main.map { it.title },
            watchedKeys = watchedKeys,
            fullyWatchedSeriesKeys = fullyWatched,
            showHeader = showHeader,
            horizontalScrollPadding = horizontalScrollPadding,
            onPosterClick = { item ->
                if (item.id == current.id) showFull = true else onOpenMeta?.invoke(item)
            },
            posterDetailLine = { item -> franchisePosterDetailLine(item, current.id, nextId) },
        )
        TextButton(onClick = { showFull = true }, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(Res.string.franchise_view_full))
        }
    }
    if (showFull) {
        FranchiseOrderSheet(
            meta = meta,
            current = current,
            preview = preview,
            watchedKeys = watchedKeys,
            fullyWatched = fullyWatched,
            onDismiss = { showFull = false },
            onOpenMeta = { item ->
                showFull = false
                if (item.id != current.id) onOpenMeta?.invoke(item)
            },
        )
    }
    return true
}

private fun FranchiseWatchOrder.nextUnwatchedId(
    watchedKeys: Set<String>,
    fullyWatched: Set<String>,
): String? = main.firstOrNull { (title) ->
    title.airingStatus != "NOT_YET_RELEASED" && title.airingStatus != "CANCELLED" &&
        !WatchingState.isPosterWatched(watchedKeys, title, fullyWatched)
}?.title?.id

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FranchiseOrderSheet(
    meta: MetaDetails,
    current: MetaPreview,
    preview: FranchiseWatchOrder,
    watchedKeys: Set<String>,
    fullyWatched: Set<String>,
    onDismiss: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
) {
    var loaded by remember(meta.id) { mutableStateOf<FranchiseWatchOrder?>(null) }
    var isLoading by remember(meta.id) { mutableStateOf(true) }
    LaunchedEffect(current, meta.franchiseRelations) {
        loaded = withTimeoutOrNull(10_000L) {
            runCatchingUnlessCancelled { loadFranchiseWatchOrder(current, meta.franchiseRelations) }.getOrNull()
        }
        isLoading = false
    }
    val order = loaded ?: preview
    val nextId = order.nextUnwatchedId(watchedKeys, fullyWatched)
    val extras = order.extras.associateBy { it.title.id }
    val horizontalPadding = MaterialTheme.nuvio.spacing.screenHorizontal
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        artwork = meta.background ?: meta.poster,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 580.dp),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, bottom = horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.nuvio.spacing.listGap),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.franchise_watch_order), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) }
                }
                if (isLoading) {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        NuvioLoadingIndicator()
                    }
                } else if (loaded == null) {
                    Text(
                        stringResource(Res.string.franchise_order_partial),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
            }
            item {
                DetailPosterRailSection(
                    title = stringResource(Res.string.franchise_watch_order),
                    items = order.main.map { it.title },
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatched,
                    showHeader = false,
                    onPosterClick = onOpenMeta,
                    posterDetailLine = { item -> franchisePosterDetailLine(item, current.id, nextId) },
                )
            }
            if (extras.isNotEmpty()) item {
                DetailPosterRailSection(
                    title = stringResource(Res.string.franchise_optional),
                    items = order.extras.map { it.title },
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatched,
                    onPosterClick = onOpenMeta,
                    posterDetailLine = { item -> franchisePosterDetailLine(item, current.id, nextId, extras[item.id]?.extra) },
                )
            }
        }
    }
}

@Composable
private fun franchisePosterDetailLine(
    title: MetaPreview,
    currentId: String,
    nextId: String?,
    extra: FranchiseRelationKind? = null,
): String? {
    val kind = when (extra) {
        FranchiseRelationKind.Recap -> Res.string.franchise_recap
        FranchiseRelationKind.SideStory -> Res.string.franchise_side_story
        FranchiseRelationKind.SpinOff -> Res.string.franchise_spin_off
        else -> when {
            title.id == currentId && title.id == nextId -> Res.string.franchise_current_up_next
            title.id == nextId -> Res.string.franchise_up_next
            title.id == currentId -> Res.string.franchise_current
            title.type == "movie" -> Res.string.franchise_movie
            else -> null
        }
    }
    return kind?.let { stringResource(it) }
}

package com.nuvio.app.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.discover_clear_filters
import nuvio.composeapp.generated.resources.discover_filter_any
import nuvio.composeapp.generated.resources.discover_filter_format
import nuvio.composeapp.generated.resources.discover_filter_genres
import nuvio.composeapp.generated.resources.discover_filter_season
import nuvio.composeapp.generated.resources.discover_filter_status
import nuvio.composeapp.generated.resources.discover_filter_year
import nuvio.composeapp.generated.resources.discover_filters
import nuvio.composeapp.generated.resources.discover_filters_summary
import nuvio.composeapp.generated.resources.discover_format_manga
import nuvio.composeapp.generated.resources.discover_format_music
import nuvio.composeapp.generated.resources.discover_format_novel
import nuvio.composeapp.generated.resources.discover_format_ona
import nuvio.composeapp.generated.resources.discover_format_one_shot
import nuvio.composeapp.generated.resources.discover_format_ova
import nuvio.composeapp.generated.resources.discover_format_special
import nuvio.composeapp.generated.resources.discover_format_tv
import nuvio.composeapp.generated.resources.discover_format_tv_short
import nuvio.composeapp.generated.resources.discover_season_fall
import nuvio.composeapp.generated.resources.discover_season_spring
import nuvio.composeapp.generated.resources.discover_season_summer
import nuvio.composeapp.generated.resources.discover_season_winter
import nuvio.composeapp.generated.resources.discover_status_cancelled
import nuvio.composeapp.generated.resources.discover_status_finished
import nuvio.composeapp.generated.resources.discover_status_hiatus
import nuvio.composeapp.generated.resources.discover_status_not_yet_released
import nuvio.composeapp.generated.resources.discover_status_releasing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Oldest year offered. AniList's catalogue is thin before this and the row is already long. */
private const val OLDEST_FILTER_YEAR = 1960

/**
 * The one chip that opens every combinable filter, so the row stays Type · Sort · Filters however
 * many filters exist. Its label summarises what is active ("Action +2") instead of adding chips.
 *
 * Changes are made on a draft and committed once, when the sheet closes, so ticking several chips
 * costs one AniList request instead of one per tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverFiltersChip(
    filters: DiscoverFilterSelection,
    /** Genre and tag names to offer, in display order. */
    nameOptions: List<String>,
    contentType: String?,
    onFiltersChanged: (DiscoverFilterSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    var isSheetVisible by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(filters) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    Row(
        modifier = modifier
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surface)
            .clickable {
                draft = filters
                isSheetVisible = true
            }
            .padding(horizontal = NuvioTokens.Space.s12, vertical = tokens.components.chipVerticalPadding),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = filtersChipLabel(filters, contentType),
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(NuvioTokens.Icon.sm + NuvioTokens.Space.s2),
            tint = tokens.colors.textMuted,
        )
    }

    if (isSheetVisible) {
        val commitAndClose: () -> Unit = {
            onFiltersChanged(draft)
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = { isSheetVisible = false })
            }
        }
        NuvioModalBottomSheet(
            onDismissRequest = commitAndClose,
            sheetState = sheetState,
        ) {
            DiscoverFiltersSheetContent(
                draft = draft,
                nameOptions = nameOptions,
                contentType = contentType,
                onDraftChanged = { draft = it },
                onDone = commitAndClose,
            )
        }
    }
}

@Composable
private fun DiscoverFiltersSheetContent(
    draft: DiscoverFilterSelection,
    nameOptions: List<String>,
    contentType: String?,
    onDraftChanged: (DiscoverFilterSelection) -> Unit,
    onDone: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val isManga = contentType.equals("manga", ignoreCase = true)
    val formatOptions = DiscoverFormat.optionsFor(contentType)
    val years = remember {
        val currentYear = CurrentDateProvider.todayIsoDate().take(4).toIntOrNull() ?: 2026
        // Next year too, so announced titles can be browsed.
        (currentYear + 1 downTo OLDEST_FILTER_YEAR).toList()
    }
    val chipColors = FilterChipDefaults.filterChipColors(
        labelColor = tokens.colors.textPrimary,
        selectedContainerColor = tokens.colors.focusBackground,
        selectedLabelColor = tokens.colors.textPrimary,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = nuvioSafeBottomPadding(tokens.spacing.screenHorizontal)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = tokens.spacing.screenHorizontal, end = NuvioTokens.Space.s8)
                .padding(vertical = NuvioTokens.Space.s6),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.discover_filters),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
            )
            TextButton(
                onClick = { onDraftChanged(DiscoverFilterSelection()) },
                enabled = !draft.isEmpty,
            ) {
                Text(stringResource(Res.string.discover_clear_filters))
            }
        }
        NuvioBottomSheetDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Without the weight a short screen gives this column all remaining height and
                // pushes the Done button out of the sheet.
                .weight(1f, fill = false)
                .heightIn(max = tokens.breakpoints.largePhone)
                .verticalScroll(rememberScrollState())
                .padding(vertical = NuvioTokens.Space.s8),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s14),
        ) {
            if (nameOptions.isNotEmpty()) {
                FilterSection(title = stringResource(Res.string.discover_filter_genres)) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = tokens.spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    ) {
                        nameOptions.forEach { name ->
                            val selected = name in draft.genres || name in draft.tags
                            FilterChip(
                                selected = selected,
                                onClick = { onDraftChanged(draft.toggleName(name, selected)) },
                                label = { Text(name) },
                                colors = chipColors,
                            )
                        }
                    }
                }
            }
            FilterSection(title = stringResource(Res.string.discover_filter_year)) {
                SingleChoiceChipRow(
                    options = years,
                    selected = draft.year,
                    label = { it.toString() },
                    colors = chipColors,
                    onSelected = { onDraftChanged(draft.copy(year = it)) },
                )
            }
            if (!isManga) {
                FilterSection(title = stringResource(Res.string.discover_filter_season)) {
                    SingleChoiceChipRow(
                        options = DiscoverSeason.entries,
                        selected = draft.season,
                        label = { stringResource(it.labelRes()) },
                        colors = chipColors,
                        onSelected = { onDraftChanged(draft.copy(season = it)) },
                    )
                }
            }
            if (formatOptions.isNotEmpty()) {
                FilterSection(title = stringResource(Res.string.discover_filter_format)) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = tokens.spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    ) {
                        formatOptions.forEach { format ->
                            val selected = format in draft.formats
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val formats = if (selected) draft.formats - format else draft.formats + format
                                    onDraftChanged(draft.copy(formats = formats))
                                },
                                label = { Text(stringResource(format.labelRes())) },
                                colors = chipColors,
                            )
                        }
                    }
                }
            }
            FilterSection(title = stringResource(Res.string.discover_filter_status)) {
                SingleChoiceChipRow(
                    options = DiscoverStatus.entries,
                    selected = draft.status,
                    label = { stringResource(it.labelRes()) },
                    colors = chipColors,
                    onSelected = { onDraftChanged(draft.copy(status = it)) },
                )
            }
        }
        NuvioPrimaryButton(
            text = stringResource(Res.string.action_done),
            modifier = Modifier
                .padding(horizontal = tokens.spacing.screenHorizontal)
                .padding(top = NuvioTokens.Space.s8),
            onClick = onDone,
        )
    }
}

@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = tokens.spacing.screenHorizontal),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textSecondary,
        )
        content()
    }
}

/** A scrolling row of chips with a leading "Any"; picking the selected chip again also clears it. */
@Composable
private fun <T : Any> SingleChoiceChipRow(
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    colors: SelectableChipColors,
    onSelected: (T?) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelected(null) },
            label = { Text(stringResource(Res.string.discover_filter_any)) },
            colors = colors,
        )
        options.forEach { option ->
            val isSelected = option == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelected(if (isSelected) null else option) },
                label = { Text(label(option)) },
                colors = colors,
            )
        }
    }
}

/**
 * Adds a picked name to [DiscoverFilterSelection.genres] or removes it from wherever it is. The
 * repository sorts names into genres and tags when the selection is committed.
 */
private fun DiscoverFilterSelection.toggleName(name: String, selected: Boolean): DiscoverFilterSelection =
    if (selected) {
        copy(genres = genres - name, tags = tags - name)
    } else {
        copy(genres = genres + name)
    }

/**
 * "Filters" when nothing applies, else the first active filter and how many more ("Action +2").
 * Only filters that affect [contentType] count, so a format picked for series doesn't show on Movies.
 */
@Composable
private fun filtersChipLabel(filters: DiscoverFilterSelection, contentType: String?): String {
    val isManga = contentType.equals("manga", ignoreCase = true)
    val formatOptions = DiscoverFormat.optionsFor(contentType)
    val parts = buildList {
        addAll(filters.names)
        filters.year?.let { add(it.toString()) }
        filters.season?.takeIf { !isManga }?.let { add(stringResource(it.labelRes())) }
        filters.formats.filter { it in formatOptions }.forEach { add(stringResource(it.labelRes())) }
        filters.status?.let { add(stringResource(it.labelRes())) }
    }
    return when (parts.size) {
        0 -> stringResource(Res.string.discover_filters)
        1 -> parts.first()
        else -> stringResource(Res.string.discover_filters_summary, parts.first(), parts.size - 1)
    }
}

private fun DiscoverSeason.labelRes(): StringResource = when (this) {
    DiscoverSeason.WINTER -> Res.string.discover_season_winter
    DiscoverSeason.SPRING -> Res.string.discover_season_spring
    DiscoverSeason.SUMMER -> Res.string.discover_season_summer
    DiscoverSeason.FALL -> Res.string.discover_season_fall
}

private fun DiscoverStatus.labelRes(): StringResource = when (this) {
    DiscoverStatus.RELEASING -> Res.string.discover_status_releasing
    DiscoverStatus.FINISHED -> Res.string.discover_status_finished
    DiscoverStatus.NOT_YET_RELEASED -> Res.string.discover_status_not_yet_released
    DiscoverStatus.CANCELLED -> Res.string.discover_status_cancelled
    DiscoverStatus.HIATUS -> Res.string.discover_status_hiatus
}

private fun DiscoverFormat.labelRes(): StringResource = when (this) {
    DiscoverFormat.TV -> Res.string.discover_format_tv
    DiscoverFormat.TV_SHORT -> Res.string.discover_format_tv_short
    DiscoverFormat.OVA -> Res.string.discover_format_ova
    DiscoverFormat.ONA -> Res.string.discover_format_ona
    DiscoverFormat.SPECIAL -> Res.string.discover_format_special
    DiscoverFormat.MUSIC -> Res.string.discover_format_music
    DiscoverFormat.MANGA -> Res.string.discover_format_manga
    DiscoverFormat.NOVEL -> Res.string.discover_format_novel
    DiscoverFormat.ONE_SHOT -> Res.string.discover_format_one_shot
}

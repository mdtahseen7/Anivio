package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.details.MangaReaderSettingsRepository
import com.nuvio.app.features.details.MangaReadingMode
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_reader_mode_ltr
import nuvio.composeapp.generated.resources.settings_reader_mode_ltr_description
import nuvio.composeapp.generated.resources.settings_reader_mode_rtl
import nuvio.composeapp.generated.resources.settings_reader_mode_rtl_description
import nuvio.composeapp.generated.resources.settings_reader_mode_webtoon
import nuvio.composeapp.generated.resources.settings_reader_mode_webtoon_description
import nuvio.composeapp.generated.resources.settings_reader_section_mode
import nuvio.composeapp.generated.resources.reader_page_spacing
import nuvio.composeapp.generated.resources.reader_show_page_numbers
import nuvio.composeapp.generated.resources.reader_show_source
import nuvio.composeapp.generated.resources.reader_keep_screen_awake
import nuvio.composeapp.generated.resources.reader_page_spacing_summary
import nuvio.composeapp.generated.resources.reader_show_page_numbers_summary
import nuvio.composeapp.generated.resources.reader_show_source_summary
import nuvio.composeapp.generated.resources.reader_keep_screen_awake_summary
import nuvio.composeapp.generated.resources.reader_top_to_bottom
import nuvio.composeapp.generated.resources.reader_bottom_to_top
import nuvio.composeapp.generated.resources.reader_top_to_bottom_summary
import nuvio.composeapp.generated.resources.reader_bottom_to_top_summary
import nuvio.composeapp.generated.resources.reader_display
import nuvio.composeapp.generated.resources.reader_spread_left_to_right
import nuvio.composeapp.generated.resources.reader_spread_left_to_right_summary
import nuvio.composeapp.generated.resources.reader_spread_right_to_left
import nuvio.composeapp.generated.resources.reader_spread_right_to_left_summary
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.readerSettingsContent(
    isTablet: Boolean,
) {
    item {
        MangaReaderSettingsRepository.ensureLoaded()
        val uiState by MangaReaderSettingsRepository.uiState.collectAsStateWithLifecycle()
        SettingsSection(
            title = stringResource(Res.string.settings_reader_section_mode),
            isTablet = isTablet,
        ) {
            SettingsGroup {
                MangaReadingMode.entries.forEach { mode ->
                    ReaderModeRow(
                        mode = mode,
                        selected = uiState.readingMode == mode,
                        isTablet = isTablet,
                        onClick = { MangaReaderSettingsRepository.setReadingMode(mode) },
                    )
                }
            }
        }
    }
    item {
        SettingsSection(title = stringResource(Res.string.reader_display), isTablet = isTablet) {
            SettingsGroup { ReaderDisplayOptions(isTablet) }
        }
    }
}

internal data class ReaderModeText(
    val titleRes: StringResource,
    val descriptionRes: StringResource,
)

internal val MangaReadingMode.readerModeText: ReaderModeText
    get() = when (this) {
        MangaReadingMode.TOP_TO_BOTTOM -> ReaderModeText(Res.string.reader_top_to_bottom, Res.string.reader_top_to_bottom_summary)
        MangaReadingMode.BOTTOM_TO_TOP -> ReaderModeText(Res.string.reader_bottom_to_top, Res.string.reader_bottom_to_top_summary)
        MangaReadingMode.SPREAD_LEFT_TO_RIGHT -> ReaderModeText(Res.string.reader_spread_left_to_right, Res.string.reader_spread_left_to_right_summary)
        MangaReadingMode.SPREAD_RIGHT_TO_LEFT -> ReaderModeText(Res.string.reader_spread_right_to_left, Res.string.reader_spread_right_to_left_summary)
        MangaReadingMode.WEBTOON -> ReaderModeText(
            Res.string.settings_reader_mode_webtoon,
            Res.string.settings_reader_mode_webtoon_description,
        )
        MangaReadingMode.LEFT_TO_RIGHT -> ReaderModeText(
            Res.string.settings_reader_mode_ltr,
            Res.string.settings_reader_mode_ltr_description,
        )
        MangaReadingMode.RIGHT_TO_LEFT -> ReaderModeText(
            Res.string.settings_reader_mode_rtl,
            Res.string.settings_reader_mode_rtl_description,
        )
    }

@Composable
private fun ReaderModeRow(
    mode: MangaReadingMode,
    selected: Boolean,
    isTablet: Boolean,
    onClick: () -> Unit,
) {
    val text = mode.readerModeText
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.nuvio.shapes.compactCard)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = settingsRowPadding(isTablet), vertical = SettingsRowSpace),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(text.titleRes),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(text.descriptionRes),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = colors.textPrimary, unselectedColor = openPageDetailColor),
        )
    }
}

@Composable
internal fun ReaderDisplayOptions(isTablet: Boolean) {
    val settings by MangaReaderSettingsRepository.uiState.collectAsStateWithLifecycle()
    SettingsSwitchRow(
        title = stringResource(Res.string.reader_page_spacing),
        description = stringResource(Res.string.reader_page_spacing_summary),
        checked = settings.pageSpacing,
        isTablet = isTablet,
        onCheckedChange = MangaReaderSettingsRepository::setPageSpacing,
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.reader_show_page_numbers),
        description = stringResource(Res.string.reader_show_page_numbers_summary),
        checked = settings.showPageNumbers,
        isTablet = isTablet,
        onCheckedChange = MangaReaderSettingsRepository::setShowPageNumbers,
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.reader_show_source),
        description = stringResource(Res.string.reader_show_source_summary),
        checked = settings.showSource,
        isTablet = isTablet,
        onCheckedChange = MangaReaderSettingsRepository::setShowSource,
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.reader_keep_screen_awake),
        description = stringResource(Res.string.reader_keep_screen_awake_summary),
        checked = settings.keepScreenAwake,
        isTablet = isTablet,
        onCheckedChange = MangaReaderSettingsRepository::setKeepScreenAwake,
    )
}

package com.nuvio.app.features.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_quality_auto
import nuvio.composeapp.generated.resources.player_quality_auto_description
import nuvio.composeapp.generated.resources.player_quality_auto_playing
import nuvio.composeapp.generated.resources.player_quality_data_saver_note
import nuvio.composeapp.generated.resources.player_quality_title
import org.jetbrains.compose.resources.stringResource

/**
 * Quality section of the video settings panel. It lives in that panel, which both player
 * layouts already open, so the control bar gains no button; callers show it only when the
 * stream offers a real choice. Rows match the enhancement options below it.
 */
@Composable
internal fun VideoQualityOptions(
    qualities: List<VideoQuality>,
    currentVideoWidth: Int,
    currentVideoHeight: Int,
    dataSaverEnabled: Boolean,
    onQualitySelected: (String?) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val autoSelected = qualities.none { it.isSelected }
    val playingHeight = videoQualityHeight(currentVideoWidth, currentVideoHeight)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.player_quality_title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
        VideoQualityRow(
            label = stringResource(Res.string.player_quality_auto),
            description = if (autoSelected && playingHeight > 0) {
                stringResource(Res.string.player_quality_auto_playing, videoQualityLabel(playingHeight))
            } else {
                stringResource(Res.string.player_quality_auto_description)
            },
            selected = autoSelected,
            onClick = { onQualitySelected(null) },
        )
        qualities.forEach { quality ->
            VideoQualityRow(
                label = quality.label,
                description = null,
                selected = quality.isSelected,
                onClick = { onQualitySelected(quality.id) },
            )
        }
        if (dataSaverEnabled) {
            Text(stringResource(Res.string.player_quality_data_saver_note), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
    }
}

@Composable
private fun VideoQualityRow(
    label: String,
    description: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Surface(
        shape = RoundedCornerShape(18.dp), color = if (selected) colors.accent.copy(alpha = 0.12f) else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.accent.copy(alpha = 0.45f) else colors.textSecondary.copy(alpha = 0.12f)),
    ) {
        Row(
            Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary) }
            }
        }
    }
}

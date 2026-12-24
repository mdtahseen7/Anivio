package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor

/** What a [SettingsBlock] is about, in the type of a row. [title] is null when the section already says it. */
@Composable
internal fun SettingsBlockText(title: String?, vararg details: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.nuvio.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        details.filterNotNull().forEach { detail ->
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
        }
    }
}

/** An account on another service: its picture, when there is one, beside what it is. */
@Composable
internal fun SettingsAccountIdentity(
    title: String,
    avatarUrl: String?,
    vararg details: String?,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(CircleShape),
            )
        }
        Box(Modifier.weight(1f)) { SettingsBlockText(title, *details) }
        trailing()
    }
}

/** A sentence between rows. */
@Composable
internal fun SettingsNote(text: String, isTablet: Boolean, color: Color = openPageDetailColor) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = settingsRowPadding(isTablet), vertical = 14.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = color,
    )
}

/** The current choice at the end of a row. */
@Composable
internal fun SettingsRowValue(text: String) {
    Text(
        text,
        modifier = Modifier.widthIn(max = 150.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.End,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun SettingsPill(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    OpenPagePill(label, onClick, Modifier.alpha(if (enabled) 1f else MaterialTheme.nuvio.opacity.medium), enabled)
}

/** A service's own key. What is typed only counts once it is saved. */
@Composable
internal fun SettingsApiKeyBlock(
    isTablet: Boolean,
    title: String?,
    description: String,
    label: String,
    saveLabel: String,
    value: String,
    note: String? = null,
    onSave: (String) -> Unit,
) {
    var draft by rememberSaveable(value) { mutableStateOf(value) }
    val normalizedDraft = draft.trim()

    SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsBlockText(title, description, note)
        SettingsSecretTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = label,
        )
        SettingsPill(
            label = saveLabel,
            enabled = normalizedDraft != value,
            onClick = {
                draft = normalizedDraft
                onSave(normalizedDraft)
            },
        )
    }
}

package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private data class PolicySection(
    val titleRes: StringResource,
    val bodyRes: StringResource,
)

/**
 * The policy, in the order it is worth reading: what never leaves the device first, then everything
 * that can, then what the app deliberately does not do.
 */
private val policySections = listOf(
    PolicySection(
        titleRes = Res.string.privacy_section_on_device_title,
        bodyRes = Res.string.privacy_section_on_device_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_accounts_title,
        bodyRes = Res.string.privacy_section_accounts_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_sync_title,
        bodyRes = Res.string.privacy_section_sync_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_metadata_title,
        bodyRes = Res.string.privacy_section_metadata_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_addons_title,
        bodyRes = Res.string.privacy_section_addons_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_p2p_title,
        bodyRes = Res.string.privacy_section_p2p_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_crash_title,
        bodyRes = Res.string.privacy_section_crash_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_ads_title,
        bodyRes = Res.string.privacy_section_ads_body,
    ),
    PolicySection(
        titleRes = Res.string.privacy_section_control_title,
        bodyRes = Res.string.privacy_section_control_body,
    ),
)

@Composable
fun PrivacyPolicySettingsScreen(
    onBack: () -> Unit,
) {
    SettingsFullScreenPage(title = stringResource(Res.string.compose_settings_page_privacy_policy), onBack = onBack) {
        privacyPolicyContent(isTablet = false)
    }
}

internal fun LazyListScope.privacyPolicyContent(
    isTablet: Boolean,
) {
    item {
        PrivacyPolicyBody(isTablet = isTablet)
    }
}

@Composable
private fun PrivacyPolicyBody(
    isTablet: Boolean,
) {
    SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(Res.string.privacy_last_updated),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
            Text(
                text = stringResource(Res.string.privacy_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
        }

        policySections.forEach { section -> PolicyText(section) }
        PolicyText(PolicySection(Res.string.privacy_section_contact_title, Res.string.privacy_section_contact_body))
    }
}

@Composable
private fun PolicyText(section: PolicySection) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(section.titleRes),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        Text(
            text = stringResource(section.bodyRes),
            style = MaterialTheme.typography.bodyLarge,
            color = openPageDetailColor,
        )
    }
}

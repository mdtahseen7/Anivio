package com.nuvio.app.features.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.auth.DeviceLinkAuthFailure
import com.nuvio.app.core.auth.DeviceLinkAuthState
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.EntryTextButton
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.entryHeadingStyle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_auth_link_cancel
import nuvio.composeapp.generated.resources.compose_auth_link_code_expired
import nuvio.composeapp.generated.resources.compose_auth_link_creating_code
import nuvio.composeapp.generated.resources.compose_auth_link_enter_code
import nuvio.composeapp.generated.resources.compose_auth_link_failed
import nuvio.composeapp.generated.resources.compose_auth_link_open
import nuvio.composeapp.generated.resources.compose_auth_link_open_failed
import nuvio.composeapp.generated.resources.compose_auth_link_sign_in
import nuvio.composeapp.generated.resources.compose_auth_link_signing_in
import nuvio.composeapp.generated.resources.compose_auth_link_try_again
import nuvio.composeapp.generated.resources.compose_auth_link_waiting
import org.jetbrains.compose.resources.stringResource

/** The way in through another device, as it stands on the sign-in page before there is a code. */
@Composable
internal fun DeviceLinkAuthSection(state: DeviceLinkAuthState, enabled: Boolean, onStart: () -> Unit) {
    if (state is DeviceLinkAuthState.Failed) {
        AuthErrorText(
            when (state.reason) {
                DeviceLinkAuthFailure.Expired -> stringResource(Res.string.compose_auth_link_code_expired)
                DeviceLinkAuthFailure.Start,
                DeviceLinkAuthFailure.Complete,
                -> stringResource(Res.string.compose_auth_link_failed)
            },
        )
    }
    EntryButton(
        text = stringResource(
            when (state) {
                DeviceLinkAuthState.Starting -> Res.string.compose_auth_link_creating_code
                is DeviceLinkAuthState.Failed -> Res.string.compose_auth_link_try_again
                else -> Res.string.compose_auth_link_sign_in
            },
        ),
        onClick = onStart,
        filled = false,
        enabled = enabled && state != DeviceLinkAuthState.Starting,
    )
}

/** The code to approve on another device, on a page of its own until it is used or cancelled. */
@Composable
internal fun DeviceLinkPage(state: DeviceLinkAuthState.Waiting, enabled: Boolean, onCancel: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    var openFailed by remember(state.code) { mutableStateOf(false) }
    PlatformBackHandler(enabled = !state.isCompleting, onBack = onCancel)
    AuthPage(
        form = {
            AuthTitle(
                title = stringResource(Res.string.compose_auth_link_sign_in),
                detail = stringResource(Res.string.compose_auth_link_enter_code),
            )
            LinkCode(state.code, Modifier.padding(top = 32.dp, bottom = 20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                NuvioLoadingIndicator(color = MaterialTheme.nuvio.colors.textPrimary, size = 16.dp)
                Text(
                    text = stringResource(
                        if (state.isCompleting) Res.string.compose_auth_link_signing_in else Res.string.compose_auth_link_waiting,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = openPageDetailColor,
                )
            }
        },
        otherWays = {
            if (openFailed) AuthErrorText(stringResource(Res.string.compose_auth_link_open_failed))
            EntryButton(
                text = stringResource(Res.string.compose_auth_link_open),
                busy = state.isCompleting,
                enabled = enabled,
                onClick = { openFailed = runCatching { uriHandler.openUri(state.verificationUrl) }.isFailure },
            )
            EntryTextButton(
                text = stringResource(Res.string.compose_auth_link_cancel),
                onClick = onCancel,
                enabled = !state.isCompleting,
            )
        },
    )
}

@Composable
private fun LinkCode(code: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = code.toList().joinToString(" ") },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        code.forEach { character ->
            Box(
                Modifier.weight(1f, fill = false).widthIn(max = 56.dp).fillMaxWidth().heightIn(min = 64.dp)
                    .clip(RoundedCornerShape(18.dp)).background(openPageFrosted),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = character.toString(),
                    style = entryHeadingStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

package com.nuvio.app.features.p2p

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.openPageDetailColor
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.p2p_consent_body
import nuvio.composeapp.generated.resources.p2p_consent_cancel
import nuvio.composeapp.generated.resources.p2p_consent_enable
import nuvio.composeapp.generated.resources.p2p_consent_title
import org.jetbrains.compose.resources.stringResource

@Composable
fun P2pConsentDialog(
    onEnableP2p: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.p2p_consent_title)) {
        DialogOptions {
            Text(
                text = stringResource(Res.string.p2p_consent_body),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.p2p_consent_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.p2p_consent_enable),
                onClick = onEnableP2p,
                style = DialogButtonStyle.Primary,
            )
        }
    }
}

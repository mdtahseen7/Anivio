package com.nuvio.app.features.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.EntryTextButton
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.entryHeadingStyle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.openPageDetailColor
import kotlinx.coroutines.launch

/** Asked before the hentai providers are listed. It only opens the list, and turns nothing on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdultProvidersSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) } }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = nuvioSafeBottomPadding(12.dp)),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Are you 18 or older?",
                modifier = Modifier.semantics { heading() },
                style = entryHeadingStyle,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
            Text(
                "These providers have adult videos. Each one stays off until you turn it on.",
                modifier = Modifier.padding(bottom = 20.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = openPageDetailColor,
            )
            EntryButton("I’m 18 or older", onClick = { onConfirm(); close() })
            EntryTextButton("Not now", onClick = close)
        }
    }
}

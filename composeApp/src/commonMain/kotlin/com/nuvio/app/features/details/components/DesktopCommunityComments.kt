package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.app.core.ui.NuvioSurfaceCard
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** On a PC the comments open in a window of their own, so a long thread never stretches the page. */
@Composable
internal fun DesktopCommunityComments(metaId: String, modifier: Modifier = Modifier) {
    var open by remember(metaId) { mutableStateOf(false) }

    NuvioSurfaceCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Community comments",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = { open = true }) { Text("Open comments") }
        }
    }

    if (open) {
        Dialog(
            onDismissRequest = { open = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .heightIn(max = 740.dp)
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.85f),
                shape = RoundedCornerShape(24.dp),
                color = CommentsWindowColor,
            ) {
                DesktopCommentsWindow(metaId = metaId, onClose = { open = false })
            }
        }
    }
}

@Composable
internal fun DesktopCommentsWindow(metaId: String, onClose: () -> Unit) {
    val ui = rememberDantotsuCommentsUi(metaId)
    val hazeState = rememberHazeState()
    Box(Modifier.fillMaxSize().background(CommentsWindowColor)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 130.dp),
        ) {
            dantotsuCommentsItems(ui) { content ->
                // The header's row leaves room for the close button beside it.
                Box(Modifier.fillMaxWidth().padding(end = 36.dp)) { content() }
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Close comments", tint = CommentColors.primary)
        }
        DantotsuCommentsComposer(
            ui = ui,
            hazeState = hazeState,
            maxWidth = 904.dp,
            horizontalPadding = 28.dp,
            onShowInfo = null,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        DantotsuCommentEditDialog(ui)
    }
}

private val CommentsWindowColor = Color(0xFF0B0B0D)

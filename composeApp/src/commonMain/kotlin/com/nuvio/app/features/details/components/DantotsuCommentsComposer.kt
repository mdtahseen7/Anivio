package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListFeedPhase
import com.nuvio.app.features.details.DantotsuCommentsRepository
import com.nuvio.app.features.details.threadOf
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch

internal const val COMMENT_MAX_LENGTH = 300

private val GlassColor = Color(0xFF1C1C1E)
private val BarHeight = 52.dp

/**
 * The floating comment box. A slim glass pill until it's used, then it opens to fit the text and
 * rides above the keyboard.
 */
@Composable
internal fun DantotsuCommentsComposer(
    ui: DantotsuCommentsUi,
    hazeState: HazeState,
    maxWidth: Dp,
    horizontalPadding: Dp,
    /** Null where there is no details page to go back to, such as the comments window on a PC. */
    onShowInfo: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val state = ui.state
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var text by rememberSaveable(ui.mediaId) { mutableStateOf("") }
    var isSpoiler by rememberSaveable(ui.mediaId) { mutableStateOf(false) }

    val density = LocalDensity.current
    val keyboardHeight = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val replyingTo = state.replyingTo
    val isConnected = state.phase != AniListFeedPhase.NOT_CONNECTED
    val isOpen = isConnected && (keyboardHeight > 0.dp || text.isNotEmpty() || replyingTo != null)

    LaunchedEffect(replyingTo?.id) {
        if (replyingTo != null) runCatching { focusRequester.requestFocus() }
    }

    fun send() {
        val mediaId = ui.mediaId ?: return
        scope.launch {
            val posted = DantotsuCommentsRepository.post(mediaId, text, replyingTo?.id, if (isSpoiler) 1 else null)
            if (!posted) return@launch
            text = ""
            isSpoiler = false
            focusManager.clearFocus()
            if (replyingTo != null) {
                DantotsuCommentsRepository.setReplyingTo(null)
                // Open the thread, so the new reply is there to see.
                ui.openThreads[replyingTo.id] = true
                ui.state.comments.threadOf(replyingTo.id)?.let { ui.openThreads[it.id] = true }
                if (replyingTo.replies.size < replyingTo.replyCount) DantotsuCommentsRepository.loadReplies(replyingTo.id)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // Comments fade out behind the box instead of running into it.
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD90B0B0D))))
            .padding(top = 40.dp, bottom = maxOf(keyboardHeight + 10.dp, nuvioSafeBottomPadding(14.dp))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = if (isOpen) 10.dp else horizontalPadding)
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!isOpen && onShowInfo != null) {
                Box(
                    modifier = Modifier
                        .size(BarHeight)
                        .glass(hazeState, CircleShape, alpha = 0.58f)
                        .clickable(role = Role.Button, onClick = onShowInfo),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = "Back to details", tint = CommentColors.primary, modifier = Modifier.size(22.dp))
                }
            }
            if (ui.mediaId == null) return@Row
            Column(
                modifier = Modifier
                    .weight(1f)
                    .glass(hazeState, RoundedCornerShape(BarHeight / 2), alpha = if (isOpen) 0.78f else 0.58f)
                    .padding(8.dp),
            ) {
                if (!isConnected) {
                    Box(Modifier.heightIn(min = 36.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = "Connect AniList to comment",
                            style = MaterialTheme.typography.bodyLarge,
                            color = CommentColors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    return@Column
                }
                if (replyingTo != null) {
                    ReplyingToLine(replyingTo.username.ifBlank { "Anonymous" }) { DantotsuCommentsRepository.setReplyingTo(null) }
                }
                state.postError?.let { error ->
                    Text(
                        text = error,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CommentColors.danger,
                    )
                }
                Row(
                    modifier = Modifier.heightIn(min = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isOpen) ComposerAvatar()
                    CommentField(
                        text = text,
                        onTextChange = { text = it.take(COMMENT_MAX_LENGTH) },
                        hint = if (replyingTo != null) "Write a reply" else "Add a comment",
                        // Kept as it is until the comment goes through, so a failed one loses nothing.
                        readOnly = state.isPosting,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .padding(horizontal = if (isOpen) 8.dp else 0.dp, vertical = 6.dp),
                    )
                }
                if (isOpen) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CommentPill(
                            label = "Spoiler",
                            onClick = { isSpoiler = !isSpoiler },
                            icon = Icons.Rounded.VisibilityOff,
                            selected = isSpoiler,
                            modifier = Modifier.semantics { selected = isSpoiler },
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${COMMENT_MAX_LENGTH - text.length}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CommentColors.secondary,
                        )
                        SendButton(enabled = text.isNotBlank() && !state.isPosting, isPosting = state.isPosting, onClick = ::send)
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentField(
    text: String,
    onTextChange: (String) -> Unit,
    hint: String,
    readOnly: Boolean,
    modifier: Modifier,
) {
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = modifier,
        readOnly = readOnly,
        textStyle = style.copy(color = CommentColors.primary),
        cursorBrush = SolidColor(MaterialTheme.nuvio.colors.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        maxLines = 6,
        decorationBox = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) {
                    Text(hint, style = style, color = CommentColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                field()
            }
        },
    )
}

@Composable
private fun ComposerAvatar() {
    val account = remember { AniListAuthRepository.snapshot() }
    CommentAvatar(name = account.username?.takeIf(String::isNotBlank) ?: "You", imageUrl = account.avatarUrl, size = 32.dp)
}

@Composable
private fun ReplyingToLine(name: String, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.padding(start = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, tint = CommentColors.secondary, modifier = Modifier.size(16.dp))
        Text("Replying to", style = MaterialTheme.typography.bodyMedium, color = CommentColors.secondary)
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = CommentColors.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.size(width = 40.dp, height = 32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Cancel reply", tint = CommentColors.secondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SendButton(enabled: Boolean, isPosting: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (enabled) tokens.colors.accent else CommentColors.fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isPosting) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = CommentColors.primary, strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = "Post comment",
                tint = if (enabled) tokens.colors.onAccent else CommentColors.secondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun Modifier.glass(hazeState: HazeState, shape: Shape, alpha: Float): Modifier = this
    .clip(shape)
    .hazeEffect(state = hazeState) { blurRadius = 24.dp }
    .background(GlassColor.copy(alpha = alpha))
    .border(0.7.dp, CommentColors.fill, shape)

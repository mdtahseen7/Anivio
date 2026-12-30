package com.nuvio.app.features.details.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListFeedPhase
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.details.DantotsuComment
import com.nuvio.app.features.details.DantotsuCommentsRepository
import com.nuvio.app.features.details.DantotsuCommentsUiState

enum class DantotsuCommentSort(val apiValue: Int, val label: String) {
    NEWEST(0, "Newest"),
    OLDEST(1, "Oldest"),
    HIGHEST_RATED(2, "Highest rated"),
}

/** One title's comments, plus what the reader has opened, kept while rows scroll in and out. */
@Stable
internal class DantotsuCommentsUi(val mediaId: Int?) {
    var state by mutableStateOf(DantotsuCommentsUiState(mediaId = mediaId))
    var editing by mutableStateOf<DantotsuComment?>(null)
    val openThreads = mutableStateMapOf<Int, Boolean>()
    val revealedSpoilers = mutableStateMapOf<Int, Boolean>()

    fun toggleThread(comment: DantotsuComment) {
        val open = openThreads[comment.id] != true
        openThreads[comment.id] = open
        if (open && comment.replies.size < comment.replyCount) DantotsuCommentsRepository.loadReplies(comment.id)
    }
}

/** Loads the title's comments, and again if the account changes while the page is open. */
@Composable
internal fun rememberDantotsuCommentsUi(metaId: String): DantotsuCommentsUi {
    val mediaId = parseAniListMediaId(metaId)
    val ui = remember(mediaId) { DantotsuCommentsUi(mediaId) }
    if (mediaId != null) {
        val session by AniListAuthRepository.session.collectAsStateWithLifecycle()
        val loaded by DantotsuCommentsRepository.uiState.collectAsStateWithLifecycle()
        ui.state = loaded.forTitle(mediaId, session)
        LaunchedEffect(mediaId, session) {
            DantotsuCommentsRepository.start(mediaId)
        }
    }
    return ui
}

/** Lays the comments straight on the details page, one lazy row each, so only visible GIFs load. */
internal fun LazyListScope.dantotsuCommentsItems(
    ui: DantotsuCommentsUi,
    container: @Composable (content: @Composable () -> Unit) -> Unit,
) {
    val state = ui.state
    if (ui.mediaId == null) {
        item(key = "comments-unavailable") {
            container { CommentsMessage(Icons.Rounded.ChatBubbleOutline, "No comments here", "This title isn't on AniList, so it has no comments.") }
        }
        return
    }
    item(key = "comments-header") { container { CommentsHeader(state) } }

    val hasMore = state.totalPages > state.page + 1
    val error = state.errorMessage
    when {
        state.phase == AniListFeedPhase.NOT_CONNECTED -> item(key = "comments-connect") {
            container {
                CommentsMessage(
                    icon = Icons.Rounded.Link,
                    title = "Connect AniList to join in",
                    text = "You can read and write comments once AniList is connected in Settings → Tracking.",
                )
            }
        }
        state.phase == AniListFeedPhase.LOADING -> item(key = "comments-loading") {
            container { CommentsLoading() }
        }
        state.phase == AniListFeedPhase.FAILED -> item(key = "comments-failed") {
            container {
                CommentsMessage(Icons.Rounded.CloudOff, "Couldn't load comments", error.orEmpty(), onRetry = DantotsuCommentsRepository::refresh)
            }
        }
        state.comments.isEmpty() -> item(key = "comments-empty") {
            container {
                CommentsMessage(Icons.Rounded.ChatBubbleOutline, "No comments yet", "Be the first to say something about this one.")
            }
        }
        else -> {
            if (error != null && !hasMore) {
                item(key = "comments-error") { container { CommentsInlineError(error) } }
            }
            itemsIndexed(state.comments, key = { _, comment -> "comment-${comment.id}" }) { index, comment ->
                container { DantotsuCommentThread(comment = comment, ui = ui, showDivider = index > 0) }
            }
            if (hasMore) {
                item(key = "comments-more") {
                    container {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            error?.let { CommentsInlineError(it) }
                            CommentPill(
                                label = if (state.isLoadingMore) "Loading…" else "Load more comments",
                                onClick = DantotsuCommentsRepository::loadMore,
                                enabled = !state.isLoadingMore,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentsHeader(state: DantotsuCommentsUiState) {
    var sortOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    val isConnected = state.phase != AniListFeedPhase.NOT_CONNECTED

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailSectionTitle(title = "Comments", fullWidth = false)
        if (isConnected) {
            Box {
                CommentPill(label = state.sort.label, onClick = { sortOpen = true }, showArrow = true)
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    DantotsuCommentSort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sort.label) },
                            trailingIcon = if (sort == state.sort) {
                                { Icon(Icons.Rounded.Check, contentDescription = "Selected", modifier = Modifier.size(18.dp)) }
                            } else null,
                            onClick = {
                                sortOpen = false
                                DantotsuCommentsRepository.setSort(sort)
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box {
            CommentMenuButton("Comment options") { menuOpen = true }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (isConnected) {
                    DropdownMenuItem(
                        text = { Text("Refresh") },
                        onClick = {
                            menuOpen = false
                            DantotsuCommentsRepository.refresh()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Community rules") },
                    onClick = {
                        menuOpen = false
                        showRules = true
                    },
                )
            }
        }
    }

    if (showRules) {
        AlertDialog(
            onDismissRequest = { showRules = false },
            title = { Text("Community rules") },
            text = {
                Text("Be respectful, avoid harassment and spam, and use spoiler labels when discussing plot details. Comments are limited to 300 characters.")
            },
            confirmButton = { TextButton(onClick = { showRules = false }) { Text("Got it") } },
        )
    }
}

@Composable
private fun CommentsMessage(
    icon: ImageVector,
    title: String,
    text: String,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = CommentColors.secondary, modifier = Modifier.size(30.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = CommentColors.primary, textAlign = TextAlign.Center)
        Text(
            text = text,
            modifier = Modifier.widthIn(max = 300.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = CommentColors.secondary,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(6.dp))
            CommentPill(label = "Try again", onClick = onRetry)
        }
    }
}

@Composable
private fun CommentsInlineError(message: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = CommentColors.danger)
        Text(
            text = "Dismiss",
            modifier = Modifier.clickable(onClick = DantotsuCommentsRepository::clearError).padding(vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            color = CommentColors.primary,
        )
    }
}

@Composable
internal fun DantotsuCommentEditDialog(ui: DantotsuCommentsUi) {
    val comment = ui.editing ?: return
    var text by remember(comment.id) { mutableStateOf(comment.content) }
    AlertDialog(
        onDismissRequest = { ui.editing = null },
        title = { Text("Edit comment") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(COMMENT_MAX_LENGTH) },
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${text.length}/$COMMENT_MAX_LENGTH") },
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    DantotsuCommentsRepository.edit(comment.id, text)
                    ui.editing = null
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { ui.editing = null }) { Text("Cancel") } },
    )
}

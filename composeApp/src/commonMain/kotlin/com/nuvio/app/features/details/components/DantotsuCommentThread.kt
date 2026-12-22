package com.nuvio.app.features.details.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.CommentPart
import com.nuvio.app.features.details.DantotsuComment
import com.nuvio.app.features.details.DantotsuCommentsRepository
import com.nuvio.app.features.details.commentAge
import com.nuvio.app.features.details.commentThreadRows
import com.nuvio.app.features.details.parseCommentParts

/** White at fixed strengths, so text and lines keep their contrast over any artwork. */
internal object CommentColors {
    val primary: Color @Composable get() = MaterialTheme.nuvio.colors.textPrimary
    val secondary: Color @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.72f)
    val fill: Color @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.12f)
    val line: Color @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.18f)
    val danger = Color(0xFFFF8FA8)
}

private val AvatarSize = 36.dp
private val ReplyAvatarSize = 26.dp
private val AvatarGap = 12.dp
private val TextStart = AvatarSize + AvatarGap
private val ThreadLineX = AvatarSize / 2
private val ReplyGap = 18.dp

/** A comment and, when opened, its replies, joined by a thin line. */
@Composable
internal fun DantotsuCommentThread(
    comment: DantotsuComment,
    ui: DantotsuCommentsUi,
    showDivider: Boolean,
) {
    val rows = commentThreadRows(comment) { ui.openThreads[it] == true }
    val isOpen = comment.replyCount > 0 && ui.openThreads[comment.id] == true
    val lineColor = CommentColors.line

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(Modifier.padding(start = TextStart, bottom = 18.dp).fillMaxWidth().height(0.7.dp).background(CommentColors.fill))
        }
        Box(
            Modifier.drawBehind {
                if (isOpen) {
                    val x = ThreadLineX.toPx()
                    drawLine(lineColor, Offset(x, (AvatarSize + 6.dp).toPx()), Offset(x, size.height), 1.5.dp.toPx())
                }
            },
        ) {
            CommentRow(comment = comment, ui = ui, avatarSize = AvatarSize, bottomPadding = if (isOpen) ReplyGap else 0.dp)
        }
        if (isOpen) {
            val showsLoading = comment.replies.isEmpty() && ui.state.errorMessage == null
            rows.forEachIndexed { index, row ->
                ThreadElbow(isLast = index == rows.lastIndex, lineColor = lineColor) {
                    CommentRow(comment = row.comment, ui = ui, avatarSize = ReplyAvatarSize, replyingTo = row.replyingTo)
                }
            }
            if (showsLoading) {
                ThreadElbow(isLast = true, lineColor = lineColor) { SkeletonRow(ReplyAvatarSize) }
            } else if (comment.replies.isEmpty()) {
                CommentTextButton("Couldn't load the replies. Try again", Modifier.padding(start = TextStart)) {
                    DantotsuCommentsRepository.clearError()
                    DantotsuCommentsRepository.loadReplies(comment.id)
                }
            }
            // One way to close the whole thread, below it, so nothing breaks up the replies.
            RepliesToggle("Hide replies", Modifier.padding(start = TextStart)) { ui.toggleThread(comment) }
        }
    }
}

/** Draws the curve from the thread line to one reply. */
@Composable
private fun ThreadElbow(
    isLast: Boolean,
    lineColor: Color,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = ThreadLineX.toPx()
                val middle = ReplyAvatarSize.toPx() / 2
                val radius = 10.dp.toPx()
                val width = 1.5.dp.toPx()
                val elbow = Path().apply {
                    moveTo(x, 0f)
                    lineTo(x, middle - radius)
                    quadraticTo(x, middle, x + radius, middle)
                    lineTo((TextStart - 6.dp).toPx(), middle)
                }
                drawPath(elbow, lineColor, style = Stroke(width))
                if (!isLast) drawLine(lineColor, Offset(x, middle - radius), Offset(x, size.height), width)
            }
            .padding(start = TextStart, bottom = if (isLast) 0.dp else ReplyGap),
    ) {
        content()
    }
}

@Composable
private fun CommentRow(
    comment: DantotsuComment,
    ui: DantotsuCommentsUi,
    avatarSize: Dp,
    replyingTo: String? = null,
    bottomPadding: Dp = 0.dp,
) {
    val name = comment.username.ifBlank { "Anonymous" }
    val body = MaterialTheme.typography.bodyLarge
    Row(modifier = Modifier.fillMaxWidth().padding(bottom = bottomPadding)) {
        CommentAvatar(name = name, imageUrl = comment.profilePictureUrl, size = avatarSize)
        Spacer(Modifier.width(AvatarGap))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(
                        text = name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelLarge,
                        color = CommentColors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (comment.isAdmin) CommentBadge("ADMIN") else if (comment.isMod) CommentBadge("MOD")
                    Text(
                        text = commentAge(comment.timestamp, EpisodeReleaseDatePlatform.nowEpochMs()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CommentColors.secondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (!comment.deleted) CommentMenu(comment, ui)
            }
            Spacer(Modifier.height(4.dp))
            when {
                comment.deleted -> Text("Comment deleted", style = body, color = CommentColors.secondary)
                comment.tag != null && ui.revealedSpoilers[comment.id] != true -> HiddenSpoiler(comment.content) {
                    ui.revealedSpoilers[comment.id] = true
                }
                else -> Column {
                    if (replyingTo != null) {
                        Text(
                            text = "To $replyingTo",
                            modifier = Modifier.padding(bottom = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CommentColors.secondary,
                        )
                    }
                    CommentContent(comment.content, style = body.copy(color = CommentColors.primary))
                }
            }
            if (!comment.deleted) CommentActions(comment)
            if (comment.replyCount > 0 && ui.openThreads[comment.id] != true) {
                val count = comment.replyCount
                RepliesToggle(if (count == 1) "View 1 reply" else "View $count replies") { ui.toggleThread(comment) }
            }
        }
    }
}

@Composable
private fun RepliesToggle(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 24.dp, height = 1.5.dp).background(CommentColors.line))
        Text(
            text = label,
            modifier = Modifier.padding(vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = CommentColors.primary,
        )
    }
}

@Composable
private fun CommentActions(comment: DantotsuComment) {
    // Shifted left so the first icon, not its touch area, lines up with the text.
    Row(
        modifier = Modifier.offset(x = (-10).dp).padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val upvoted = comment.userVoteType == 1
        val downvoted = comment.userVoteType == -1
        VoteButton(if (upvoted) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, "Like", upvoted) {
            DantotsuCommentsRepository.vote(comment.id, 1)
        }
        Text(
            text = "${comment.totalVotes}",
            style = MaterialTheme.typography.labelLarge,
            color = if (upvoted || downvoted) CommentColors.primary else CommentColors.secondary,
        )
        VoteButton(if (downvoted) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown, "Dislike", downvoted) {
            DantotsuCommentsRepository.vote(comment.id, -1)
        }
        Spacer(Modifier.width(4.dp))
        CommentTextButton("Reply", color = CommentColors.secondary) { DantotsuCommentsRepository.setReplyingTo(comment) }
    }
}

@Composable
private fun VoteButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 38.dp, height = 40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (active) "$label, selected" else label,
            tint = if (active) MaterialTheme.nuvio.colors.accent else CommentColors.secondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun CommentTextButton(
    label: String,
    modifier: Modifier = Modifier,
    color: Color = CommentColors.primary,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 11.dp),
        style = MaterialTheme.typography.labelLarge,
        color = color,
    )
}

@Composable
private fun CommentMenu(comment: DantotsuComment, ui: DantotsuCommentsUi) {
    var open by remember { mutableStateOf(false) }
    val user = ui.state.signedInUser
    val isOwner = user != null && user.id == comment.userId
    fun choose(action: () -> Unit): () -> Unit = {
        open = false
        action()
    }
    Box {
        CommentMenuButton("Comment actions", iconSize = 18.dp) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Reply") }, onClick = choose { DantotsuCommentsRepository.setReplyingTo(comment) })
            if (isOwner) {
                DropdownMenuItem(text = { Text("Edit") }, onClick = choose { ui.editing = comment })
                DropdownMenuItem(text = { Text("Delete comment") }, onClick = choose { DantotsuCommentsRepository.delete(comment.id) })
            } else {
                DropdownMenuItem(
                    text = { Text("Report comment") },
                    onClick = choose { DantotsuCommentsRepository.report(comment.id, "Reported from Anivio") },
                )
            }
            if (user?.isAdmin == true || user?.isMod == true) {
                DropdownMenuItem(text = { Text("Ban user") }, onClick = choose { DantotsuCommentsRepository.ban(comment.username) })
            }
        }
    }
}

@Composable
internal fun CommentMenuButton(label: String, iconSize: Dp = 22.dp, onClick: () -> Unit) {
    // Drawn at icon height, so the touch area doesn't push the name line apart.
    Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.height(iconSize)) {
        Box(
            modifier = Modifier
                .offset(x = 9.dp)
                .size(width = 40.dp, height = iconSize + 14.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MoreHoriz, contentDescription = label, tint = CommentColors.secondary, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * Bars in the exact shape of the hidden words, so the page doesn't move when they are shown. The
 * words and any pictures stay out of reach, for screen readers and the network too, until then.
 */
@Composable
private fun HiddenSpoiler(content: String, onReveal: () -> Unit) {
    val hiddenText = remember(content) {
        parseCommentParts(content).filterIsInstance<CommentPart.Text>()
            .joinToString(" ") { it.text }
            .ifBlank { "A picture is hidden in here" }
    }
    var layout by remember(hiddenText) { mutableStateOf<TextLayoutResult?>(null) }
    val barColor = CommentColors.line
    Box(
        modifier = Modifier
            .clickable(onClick = onReveal)
            .clearAndSetSemantics {
                contentDescription = "Spoiler, tap to show"
                role = Role.Button
                onClick {
                    onReveal()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = hiddenText,
            modifier = Modifier.padding(vertical = 4.dp).drawBehind {
                val result = layout ?: return@drawBehind
                for (line in 0 until result.lineCount) {
                    val top = result.getLineTop(line)
                    val bottom = result.getLineBottom(line)
                    val height = (bottom - top) * 0.62f
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(result.getLineLeft(line), (top + bottom - height) / 2),
                        size = Size(result.getLineRight(line) - result.getLineLeft(line), height),
                        cornerRadius = CornerRadius(height / 2),
                    )
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            color = Color.Transparent,
            onTextLayout = { layout = it },
        )
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xE6141416))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = CommentColors.primary, modifier = Modifier.size(15.dp))
            Text("Spoiler, tap to show", style = MaterialTheme.typography.labelLarge, color = CommentColors.primary, maxLines = 1)
        }
    }
}

@Composable
internal fun CommentAvatar(name: String, imageUrl: String?, size: Dp) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(CommentColors.fill),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.first().uppercase(), style = MaterialTheme.typography.labelLarge, color = CommentColors.primary)
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun CommentBadge(label: String) {
    Text(
        text = label,
        modifier = Modifier.clip(CircleShape).background(CommentColors.fill).padding(horizontal = 7.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = CommentColors.primary,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
internal fun CommentPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    showArrow: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    val contentColor = if (selected) tokens.colors.onAccent else CommentColors.primary
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) tokens.colors.accent else CommentColors.fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = contentColor, maxLines = 1)
        if (showArrow) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = CommentColors.secondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun CommentsLoading() {
    Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
        repeat(3) { SkeletonRow(AvatarSize) }
    }
}

@Composable
private fun SkeletonRow(avatarSize: Dp) {
    val pulse by rememberInfiniteTransition(label = "comments_loading").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "comments_loading_alpha",
    )
    val color = CommentColors.fill
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = pulse }
            .clearAndSetSemantics { contentDescription = "Loading comments" },
        horizontalArrangement = Arrangement.spacedBy(AvatarGap),
    ) {
        Box(Modifier.size(avatarSize).clip(CircleShape).background(color))
        Column(modifier = Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(0.32f, 0.94f, 0.7f).forEach { part ->
                Box(Modifier.fillMaxWidth(part).height(12.dp).clip(CircleShape).background(color))
            }
        }
    }
}

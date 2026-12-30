package com.nuvio.app.features.details

import kotlin.time.Instant

/** One reply as drawn under its comment. Replies to replies stay in the same column, naming who they answer. */
internal data class CommentThreadRow(val comment: DantotsuComment, val replyingTo: String? = null)

/** The replies to draw under [root], with the opened threads below each of them. */
internal fun commentThreadRows(root: DantotsuComment, isOpen: (Int) -> Boolean): List<CommentThreadRow> = buildList {
    fun addReplies(parent: DantotsuComment, name: String?) {
        if (!isOpen(parent.id)) return
        parent.replies.forEach { reply ->
            add(CommentThreadRow(reply, name))
            addReplies(reply, reply.username.ifBlank { "Anonymous" })
        }
    }
    addReplies(root, null)
}

/** The top comment of the thread that holds [id]. */
internal fun List<DantotsuComment>.threadOf(id: Int): DantotsuComment? = firstOrNull { it.contains(id) }

private fun DantotsuComment.contains(id: Int): Boolean = this.id == id || replies.any { it.contains(id) }

internal fun DantotsuComment.updating(id: Int, transform: (DantotsuComment) -> DantotsuComment): DantotsuComment = when {
    this.id == id -> transform(this)
    replies.any { it.contains(id) } -> copy(replies = replies.map { it.updating(id, transform) })
    else -> this
}

/** How long ago a comment was written, short enough to sit beside the name. */
internal fun commentAge(timestamp: String, nowEpochMs: Long): String {
    val writtenAt = runCatching { Instant.parse(timestamp).toEpochMilliseconds() }.getOrNull() ?: return timestamp
    val minutes = ((nowEpochMs - writtenAt) / 60_000L).coerceAtLeast(0)
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> "now"
        hours < 1 -> "${minutes}m"
        days < 1 -> "${hours}h"
        days < 7 -> "${days}d"
        days < 30 -> "${days / 7}w"
        days < 365 -> "${days / 30}mo"
        else -> "${days / 365}y"
    }
}

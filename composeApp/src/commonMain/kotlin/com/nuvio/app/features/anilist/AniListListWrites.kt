package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMediaListEntry
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** What AniList says a write left behind. */
internal sealed interface AniListListWrite {
    data class Saved(val entry: AniListMediaListEntry) : AniListListWrite
    data class Removed(val entryId: Int) : AniListListWrite
}

/** Reads the entry a `SaveMediaListEntry` mutation returned, or null when the answer cannot be used. */
internal fun decodeSavedListEntry(data: JsonObject): AniListMediaListEntry? {
    val saved = data["SaveMediaListEntry"] as? JsonObject ?: return null
    return runCatching { AniListClient.json.decodeFromJsonElement(AniListMediaListEntry.serializer(), saved) }
        .getOrNull()
        ?.takeIf { it.id != null && it.status != null && it.media != null }
}

internal fun isListEntryDeleted(data: JsonObject): Boolean =
    ((data["DeleteMediaListEntry"] as? JsonObject)?.get("deleted") as? JsonPrimitive)?.booleanOrNull == true

/**
 * True when AniList may still change this entry by itself: it completes a title on its last episode and
 * fills in the progress of a completed one. The lists are then read again rather than guessed at.
 */
internal fun AniListMediaListEntry.mayStillChange(): Boolean {
    val total = media?.let { it.episodes ?: it.chapters }?.takeIf { it > 0 } ?: return false
    val isFinished = (progress ?: 0) >= total
    return isFinished != (status == AniListListStatus.COMPLETED)
}

/** The lists as they are after [write], without reading them again. */
internal fun AniListListsSnapshot.withWrite(write: AniListListWrite): AniListListsSnapshot = when (write) {
    is AniListListWrite.Removed -> copy(
        anime = anime.filterNot { it.id == write.entryId },
        manga = manga.filterNot { it.id == write.entryId },
    )

    is AniListListWrite.Saved ->
        if (write.entry.media?.type == "MANGA") copy(manga = manga.withEntry(write.entry))
        else copy(anime = anime.withEntry(write.entry))
}

private fun List<AniListMediaListEntry>.withEntry(entry: AniListMediaListEntry): List<AniListMediaListEntry> {
    val index = indexOfFirst { it.id == entry.id || it.media?.id == entry.media?.id }
    if (index < 0) return this + entry
    // Another device can have written between this write and a list read that already has its change.
    if ((this[index].updatedAt ?: 0L) > (entry.updatedAt ?: Long.MAX_VALUE)) return this
    return toMutableList().also { it[index] = entry }
}

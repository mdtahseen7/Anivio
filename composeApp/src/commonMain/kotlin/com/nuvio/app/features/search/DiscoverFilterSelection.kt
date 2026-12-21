package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** AniList's `MediaSeason` values. The names are sent to AniList verbatim, so they must not change. */
@Serializable
enum class DiscoverSeason { WINTER, SPRING, SUMMER, FALL }

/** AniList's `MediaStatus` values. The names are sent to AniList verbatim, so they must not change. */
@Serializable
enum class DiscoverStatus { RELEASING, FINISHED, NOT_YET_RELEASED, CANCELLED, HIATUS }

/**
 * AniList's `MediaFormat` values that Discover offers. The names are sent to AniList verbatim, so
 * they must not change. `MOVIE` is absent on purpose: movies are already their own content type.
 */
@Serializable
enum class DiscoverFormat {
    TV,
    TV_SHORT,
    OVA,
    ONA,
    SPECIAL,
    MUSIC,
    MANGA,
    NOVEL,
    ONE_SHOT,
    ;

    companion object {
        private val ANIME_SERIES = listOf(TV, TV_SHORT, OVA, ONA, SPECIAL, MUSIC)
        private val MANGA_FORMATS = listOf(MANGA, NOVEL, ONE_SHOT)

        /**
         * The formats that narrow [contentType] further. Movies have exactly one format, so they get
         * none; offering one there could only ever empty the grid.
         */
        fun optionsFor(contentType: String?): List<DiscoverFormat> = when (contentType?.lowercase()) {
            "movie" -> emptyList()
            "manga" -> MANGA_FORMATS
            else -> ANIME_SERIES
        }
    }
}

/**
 * Everything the Discover filter sheet can combine, on top of the type and sort dropdowns.
 *
 * Genres and tags are kept apart because AniList filters them through different arguments, and the
 * selection is persisted: a restored tag must not be sent as a genre just because the vocabulary
 * that tells the two apart has not loaded yet.
 */
@Serializable
data class DiscoverFilterSelection(
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val season: DiscoverSeason? = null,
    val formats: List<DiscoverFormat> = emptyList(),
    val status: DiscoverStatus? = null,
) {
    val isEmpty: Boolean
        get() = genres.isEmpty() && tags.isEmpty() && year == null && season == null &&
            formats.isEmpty() && status == null

    /** Genre and tag names together, in the order the chip row lists them. */
    val names: List<String>
        get() = genres + tags

    /**
     * One canonical form per combination: trimmed, de-duplicated and sorted. Two selections that
     * mean the same thing then produce the same request and share cached pages, and "the first
     * genre" handed to single-genre fallbacks is stable rather than whichever was tapped first.
     */
    fun normalized(): DiscoverFilterSelection = DiscoverFilterSelection(
        genres = genres.normalizedNames(),
        tags = tags.normalizedNames(),
        year = year?.takeIf { it > 0 },
        season = season,
        formats = formats.distinct().sortedBy { it.ordinal },
        status = status,
    )

    /**
     * Sorts every picked name into genres or tags against [tagNames], the vocabulary the chips were
     * built from. The filter sheet treats the names as one list, so this is where they split. A name
     * already filed as a tag stays one, so a restored selection survives the vocabulary not having
     * loaded yet.
     */
    fun withNamesClassified(tagNames: Set<String>): DiscoverFilterSelection {
        val isTag = { name: String -> name in tagNames || name in tags }
        val picked = names
        return copy(
            genres = picked.filterNot(isTag),
            tags = picked.filter(isTag),
        ).normalized()
    }

    private fun List<String>.normalizedNames(): List<String> =
        map(String::trim).filter(String::isNotEmpty).distinct().sorted()
}

/**
 * Persistence format for [DiscoverFilterSelection], one entry per content mode.
 *
 * An unreadable entry (an older or newer app wrote it, or it was corrupted) is treated as "no
 * filters" rather than an error: losing a filter choice is better than a Discover tab that fails to
 * open.
 */
internal object DiscoverFilterSelectionCodec {
    private val log = Logger.withTag("DiscoverFilterSelection")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    /** Returns null for an empty selection, which callers store as "nothing saved". */
    fun encode(selection: DiscoverFilterSelection): String? {
        val normalized = selection.normalized()
        if (normalized.isEmpty) return null
        return json.encodeToString(DiscoverFilterSelection.serializer(), normalized)
    }

    fun decode(payload: String?): DiscoverFilterSelection {
        if (payload.isNullOrBlank()) return DiscoverFilterSelection()
        return runCatching { json.decodeFromString(DiscoverFilterSelection.serializer(), payload).normalized() }
            .onFailure { error -> log.w(error) { "Discarding unreadable Discover filter selection" } }
            .getOrDefault(DiscoverFilterSelection())
    }
}

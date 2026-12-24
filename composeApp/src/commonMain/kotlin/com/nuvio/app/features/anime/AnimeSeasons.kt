package com.nuvio.app.features.anime

import androidx.compose.runtime.Composable
import com.nuvio.app.core.anilist.FribbAnimeLists
import com.nuvio.app.core.anilist.FribbEntry
import com.nuvio.app.features.anilist.ANILIST_SEASON
import com.nuvio.app.features.anilist.isAniListId
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.details.FranchiseRelationKind
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.loadFranchiseWatchOrder
import com.nuvio.app.features.details.toMetaPreview
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_season_part
import org.jetbrains.compose.resources.stringResource

/**
 * One season of an anime. AniList has a title of its own for every season, so [id] is the title to
 * open for it. A season that came out in parts is several titles too: same [number], next [part].
 */
internal data class AnimeSeason(val id: String, val number: Int, val part: Int = 1)

@Composable
internal fun AnimeSeason.label(): String =
    if (part > 1) stringResource(Res.string.episodes_season_part, number, part)
    else stringResource(Res.string.episodes_season, number)

internal object AnimeSeasons {
    private const val RELATIONS_TIMEOUT_MS = 10_000L

    /** Worked out from AniList's relations, by each title in them, so that a show is asked about once. */
    private val fromRelations = mutableMapOf<String, List<AnimeSeason>>()
    private val mutex = Mutex()

    /**
     * All seasons of the anime that [meta] is one season of, in order, or none when there is nothing to
     * choose from: a single season, a film or special, or a title that already carries several seasons.
     *
     * The anime id list answers this without a request to AniList. Only for a title that the list does
     * not have are AniList's prequels and sequels followed.
     */
    suspend fun of(meta: MetaDetails): List<AnimeSeason> = withContext(Dispatchers.Default) {
        if (!meta.isSingleAnimeSeason()) return@withContext emptyList()
        val aniListId = parseAniListMediaId(meta.id) ?: meta.animeEpisodeIds?.aniListId
        val malId = meta.animeEpisodeIds?.malId ?: malIdOf(meta.id)
        val listed = FribbAnimeLists.seasonsOf(aniListId, malId)
        val seasons = if (listed != null) animeSeasonsFromList(listed, meta.id, aniListId, malId) else relatedSeasons(meta)
        seasons.takeIf { it.size > 1 }.orEmpty()
    }

    /** The episodes of [season], or null when they can't be loaded now. */
    suspend fun load(type: String, season: AnimeSeason): MetaDetails? =
        runCatchingUnlessCancelled { MetaDetailsRepository.fetch(type, season.id) }.getOrNull()?.takeIf { it.id == season.id }?.let { meta ->
            meta.copy(videos = meta.videos.map { it.copy(displaySeasonNumber = it.displaySeasonNumber ?: season.number) })
        }

    private suspend fun relatedSeasons(meta: MetaDetails): List<AnimeSeason> {
        mutex.withLock { fromRelations[meta.id] }?.let { return it }
        val hasStoryLine = meta.franchiseRelations.any {
            it.kind == FranchiseRelationKind.Prequel || it.kind == FranchiseRelationKind.Sequel
        }
        if (!hasStoryLine) return emptyList()
        val order = withTimeoutOrNull(RELATIONS_TIMEOUT_MS) {
            runCatchingUnlessCancelled { loadFranchiseWatchOrder(meta.toMetaPreview(), meta.franchiseRelations) }.getOrNull()
        } ?: return emptyList()
        val seasons = animeSeasonsFromTitles(order.main.map { it.title }, meta.id)
        mutex.withLock { seasons.forEach { fromRelations[it.id] = seasons } }
        return seasons
    }
}

private fun MetaDetails.isSingleAnimeSeason(): Boolean =
    !type.equals("movie", ignoreCase = true) &&
        (isAniListId(id) || malIdOf(id) != null) &&
        videos.all { it.season == null || it.season == ANILIST_SEASON }

private fun malIdOf(id: String): Int? =
    id.takeIf { it.startsWith("mal:", ignoreCase = true) }?.substringAfter(':')?.substringBefore(':')?.toIntOrNull()

/** [rows] are one show's seasons in order. The one that is open keeps [currentId], whichever site it came from. */
internal fun animeSeasonsFromList(
    rows: List<FribbEntry>,
    currentId: String,
    aniListId: Int?,
    malId: Int?,
): List<AnimeSeason> = numberParts(
    rows.mapNotNull { row ->
        val isCurrent = if (aniListId != null && row.anilistId != null) row.anilistId == aniListId
            else malId != null && row.malId == malId
        val id = if (isCurrent) currentId
            else "anilist:${row.anilistId ?: return@mapNotNull null}"
        id to row.seasonNumber
    },
)

private val seasonFormats = setOf("TV", "TV_SHORT", "ONA")
private val laterPart = Regex("""\b(?:part|cour)\s+([2-9])\b""", RegexOption.IGNORE_CASE)

/** [titles] are a story in watch order. Films and specials in it are left out and take no number. */
internal fun animeSeasonsFromTitles(titles: List<MetaPreview>, currentId: String): List<AnimeSeason> {
    var last = 0
    return numberParts(
        titles.filter { title ->
            title.id == currentId ||
                (!title.type.equals("movie", ignoreCase = true) && title.mediaFormat?.uppercase() in seasonFormats)
        }.map { title ->
            val stated = animeDisplaySeason(title.name)
            last = when {
                stated != null -> maxOf(stated, last)
                last > 0 && laterPart.containsMatchIn(title.name) -> last
                else -> last + 1
            }
            title.id to last
        },
    )
}

private fun numberParts(seasons: List<Pair<String, Int>>): List<AnimeSeason> {
    val parts = mutableMapOf<Int, Int>()
    return seasons.map { (id, number) ->
        val part = (parts[number] ?: 0) + 1
        parts[number] = part
        AnimeSeason(id, number, part)
    }
}

package com.nuvio.app.features.anime

import com.nuvio.app.features.anilist.ANILIST_SEASON
import com.nuvio.app.features.details.MetaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** AniList and MAL IDs for a single season or cour with entry-relative episode numbering. */
data class AnimeEpisodeIds(val aniListId: Int?, val malId: Int?) {
    internal fun episodeNumber(video: MetaVideo): Int? {
        val episode = video.episode?.takeIf { it > 0 } ?: return null
        if (video.season != ANILIST_SEASON) return null
        val suffix = ":$ANILIST_SEASON:$episode"
        return episode.takeIf {
            aniListId?.let { video.id.equals("anilist:$it$suffix", ignoreCase = true) } == true ||
                malId?.let { video.id.equals("mal:$it$suffix", ignoreCase = true) } == true
        }
    }
}

internal data class AnimeEpisodeAnnotations(
    val fillerEpisodes: Set<Int> = emptySet(),
    val dubbedThrough: Int? = null,
) {
    fun annotate(ids: AnimeEpisodeIds?, video: MetaVideo): MetaVideo {
        val number = ids?.episodeNumber(video)
        val audioLabels = video.streams.flatMap { listOfNotNull(it.name, it.title, it.description, it.sourceName) }
        val hasSub = video.hasSub ?: true.takeIf { audioLabels.any(providerSubMarker::containsMatchIn) }
        val hasDub = video.hasDub ?: when {
            audioLabels.any(providerDubMarker::containsMatchIn) -> true
            hasSub != null -> null
            number != null && dubbedThrough != null -> number <= dubbedThrough
            else -> null
        }
        val isFiller = video.isFiller || (number != null && number in fillerEpisodes)
        return if (hasDub == video.hasDub && hasSub == video.hasSub && isFiller == video.isFiller) video
        else video.copy(hasDub = hasDub, hasSub = hasSub, isFiller = isFiller)
    }
}

private val providerDubMarker =
    Regex("""(?:^|[^\p{L}0-9])(?:dub(?:bed)?|dual[ -]audio)(?:$|[^\p{L}0-9])""", RegexOption.IGNORE_CASE)
private val providerSubMarker =
    Regex("""(?:^|[^\p{L}0-9])sub(?:bed)?(?:$|[^\p{L}0-9])""", RegexOption.IGNORE_CASE)

internal const val JIKAN_EPISODES_PER_PAGE = 100

internal fun fillerPageForEpisode(episode: Int): Int = (episode - 1) / JIKAN_EPISODES_PER_PAGE + 1

@Serializable
internal data class JikanEpisodePage(val data: List<JikanEpisode>) {
    fun fillerEpisodes(): List<Int> = data.filter { it.filler && it.number > 0 }.map { it.number }.distinct()
}

@Serializable
internal data class JikanEpisode(@SerialName("mal_id") val number: Int, val filler: Boolean = false)

@Serializable
internal data class AniDubResponse(
    @SerialName("anilistId") val aniListId: Int? = null,
    @SerialName("episodes") val episodeCount: Int? = null,
    val airingStatus: String? = null,
    val dub: AniDubCoverage? = null,
    val dubs: List<AniDubCoverage> = emptyList(),
) {
    fun englishDubCount(): Int? {
        val coverage = dubs.firstOrNull { it.language.equals("en", true) }
            ?: dub?.takeIf { it.language.equals("en", true) }
            ?: return null
        if (coverage.status.equals("none", true)) return null
        return coverage.dubbedEpisodes?.takeIf { it > 0 }
    }

    fun hasFinishedEnglishDub(count: Int?): Boolean =
        airingStatus.equals("FINISHED", true) && episodeCount?.let { count == it && it > 0 } == true
}

@Serializable
internal data class AniDubCoverage(
    val language: String? = null,
    val status: String? = null,
    val dubbedEpisodes: Int? = null,
)

package com.nuvio.app.features.player

import co.touchlab.kermit.Logger
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMediaDetailDiskCache
import com.nuvio.app.core.anilist.AniListMediaSummaryDiskCache
import com.nuvio.app.core.anilist.AniListMediaTag
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val PARENTAL_GUIDE_BASE_URL = "https://api.tiffara.com"
private val imdbIdPattern = Regex("tt\\d+")

data class ParentalGuideResult(
    val nudity: String? = null,
    val violence: String? = null,
    val profanity: String? = null,
    val alcohol: String? = null,
    val frightening: String? = null,
)

data class ParentalWarning(
    val label: String,
    val severity: String,
)

internal data class ParentalGuideLabels(
    val nudity: String,
    val violence: String,
    val profanity: String,
    val alcohol: String,
    val frightening: String,
    val severe: String,
    val moderate: String,
    val mild: String,
)

internal object ParentalGuideRepository {
    private val log = Logger.withTag("ParentalGuide")
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = mutableMapOf<String, ParentalGuideResult?>()
    private val cacheMutex = Mutex()

    suspend fun getParentalGuide(imdbId: String): ParentalGuideResult? {
        val normalizedImdbId = extractParentalGuideImdbId(imdbId) ?: return null

        cacheMutex.withLock {
            if (cache.containsKey(normalizedImdbId)) {
                return cache[normalizedImdbId]
            }
        }

        val result = runCatching {
            val response = httpRequestRaw(
                method = "GET",
                url = "$PARENTAL_GUIDE_BASE_URL/titles/$normalizedImdbId/parentsGuide",
                headers = mapOf("Accept" to "application/json"),
                body = "",
            )
            if (response.status !in 200..299 || response.body.isBlank()) {
                return@runCatching null
            }
            val body = json.decodeFromString<ImdbApiParentsGuideResponse>(response.body)
            val categories = body.parentsGuide
            if (categories.isEmpty()) null else mapParentalGuideCategoriesToResult(categories)
        }.onFailure { error ->
            log.w(error) { "Failed to fetch parental guide for $normalizedImdbId" }
        }.getOrNull()

        cacheMutex.withLock {
            cache[normalizedImdbId] = result
        }
        return result
    }

    /**
     * Content warnings straight from AniList's community tags — the anime-native source. Unlike the
     * IMDb parents guide these exist for effectively every title in the app and ride AniList's own
     * cache, so warnings actually show up. The tag name is the label; its 0–100 rank becomes the
     * severity.
     */
    suspend fun getAniListContentWarnings(
        anilistId: Int,
        labels: ParentalGuideLabels,
    ): List<ParentalWarning> = runCatching {
        val tags = cachedDetailTags(anilistId) ?: fetchAniListTags(anilistId)
        buildAniListContentWarnings(tags, labels)
    }.onFailure { error ->
        log.w(error) { "Failed to fetch AniList content tags for $anilistId" }
    }.getOrDefault(emptyList())

    /**
     * Tags from the details record the title page already fetched and cached, so starting playback
     * from a title page spends no AniList request on warnings. `null` when that record is not cached
     * or was cached before the details query asked for tags; the caller then queries for them.
     *
     * Freshness is not checked: tags describe the content itself and barely move, and this is the
     * same record the title page renders.
     */
    private suspend fun cachedDetailTags(anilistId: Int): List<AniListMediaTag>? =
        // The disk cache loads its file on first use, so keep that off the caller's (UI) thread.
        withContext(Dispatchers.Default) {
            val now = EpisodeReleaseDatePlatform.nowEpochMs()
            AniListMediaDetailDiskCache.peek(anilistId, now)?.detail?.tags
                ?: AniListMediaSummaryDiskCache.peek(anilistId, now)?.detail?.tags
        }

    /** The standalone tags query, for a player opened on a title whose details were never cached. */
    private suspend fun fetchAniListTags(anilistId: Int): List<AniListMediaTag> {
        val data = AniListClient.query(
            query = "query { Media(id: $anilistId, type: ANIME) { tags { name rank isMediaSpoiler } } }",
            cacheTtlMs = 7 * 24 * 60 * 60_000L,
            persistPublicResponse = true,
        )
        val mediaObject = data["Media"] as? JsonObject ?: return emptyList()
        return AniListClient.json
            .decodeFromJsonElement(AniListTagsMedia.serializer(), mediaObject)
            .tags
    }
}

/**
 * AniList tags that describe on-screen content worth warning about. Plot-descriptor and
 * demographic tags are deliberately excluded — only things a viewer would want flagged.
 */
internal val ANILIST_CONTENT_WARNING_TAGS = setOf(
    "nudity",
    "sexual content",
    "sexual abuse",
    "gore",
    "violence",
    "drugs",
    "cannibalism",
    "torture",
    "suicide",
    "body horror",
)

/** AniList tag rank (0–100, how prevalent the tag is) mapped onto the three severity labels. */
internal fun aniListTagSeverity(rank: Int, labels: ParentalGuideLabels): String? = when {
    rank >= 60 -> labels.severe
    rank >= 30 -> labels.moderate
    rank >= 15 -> labels.mild
    else -> null
}

internal fun buildAniListContentWarnings(
    tags: List<AniListMediaTag>,
    labels: ParentalGuideLabels,
): List<ParentalWarning> =
    tags
        // Spoiler-flagged tags can reveal plot; a content warning must not itself spoil.
        .filterNot { it.isMediaSpoiler }
        .filter { it.name.lowercase() in ANILIST_CONTENT_WARNING_TAGS }
        .sortedByDescending { it.rank ?: 0 }
        .mapNotNull { tag ->
            val severity = aniListTagSeverity(tag.rank ?: 0, labels) ?: return@mapNotNull null
            ParentalWarning(label = tag.name, severity = severity)
        }
        .take(5)

@Serializable
internal data class AniListTagsMedia(
    val tags: List<AniListMediaTag> = emptyList(),
)

internal fun mapParentalGuideCategoriesToResult(
    categories: List<ImdbApiParentsGuideCategory>,
): ParentalGuideResult {
    val categoryMap = categories.associateBy { it.category.uppercase() }

    return ParentalGuideResult(
        nudity = resolveParentalGuideSeverity(categoryMap["SEXUAL_CONTENT"]),
        violence = resolveParentalGuideSeverity(categoryMap["VIOLENCE"]),
        profanity = resolveParentalGuideSeverity(categoryMap["PROFANITY"]),
        alcohol = resolveParentalGuideSeverity(categoryMap["ALCOHOL_DRUGS"]),
        frightening = resolveParentalGuideSeverity(categoryMap["FRIGHTENING_INTENSE_SCENES"]),
    )
}

internal fun resolveParentalGuideSeverity(category: ImdbApiParentsGuideCategory?): String? {
    val breakdowns = category?.severityBreakdowns ?: return null
    val dominant = breakdowns
        .filter { it.severityLevel.lowercase() != "none" }
        .maxByOrNull { it.voteCount }
    val noneVotes = breakdowns
        .firstOrNull { it.severityLevel.lowercase() == "none" }
        ?.voteCount ?: 0

    if (dominant == null || dominant.voteCount <= noneVotes) return null
    return dominant.severityLevel.lowercase()
}

internal fun buildParentalWarnings(
    guide: ParentalGuideResult,
    labels: ParentalGuideLabels,
): List<ParentalWarning> {
    val severityOrder = mapOf(
        "severe" to 0,
        "moderate" to 1,
        "mild" to 2,
    )

    return listOfNotNull(
        guide.nudity?.let { "nudity" to it },
        guide.violence?.let { "violence" to it },
        guide.profanity?.let { "profanity" to it },
        guide.alcohol?.let { "alcohol" to it },
        guide.frightening?.let { "frightening" to it },
    )
        .sortedBy { severityOrder[it.second.lowercase()] ?: 3 }
        .map { (category, severity) ->
            ParentalWarning(
                label = when (category) {
                    "nudity" -> labels.nudity
                    "violence" -> labels.violence
                    "profanity" -> labels.profanity
                    "alcohol" -> labels.alcohol
                    "frightening" -> labels.frightening
                    else -> category
                },
                severity = when (severity.lowercase()) {
                    "severe" -> labels.severe
                    "moderate" -> labels.moderate
                    "mild" -> labels.mild
                    else -> severity
                },
            )
        }
        .take(5)
}

internal fun extractParentalGuideImdbId(value: String?): String? =
    value
        ?.let { imdbIdPattern.find(it)?.value }
        ?.takeIf { it.startsWith("tt") }

internal fun extractParentalGuideTmdbId(value: String?): Int? {
    val normalized = value?.trim()?.takeIf(String::isNotBlank) ?: return null
    if (normalized.all(Char::isDigit)) return normalized.toIntOrNull()
    if (normalized.startsWith("tmdb:", ignoreCase = true)) {
        return normalized.substringAfter(':').substringBefore(':').toIntOrNull()
    }

    val tokens = normalized.split(':', '/', '|')
    val tmdbIndex = tokens.indexOfFirst { it.equals("tmdb", ignoreCase = true) }
    return tokens.getOrNull(tmdbIndex + 1)?.toIntOrNull()
}

@Serializable
internal data class ImdbApiParentsGuideResponse(
    @SerialName("parentsGuide") val parentsGuide: List<ImdbApiParentsGuideCategory> = emptyList(),
)

@Serializable
internal data class ImdbApiParentsGuideCategory(
    @SerialName("category") val category: String = "",
    @SerialName("severityBreakdowns") val severityBreakdowns: List<ImdbApiSeverityBreakdown>? = null,
)

@Serializable
internal data class ImdbApiSeverityBreakdown(
    @SerialName("severityLevel") val severityLevel: String = "",
    @SerialName("voteCount") val voteCount: Int = 0,
)

package com.nuvio.app.features.home

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal fun isHomeRowFresh(
    source: HomeCatalogSource,
    recencyBased: Boolean,
    fetchedAtMs: Long?,
    nowMs: Long,
    catalogId: String? = null,
): Boolean {
    if (fetchedAtMs == null || fetchedAtMs <= 0L) return false
    val maxAgeHours = when {
        source == HomeCatalogSource.DAILY_RANKING -> 3L
        source != HomeCatalogSource.ANILIST -> 1L
        catalogId == "trending" -> 3L
        catalogId == "upcoming" -> 6L
        recencyBased -> 1L
        else -> 24L
    }
    return nowMs - fetchedAtMs in 0L until (maxAgeHours * 60 * 60 * 1_000)
}

/**
 * The home screen's rows and hero artwork, kept on disk between launches.
 *
 * Home is expensive to rebuild from scratch: the AniList rows cost a GraphQL request per refresh
 * against a 30/minute budget, and every hero item costs an ani.zip lookup plus TMDB / fanart.tv /
 * TVDB artwork calls. A cold start therefore used to sit on skeletons until the network answered.
 * With this, the previous session's rows paint on the first frame and the refresh happens behind
 * content the user is already reading -- stale-while-revalidate, not a replacement for refreshing.
 *
 * Only the *items* of a row are stored, keyed by [HomeCatalogDefinition.cacheKey]. Titles, order,
 * hero eligibility and catalog targets are rebuilt from the live definitions, so a row the user has
 * since renamed, reordered, disabled or uninstalled can never be resurrected by the cache.
 */
internal object HomeCatalogCache {
    private const val VERSION = 2
    /**
     * 3: earlier versions could hold another show's logo (a fuzzy title search, or a film looked up
     * under a series id) and count a failed request as "no artwork".
     * 4: adds the banner's own poster, and drops the single-arc posters long shows were given.
     * 5: the banner's poster comes from the first source that has one, in a new order.
     */
    private const val ARTWORK_VERSION = 5

    /** Old enough that the rows are more likely wrong than useful; refetched from scratch instead. */
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * Cap for rows whose whole premise is recency, marked by the caller via `volatileCacheKeys`.
     *
     * A week is fine for Popular. For a row titled "Recently released" it is a lie — the entries would
     * be up to seven days out of date on the first frame, and stale-while-revalidate means the user
     * reads them before the refresh lands. Better to show that row's skeleton and wait.
     */
    private const val VOLATILE_MAX_AGE_MS = 3 * 60L * 60 * 1000

    private const val MAX_ROWS = 48

    /** Home only ever previews `HOME_CATALOG_PREVIEW_FETCH_LIMIT` items per row. */
    private const val MAX_ITEMS_PER_ROW = 24

    /** The hero shows 8 at a time, but shuffles from the whole pool, so keep a healthy margin. */
    private const val MAX_HERO_ARTWORK_ENTRIES = 160

    /** Mirrors AniListHeroArtwork's miss cap, so recorded attempts never grow unbounded on disk. */
    private const val MAX_ATTEMPT_ENTRIES = 320

    private val log = Logger.withTag("HomeCatalogCache")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** Blocking disk read -- call from a background coroutine. */
    fun load(): HomeCatalogCacheSnapshot? {
        val payload = HomeCatalogCacheStorage.loadPayload()?.takeIf { it.isNotBlank() } ?: return null
        return decodePayload(payload = payload, nowEpochMs = EpisodeReleaseDatePlatform.nowEpochMs())
    }

    /** Blocking disk write -- call from a background coroutine. */
    /**
     * @param volatileCacheKeys rows that must not be restored once stale, however recently the rest of
     * the snapshot was written. Marked at save time because only the caller knows which definitions
     * are recency-based.
     */
    fun save(
        sections: Map<String, HomeCatalogSection>,
        heroArtwork: Map<String, MetaPreview>,
        volatileCacheKeys: Set<String> = emptySet(),
        attemptedArtwork: Map<String, Long> = emptyMap(),
        fetchedAtByKey: Map<String, Long> = emptyMap(),
    ) {
        val payload = encodePayload(
            sections = sections,
            heroArtwork = heroArtwork,
            nowEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
            volatileCacheKeys = volatileCacheKeys,
            attemptedArtwork = attemptedArtwork,
            fetchedAtByKey = fetchedAtByKey,
        ) ?: return

        runCatching { HomeCatalogCacheStorage.savePayload(payload) }
            .onFailure { error -> log.w(error) { "Failed to persist home cache" } }
    }

    fun clear() {
        runCatching { HomeCatalogCacheStorage.clearPayload() }
    }

    /** Split from [load] so the version and age guards are testable without a storage backend. */
    internal fun decodePayload(payload: String, nowEpochMs: Long): HomeCatalogCacheSnapshot? {
        val stored = runCatching { json.decodeFromString<StoredHomeCatalogCache>(payload) }
            .onFailure { error -> log.w(error) { "Discarding unreadable home cache" } }
            .getOrNull()
            ?: return null

        if (stored.version != VERSION) return null
        if (stored.storedAtEpochMs <= 0L || nowEpochMs - stored.storedAtEpochMs > MAX_AGE_MS) return null

        return HomeCatalogCacheSnapshot(
            rows = stored.rows
                .filter { row -> row.cacheKey.isNotBlank() }
                .mapNotNull { row ->
                    val fetchedAt = row.fetchedAtEpochMs ?: stored.storedAtEpochMs
                    val maxAge = if (row.isVolatile) VOLATILE_MAX_AGE_MS else MAX_AGE_MS
                    if (nowEpochMs - fetchedAt !in 0L until maxAge) return@mapNotNull null
                    row.cacheKey to HomeCatalogCachedRow(
                        items = row.items,
                        availableItemCount = row.availableItemCount,
                        hasMore = row.hasMore,
                        fetchedAtEpochMs = fetchedAt,
                    )
                }.toMap(),
            heroArtwork = stored.heroArtwork.takeIf { stored.artworkVersion == ARTWORK_VERSION }.orEmpty()
                .associate { entry -> entry.key to entry.item },
            attemptedArtwork = stored.attemptedArtwork.takeIf { stored.artworkVersion == ARTWORK_VERSION }.orEmpty()
                .associate { entry -> entry.key to entry.attemptedAtEpochMs },
            storedAtEpochMs = stored.storedAtEpochMs,
        )
    }

    /** Null when there is nothing worth storing. Split from [save] for the same reason. */
    internal fun encodePayload(
        sections: Map<String, HomeCatalogSection>,
        heroArtwork: Map<String, MetaPreview>,
        nowEpochMs: Long,
        volatileCacheKeys: Set<String> = emptySet(),
        attemptedArtwork: Map<String, Long> = emptyMap(),
        fetchedAtByKey: Map<String, Long> = emptyMap(),
    ): String? {
        val rows = sections.entries
            .asSequence()
            .filter { (cacheKey, section) ->
                cacheKey.isNotBlank() && (section.items.isNotEmpty() || cacheKey in fetchedAtByKey)
            }
            .take(MAX_ROWS)
            .map { (cacheKey, section) ->
                StoredHomeCatalogRow(
                    cacheKey = cacheKey,
                    items = section.items.take(MAX_ITEMS_PER_ROW),
                    availableItemCount = section.availableItemCount,
                    hasMore = section.hasMore,
                    isVolatile = cacheKey in volatileCacheKeys,
                    fetchedAtEpochMs = fetchedAtByKey[cacheKey] ?: nowEpochMs,
                )
            }
            .toList()

        if (rows.isEmpty() && heroArtwork.isEmpty()) return null

        return json.encodeToString(
            StoredHomeCatalogCache(
                version = VERSION,
                artworkVersion = ARTWORK_VERSION,
                storedAtEpochMs = nowEpochMs,
                rows = rows,
                // Newest last, so past the cap it is the oldest that go: keeping the oldest instead
                // meant that what was found today was forgotten by the next launch.
                heroArtwork = heroArtwork.entries.toList()
                    .takeLast(MAX_HERO_ARTWORK_ENTRIES)
                    .map { (key, item) -> StoredHomeHeroArtwork(key = key, item = item) },
                attemptedArtwork = attemptedArtwork.entries.toList()
                    .takeLast(MAX_ATTEMPT_ENTRIES)
                    .map { (key, attemptedAt) ->
                        StoredHeroArtworkAttempt(key = key, attemptedAtEpochMs = attemptedAt)
                    },
            ),
        )
    }
}

internal data class HomeCatalogCachedRow(
    val items: List<MetaPreview>,
    val availableItemCount: Int,
    val hasMore: Boolean,
    val fetchedAtEpochMs: Long = 0L,
)

internal data class HomeCatalogCacheSnapshot(
    /** Keyed by [HomeCatalogDefinition.cacheKey]. */
    val rows: Map<String, HomeCatalogCachedRow>,
    /** Keyed by [MetaPreview.stableKey], as [com.nuvio.app.features.anilist.AniListHeroArtwork] keys it. */
    val heroArtwork: Map<String, MetaPreview>,
    /** Last artwork-attempt timestamps, keyed like [heroArtwork]. Survives process death. */
    val attemptedArtwork: Map<String, Long> = emptyMap(),
    /** When this snapshot was written, so callers can judge its freshness. 0 when unknown. */
    val storedAtEpochMs: Long = 0L,
) {
    val isEmpty: Boolean get() = rows.isEmpty() && heroArtwork.isEmpty()
}

@Serializable
private data class StoredHomeCatalogCache(
    val version: Int = 0,
    val artworkVersion: Int = 0,
    val storedAtEpochMs: Long = 0L,
    val rows: List<StoredHomeCatalogRow> = emptyList(),
    val heroArtwork: List<StoredHomeHeroArtwork> = emptyList(),
    // Defaults to empty so payloads written before this field existed still decode.
    val attemptedArtwork: List<StoredHeroArtworkAttempt> = emptyList(),
)

@Serializable
private data class StoredHomeCatalogRow(
    val cacheKey: String = "",
    val items: List<MetaPreview> = emptyList(),
    val availableItemCount: Int = 0,
    val hasMore: Boolean = false,
    /**
     * Defaults false so rows written before this existed keep the long TTL rather than vanishing —
     * they are one refresh away from being re-marked correctly.
     */
    val isVolatile: Boolean = false,
    val fetchedAtEpochMs: Long? = null,
)

@Serializable
private data class StoredHomeHeroArtwork(
    val key: String = "",
    val item: MetaPreview,
)

@Serializable
private data class StoredHeroArtworkAttempt(
    val key: String = "",
    val attemptedAtEpochMs: Long = 0L,
)

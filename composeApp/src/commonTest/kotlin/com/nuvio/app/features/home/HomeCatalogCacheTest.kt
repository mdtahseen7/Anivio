package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class HomeCatalogCacheTest {
    @Test
    fun `old artwork is refreshed without discarding catalog rows`() {
        val current = requireNotNull(HomeCatalogCache.encodePayload(
            sections = mapOf("anilist:trending|v1" to section(items = listOf(preview("anilist:1")))),
            heroArtwork = mapOf("series:anilist:1" to preview("anilist:1", logo = "old-logo")),
            nowEpochMs = NOW,
            attemptedArtwork = mapOf("series:anilist:1" to NOW),
        ))
        val legacy = JsonObject(Json.parseToJsonElement(current).jsonObject.filterKeys { it != "artworkVersion" }).toString()
        val restored = requireNotNull(HomeCatalogCache.decodePayload(legacy, NOW))
        assertEquals(1, restored.rows.size)
        assertTrue(restored.heroArtwork.isEmpty())
        assertTrue(restored.attemptedArtwork.isEmpty())
    }

    @Test
    fun `round trips rows and hero artwork`() {
        val payload = HomeCatalogCache.encodePayload(
            sections = mapOf("anilist:trending|v1" to section(items = listOf(preview("anilist:1")))),
            heroArtwork = mapOf("series:anilist:1" to preview("anilist:1", logo = "https://logo")),
            nowEpochMs = NOW,
        )

        val snapshot = requireNotNull(payload).let {
            HomeCatalogCache.decodePayload(payload = it, nowEpochMs = NOW)
        }

        val row = requireNotNull(snapshot?.rows?.get("anilist:trending|v1"))
        assertEquals(listOf("anilist:1"), row.items.map { it.id })
        assertEquals(24, row.availableItemCount)
        assertTrue(row.hasMore)
        assertEquals("https://logo", snapshot?.heroArtwork?.get("series:anilist:1")?.logo)
    }

    @Test
    fun `round trips artwork attempts and the stored timestamp`() {
        val payload = HomeCatalogCache.encodePayload(
            sections = mapOf("anilist:trending|v1" to section(items = listOf(preview("anilist:1")))),
            heroArtwork = emptyMap(),
            nowEpochMs = NOW,
            attemptedArtwork = mapOf("series:anilist:9" to NOW - 1_000L),
        )

        val snapshot = requireNotNull(payload).let {
            HomeCatalogCache.decodePayload(payload = it, nowEpochMs = NOW)
        }

        assertEquals(NOW, snapshot?.storedAtEpochMs)
        assertEquals(NOW - 1_000L, snapshot?.attemptedArtwork?.get("series:anilist:9"))
    }

    @Test
    fun `past the cap the newest hero artwork is the part that is kept`() {
        val artwork = (1..200).associate { "series:anilist:$it" to preview("anilist:$it", logo = "logo-$it") }
        val payload = assertNotNull(
            HomeCatalogCache.encodePayload(sections = emptyMap(), heroArtwork = artwork, nowEpochMs = 1_000L),
        )
        val restored = assertNotNull(HomeCatalogCache.decodePayload(payload, nowEpochMs = 2_000L)).heroArtwork
        assertEquals("logo-200", restored["series:anilist:200"]?.logo)
        assertNull(restored["series:anilist:1"])
    }

    @Test
    fun `nothing is stored when there are no rows and no artwork`() {
        assertNull(
            HomeCatalogCache.encodePayload(
                sections = mapOf("anilist:trending|v1" to section(items = emptyList())),
                heroArtwork = emptyMap(),
                nowEpochMs = NOW,
            ),
        )
    }

    @Test
    fun `payload older than the maximum age is dropped`() {
        val payload = requireNotNull(
            HomeCatalogCache.encodePayload(
                sections = mapOf("anilist:trending|v1" to section(items = listOf(preview("anilist:1")))),
                heroArtwork = emptyMap(),
                nowEpochMs = NOW,
            ),
        )

        val eightDaysLater = NOW + 8L * 24 * 60 * 60 * 1000
        assertNull(HomeCatalogCache.decodePayload(payload = payload, nowEpochMs = eightDaysLater))
    }

    @Test
    fun `a recency row expires long before the rest of the snapshot`() {
        val payload = requireNotNull(
            HomeCatalogCache.encodePayload(
                sections = mapOf(
                    "anilist:trending|v1" to section(items = listOf(preview("anilist:1"))),
                    "anilist:recently-released|v1" to section(items = listOf(preview("anilist:2"))),
                ),
                heroArtwork = emptyMap(),
                nowEpochMs = NOW,
                volatileCacheKeys = setOf("anilist:recently-released|v1"),
            ),
        )

        val fourHoursLater = NOW + 4L * 60 * 60 * 1000
        val snapshot = requireNotNull(
            HomeCatalogCache.decodePayload(payload = payload, nowEpochMs = fourHoursLater),
        )

        // The snapshot as a whole is well inside its week, so the ordinary row survives.
        assertTrue(snapshot.rows.containsKey("anilist:trending|v1"))
        assertNull(snapshot.rows["anilist:recently-released|v1"])
    }

    @Test
    fun `returning after six hours only expires recency rows`() {
        val sixHoursLater = NOW + 6 * 60 * 60 * 1_000L
        assertTrue(isHomeRowFresh(HomeCatalogSource.ANILIST, false, NOW, sixHoursLater))
        val eightHoursLater = NOW + 8 * 60 * 60_000L
        assertTrue(isHomeRowFresh(HomeCatalogSource.ANILIST, false, NOW, eightHoursLater, "popular"))
        assertEquals(false, isHomeRowFresh(HomeCatalogSource.ANILIST, false, NOW, eightHoursLater, "upcoming"))
        assertTrue(isHomeRowFresh(HomeCatalogSource.ANILIST, true, NOW, NOW + 2 * 60 * 60_000L, "trending"))
        assertEquals(false, isHomeRowFresh(HomeCatalogSource.ANILIST, true, NOW, sixHoursLater))
        assertEquals(false, isHomeRowFresh(HomeCatalogSource.ANILIST, false, null, sixHoursLater))
        assertEquals(false, isHomeRowFresh(HomeCatalogSource.ADDON, false, NOW, sixHoursLater))
    }

    @Test
    fun `a successfully fetched empty row remains cached across launches`() {
        val key = "anilist:upcoming|v1"
        val payload = requireNotNull(HomeCatalogCache.encodePayload(
            sections = mapOf(key to section(items = emptyList())),
            heroArtwork = emptyMap(),
            nowEpochMs = NOW,
            fetchedAtByKey = mapOf(key to NOW),
        ))
        val restored = requireNotNull(HomeCatalogCache.decodePayload(payload, NOW + 1_000)).rows.getValue(key)
        assertTrue(restored.items.isEmpty())
        assertEquals(NOW, restored.fetchedAtEpochMs)
    }

    @Test
    fun `saving artwork later does not renew the fetched time of a row`() {
        val later = NOW + 4 * 60 * 60 * 1_000L
        val payload = requireNotNull(HomeCatalogCache.encodePayload(
            sections = mapOf(
                "popular" to section(items = listOf(preview("anilist:1"))),
                "airing" to section(items = listOf(preview("anilist:2"))),
            ),
            heroArtwork = emptyMap(),
            nowEpochMs = later,
            volatileCacheKeys = setOf("airing"),
            fetchedAtByKey = mapOf("popular" to NOW, "airing" to NOW),
        ))
        val snapshot = requireNotNull(HomeCatalogCache.decodePayload(payload, later))
        assertEquals(NOW, snapshot.rows["popular"]?.fetchedAtEpochMs)
        assertNull(snapshot.rows["airing"])
    }

    @Test
    fun `payload from another cache version is dropped`() {
        val payload = """{"version":99,"storedAtEpochMs":$NOW,"rows":[],"heroArtwork":[]}"""

        assertNull(HomeCatalogCache.decodePayload(payload = payload, nowEpochMs = NOW))
    }

    @Test
    fun `unreadable payload is discarded rather than thrown`() {
        assertNull(HomeCatalogCache.decodePayload(payload = "{not json", nowEpochMs = NOW))
    }

    private fun section(items: List<MetaPreview>): HomeCatalogSection =
        HomeCatalogSection(
            key = "anilist:trending",
            title = "Trending",
            subtitle = "AniList",
            addonName = "AniList",
            target = CatalogTarget.AniList(
                catalogId = "trending",
                contentType = "series",
                supportsPagination = true,
            ),
            items = items,
            availableItemCount = 24,
            hasMore = true,
        )

    private fun preview(id: String, logo: String? = null): MetaPreview =
        MetaPreview(
            id = id,
            type = "series",
            name = "Anime",
            poster = "https://poster",
            logo = logo,
        )

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}

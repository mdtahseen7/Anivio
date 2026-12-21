package com.nuvio.app.core.anilist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class AniZipMalFallbackTest {
    private val aniListId = 170942
    private val malId = 52991

    private fun document(anilistId: Int? = null, malId: Int = this.malId) = AniZipResponse(
        episodes = mapOf("1" to AniZipEpisode(seasonNumber = 1, episodeNumber = 1)),
        mappings = buildJsonObject {
            put("mal_id", malId)
            if (anilistId != null) put("anilist_id", anilistId)
        },
    )

    @Test
    fun acceptsMalDocumentThatNamesThisEntry() {
        assertTrue(document(anilistId = aniListId).isMalFallbackFor(aniListId))
    }

    @Test
    fun acceptsMalDocumentWithoutAnAniListId() {
        // The usual reason the AniList lookup missed in the first place.
        assertTrue(document(anilistId = null).isMalFallbackFor(aniListId))
        assertTrue(AniZipResponse().isMalFallbackFor(aniListId))
    }

    @Test
    fun rejectsMalDocumentThatNamesAnotherEntry() {
        assertFalse(document(anilistId = 21).isMalFallbackFor(aniListId))
    }

    @Test
    fun rejectsMalDocumentWithAnUnreadableAniListId() {
        val garbled = AniZipResponse(mappings = buildJsonObject { put("anilist_id", "s2") })
        assertFalse(garbled.isMalFallbackFor(aniListId))
    }

    @Test
    fun directHitNeverAsksForTheMalId() = runTest {
        val direct = document(anilistId = aniListId)
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Found(direct) },
            byMalId = { fail("MAL lookup made despite a direct hit") },
            malId = { fail("MAL id requested despite a direct hit") },
        )
        assertSame(direct, result)
    }

    @Test
    fun missFallsBackToTheMalDocument() = runTest {
        val byMal = document(anilistId = null)
        var requestedMalId: Int? = null
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Missing },
            byMalId = { id -> requestedMalId = id; byMal },
            malId = { malId },
        )
        assertSame(byMal, result)
        assertEquals(malId, requestedMalId)
    }

    @Test
    fun missIgnoresAMalDocumentForAnotherEntry() = runTest {
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Missing },
            byMalId = { document(anilistId = 21) },
            malId = { malId },
        )
        assertNull(result)
    }

    @Test
    fun missWithoutAUsableMalIdMakesNoMalRequest() = runTest {
        for (unknown in listOf(null, 0, -1)) {
            val result = resolveWithMalFallback(
                aniListId = aniListId,
                byAniListId = { AniZipLookup.Missing },
                byMalId = { fail("MAL lookup made without a MAL id") },
                malId = { unknown },
            )
            assertNull(result)
        }
    }

    @Test
    fun unreachableAniZipIsNotAskedASecondTime() = runTest {
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Unreachable },
            byMalId = { fail("MAL lookup made after ani.zip was unreachable") },
            malId = { fail("MAL id requested after ani.zip was unreachable") },
        )
        assertNull(result)
    }

    @Test
    fun emptyDirectDocumentIsReplacedByTheMalDocument() = runTest {
        val byMal = document(anilistId = null)
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Found(AniZipResponse()) },
            byMalId = { byMal },
            malId = { malId },
        )
        assertSame(byMal, result)
    }

    @Test
    fun emptyDirectDocumentIsKeptWhenTheMalIndexHasNothingBetter() = runTest {
        val empty = AniZipResponse()
        val result = resolveWithMalFallback(
            aniListId = aniListId,
            byAniListId = { AniZipLookup.Found(empty) },
            byMalId = { null },
            malId = { malId },
        )
        assertSame(empty, result)
    }

    @Test
    fun onlyAnsweredFailuresCountAsAMiss() {
        assertTrue(IllegalStateException("HTTP 404").isAnswerFromAniZip())
        assertTrue(SerializationException("not a mappings document").isAnswerFromAniZip())
        assertFalse(CancellationException("left the screen").isAnswerFromAniZip())
        assertFalse(RuntimeException("timeout").isAnswerFromAniZip())
        assertFalse(Exception("unknown host").isAnswerFromAniZip())
    }
}

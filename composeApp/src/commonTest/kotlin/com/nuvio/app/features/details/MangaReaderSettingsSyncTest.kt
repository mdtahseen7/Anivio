package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class MangaReaderSettingsSyncTest {
    @Test
    fun changingToSpreadsOrLoadingShorterChaptersKeepsPageIndicesInBounds() {
        val ltr = MangaReadingMode.SPREAD_LEFT_TO_RIGHT
        val rtl = MangaReadingMode.SPREAD_RIGHT_TO_LEFT
        assertEquals(listOf(2, 3), ltr.pagesForTurn(turn = 1, pageCount = 5).toList())
        assertEquals(listOf(3, 2), rtl.pagesForTurn(turn = 1, pageCount = 5).toList())
        assertEquals(listOf(4), rtl.pagesForTurn(turn = 2, pageCount = 5).toList())
        assertTrue(ltr.pagesForTurn(turn = 4, pageCount = 5).isEmpty())
        assertTrue(rtl.pagesForTurn(turn = 2, pageCount = 2).isEmpty())
        assertTrue(ltr.pagesForTurn(turn = 0, pageCount = 0).isEmpty())
    }

    @Test
    fun spreadNavigationKeepsChapterPageNumbers() {
        for (mode in listOf(MangaReadingMode.SPREAD_LEFT_TO_RIGHT, MangaReadingMode.SPREAD_RIGHT_TO_LEFT)) {
            assertEquals(0, mode.turnForPage(1))
            assertEquals(1, mode.turnForPage(2))
            assertEquals(4, mode.firstPageOfTurn(mode.turnForPage(4)))
            assertEquals(3, mode.pageForProgress(turn = 1, preferredPage = 3))
            assertEquals(4, mode.pageForProgress(turn = 2, preferredPage = 3))
        }
        assertEquals(3, MangaReadingMode.BOTTOM_TO_TOP.turnForPage(3))
    }

    @Test
    fun horizontalSwipeDirectionFollowsReaderPreferenceInEitherLocale() {
        for (mode in listOf(MangaReadingMode.RIGHT_TO_LEFT, MangaReadingMode.SPREAD_RIGHT_TO_LEFT)) {
            assertTrue(mode.reverseHorizontalPager(systemIsRtl = false))
            assertEquals(false, mode.reverseHorizontalPager(systemIsRtl = true))
        }
        for (mode in listOf(MangaReadingMode.LEFT_TO_RIGHT, MangaReadingMode.SPREAD_LEFT_TO_RIGHT)) {
            assertEquals(false, mode.reverseHorizontalPager(systemIsRtl = false))
            assertTrue(mode.reverseHorizontalPager(systemIsRtl = true))
        }
    }

    @Test
    fun webSettingsPayloadIsAppliedAndNativeEditsExportBack() {
        val previous = MangaReaderSettingsRepository.exportPayload()
        try {
            assertTrue(MangaReaderSettingsRepository.replacePayload(
                """{"readingMode":"RIGHT_TO_LEFT","imageScaleMode":"FIT_SCREEN","autoAdvanceChapters":true,"dataSaverEnabled":true}""",
            ))
            val state = MangaReaderSettingsRepository.uiState.value
            assertEquals(MangaReadingMode.RIGHT_TO_LEFT, state.readingMode)
            assertEquals(MangaImageScaleMode.FIT_SCREEN, state.imageScaleMode)
            assertTrue(state.autoAdvanceChapters)
            assertTrue(state.dataSaverEnabled)

            assertEquals(false, state.pageSpacing)
            assertEquals(true, state.showPageNumbers)
            assertEquals(true, state.showSource)
            assertEquals(false, state.keepScreenAwake)

            MangaReaderSettingsRepository.setPageSpacing(true)
            MangaReaderSettingsRepository.setShowSource(false)
            MangaReaderSettingsRepository.setShowPageNumbers(false)
            MangaReaderSettingsRepository.setKeepScreenAwake(true)
            MangaReaderSettingsRepository.setReadingMode(MangaReadingMode.BOTTOM_TO_TOP)
            MangaReaderSettingsRepository.setDataSaverEnabled(false)
            val exported = Json.parseToJsonElement(MangaReaderSettingsRepository.exportPayload()).jsonObject
            assertEquals("BOTTOM_TO_TOP", exported.getValue("readingMode").jsonPrimitive.content)
            val edited = MangaReaderSettingsRepository.uiState.value
            val payload = MangaReaderSettingsRepository.exportPayload()
            assertTrue(MangaReaderSettingsRepository.replacePayload(""))
            assertTrue(MangaReaderSettingsRepository.replacePayload(payload))
            assertEquals(edited, MangaReaderSettingsRepository.uiState.value)
            assertEquals("false", exported.getValue("dataSaverEnabled").jsonPrimitive.content)
            assertEquals("true", exported.getValue("autoAdvanceChapters").jsonPrimitive.content)
        } finally {
            MangaReaderSettingsRepository.replacePayload(previous)
        }
    }
}

package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MangaChapterTitlesTest {
    @Test
    fun sourceDatesAreNotPartOfTheName() {
        assertNull(mangaChapterName("17", "Chapter 17 Last Read 2026-02-01T02:55:31.627614Z"))
        assertNull(mangaChapterName("17", "Chapter 17 Last Read"))
        assertEquals("The Lantern", mangaChapterName("18", "Chapter 18: The Lantern Last Read 2026-02-04T21:08:09.623525Z"))
    }

    @Test
    fun aRepeatedNumberIsNotAName() {
        listOf("Chapter 4", "Ch. 4", "4", "chapter 04", "", "  ").forEach { assertNull(mangaChapterName("4", it), it) }
        assertNull(mangaChapterName("10.5", "Chapter 10.5"))
        assertNull(mangaChapterName("4", null))
    }

    @Test
    fun realNamesStay() {
        assertEquals("17 Again", mangaChapterName("17", "17 Again"))
        assertEquals("Rain on Tin", mangaChapterName("4", "Chapter 4 - Rain on Tin"))
        assertEquals("Chapter 12 recap", mangaChapterName("13", "Chapter 12 recap"))
        assertEquals("Chapter 10.5", mangaChapterName("10", "Chapter 10.5"))
        assertEquals("The Last Reader", mangaChapterName("5", "The Last Reader"))
    }
}

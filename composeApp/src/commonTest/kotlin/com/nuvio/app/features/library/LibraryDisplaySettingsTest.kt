package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryDisplaySettingsTest {
    @Test
    fun remembersListAndTypeAndReadsOlderSettings() {
        val state = LibraryDisplaySettingsUiState(
            layoutMode = LibraryLayoutMode.VERTICAL,
            selectedSectionKey = "planning",
            selectedType = "series",
        )
        assertEquals(state, decodeLibraryDisplaySettings(encodeLibraryDisplaySettings(state)))

        val olderState = decodeLibraryDisplaySettings("""{"layout_mode":"VERTICAL","sort_option":"TITLE_ASC"}""")
        assertEquals(LibraryLayoutMode.VERTICAL, olderState.layoutMode)
        assertEquals(LibrarySortOption.TITLE_ASC, olderState.sortOption)
        assertNull(olderState.selectedSectionKey)
        assertNull(olderState.selectedType)
    }

    @Test
    fun facetsCombineWithinTheSelectedList() {
        val match = anime("match", "2025", "Action", "series")
        val items = listOf(
            match,
            anime("unwatched", "2025", "Action", "series"),
            anime("different_year", "2024", "Action", "series"),
            anime("different_genre", "2025", "Comedy", "series"),
            anime("different_type", "2025", "Action", "movie"),
        )
        val result = buildLibraryVerticalProjection(
            sections = listOf(
                LibrarySection("watching", "Watching", emptyList()),
                LibrarySection("completed", "Completed", items),
            ),
            sourceMode = LibrarySourceMode.ANILIST,
            selectedSectionKey = "completed",
            selectedType = "series",
            sortOption = LibrarySortOption.DEFAULT,
            selectedGenre = "Action",
            selectedYear = "2025",
            watchedFilter = LibraryWatchedFilter.WATCHED,
            isWatched = { it.id != "unwatched" },
        )
        assertEquals("completed", result.selectedSectionKey)
        assertEquals(listOf(match), result.entries.map { it.item })
    }

    private fun anime(id: String, year: String, genre: String, type: String) = LibraryItem(
        id = id,
        type = type,
        name = id,
        releaseInfo = year,
        genres = listOf(genre),
        savedAtEpochMs = 0L,
    )
}

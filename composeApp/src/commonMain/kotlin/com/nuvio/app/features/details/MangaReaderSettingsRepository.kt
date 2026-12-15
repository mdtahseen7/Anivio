package com.nuvio.app.features.details

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Page progression direction inside the manga reader. */
enum class MangaReadingMode {
    /** Continuous vertical scroll, one long strip. */
    WEBTOON,

    /** Horizontal pager, swiped left to right. */
    LEFT_TO_RIGHT,

    /** Horizontal pager, swiped right to left (classic manga direction). */
    RIGHT_TO_LEFT,

    TOP_TO_BOTTOM,
    BOTTOM_TO_TOP,
    SPREAD_LEFT_TO_RIGHT,
    SPREAD_RIGHT_TO_LEFT;

    val pagesPerTurn: Int
        get() = if (this == SPREAD_LEFT_TO_RIGHT || this == SPREAD_RIGHT_TO_LEFT) 2 else 1

    val reversed: Boolean
        get() = this == RIGHT_TO_LEFT || this == BOTTOM_TO_TOP || this == SPREAD_RIGHT_TO_LEFT

    // HorizontalPager already mirrors gestures in an RTL system locale.
    fun reverseHorizontalPager(systemIsRtl: Boolean): Boolean = reversed != systemIsRtl

    fun turnForPage(index: Int): Int = index / pagesPerTurn
    fun firstPageOfTurn(turn: Int): Int = turn * pagesPerTurn

    fun pagesForTurn(turn: Int, pageCount: Int): IntProgression {
        if (turn < 0 || turn >= (pageCount + pagesPerTurn - 1) / pagesPerTurn) return IntRange.EMPTY
        val first = firstPageOfTurn(turn)
        val pages = first until minOf(first + pagesPerTurn, pageCount)
        return if (reversed) pages.reversed() else pages
    }

    fun pageForProgress(turn: Int, preferredPage: Int): Int =
        if (turnForPage(preferredPage) == turn) preferredPage else firstPageOfTurn(turn)
}

enum class MangaImageScaleMode {
    FIT_WIDTH,
    FIT_SCREEN,
    ORIGINAL,
}

@Serializable
data class MangaReaderSettingsUiState(
    val readingMode: MangaReadingMode = MangaReadingMode.WEBTOON,
    val imageScaleMode: MangaImageScaleMode = MangaImageScaleMode.FIT_WIDTH,
    val autoAdvanceChapters: Boolean = false,
    val pageSpacing: Boolean = false,
    val showPageNumbers: Boolean = true,
    val showSource: Boolean = true,
    val keepScreenAwake: Boolean = false,
    val dataSaverEnabled: Boolean = false,
)

/**
 * Home for manga reader preferences, shared by the reader itself, its in-reader
 * settings sheet and the Reader settings page.
 */
object MangaReaderSettingsRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow(MangaReaderSettingsUiState())
    val uiState: StateFlow<MangaReaderSettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun setReadingMode(mode: MangaReadingMode) {
        ensureLoaded()
        if (_uiState.value.readingMode == mode) return
        _uiState.value = _uiState.value.copy(readingMode = mode)
        persist()
    }

    fun setImageScaleMode(mode: MangaImageScaleMode) {
        ensureLoaded()
        if (_uiState.value.imageScaleMode == mode) return
        _uiState.value = _uiState.value.copy(imageScaleMode = mode)
        persist()
    }

    fun setAutoAdvanceChapters(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.autoAdvanceChapters == enabled) return
        _uiState.value = _uiState.value.copy(autoAdvanceChapters = enabled)
        persist()
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.dataSaverEnabled == enabled) return
        _uiState.value = _uiState.value.copy(dataSaverEnabled = enabled)
        persist()
    }

    fun setPageSpacing(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(pageSpacing = enabled)
        persist()
    }

    fun setShowPageNumbers(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(showPageNumbers = enabled)
        persist()
    }

    fun setShowSource(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(showSource = enabled)
        persist()
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        ensureLoaded()
        _uiState.value = _uiState.value.copy(keepScreenAwake = enabled)
        persist()
    }

    fun exportPayload(): String {
        ensureLoaded()
        return json.encodeToString(_uiState.value)
    }

    fun replacePayload(payload: String): Boolean {
        if (payload.isBlank()) {
            hasLoaded = true
            _uiState.value = MangaReaderSettingsUiState()
            persist()
            return true
        }
        val stored = runCatching {
            json.decodeFromString<MangaReaderSettingsUiState>(payload)
        }.getOrNull() ?: return false
        hasLoaded = true
        _uiState.value = stored
        persist()
        return true
    }

    private fun loadFromDisk() {
        hasLoaded = true

        val payload = MangaReaderSettingsStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) {
            _uiState.value = MangaReaderSettingsUiState()
            return
        }

        val stored = runCatching {
            json.decodeFromString<MangaReaderSettingsUiState>(payload)
        }.getOrNull()
        _uiState.value = stored ?: MangaReaderSettingsUiState()
    }

    private fun persist() {
        MangaReaderSettingsStorage.savePayload(json.encodeToString(_uiState.value))
    }
}

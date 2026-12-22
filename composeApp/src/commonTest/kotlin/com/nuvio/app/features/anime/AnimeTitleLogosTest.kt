package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.TvdbSearch
import com.nuvio.app.features.tmdb.drawableTmdbPath
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class AnimeTitleLogosTest {
    private val nothing: suspend () -> LogoAnswer = { LogoAnswer(null) }
    private val down: suspend () -> LogoAnswer = { LogoAnswer(null, failed = true) }
    private fun has(url: String): suspend () -> LogoAnswer = { LogoAnswer(url) }
    private fun never(source: String): suspend () -> LogoAnswer = { fail("$source was asked for nothing") }

    @Test
    fun `sources are used in one fixed order`() = runTest {
        suspend fun choose(tvdb: Boolean, fanart: Boolean, aniZip: Boolean, tmdb: Boolean, anivio: Boolean) =
            chooseAnimeLogo(
                tvdb = if (tvdb) has("tvdb") else nothing,
                fanart = if (fanart) has("fanart") else nothing,
                aniZip = "ani.zip".takeIf { aniZip },
                tmdb = if (tmdb) has("tmdb") else nothing,
                anivio = "anivio".takeIf { anivio },
                parentShow = has("parent"),
            ).url
        assertEquals("tvdb", choose(true, true, true, true, true))
        assertEquals("fanart", choose(false, true, true, true, true))
        assertEquals("ani.zip", choose(false, false, true, true, true))
        assertEquals("tmdb", choose(false, false, false, true, true))
        assertEquals("anivio", choose(false, false, false, false, true))
        assertEquals("parent", choose(false, false, false, false, false))
    }

    @Test
    fun `nothing is requested once a logo is found`() = runTest {
        val logo = chooseAnimeLogo(has("tvdb"), never("fanart"), null, never("TMDB"), null, never("the parent show"))
        assertEquals(AnimeLogo("tvdb", complete = true), logo)
    }

    @Test
    fun `a blank address does not count as a logo`() = runTest {
        assertEquals("fanart", chooseAnimeLogo(has(" "), has("fanart"), "", nothing, null).url)
    }

    @Test
    fun `a source that did not answer is not a source without a logo`() = runTest {
        val missing = chooseAnimeLogo(nothing, nothing, null, nothing, null)
        assertNull(missing.url)
        assertTrue(missing.complete)

        val unanswered = chooseAnimeLogo(nothing, down, null, nothing, null)
        assertNull(unanswered.url)
        assertFalse(unanswered.complete)

        assertEquals("tmdb", chooseAnimeLogo(down, down, null, has("tmdb"), null).url)
    }

    @Test
    fun `a mapped show is never searched by title`() = runTest {
        val title = resolveTvdbTitle(
            "472641", "Firefly Wedding", 2026, isMovie = false,
            searchSeries = { _, _ -> fail("searched") },
            searchMovie = { _, _ -> fail("searched") },
        )
        assertEquals(TvdbTitle(id = "472641"), title)
    }

    @Test
    fun `a film keeps its own id apart from the series it is filed under`() = runTest {
        // Read as a film id, the series id 100 would be some unrelated film.
        val own = resolveTvdbTitle(
            "100", "Example the Movie", 2024, isMovie = true,
            searchSeries = { _, _ -> fail("the film was found") },
            searchMovie = { _, _ -> TvdbSearch.Match("7") },
        )
        assertEquals(TvdbTitle(id = "7", isMovie = true, parentSeriesId = "100"), own)

        val unlisted = resolveTvdbTitle(
            "100", "Example the Movie", 2024, isMovie = true,
            searchSeries = { _, _ -> TvdbSearch.NoMatch },
            searchMovie = { _, _ -> TvdbSearch.NoMatch },
        )
        assertEquals(TvdbTitle(parentSeriesId = "100"), unlisted)
    }

    @Test
    fun `a failed title search is reported as such`() = runTest {
        val title = resolveTvdbTitle(
            null, "Example", null, isMovie = false,
            searchSeries = { _, _ -> TvdbSearch.Failed },
            searchMovie = { _, _ -> fail("not a film") },
        )
        assertEquals(TvdbTitle(failed = true), title)
    }

    @Test
    fun `logos are remembered per title until the artwork settings change`() {
        AnimeTitleLogos.remember(9_000_001, "logo", settingsKey = "a")
        assertEquals("logo", AnimeTitleLogos.known(9_000_001, settingsKey = "a"))
        assertTrue(AnimeTitleLogos.worthAnotherLook(9_000_001, settingsKey = "a"))
        assertNull(AnimeTitleLogos.known(9_000_002, settingsKey = "a"))
        assertNull(AnimeTitleLogos.known(9_000_001, settingsKey = "b"))
        assertNull(AnimeTitleLogos.known(9_000_001, settingsKey = "a"))
    }

    @Test
    fun `TMDB vector logos are requested as pictures Android can draw`() {
        assertEquals("/logo.png", drawableTmdbPath("/logo.svg"))
        assertEquals("/logo.png", drawableTmdbPath("/logo.png"))
        assertEquals("/still.jpg", drawableTmdbPath("/still.jpg"))
    }
}

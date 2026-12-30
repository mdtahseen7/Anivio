package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProviderGroupTest {
    private val anime = OfficialPluginRepository.Anime.manifestUrl

    private fun provider(id: String, description: String = "", formats: List<String>? = null, repository: String = anime) =
        PluginScraper(
            id = "${repository.lowercase()}:$id", repositoryUrl = repository, name = id, description = description,
            version = "1", filename = "$id.js", supportedTypes = listOf("tv"), enabled = false, manifestEnabled = true,
            formats = formats, code = "",
        )

    @Test
    fun providersAreSortedByWhatTheirManifestSays() {
        assertEquals(ProviderGroup.Anime, provider("one", "Fast anime streams", listOf("m3u8")).group)
        assertEquals(ProviderGroup.Torrents, provider("two", formats = listOf("torrent")).group)
        assertEquals(ProviderGroup.Hentai, provider("three", "Direct 18+ streams", listOf("mp4")).group)
        assertEquals(ProviderGroup.Hentai, provider("four", "Adult torrents", listOf("torrent")).group)
    }

    @Test
    fun theRepositoryAddressDoesNotDecideTheGroup() {
        assertEquals(ProviderGroup.Anime, provider("one", repository = "https://example.com/Adult-Swim/manifest.json").group)
    }

    @Test
    fun groupsKeepTheirOrderAndLeaveOutEmptyOnes() {
        val groups = listOf(provider("nsfw-b"), provider("b"), provider("a")).inGroups()
        assertEquals(listOf(ProviderGroup.Anime, ProviderGroup.Hentai), groups.map { it.first })
        assertEquals(listOf("b", "a"), groups.first().second.map { it.name })
    }

    @Test
    fun adultProvidersAreListedForAnimeOnly() {
        val adult = PluginManifestScraper(id = "x", name = "X", description = "18+", version = "1", filename = "x.js")
        assertTrue(adult.isListedIn(OfficialPluginRepository.Anime))
        assertFalse(adult.isListedIn(OfficialPluginRepository.Manga))
    }
}

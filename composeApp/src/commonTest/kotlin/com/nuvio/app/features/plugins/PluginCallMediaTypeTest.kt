package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertEquals

class PluginCallMediaTypeTest {
    @Test
    fun `episodes are tv unless the plugin declares series`() {
        assertEquals("tv", pluginCallMediaType("series", listOf("movie", "tv"), 1, 1))
        assertEquals("tv", pluginCallMediaType("series", emptyList(), 1, 1))
        assertEquals("series", pluginCallMediaType("series", listOf("movie", "Series"), 1, 1))
        assertEquals("series", pluginCallMediaType("tv", listOf("series", "tv"), 0, 1))
    }

    @Test
    fun `movies and titles without an episode keep their type`() {
        assertEquals("movie", pluginCallMediaType("movie", listOf("movie", "series"), null, null))
        assertEquals("tv", pluginCallMediaType("series", listOf("series"), null, null))
        assertEquals("anime", pluginCallMediaType("anime", listOf("series"), 1, 1))
    }
}

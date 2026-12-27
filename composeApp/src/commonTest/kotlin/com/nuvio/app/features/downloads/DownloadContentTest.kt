package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadContentTest {
    @Test
    fun tellsVideosFromTexts() {
        val mp4 = byteArrayOf(0, 0, 0, 32) + "ftypisom".encodeToByteArray()
        val matroska = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + "matroska".encodeToByteArray()
        val transportStream = byteArrayOf(0x47, 0x40, 0x11, 0x10, 0)

        listOf(mp4, matroska, transportStream).forEach { assertEquals(DownloadContent.Video, downloadContentOf(it)) }
        assertEquals(DownloadContent.HlsPlaylist, downloadContentOf("\uFEFF\n#EXTM3U\n#EXTINF:4,\na.ts".encodeToByteArray()))
        assertEquals(DownloadContent.NotVideo, downloadContentOf("Accès refusé".encodeToByteArray()))
    }

    @Test
    fun findsAPlaylistNamedInsideAProxyLink() {
        assertTrue("https://a.b/proxy?url=https%3A%2F%2Fc.d%2Fmaster.m3u8%3Fx%3D1&raw=1".mentionsHlsPlaylist())
        assertTrue("https://a.b/master.M3U8".mentionsHlsPlaylist())
        assertFalse("https://a.b/video.mp4?raw=1".mentionsHlsPlaylist())
    }

    @Test
    fun resolvesPlaylistLinksLikeABrowser() {
        val playlist = "https://a.b/x/proxy?url=https%3A%2F%2Fc.d%2Fe/master.m3u8"

        assertEquals("https://c.d/1.ts", resolvePlaylistLink(playlist, "https://c.d/1.ts"))
        assertEquals("https://c.d/1.ts", resolvePlaylistLink(playlist, "//c.d/1.ts"))
        assertEquals("https://a.b/proxy?url=1", resolvePlaylistLink(playlist, "/proxy?url=1"))
        assertEquals("https://a.b/x/proxy?url=1", resolvePlaylistLink(playlist, "?url=1"))
        assertEquals("https://a.b/x/1.ts", resolvePlaylistLink(playlist, "1.ts"))
        assertEquals("https://a.b/1.ts", resolvePlaylistLink("https://a.b?url=1", "1.ts"))
    }
}

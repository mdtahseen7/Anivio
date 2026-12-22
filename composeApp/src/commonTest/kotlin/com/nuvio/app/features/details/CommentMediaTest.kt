package com.nuvio.app.features.details

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommentMediaTest {
    private fun urlOf(link: String) = commentMediaOrNull(link)?.takeIf { !it.isSharePage }?.url
    private fun textOf(parts: List<CommentPart>) = parts.filterIsInstance<CommentPart.Text>().map { it.text }
    private fun mediaOf(parts: List<CommentPart>) = parts.filterIsInstance<CommentPart.Media>().map { it.media.url }

    @Test
    fun `direct pictures from the known hosts show inline`() {
        listOf(
            "https://static.klipy.com/ii/abc/63l4iE52.gif",
            "https://static2.klipy.com/ii/abc/63l4iE52.webp",
            "https://media.tenor.com/FKkZOa2S4ywAAAAM/anime-wave.gif",
            "https://media1.tenor.com/m/FKkZOa2S4ywAAAAd/anime-wave.gif",
            "https://c.tenor.com/FKkZOa2S4ywAAAAC/anime-wave.gif",
            "https://media.giphy.com/media/3o7TKTDn976rzVgky4/giphy.gif",
            "https://media3.giphy.com/media/v1.Y2lkPTc5/3o7TKTDn976rzVgky4/giphy.webp?cid=1",
            "https://i.giphy.com/3o7TKTDn976rzVgky4.gif",
            "https://i.imgur.com/AbCdEf1.png",
            "https://cdn.discordapp.com/attachments/1/2/wave.gif?ex=1&is=2&hm=3",
            "https://media.discordapp.net/attachments/1/2/wave.GIF",
            "https://i.redd.it/abcdef.gif",
            "https://preview.redd.it/abcdef.gif?width=300&s=1",
            "https://s4.anilist.co/file/anilistcdn/user/banner/1.jpg",
        ).forEach { assertEquals(it, urlOf(it), it) }
    }

    @Test
    fun `videos and share links with a known gif become that gif`() {
        assertEquals("https://i.imgur.com/AbCdEf1.gif", urlOf("https://i.imgur.com/AbCdEf1.gifv"))
        assertEquals("https://i.imgur.com/AbCdEf1.gif", urlOf("https://imgur.com/AbCdEf1"))
        val giphy = "https://media.giphy.com/media/3o7TKTDn976rzVgky4/giphy.gif"
        listOf(
            "https://giphy.com/gifs/anime-wave-hello-3o7TKTDn976rzVgky4",
            "https://www.giphy.com/gifs/3o7TKTDn976rzVgky4",
            "https://giphy.com/embed/3o7TKTDn976rzVgky4",
            "https://media1.giphy.com/media/v1.Y2lkPTc5/3o7TKTDn976rzVgky4/giphy.mp4",
        ).forEach { assertEquals(giphy, urlOf(it), it) }
        assertEquals(
            "https://media.tenor.com/FKkZOa2S4ywAAAAC/anime-wave.gif",
            urlOf("https://media.tenor.com/FKkZOa2S4ywAAAPo/anime-wave.mp4"),
        )
    }

    @Test
    fun `tenor and klipy share pages are looked up`() {
        listOf(
            "https://tenor.com/view/anime-wave-waving-gif-21632132",
            "https://tenor.com/en-GB/view/ani-wave-gif-8390336285612711952",
            "https://tenor.com/bXyZ1.gif",
            "https://klipy.com/gifs/anime-514",
        ).forEach { assertTrue(commentMediaOrNull(it)?.isSharePage == true, it) }
    }

    @Test
    fun `nothing else loads by itself`() {
        listOf(
            "https://example.com/wave.gif",
            "https://media.tenor.com.example.com/a.gif",
            "https://media.tenor.com@example.com/a.gif",
            "https://example.com/?u=https://media.tenor.com/a.gif",
            "https://example.com/#media.tenor.com/a.gif",
            "https://evilmedia.tenor.com.co/a.gif",
            "https://media.tenor.com:8443/a.gif",
            "https://media.tenor.com\\@example.com/a.gif",
            "https://i.imgur.com/AbCdEf1.svg",
            "https://imgur.com/a/AbCdEf1",
            "https://imgur.com/gallery/AbCdEf1",
            "https://imgur.com/upload",
            "https://tenor.com/search/anime-gifs",
            "https://giphy.com/search/anime",
            "https://klipy.com/",
            "https://static.klipy.com/ii/abc/video.mp4",
            "ftp://i.imgur.com/AbCdEf1.gif",
        ).forEach { assertNull(commentMediaOrNull(it), it) }
    }

    @Test
    fun `plain http is upgraded and never loaded as is`() {
        assertEquals("https://i.imgur.com/AbCdEf1.gif", urlOf("http://i.imgur.com/AbCdEf1.gif"))
    }

    @Test
    fun `text and gifs keep the order they were written in`() {
        val parts = parseCommentParts(
            "me when https://i.imgur.com/AbCdEf1.gif the lantern goes out (https://i.imgur.com/AbCdEf2.gif).",
        )
        assertEquals(
            listOf("Text", "Media", "Text", "Media"),
            parts.map { it::class.simpleName },
        )
        assertEquals(listOf("me when", "the lantern goes out ("), textOf(parts))
        assertEquals(listOf("https://i.imgur.com/AbCdEf1.gif", "https://i.imgur.com/AbCdEf2.gif"), mediaOf(parts))
    }

    @Test
    fun `picture markup from other apps is unwrapped`() {
        val gif = "https://i.imgur.com/AbCdEf1.gif"
        assertEquals(listOf<CommentPart>(CommentPart.Media(CommentMedia(gif, gif))), parseCommentParts("![wave]($gif)"))
        assertEquals(listOf<CommentPart>(CommentPart.Media(CommentMedia(gif, gif))), parseCommentParts("img220($gif)"))
        assertEquals(
            listOf<CommentPart>(CommentPart.Text("look https://example.com/a.gif")),
            parseCommentParts("look ![](https://example.com/a.gif)"),
        )
    }

    @Test
    fun `other links stay in the text and can be tapped`() {
        val text = "read https://example.com/page_(1). then sleep"
        assertEquals(listOf<CommentPart>(CommentPart.Text(text)), parseCommentParts(text))
        val (range, link) = commentLinkRanges(text).single()
        assertEquals("https://example.com/page_(1)", link)
        assertEquals(link, text.substring(range))
    }

    @Test
    fun `a comment full of gifs shows four and links the rest`() {
        val parts = parseCommentParts((1..6).joinToString(" ") { "https://i.imgur.com/AbCdEf$it.gif" })
        assertEquals(4, mediaOf(parts).size)
        assertEquals(listOf("https://i.imgur.com/AbCdEf5.gif https://i.imgur.com/AbCdEf6.gif"), textOf(parts))
    }

    @Test
    fun `plain and empty comments are untouched`() {
        assertEquals(listOf<CommentPart>(CommentPart.Text("same.")), parseCommentParts("same."))
        assertEquals(listOf<CommentPart>(CommentPart.Text("...")), parseCommentParts("..."))
        assertTrue(parseCommentParts("  ").isEmpty())
    }

    @Test
    fun `a share page gives its picture only from a known host`() {
        val good = """<head><meta property="og:title" content="Wave"/>
            <meta content="https://media.tenor.com/FKkZOa2S4ywAAAAM/anime-wave.gif?a=1&amp;b=2" property="og:image"></head>"""
        assertEquals("https://media.tenor.com/FKkZOa2S4ywAAAAM/anime-wave.gif?a=1&b=2", sharePageImageOrNull(good))
        assertNull(sharePageImageOrNull("""<meta property="og:image" content="https://example.com/track.gif">"""))
        assertNull(sharePageImageOrNull("<html>not found</html>"))
    }

    @Test
    fun `resolving checks the size once and survives failures`() = runTest {
        val sizes = mutableMapOf("https://i.imgur.com/AbCdEf1.gif" to 40L * 1024 * 1024)
        var checks = 0
        val resolver = CommentMediaResolver(
            fetchPage = { throw Exception("timeout") },
            fetchSize = { url -> checks++; sizes[url] ?: throw Exception("no HEAD here") },
        )
        val large = commentMediaOrNull("https://i.imgur.com/AbCdEf1.gif")!!
        assertEquals(CommentMediaResult.TooLarge(large.url, 40L * 1024 * 1024), resolver.resolve(large))
        resolver.resolve(large)
        assertEquals(1, checks)
        val unknown = commentMediaOrNull("https://i.imgur.com/AbCdEf2.gif")!!
        assertEquals(CommentMediaResult.Ready(unknown.url), resolver.resolve(unknown))
        val page = commentMediaOrNull("https://tenor.com/view/wave-gif-1")!!
        assertEquals(CommentMediaResult.Unavailable, resolver.resolve(page))
    }
}

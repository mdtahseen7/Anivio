package com.nuvio.app.features.details

import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pictures and GIFs linked in comments.
 *
 * Comments are written by strangers, and loading a picture tells its host the reader's IP address.
 * So only the well-known hosts below load by themselves, only over https, and every other link stays
 * a link the reader can choose to open.
 */
internal sealed interface CommentPart {
    data class Text(val text: String) : CommentPart
    data class Media(val media: CommentMedia) : CommentPart
}

internal data class CommentMedia(
    /** What the comment linked to, opened when the picture can't be shown. */
    val link: String,
    val url: String,
    /** True when [url] is a share page that names its picture, not the picture itself. */
    val isSharePage: Boolean = false,
)

internal sealed interface CommentMediaResult {
    data class Ready(val url: String) : CommentMediaResult
    data class TooLarge(val url: String, val bytes: Long) : CommentMediaResult
    data object Unavailable : CommentMediaResult
}

internal const val COMMENT_MEDIA_MAX_BYTES = 10L * 1024 * 1024
private const val MAX_MEDIA_PER_COMMENT = 4
private const val SHARE_PAGE_MAX_BYTES = 3 * 1024 * 1024

// ![alt](url) is Dantotsu's picture syntax and img220(url) is AniList's; both also paste as bare links.
private val linkPattern = Regex("""!\[[^\]\n]*]\(\s*(https?://[^\s)]+)[^)\n]*\)|\bimg\d*%?\(\s*(https?://[^\s)]+)\s*\)|https?://\S+""", RegexOption.IGNORE_CASE)
private val imageExtension = Regex("""\.(gif|webp|png|jpe?g)$""", RegexOption.IGNORE_CASE)
private val videoExtension = Regex("""\.(gifv|mp4|webm)$""", RegexOption.IGNORE_CASE)

private val directHosts = listOf(
    Regex("""static\d*\.klipy\.(com|co)"""),
    Regex("""(media\d*|c)\.tenor\.com"""),
    Regex("""(media\d*|i)\.giphy\.com"""),
    Regex("""i\.imgur\.com"""),
    Regex("""cdn\.discordapp\.com|media\.discordapp\.net"""),
    Regex("""(i|preview)\.redd\.it"""),
    Regex("""s4\.anilist\.co"""),
)

/** Splits a comment into its words and its pictures, in the order they were written. */
internal fun parseCommentParts(content: String): List<CommentPart> {
    val parts = mutableListOf<CommentPart>()
    val text = StringBuilder()
    fun flushText() {
        text.toString().trim().takeIf(String::isNotEmpty)?.let { parts += CommentPart.Text(it) }
        text.clear()
    }

    var end = 0
    var mediaCount = 0
    for (match in linkPattern.findAll(content)) {
        text.append(content, end, match.range.first)
        end = match.range.last + 1
        val wrapped = match.groupValues[1].ifEmpty { match.groupValues[2] }
        val link = wrapped.ifEmpty { match.value.withoutTrailingPunctuation() }
        val media = if (mediaCount < MAX_MEDIA_PER_COMMENT) commentMediaOrNull(link) else null
        if (media == null) {
            text.append(if (wrapped.isEmpty()) match.value else link)
        } else {
            flushText()
            parts += CommentPart.Media(media)
            mediaCount++
            if (wrapped.isEmpty()) text.append(match.value, link.length, match.value.length)
        }
    }
    text.append(content, end, content.length)
    flushText()
    // A lone full stop left behind by "look at this <gif>." isn't worth a line of its own.
    return parts.filterIndexed { index, part ->
        index == 0 || part !is CommentPart.Text || part.text.any { it.isLetterOrDigit() || it.code > 127 }
    }
}

/** The web links in a piece of comment text, as ranges, so they can be made tappable. */
internal fun commentLinkRanges(text: String): List<Pair<IntRange, String>> =
    Regex("""https?://\S+""", RegexOption.IGNORE_CASE).findAll(text).map { match ->
        val link = match.value.withoutTrailingPunctuation()
        IntRange(match.range.first, match.range.first + link.length - 1) to link
    }.toList()

internal fun commentMediaOrNull(link: String): CommentMedia? {
    val (host, path) = splitUrl(link) ?: return null
    val url = "https://" + link.substringAfter("://")
    fun direct(target: String) = CommentMedia(link = link, url = target)
    fun page() = CommentMedia(link = link, url = url, isSharePage = true)

    if (directHosts.any { it.matches(host) }) {
        if (imageExtension.containsMatchIn(path)) return direct(url)
        if (!videoExtension.containsMatchIn(path)) return null
        // These hosts keep a GIF next to each video, at a known address.
        return when {
            host == "i.imgur.com" -> direct("https://$host${path.replace(videoExtension, ".gif")}")
            host.endsWith("giphy.com") -> giphyId(path)?.let { direct(giphyUrl(it)) }
            host.endsWith("tenor.com") -> tenorGifPath(path)?.let { direct("https://$host$it") }
            else -> null
        }
    }
    return when (host.removePrefix("www.")) {
        "giphy.com" -> giphyId(path)?.let { direct(giphyUrl(it)) }
        "tenor.com" -> if ("/view/" in path || Regex("""/[A-Za-z0-9]+\.gif""").matches(path)) page() else null
        "klipy.com" -> if (Regex("""/(gifs?|stickers?)/[^/]+/?""").matches(path)) page() else null
        "imgur.com" -> Regex("""/([A-Za-z0-9]{7}|[A-Za-z0-9]{5})""").matchEntire(path)
            ?.groupValues?.get(1)?.let { direct("https://i.imgur.com/$it.gif") }
        else -> null
    }
}

private fun giphyUrl(id: String) = "https://media.giphy.com/media/$id/giphy.gif"

private fun giphyId(path: String): String? {
    val segments = path.split('/').filter(String::isNotEmpty)
    val candidate = when (segments.firstOrNull()) {
        // The newer addresses carry a tracking segment: /media/v1.Y2lk.../ID/giphy.gif
        "media" -> segments.drop(1).firstOrNull { !it.startsWith("v1.") }
        "gifs", "stickers", "embed" -> segments.getOrNull(1)?.substringAfterLast('-')
        else -> segments.singleOrNull()?.substringBefore('.')
    }
    return candidate?.takeIf { Regex("[A-Za-z0-9]{8,40}").matches(it) }
}

/** Tenor names the format in the last five letters of the id: AAAPo is a video, AAAAC the GIF. */
private fun tenorGifPath(path: String): String? =
    Regex("""(.*/[\w-]+)AAAP[A-Za-z0-9](/[^/]+)\.(?:mp4|webm)""").matchEntire(path)
        ?.let { "${it.groupValues[1]}AAAAC${it.groupValues[2]}.gif" }

/** Host and path of a plain web address, or null for anything a browser might read differently. */
private fun splitUrl(url: String): Pair<String, String>? {
    if (url.length > 2_000 || '\\' in url || url.any { it.isWhitespace() || it.code < 32 }) return null
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
    val rest = url.substringAfter("://")
    val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }.lowercase()
    if (!Regex("[a-z0-9.-]+").matches(host)) return null
    return host to rest.drop(host.length).substringBefore('#').substringBefore('?')
}

private fun String.withoutTrailingPunctuation(): String {
    var link = this
    while (link.isNotEmpty()) {
        val last = link.last()
        val isStray = last in ".,!?;:'\"*]}>" || (last == ')' && link.count { it == ')' } > link.count { it == '(' })
        if (!isStray) break
        link = link.dropLast(1)
    }
    return link
}

private val metaTag = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE)
private val metaKey = Regex("""(?:property|name)\s*=\s*["'](?:og:image|twitter:image)["']""", RegexOption.IGNORE_CASE)
private val metaContent = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

/** The picture a share page names as its own, as long as it is on one of the hosts above. */
internal fun sharePageImageOrNull(html: String): String? = metaTag.findAll(html)
    .filter { metaKey.containsMatchIn(it.value) }
    .mapNotNull { metaContent.find(it.value)?.groupValues?.get(1)?.replace("&amp;", "&") }
    .firstNotNullOfOrNull { url -> commentMediaOrNull(url)?.takeIf { !it.isSharePage }?.url }

/** Turns a link into the picture to load, after checking that it isn't huge. Remembers its answers. */
internal class CommentMediaResolver(
    private val fetchPage: suspend (url: String) -> String?,
    private val fetchSize: suspend (url: String) -> Long?,
) {
    private val mutex = Mutex()
    private val results = linkedMapOf<String, CommentMediaResult>()

    suspend fun resolve(media: CommentMedia): CommentMediaResult {
        mutex.withLock { results[media.url] }?.let { return it }
        val url = if (media.isSharePage) {
            attempt { fetchPage(media.url) }?.let(::sharePageImageOrNull)
        } else {
            media.url
        }
        // Not remembered: the page may only have been unreachable for a moment.
        url ?: return CommentMediaResult.Unavailable
        val bytes = attempt { fetchSize(url) }
        val result = if (bytes != null && bytes > COMMENT_MEDIA_MAX_BYTES) {
            CommentMediaResult.TooLarge(url, bytes)
        } else {
            CommentMediaResult.Ready(url)
        }
        mutex.withLock {
            results[media.url] = result
            if (results.size > MAX_REMEMBERED) results.remove(results.keys.first())
        }
        return result
    }

    private suspend fun <T> attempt(block: suspend () -> T?): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        null
    }

    private companion object {
        const val MAX_REMEMBERED = 200
    }
}

internal val commentMediaResolver = CommentMediaResolver(
    fetchPage = { url ->
        httpRequestRaw(
            method = "GET",
            url = url,
            headers = mapOf("Accept" to "text/html", "User-Agent" to "Anivio"),
            body = "",
            maxResponseBodyBytes = SHARE_PAGE_MAX_BYTES,
            abortOnCancel = true,
        ).takeIf { it.status in 200..299 }?.body
    },
    fetchSize = { url ->
        httpRequestRaw(
            method = "HEAD",
            url = url,
            headers = mapOf("User-Agent" to "Anivio"),
            body = "",
            abortOnCancel = true,
        ).headers.entries.firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }?.value?.trim()?.toLongOrNull()
    },
)

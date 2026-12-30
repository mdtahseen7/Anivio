package com.nuvio.app.core.deeplink

import com.nuvio.app.core.ANIVIO_WEBSITE_URL
import com.nuvio.app.core.tracking.ensureTrackingProvidersRegistered
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.party.PARTY_CODE_LENGTH
import com.nuvio.app.features.party.normalizePartyCode
import com.nuvio.app.features.widget.HomeWidgetTap
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface AppDeepLink {
    /**
     * Opens a title's details. When [episode] is set the details screen selects that episode
     * (and its [season], when the link names one) without starting playback.
     */
    data class Meta(
        val type: String,
        val id: String,
        val season: Int? = null,
        val episode: Int? = null,
    ) : AppDeepLink

    data class AddonInstall(
        val manifestUrl: String,
    ) : AppDeepLink

    data object Downloads : AppDeepLink

    data class Party(val code: String) : AppDeepLink

    /**
     * A tap on the home screen widget, which plays right away. Never parsed from a link, so a web
     * page cannot start playback.
     */
    data class Widget(val tap: HomeWidgetTap) : AppDeepLink
}

internal object AppDeepLinkRepository {
    private val _pendingDeepLink = MutableStateFlow<AppDeepLink?>(null)
    val pendingDeepLink: StateFlow<AppDeepLink?> = _pendingDeepLink.asStateFlow()

    fun handleUrl(url: String) {
        parseAppDeepLink(url)?.let { deepLink ->
            _pendingDeepLink.value = deepLink
        }
    }

    fun openFromWidget(tap: HomeWidgetTap) {
        _pendingDeepLink.value = AppDeepLink.Widget(tap)
    }

    fun markConsumed(deepLink: AppDeepLink) {
        if (_pendingDeepLink.value == deepLink) {
            _pendingDeepLink.value = null
        }
    }
}

fun handleAppUrl(url: String) {
    val normalizedUrl = url.trim()
    if (normalizedUrl.isBlank()) return

    ensureTrackingProvidersRegistered()
    TrackingProviderRegistry.handleAuthCallback(normalizedUrl)
    // Discord OAuth callback (anivio://auth/discord) is not a TrackingProvider, handle directly
    runCatching { com.nuvio.app.features.discord.DiscordAuth.handleAuthCallback(normalizedUrl) }
    AppDeepLinkRepository.handleUrl(normalizedUrl)
}

/** The app's own link scheme. `nuvio://` links keep working for links made by older builds. */
internal const val APP_DEEP_LINK_SCHEME = "anivio"
private const val LEGACY_APP_DEEP_LINK_SCHEME = "nuvio"

/**
 * In-app link to a title, optionally focused on one episode, e.g.
 * `anivio://meta?type=series&id=anilist%3A21&season=1&episode=5`.
 */
fun buildMetaDeepLinkUrl(
    type: String,
    id: String,
    season: Int? = null,
    episode: Int? = null,
): String = "$APP_DEEP_LINK_SCHEME://meta?" + metaLinkQuery(type, id, season, episode)

/**
 * Web link to share a title or episode, e.g.
 * `https://anivio.eu.cc/watch?type=series&id=anilist%3A21&season=1&episode=5&title=One%20Piece`.
 * The website's /watch page reads the same query keys and opens [buildMetaDeepLinkUrl]'s link,
 * or offers the download when Anivio isn't installed.
 */
fun buildMetaShareUrl(
    type: String,
    id: String,
    season: Int? = null,
    episode: Int? = null,
    title: String? = null,
): String = buildString {
    append(ANIVIO_WEBSITE_URL)
    append("/watch?")
    append(metaLinkQuery(type, id, season, episode))
    title?.trim()?.takeIf(String::isNotBlank)?.let { append("&title=").append(it.encodeURLParameter()) }
}

fun buildDownloadsDeepLinkUrl(): String = "$APP_DEEP_LINK_SCHEME://downloads"

private fun metaLinkQuery(
    type: String,
    id: String,
    season: Int?,
    episode: Int?,
): String = buildString {
    append("type=")
    append(type.trim().encodeURLParameter())
    append("&id=")
    append(id.trim().encodeURLParameter())
    if (episode != null && episode >= 0) {
        if (season != null && season >= 0) append("&season=").append(season)
        append("&episode=").append(episode)
    }
}

internal fun parseAppDeepLink(url: String): AppDeepLink? {
    val parsedUrl = runCatching { Url(url) }.getOrNull() ?: return null
    val scheme = parsedUrl.protocol.name.lowercase()
    if (scheme == "stremio") {
        return if (looksLikeAddonHost(parsedUrl.host.lowercase())) {
            customSchemeToHttpsUrl(url, scheme)?.let(AppDeepLink::AddonInstall)
        } else {
            null
        }
    }
    if (scheme != APP_DEEP_LINK_SCHEME && scheme != LEGACY_APP_DEEP_LINK_SCHEME) return null
    val host = parsedUrl.host.lowercase()

    val pathSegments = parsedUrl.pathSegments.map(String::trim).filter(String::isNotBlank)
    return when (host) {
        "party" -> partyDeepLink(pathSegments.firstOrNull() ?: firstParameter(parsedUrl, "code"))
        "meta", "detail", "details", "open", "watch" -> {
            val target = parseEpisodeTarget(parsedUrl)
            parseMetaFromParameters(parsedUrl, target)
                ?: parseMetaFromPath(pathSegments, parsedUrl, target)
        }

        "movie", "movies", "series", "show", "shows", "tv" -> {
            val type = normalizeDeepLinkMediaType(host)
            val id = pathSegments.firstOrNull()?.let(::normalizeDeepLinkId).orEmpty()
            metaDeepLink(type = type, id = id, target = parseEpisodeTarget(parsedUrl))
        }

        "imdb", "tmdb" -> parseProviderMetaDeepLink(host, pathSegments, parsedUrl)

        "downloads" -> AppDeepLink.Downloads

        "auth" -> null

        else -> {
            // Addon links install without a confirmation step, so only the schemes that already
            // did so (stremio://, legacy nuvio://) keep doing it; anivio:// never installs an addon.
            if (scheme == LEGACY_APP_DEEP_LINK_SCHEME && looksLikeAddonHost(host)) {
                customSchemeToHttpsUrl(url, scheme)?.let(AppDeepLink::AddonInstall)
            } else {
                null
            }
        }
    }
}

/** An episode a link points at; [season] is null when the link names only the episode. */
private data class EpisodeTarget(
    val season: Int?,
    val episode: Int,
)

private fun parseEpisodeTarget(parsedUrl: Url): EpisodeTarget? {
    val episode = firstParameter(parsedUrl, "episode", "ep")?.toLinkNumberOrNull() ?: return null
    val season = firstParameter(parsedUrl, "season")?.toLinkNumberOrNull()
    return EpisodeTarget(season = season, episode = episode)
}

private fun String.toLinkNumberOrNull(): Int? = toIntOrNull()?.takeIf { it >= 0 }

/**
 * Builds the meta link, or null without a type or id. Movies have no episodes, so an episode
 * target on a movie link is dropped rather than carried into the details screen.
 */
private fun metaDeepLink(type: String, id: String, target: EpisodeTarget?): AppDeepLink.Meta? {
    if (type.isBlank() || id.isBlank()) return null
    val episodeTarget = target?.takeIf { type != "movie" }
    return AppDeepLink.Meta(
        type = type,
        id = id,
        season = episodeTarget?.season,
        episode = episodeTarget?.episode,
    )
}

/**
 * The query's media type. Movie and series aliases are normalised; other catalogue types (anime,
 * manga, channel, ...) pass through so shared links work for every details page. A link that names
 * an episode but no type can only mean a series.
 */
private fun queryMediaType(parsedUrl: Url, target: EpisodeTarget?): String {
    val raw = firstParameter(parsedUrl, "type", "mediaType", "media_type").orEmpty()
    return normalizeDeepLinkMediaType(raw)
        .ifBlank { raw.takeIf(catalogMediaTypePattern::matches).orEmpty() }
        .ifBlank { if (target != null) "series" else "" }
}

private val catalogMediaTypePattern = Regex("[A-Za-z][A-Za-z0-9_-]{0,23}")

private fun partyDeepLink(rawCode: String?): AppDeepLink.Party? {
    val code = normalizePartyCode(rawCode.orEmpty())
    return code.takeIf { it.length == PARTY_CODE_LENGTH }?.let(AppDeepLink::Party)
}

private fun parseMetaFromParameters(parsedUrl: Url, target: EpisodeTarget?): AppDeepLink.Meta? {
    val id = firstParameter(parsedUrl, "id", "imdb", "imdbId", "imdb_id")
        ?.let(::normalizeDeepLinkId)
        ?: firstParameter(parsedUrl, "tmdb", "tmdbId", "tmdb_id")
            ?.let { "tmdb:${it.removePrefix("tmdb:").trim()}" }
        ?: ""
    return metaDeepLink(type = queryMediaType(parsedUrl, target), id = id, target = target)
}

/** `<type>/<id>`, or a lone `<id>` whose type comes from the query (or its episode). */
private fun parseMetaFromPath(
    pathSegments: List<String>,
    parsedUrl: Url,
    target: EpisodeTarget?,
): AppDeepLink.Meta? {
    val pathType = pathSegments.firstOrNull()?.let(::normalizeDeepLinkMediaType).orEmpty()
    return when {
        pathType.isNotBlank() -> metaDeepLink(
            type = pathType,
            id = pathSegments.getOrNull(1)?.let(::normalizeDeepLinkId).orEmpty(),
            target = target,
        )

        pathSegments.size == 1 -> metaDeepLink(
            type = queryMediaType(parsedUrl, target),
            id = normalizeDeepLinkId(pathSegments[0]),
            target = target,
        )

        else -> null
    }
}

private fun parseProviderMetaDeepLink(
    provider: String,
    pathSegments: List<String>,
    parsedUrl: Url,
): AppDeepLink.Meta? {
    val first = pathSegments.firstOrNull().orEmpty()
    val second = pathSegments.getOrNull(1).orEmpty()
    val firstAsType = normalizeDeepLinkMediaType(first)
    val queryType = firstParameter(parsedUrl, "type", "mediaType", "media_type")
        ?.let(::normalizeDeepLinkMediaType)
        .orEmpty()
    val type = firstAsType.ifBlank { queryType }
    val rawId = if (firstAsType.isNotBlank()) second else first
    val id = when (provider) {
        "tmdb" -> rawId.removePrefix("tmdb:").trim().takeIf(String::isNotBlank)?.let { "tmdb:$it" }
        else -> normalizeDeepLinkId(rawId).takeIf(String::isNotBlank)
    }.orEmpty()
    return metaDeepLink(type = type, id = id, target = parseEpisodeTarget(parsedUrl))
}

private fun firstParameter(parsedUrl: Url, vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key ->
        parsedUrl.parameters[key]?.trim()?.takeIf(String::isNotBlank)
    }

private fun normalizeDeepLinkMediaType(value: String): String =
    when (value.trim().lowercase()) {
        "movie", "movies", "film", "films" -> "movie"
        "series", "show", "shows", "tv", "tvshow", "tvshows" -> "series"
        else -> ""
    }

private fun normalizeDeepLinkId(value: String): String =
    value.trim()
        .removePrefix("imdb:")
        .takeIf(String::isNotBlank)
        .orEmpty()

private fun looksLikeAddonHost(host: String): Boolean =
    host.contains('.') ||
        host.equals("localhost", ignoreCase = true) ||
        host.any(Char::isDigit)

private fun customSchemeToHttpsUrl(url: String, scheme: String): String? {
    val prefix = "$scheme://"
    val rest = url.trim()
        .takeIf { it.startsWith(prefix, ignoreCase = true) }
        ?.substring(prefix.length)
        ?.takeIf { it.isNotBlank() && !it.startsWith("/") }
        ?: return null
    return "https://$rest"
}

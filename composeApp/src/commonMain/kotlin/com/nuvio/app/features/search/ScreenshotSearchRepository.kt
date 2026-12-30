package com.nuvio.app.features.search

import com.nuvio.app.core.network.createPlatformHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal const val ScreenshotSearchMaxSide = 1_280

internal object ScreenshotSearchRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(createPlatformHttpEngine()) {
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 8_000
            }
        }
    }

    suspend fun search(image: ByteArray): ScreenshotMatch? {
        val response = client.post("https://api.trace.moe/search?anilistInfo=1&cutBorders=1") {
            setBody(MultiPartFormDataContent(formData {
                append("image", image, Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=screenshot.jpg")
                })
            }))
        }
        return when (response.status.value) {
            200 -> json.decodeFromString<ScreenshotSearchResponse>(response.bodyAsText()).bestMatch()
            402, 429 -> throw ScreenshotSearchLimitException()
            else -> error("Screenshot search failed (${response.status.value})")
        }
    }
}

internal class ScreenshotSearchLimitException : Exception()

@Serializable
internal data class ScreenshotSearchResponse(val result: List<ScreenshotMatch> = emptyList()) {
    fun bestMatch(): ScreenshotMatch? = result.asSequence()
        .filter { match ->
            match.anilist.id > 0 && match.anilist.isAdult == false &&
                match.anilist.displayTitle != null && match.similarity in 0.8..1.0
        }
        .maxByOrNull { it.similarity }
}

@Serializable
internal data class ScreenshotMatch(
    val anilist: ScreenshotAnime,
    val episode: JsonElement? = null,
    val at: Double? = null,
    val from: Double? = null,
    val similarity: Double,
) {
    val episodeLabel: String
        get() = when (val value = episode) {
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("–")
            is JsonPrimitive -> value.contentOrNull.orEmpty()
            else -> ""
        }

    val timestampSeconds: Long?
        get() = (at ?: from)?.takeIf { it in 0.0..Int.MAX_VALUE.toDouble() }?.toLong()
}

@Serializable
internal data class ScreenshotAnime(
    val id: Int,
    val title: ScreenshotTitles? = null,
    val isAdult: Boolean? = null,
) {
    val displayTitle: String?
        get() = listOf(title?.english, title?.romaji, title?.native).firstOrNull { !it.isNullOrBlank() }
}

@Serializable
internal data class ScreenshotTitles(
    val english: String? = null,
    val romaji: String? = null,
    val native: String? = null,
)

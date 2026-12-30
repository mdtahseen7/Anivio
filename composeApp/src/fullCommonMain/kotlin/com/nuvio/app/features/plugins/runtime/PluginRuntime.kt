package com.nuvio.app.features.plugins.runtime

import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import co.touchlab.kermit.Logger
import com.dokar.quickjs.QuickJs
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.MangaPluginChapter
import com.nuvio.app.features.plugins.MangaPluginPage
import com.nuvio.app.features.plugins.PluginStorage
import com.nuvio.app.features.plugins.prepareProviderCode
import com.nuvio.app.features.plugins.runtime.crypto.CryptoBridge
import com.nuvio.app.features.plugins.runtime.dom.DomBridge
import com.nuvio.app.features.plugins.runtime.host.HostApiRegistry
import com.nuvio.app.features.plugins.runtime.host.HostFunctions
import com.nuvio.app.features.plugins.runtime.host.PluginEventLoop
import com.nuvio.app.features.plugins.runtime.js.JsRuntime
import com.nuvio.app.features.plugins.runtime.network.FetchBridge
import com.nuvio.app.features.plugins.runtime.network.UrlBridge
import com.nuvio.app.features.plugins.runtime.wasm.WasmBridge
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.generic_unknown
import org.jetbrains.compose.resources.getString

/** Plugins that may run at once. A plugin waiting on the network still counts, but holds no thread. */
internal const val MAX_CONCURRENT_PLUGINS = 10
internal const val PLUGIN_TIMEOUT_MS = 60_000L

internal object PluginRuntime {
    private val log = Logger.withTag("PluginRuntime")
    private val json = Json { ignoreUnknownKeys = true }
    private val pluginSlots = Semaphore(MAX_CONCURRENT_PLUGINS)
    private val searchPaused = MutableStateFlow(false)

    suspend fun executePlugin(
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        scraperId: String,
        respectSearchPause: Boolean = true,
    ): List<PluginRuntimeResult> {
        suspend fun search() = parseJsonResults(
            callPlugin(
                code = code,
                scraperId = scraperId,
                functionName = "getStreams",
                JsonPrimitive(tmdbId),
                JsonPrimitive(mediaType),
                JsonPrimitive(season),
                JsonPrimitive(episode),
            ),
        )
        return if (respectSearchPause) runWhenSearchActive { search() } else search()
    }

    fun setSearchPaused(paused: Boolean) {
        searchPaused.value = paused
    }

    /** Waits while searches are paused. A search that is cut off by a pause starts again afterwards. */
    private suspend fun <T : Any> runWhenSearchActive(block: suspend () -> T): T {
        while (true) {
            searchPaused.first { paused -> !paused }
            coroutineScope {
                val search = async { block() }
                val pause = async { searchPaused.first { paused -> paused } }
                select<T?> {
                    search.onAwait { it }
                    pause.onAwait { null }
                }.also {
                    search.cancel()
                    pause.cancel()
                }
            }?.let { return it }
        }
    }

    suspend fun getMangaChapters(code: String, scraperId: String, mangaId: String, title: String): List<MangaPluginChapter> {
        val raw = callPlugin(code, scraperId, "getChapters", JsonPrimitive(mangaId), JsonPrimitive(title))
        val array = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val number = item["number"]?.jsonPrimitive?.contentOrNull ?: item["chapter"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            MangaPluginChapter(id, number, item["title"]?.jsonPrimitive?.contentOrNull)
        }
    }

    suspend fun getMangaChapterPages(code: String, scraperId: String, chapterId: String): List<MangaPluginPage> {
        val raw = callPlugin(code, scraperId, "getChapterImages", JsonPrimitive(chapterId), JsonNull)
        val array = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val url = item["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val headers = (item["headers"] as? JsonObject)
                ?.mapNotNull { (name, value) -> value.jsonPrimitive.contentOrNull?.let { name to it } }
                ?.toMap()
                .orEmpty()
            MangaPluginPage(url, headers)
        }
    }

    suspend fun getPluginSettingsLayout(
        code: String,
        scraperId: String,
    ): String? = try {
        callPlugin(code, scraperId, "onSettings", useSavedSettings = false)
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }

    /**
     * Loads [code] into a fresh engine, calls its exported [functionName] and returns the JSON it
     * produced. Engines are never reused, so nothing one plugin leaves behind can reach another.
     */
    private suspend fun callPlugin(
        code: String,
        scraperId: String,
        functionName: String,
        vararg args: JsonElement,
        useSavedSettings: Boolean = true,
    ): String = pluginSlots.withPermit {
        withContext(pluginDispatcher) {
            withTimeout(PLUGIN_TIMEOUT_MS) {
                val prepared = prepareProviderCode(code)
                var result: String? = null
                val eventLoop = PluginEventLoop()
                val domBridge = DomBridge()
                val hostRegistry = HostApiRegistry().apply {
                    addModule(
                        HostFunctions(
                            scraperId = scraperId,
                            scraperSettingsJson = if (useSavedSettings) savedSettingsJson(scraperId) else "{}",
                            callArgsJson = buildJsonObject {
                                put("name", functionName)
                                put("args", JsonArray(args.asList()))
                                put("required", functionName != "onSettings")
                            }.toString(),
                            onResult = { result = it },
                        ),
                    )
                    addModule(eventLoop)
                    addModule(FetchBridge(eventLoop))
                    addModule(UrlBridge())
                    addModule(CryptoBridge(allowProviderUnseal = prepared.authenticated))
                    addModule(WasmBridge())
                    addModule(domBridge)
                }
                try {
                    JsRuntime.use {
                        hostRegistry.registerAll(this)
                        JsRuntime.evaluatePolyfills(this)
                        evaluate<Any?>(wrapPluginModule(prepared.source))
                        // Requests made while loading are part of loading. Timers are not: a file may
                        // well start an interval that never ends.
                        while (eventLoop.hasRequests) handleNextEvent(eventLoop, scraperId)
                        runScript(scraperId) { JsRuntime.evaluateCall(this) }
                        while (result == null) {
                            check(!eventLoop.isIdle) { "Plugin finished without returning a result" }
                            handleNextEvent(eventLoop, scraperId)
                        }
                    }
                    checkNotNull(result)
                } finally {
                    eventLoop.close()
                    domBridge.clear()
                }
            }
        }
    }

    private suspend fun QuickJs.handleNextEvent(eventLoop: PluginEventLoop, scraperId: String) {
        eventLoop.awaitEvent()
        runScript(scraperId) { JsRuntime.evaluatePump(this) }
    }

    /**
     * An error here comes from a timer callback or a promise nobody has handled so far. Neither means
     * the call has failed, which its own script reports.
     */
    private suspend fun QuickJs.runScript(scraperId: String, evaluate: suspend QuickJs.() -> Unit) {
        try {
            evaluate()
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            log.w { "Plugin:$scraperId uncaught error: ${error.message}" }
        }
    }

    private fun wrapPluginModule(source: String): String =
        "var module = { exports: {} }; var exports = module.exports; (function() {\n$source\n})();"

    private fun savedSettingsJson(scraperId: String): String =
        PluginStorage.loadScraperSettings(scraperId)
            ?.let { saved -> runCatching { json.parseToJsonElement(saved) as? JsonObject }.getOrNull() }
            ?.toString()
            ?: "{}"

    private fun parseJsonResults(rawJson: String): List<PluginRuntimeResult> {
        return runCatching {
            val array = json.parseToJsonElement(rawJson) as? JsonArray ?: return emptyList()
            array.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val url = when (val urlValue = item["url"]) {
                    is JsonPrimitive -> urlValue.contentOrNull?.takeIf { it.isNotBlank() }
                    is JsonObject -> urlValue["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    else -> null
                } ?: return@mapNotNull null

                val headers = (item["headers"] as? JsonObject)
                    ?.mapNotNull { (key, value) ->
                        value.jsonPrimitive.contentOrNull?.let { key to it }
                    }
                    ?.toMap()
                    ?.takeIf { it.isNotEmpty() }

                val subtitles = (item["subtitles"] as? JsonArray)?.mapNotNull { subElement ->
                    val subObj = subElement as? JsonObject ?: return@mapNotNull null
                    val subUrl = subObj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val subLang = subObj["language"]?.jsonPrimitive?.contentOrNull ?: "Unknown"
                    val subName = subObj["name"]?.jsonPrimitive?.contentOrNull
                    val subHeaders = (subObj["headers"] as? JsonObject)
                        ?.mapNotNull { (key, value) ->
                            value.jsonPrimitive.contentOrNull?.let { key to it }
                        }
                        ?.toMap()
                        ?.takeIf { it.isNotEmpty() }
                    com.nuvio.app.features.plugins.PluginSubtitleResult(
                        url = subUrl,
                        language = subLang,
                        name = subName,
                        headers = subHeaders
                    )
                }?.takeIf { it.isNotEmpty() }

                PluginRuntimeResult(
                    title = item.stringOrNull("title") ?: item.stringOrNull("name") ?: runBlocking { getString(Res.string.generic_unknown) },
                    name = item.stringOrNull("name"),
                    url = url,
                    quality = item.stringOrNull("quality"),
                    size = item.stringOrNull("size"),
                    language = item.stringOrNull("language"),
                    provider = item.stringOrNull("provider"),
                    type = item.stringOrNull("type"),
                    seeders = item["seeders"]?.jsonPrimitive?.intOrNull,
                    peers = item["peers"]?.jsonPrimitive?.intOrNull,
                    infoHash = item.stringOrNull("infoHash"),
                    headers = headers,
                    subtitles = subtitles,
                )
            }.filter { it.url.isNotBlank() }
        }.getOrElse { emptyList() }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && !it.contains("[object") }

    private fun toJsonElement(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Int -> JsonPrimitive(value)
        is Long -> JsonPrimitive(value)
        is Float -> JsonPrimitive(value)
        is Double -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value.toDouble())
        is Map<*, *> -> JsonObject(
            value.entries
                .filter { it.key is String }
                .associate { (it.key as String) to toJsonElement(it.value) },
        )
        is Iterable<*> -> JsonArray(value.map(::toJsonElement))
        else -> JsonPrimitive(value.toString())
    }
}

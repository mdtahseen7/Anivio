package com.nuvio.app.features.plugins.runtime

import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.MangaPluginChapter
import com.nuvio.app.features.plugins.MangaPluginPage
import com.nuvio.app.features.plugins.PluginStorage
import com.nuvio.app.features.plugins.prepareProviderCode
import com.nuvio.app.features.plugins.runtime.crypto.CryptoBridge
import com.nuvio.app.features.plugins.runtime.dom.DomBridge
import com.nuvio.app.features.plugins.runtime.host.HostApiRegistry
import com.nuvio.app.features.plugins.runtime.host.HostFunctions
import com.nuvio.app.features.plugins.runtime.js.JsBindings
import com.nuvio.app.features.plugins.runtime.js.JsRuntime
import com.dokar.quickjs.binding.function
import com.nuvio.app.features.plugins.runtime.network.FetchBridge
import com.nuvio.app.features.plugins.runtime.network.UrlBridge
import com.nuvio.app.features.plugins.runtime.wasm.WasmBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.generic_unknown
import org.jetbrains.compose.resources.getString

private const val PLUGIN_TIMEOUT_MS = 60_000L

internal object PluginRuntime {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun executePlugin(
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        scraperId: String,
    ): List<PluginRuntimeResult> = withContext(Dispatchers.Default) {
        val scraperSettingsJson = PluginStorage.loadScraperSettings(scraperId) ?: "{}"
        val scraperSettingsMap = runCatching {
            json.decodeFromString<Map<String, JsonElement>>(scraperSettingsJson)
        }.getOrElse { emptyMap() }

        withTimeout(PLUGIN_TIMEOUT_MS) {
            executePluginInternal(
                code = code,
                tmdbId = tmdbId,
                mediaType = mediaType,
                season = season,
                episode = episode,
                scraperId = scraperId,
                scraperSettings = scraperSettingsMap,
            )
        }
    }

    suspend fun getMangaChapters(code: String, scraperId: String, mangaId: String, title: String): List<MangaPluginChapter> =
        withContext(Dispatchers.Default) {
            val settings = PluginStorage.loadScraperSettings(scraperId) ?: "{}"
            withTimeout(PLUGIN_TIMEOUT_MS) {
                executeMangaCall(code, scraperId, settings, "getChapters", JsonPrimitive(mangaId).toString(), JsonPrimitive(title).toString())
            }
        }

    suspend fun getMangaChapterPages(code: String, scraperId: String, chapterId: String): List<MangaPluginPage> =
        withContext(Dispatchers.Default) {
            val settings = PluginStorage.loadScraperSettings(scraperId) ?: "{}"
            withTimeout(PLUGIN_TIMEOUT_MS) {
                val raw = executeMangaCallRaw(
                    code = code,
                    scraperId = scraperId,
                    settingsJson = settings,
                    functionName = "getChapterImages",
                    firstArg = JsonPrimitive(chapterId).toString(),
                    secondArg = "undefined",
                )
                val array = json.parseToJsonElement(raw) as? JsonArray ?: return@withTimeout emptyList()
                array.mapNotNull { element ->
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
        }

    suspend fun getPluginSettingsLayout(
        code: String,
        scraperId: String,
    ): String? = withContext(Dispatchers.Default) {
        withTimeout(PLUGIN_TIMEOUT_MS) {
            val jsRuntime = JsRuntime()
            val deferred = CompletableDeferred<String?>()

            try {
                jsRuntime.use {
                    val prepared = prepareProviderCode(code)
                    if (prepared.authenticated) CryptoBridge(allowProviderUnseal = true).register(this)
                    val polyfillCode = JsBindings.buildPolyfillCode(
                        scraperIdJson = JsonPrimitive(scraperId).toString(),
                        settingsJson = "{}"
                    )
                    evaluate<Any?>(polyfillCode)

                    val wrappedCode = """
                        var module = { exports: {} };
                        var exports = module.exports;
                        (function() {
                            ${prepared.source}
                        })();
                    """.trimIndent()
                    evaluate<Any?>(wrappedCode)

                    val callCode = """
                        (async function() {
                            try {
                                var onSettings = (typeof module !== 'undefined' && module.exports && module.exports.onSettings) || globalThis.onSettings;
                                if (typeof onSettings === 'function') {
                                    var layout = await onSettings();
                                    __capture_settings_result(JSON.stringify(layout || []));
                                } else {
                                    __capture_settings_result("[]");
                                }
                            } catch (e) {
                                console.error("onSettings error:", e);
                                __capture_settings_result("[]");
                            }
                        })();
                    """.trimIndent()
                    
                    function("__capture_settings_result") { args: Array<Any?> ->
                        deferred.complete(args.getOrNull(0)?.toString())
                        null
                    }
                    
                    evaluate<Any?>(callCode)
                    deferred.await()
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun executePluginInternal(
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        scraperId: String,
        scraperSettings: Map<String, JsonElement>,
    ): List<PluginRuntimeResult> {
        val prepared = prepareProviderCode(code)
        val jsRuntime = JsRuntime()
        val deferred = CompletableDeferred<String>()

        val domBridge = DomBridge()
        val hostRegistry = HostApiRegistry().apply {
            addModule(HostFunctions(scraperId) { deferred.complete(it) })
            addModule(FetchBridge())
            addModule(UrlBridge())
            addModule(CryptoBridge(allowProviderUnseal = prepared.authenticated))
            addModule(WasmBridge())
            addModule(domBridge)
        }

        try {
            jsRuntime.use {
                hostRegistry.registerAll(this)

                val settingsJson = JsonObject(scraperSettings).toString()
                val polyfillCode = JsBindings.buildPolyfillCode(
                    scraperIdJson = JsonPrimitive(scraperId).toString(),
                    settingsJson = settingsJson,
                )
                evaluate<Any?>(polyfillCode)

                val wrappedCode = """
                    var module = { exports: {} };
                    var exports = module.exports;
                    (function() {
                        ${prepared.source}
                    })();
                """.trimIndent()
                evaluate<Any?>(wrappedCode)

                val tmdbIdArg = JsonPrimitive(tmdbId).toString()
                val mediaTypeArg = JsonPrimitive(mediaType).toString()
                val seasonArg = season?.toString() ?: "undefined"
                val episodeArg = episode?.toString() ?: "undefined"
                val callCode = """
                    (async function() {
                        try {
                            var getStreams = module.exports.getStreams || globalThis.getStreams;
                            if (!getStreams) {
                                console.error("getStreams function not found on module.exports or globalThis");
                                __capture_result(JSON.stringify([]));
                                return;
                            }
                            var result = await getStreams($tmdbIdArg, $mediaTypeArg, $seasonArg, $episodeArg);
                            __capture_result(JSON.stringify(result || []));
                        } catch (e) {
                            console.error("getStreams error:", e && e.message ? e.message : e, e && e.stack ? e.stack : "");
                            __capture_result(JSON.stringify([]));
                        }
                    })();
                """.trimIndent()
                evaluate<Any?>(callCode)
                
                deferred.await()
            }
            
            // Result is captured inside use block, but returned outside to satisfy compiler
            return parseJsonResults(deferred.await())
        } finally {
            domBridge.clear()
        }
    }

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

    private suspend fun executeMangaCall(
        code: String, scraperId: String, settingsJson: String, functionName: String, firstArg: String, secondArg: String,
    ): List<MangaPluginChapter> {
        val raw = executeMangaCallRaw(code, scraperId, settingsJson, functionName, firstArg, secondArg)
        val array = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val number = item["number"]?.jsonPrimitive?.contentOrNull ?: item["chapter"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            MangaPluginChapter(id, number, item["title"]?.jsonPrimitive?.contentOrNull)
        }
    }

    private suspend fun executeMangaCallRaw(
        code: String, scraperId: String, settingsJson: String, functionName: String, firstArg: String, secondArg: String,
    ): String {
        val prepared = prepareProviderCode(code)
        val runtime = JsRuntime()
        val deferred = CompletableDeferred<String>()
        val domBridge = DomBridge()
        val registry = HostApiRegistry().apply {
            addModule(HostFunctions(scraperId) { deferred.complete(it) })
            addModule(FetchBridge()); addModule(UrlBridge()); addModule(CryptoBridge(allowProviderUnseal = prepared.authenticated)); addModule(WasmBridge()); addModule(domBridge)
        }
        try {
            runtime.use {
                registry.registerAll(this)
                evaluate<Any?>(JsBindings.buildPolyfillCode(JsonPrimitive(scraperId).toString(), settingsJson))
                evaluate<Any?>("var module = { exports: {} }; var exports = module.exports; (function() {\n${prepared.source}\n})();")
                evaluate<Any?>("""
                    (async function() {
                      try {
                        var fn = module.exports.$functionName || globalThis.$functionName;
                        __capture_result(JSON.stringify(fn ? (await fn($firstArg, $secondArg)) || [] : []));
                      } catch (e) { console.error('$functionName error:', e); __capture_result('[]'); }
                    })();
                """.trimIndent())
                deferred.await()
            }
            return deferred.await()
        } finally { domBridge.clear() }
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

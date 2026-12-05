package com.nuvio.app.features.plugins

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.plugins.runtime.PluginRuntime
import com.nuvio.app.features.plugins.runtime.crypto.CryptoBridge
import com.nuvio.app.features.plugins.runtime.js.JsRuntime
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

class ProviderBundleTest {
    @Test
    fun plainPluginStillRunsAndCannotAccessUnseal() = runBlocking {
        val script = """
            module.exports.onSettings = () => [typeof globalThis.__anivio_unseal, 'plain plugin'];
        """.trimIndent()
        val result = assertNotNull(PluginRuntime.getPluginSettingsLayout(script, "plain-smoke-test"))
        assertEquals(Json.parseToJsonElement("""["undefined","plain plugin"]"""), Json.parseToJsonElement(result))
    }

    @Test
    fun officialAliasesMigrateWithoutChangingThirdPartyUrls() {
        val official = OfficialPluginRepository.Anime
        assertEquals(official.manifestUrl, canonicalOfficialAnimeManifest(official.githubUrl))
        assertEquals(official.manifestUrl, canonicalOfficialAnimeManifest(official.legacyManifestUrl))
        assertEquals("${official.manifestUrl}:subsplease", canonicalOfficialAnimeScraperId("${official.legacyManifestUrl}:subsplease"))
        val other = "https://example.org/plugins/manifest.json?channel=dev"
        assertEquals(other, canonicalOfficialAnimeManifest(other))
    }

    @Test
    fun opensLiveProviderAndAuthenticatesUnseal() = runBlocking {
        if (System.getenv("ANIVIO_PROVIDER_LIVE_TEST") != "1") return@runBlocking
        assertTrue(ProviderKeyNative.available, "Build the native helper with both provider keys before running the live test.")
        val manifestUrl = OfficialPluginRepository.Anime.manifestUrl
        val manifest = PluginManifestParser.parse(httpGetText(manifestUrl))
        val provider = manifest.scrapers.single { it.id == "subsplease" }
        val input = httpGetText(manifestUrl.substringBeforeLast('/') + "/" + provider.filename).trimEnd()
        assertTrue(input.startsWith(PROVIDER_ENVELOPE_PREFIX))
        val prepared = prepareProviderCode(input)
        assertTrue(prepared.authenticated)
        assertTrue(prepared.source.contains("__anivio_unseal"))
        assertNotNull(PluginRuntime.getPluginSettingsLayout(input, "official-subsplease-smoke-test"))

        val payload = Base64.getDecoder().decode(input.substringAfterLast(':'))
        payload[payload.lastIndex] = (payload.last().toInt() xor 1).toByte()
        assertFailsWith<IllegalStateException> {
            prepareProviderCode(input.substringBeforeLast(':') + ":" + Base64.getEncoder().encodeToString(payload))
        }

        val iv = pluginGetRandomValues(12)
        val plaintext = "Native unseal ✓"
        val sealKey = ByteArray(32)
        val sealed = try {
            for (word in 0..3) {
                val value = ProviderKeyNative.readWord(1, word)
                for (byte in 0..7) sealKey[word * 8 + byte] = (value ushr (byte * 8)).toByte()
            }
            pluginAesEncrypt("AES-GCM", sealKey, iv, plaintext.encodeToByteArray())
        } finally {
            sealKey.fill(0)
        }
        val good = "${iv.hex()}:${sealed.hex()}"
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()
        val bad = "${iv.hex()}:${sealed.hex()}"
        JsRuntime().use {
            CryptoBridge(allowProviderUnseal = prepared.authenticated).register(this)
            assertEquals(plaintext, evaluate<String>("__anivio_unseal(${JsonPrimitive(good)})"))
            assertEquals("", evaluate<String>("__anivio_unseal(${JsonPrimitive(bad)})"))
            assertEquals("", evaluate<String>("__anivio_unseal('bad input')"))
        }
    }

    private fun ByteArray.hex(): String =
        joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
}

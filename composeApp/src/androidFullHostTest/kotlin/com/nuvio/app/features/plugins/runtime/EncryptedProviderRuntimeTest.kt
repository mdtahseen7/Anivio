package com.nuvio.app.features.plugins.runtime

import com.nuvio.app.features.plugins.PROVIDER_ENVELOPE_PREFIX
import com.nuvio.app.features.plugins.ProviderKeyNative
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Needs the native key helper built for this computer with throwaway keys: configure
 * `native/provider-crypto` with CMake, copy its output to `src/androidHostTest/jniLibs`, and leave
 * `ANIVIO_ENVELOPE_KEY_HEX` and `ANIVIO_SEAL_KEY_HEX` set. Skipped otherwise.
 */
class EncryptedProviderRuntimeTest {
    private val sealed by lazy { encrypt("https://host/", "ANIVIO_SEAL_KEY_HEX").let { (iv, data) -> "$iv:${data.toHexString()}" } }
    private val source by lazy {
        """
            if (__anivio_unseal('$sealed') !== 'https://host/') throw new Error('Anivio native runtime required');
            module.exports.onSettings = function() { return [__anivio_unseal('$sealed')]; };
            module.exports.getStreams = async function() {
                await new Promise(function(resolve) { setTimeout(resolve, 5); });
                return [{ url: __anivio_unseal('$sealed') + 'a.m3u8', title: 'Encrypted' }];
            };
        """
    }

    @Test
    fun `an encrypted bundle runs and can unseal its values`() = runBlocking {
        val bundle = bundle(source)
        assertEquals("https://host/a.m3u8", streams(bundle).single().url)
        assertEquals("""["https://host/"]""", PluginRuntime.getPluginSettingsLayout(bundle, "id"))
    }

    @Test
    fun `unsealing is only offered to authenticated bundles`() = runBlocking {
        val probe = "module.exports.getStreams = function() { return [{ url: 'u', title: typeof __anivio_unseal }]; };"
        // Alternate, so that a value left behind by one run would show up in the next.
        repeat(3) {
            assertEquals("function", streams(bundle(probe)).single().title)
            assertEquals("undefined", streams(probe).single().title)
        }
    }

    @Test
    fun `a damaged bundle is refused`(): Unit = runBlocking {
        val bundle = bundle(source)
        val last = bundle.trimEnd('=').length - 2
        assertFailsWith<IllegalStateException> { streams(bundle.replaceRange(last, last + 1, if (bundle[last] == 'A') "B" else "A")) }
    }

    private suspend fun streams(code: String) = PluginRuntime.executePlugin(code, "1", "tv", 1, 1, "id")

    private fun bundle(source: String): String =
        encrypt(source, "ANIVIO_ENVELOPE_KEY_HEX").let { (iv, data) ->
            "$PROVIDER_ENVELOPE_PREFIX$iv:${Base64.getEncoder().encodeToString(data)}"
        }

    private fun encrypt(text: String, keyVariable: String): Pair<String, ByteArray> {
        val key = System.getenv(keyVariable)
        assumeTrue("Provider keys are not set up", key != null && ProviderKeyNative.available)
        val iv = Random.nextBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.hexToByteArray(), "AES"), GCMParameterSpec(128, iv))
        return iv.toHexString() to cipher.doFinal(text.encodeToByteArray())
    }
}

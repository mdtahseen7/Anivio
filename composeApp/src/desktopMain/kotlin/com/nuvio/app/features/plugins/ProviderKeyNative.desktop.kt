package com.nuvio.app.features.plugins

import com.nuvio.app.core.storage.DesktopCache

internal object ProviderKeyNative {
    val available: Boolean by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return@lazy false
        try {
            val name = "anivio_sec.dll"
            val binary = ProviderKeyNative::class.java.getResourceAsStream("/native/windows/$name")
                ?.use { it.readBytes() } ?: return@lazy false
            val directory = DesktopCache.installVersionedFiles("native-provider-crypto/windows", mapOf(name to binary))
            System.load(directory.resolve(name).toAbsolutePath().toString())
            readWord(0, -1) == 1L
        } catch (_: LinkageError) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic external fun readWord(slot: Int, word: Int): Long
}

internal fun pluginDecryptProviderPayload(slot: Int, iv: ByteArray, payload: ByteArray): ByteArray? {
    if (!ProviderKeyNative.available) return null
    val key = ByteArray(32)
    try {
        for (word in 0..3) {
            val value = ProviderKeyNative.readWord(slot, word)
            for (byte in 0..7) key[word * 8 + byte] = (value ushr (byte * 8)).toByte()
        }
        return pluginAesDecrypt("AES-GCM", key, iv, payload)
    } finally {
        key.fill(0)
    }
}

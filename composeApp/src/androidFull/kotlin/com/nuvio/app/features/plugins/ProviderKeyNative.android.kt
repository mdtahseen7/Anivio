package com.nuvio.app.features.plugins

internal object ProviderKeyNative {
    val available: Boolean by lazy {
        try {
            System.loadLibrary("anivio_sec")
            readWord(0, -1) == 1L
        } catch (_: LinkageError) {
            false
        } catch (_: SecurityException) {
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

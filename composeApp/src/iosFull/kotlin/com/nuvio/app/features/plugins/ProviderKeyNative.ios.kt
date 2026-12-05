package com.nuvio.app.features.plugins

import com.nuvio.app.features.plugins.cryptointerop.CCCryptorGCMOneshotDecrypt
import com.nuvio.app.features.plugins.cryptointerop.kCCAlgorithmAES
import com.nuvio.app.features.plugins.cryptointerop.kCCSuccess
import com.nuvio.app.features.plugins.securityinterop.anivio_provider_key_word
import com.nuvio.app.features.plugins.securityinterop.anivio_provider_keys_available
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

@OptIn(ExperimentalForeignApi::class)
internal fun pluginDecryptProviderPayload(slot: Int, iv: ByteArray, payload: ByteArray): ByteArray? {
    if (anivio_provider_keys_available() == 0) return null
    val key = ByteArray(32)
    val ciphertextSize = payload.size - 16
    val plaintext = ByteArray(ciphertextSize)
    try {
        for (word in 0..3) {
            val value = anivio_provider_key_word(slot, word)
            for (byte in 0..7) key[word * 8 + byte] = (value shr (byte * 8)).toByte()
        }
        val status = key.usePinned { pinnedKey ->
            iv.usePinned { pinnedIv ->
                payload.usePinned { pinnedPayload ->
                    plaintext.usePinned { pinnedPlaintext ->
                        CCCryptorGCMOneshotDecrypt(
                            kCCAlgorithmAES, pinnedKey.addressOf(0), key.size.toULong(),
                            pinnedIv.addressOf(0), iv.size.toULong(), null, 0UL,
                            pinnedPayload.addressOf(0), ciphertextSize.toULong(),
                            if (ciphertextSize == 0) null else pinnedPlaintext.addressOf(0),
                            pinnedPayload.addressOf(ciphertextSize), 16UL,
                        )
                    }
                }
            }
        }
        if (status == kCCSuccess) return plaintext
        plaintext.fill(0)
        return null
    } finally {
        key.fill(0)
    }
}

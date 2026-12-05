package com.nuvio.app.features.plugins

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal const val PROVIDER_ENVELOPE_PREFIX = "ANV1:"
private const val GCM_IV_HEX_LENGTH = 24
private const val GCM_TAG_BYTES = 16
private const val MAX_ENCODED_PAYLOAD = 16 * 1024 * 1024

internal data class PreparedProviderCode(val source: String, val authenticated: Boolean)

internal fun prepareProviderCode(code: String): PreparedProviderCode {
    if (!code.startsWith(PROVIDER_ENVELOPE_PREFIX)) return PreparedProviderCode(code, authenticated = false)
    val plaintext = decryptProviderPayload(code.removePrefix(PROVIDER_ENVELOPE_PREFIX), slot = 0, hexadecimal = false)
        ?: error("Encrypted provider bundle could not be opened. Refresh the provider or update Anivio.")
    return PreparedProviderCode(plaintext, authenticated = true)
}

internal fun unsealProviderValue(value: String): String =
    decryptProviderPayload(value, slot = 1, hexadecimal = true).orEmpty()

@OptIn(ExperimentalEncodingApi::class)
internal fun pluginBase64DecodeBytes(value: String): ByteArray = Base64.decode(value)

private fun decryptProviderPayload(value: String, slot: Int, hexadecimal: Boolean): String? = runCatching {
    val input = value.trimEnd()
    require(input.length <= MAX_ENCODED_PAYLOAD)
    require(input.indexOf(':') == GCM_IV_HEX_LENGTH)
    val iv = decodeProviderHex(input.substring(0, GCM_IV_HEX_LENGTH))
    val payload = input.substring(GCM_IV_HEX_LENGTH + 1)
    val bytes = if (hexadecimal) decodeProviderHex(payload) else pluginBase64DecodeBytes(payload)
    require(bytes.size >= GCM_TAG_BYTES)
    val plaintext = pluginDecryptProviderPayload(slot, iv, bytes) ?: return@runCatching null
    try {
        plaintext.decodeToString(throwOnInvalidSequence = true)
    } finally {
        plaintext.fill(0)
    }
}.getOrNull()

private fun decodeProviderHex(value: String): ByteArray {
    require(value.length % 2 == 0 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
    return ByteArray(value.length / 2) { index ->
        val offset = index * 2
        ((value[offset].digitToInt(16) shl 4) or value[offset + 1].digitToInt(16)).toByte()
    }
}

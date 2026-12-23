package com.nuvio.app.features.profiles

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class FingerprintSupport { Ready, NoneSaved, Unavailable }

internal data class FingerprintPrompt(val title: String, val cancel: String)

internal sealed interface FingerprintResult {
    data class Done(val value: String) : FingerprintResult

    /** The person closed the prompt. */
    data object Dismissed : FingerprintResult

    /** The key is gone for good, which is what the phone does when a new fingerprint is added. */
    data object KeyLost : FingerprintResult

    data class Failed(val message: String? = null) : FingerprintResult
}

/** Seals a text so that only a fingerprint opens it, and keeps it on this device. */
internal interface FingerprintVault {
    fun support(): FingerprintSupport
    fun load(profileIndex: Int): String?
    fun save(profileIndex: Int, payload: String)
    fun remove(profileIndex: Int)
    suspend fun seal(profileIndex: Int, value: String, prompt: FingerprintPrompt): FingerprintResult
    suspend fun open(profileIndex: Int, sealed: String, prompt: FingerprintPrompt): FingerprintResult
}

internal expect val fingerprintVault: FingerprintVault

internal sealed interface FingerprintUnlock {
    /** What the PIN check answered. This is the only outcome that can open a profile. */
    data class Checked(val result: PinVerifyResult) : FingerprintUnlock
    data object Dismissed : FingerprintUnlock
    data object PinChanged : FingerprintUnlock
    data object PhoneChanged : FingerprintUnlock
    data class Failed(val message: String?) : FingerprintUnlock
}

@Serializable
private data class SealedPin(val owner: String, val sealed: String)

/**
 * Fingerprint unlock for a profile on this device.
 *
 * A fingerprint never opens a profile by itself. It opens the sealed PIN, and that PIN goes through the
 * same check as a typed one, so a PIN that was changed, removed or locked out elsewhere is still obeyed.
 */
internal class ProfileFingerprint(
    private val vault: FingerprintVault,
    private val verifyPin: suspend (profileIndex: Int, pin: String) -> PinVerifyResult,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _changes = MutableStateFlow(0)

    /** Moves whenever a profile's fingerprint is turned on or off. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun support(): FingerprintSupport = vault.support()

    fun isOn(profile: NuvioProfile): Boolean = profile.pinEnabled && sealedPin(profile) != null

    fun canUnlock(profile: NuvioProfile): Boolean =
        isOn(profile) && vault.support() == FingerprintSupport.Ready

    /** Call only with a PIN that was just accepted for [profile]. */
    suspend fun turnOn(profile: NuvioProfile, pin: String, prompt: FingerprintPrompt): FingerprintResult {
        val owner = profile.owner() ?: return FingerprintResult.Failed()
        turnOff(profile.profileIndex)
        val result = vault.seal(profile.profileIndex, pin, prompt)
        if (result is FingerprintResult.Done) {
            vault.save(
                profile.profileIndex,
                json.encodeToString(SealedPin.serializer(), SealedPin(owner, result.value)),
            )
            _changes.value++
        } else {
            vault.remove(profile.profileIndex)
        }
        return result
    }

    fun turnOff(profileIndex: Int) {
        vault.remove(profileIndex)
        _changes.value++
    }

    suspend fun unlock(profile: NuvioProfile, prompt: FingerprintPrompt): FingerprintUnlock {
        val sealed = sealedPin(profile)?.sealed ?: return FingerprintUnlock.Failed(null)
        return when (val opened = vault.open(profile.profileIndex, sealed, prompt)) {
            is FingerprintResult.Done -> {
                val result = verifyPin(profile.profileIndex, opened.value)
                if (result.wrongPin) {
                    turnOff(profile.profileIndex)
                    FingerprintUnlock.PinChanged
                } else {
                    FingerprintUnlock.Checked(result)
                }
            }
            FingerprintResult.Dismissed -> FingerprintUnlock.Dismissed
            FingerprintResult.KeyLost -> {
                turnOff(profile.profileIndex)
                FingerprintUnlock.PhoneChanged
            }
            is FingerprintResult.Failed -> FingerprintUnlock.Failed(opened.message)
        }
    }

    /** Forgets every sealed PIN whose profile is gone, belongs to someone else or has no PIN any more. */
    fun keepOnly(profiles: List<NuvioProfile>) {
        for (profileIndex in 1..MAX_PROFILES) {
            if (vault.load(profileIndex) == null) continue
            val profile = profiles.find { it.profileIndex == profileIndex }
            if (profile == null || !isOn(profile)) turnOff(profileIndex)
        }
    }

    private fun sealedPin(profile: NuvioProfile): SealedPin? {
        val owner = profile.owner() ?: return null
        val payload = vault.load(profile.profileIndex) ?: return null
        return runCatching { json.decodeFromString(SealedPin.serializer(), payload) }
            .getOrNull()
            ?.takeIf { it.owner == owner }
    }

    /** Profile numbers are reused after a delete, so the sealed PIN is tied to the profile itself. */
    private fun NuvioProfile.owner(): String? =
        if (id.isBlank() || userId.isBlank()) null else "$userId/$id"
}

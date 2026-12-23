package com.nuvio.app.features.profiles

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.pin_incorrect
import nuvio.composeapp.generated.resources.pin_locked_try_again
import org.jetbrains.compose.resources.getString

/** Something that needs a profile's PIN first. Every one of them opens the same lock page. */
internal sealed interface ProfileLockRequest {
    val profile: NuvioProfile

    class Unlock(override val profile: NuvioProfile, val onUnlocked: () -> Unit) : ProfileLockRequest
    class SetPin(override val profile: NuvioProfile) : ProfileLockRequest
    class RemovePin(override val profile: NuvioProfile) : ProfileLockRequest
    class TurnOnFingerprint(override val profile: NuvioProfile) : ProfileLockRequest
}

@Stable
internal class ProfileLockGate {
    var request by mutableStateOf<ProfileLockRequest?>(null)
        private set

    fun open(request: ProfileLockRequest) {
        this.request = request
    }

    /** Only the page that is showing can close itself, never one that is already fading out. */
    fun close(request: ProfileLockRequest): Boolean {
        if (this.request !== request) return false
        this.request = null
        return true
    }
}

internal val LocalProfileLock = staticCompositionLocalOf<ProfileLockGate> {
    error("ProfileLockHost is missing")
}

internal suspend fun PinVerifyResult.refusal(): String = when {
    retryAfterSeconds > 0 -> getString(Res.string.pin_locked_try_again, retryAfterSeconds)
    wrongPin -> getString(Res.string.pin_incorrect)
    else -> message ?: getString(Res.string.pin_incorrect)
}

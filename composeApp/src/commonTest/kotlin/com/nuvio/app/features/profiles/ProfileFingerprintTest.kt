package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ProfileFingerprintTest {
    private val prompt = FingerprintPrompt("Open", "Use PIN")
    private val profile = NuvioProfile(id = "a", userId = "me", profileIndex = 2, name = "Stella", pinEnabled = true)
    private val vault = FakeVault()
    private var serverPin: String? = "1234"
    private var lockedFor = 0
    private val asked = mutableListOf<String>()
    private val fingerprint = ProfileFingerprint(vault) { _, pin ->
        asked += pin
        when {
            lockedFor > 0 -> PinVerifyResult(unlocked = false, retryAfterSeconds = lockedFor)
            pin == serverPin -> PinVerifyResult(unlocked = true)
            else -> PinVerifyResult(unlocked = false, wrongPin = true)
        }
    }

    private fun turnOn() = runBlocking {
        assertIs<FingerprintResult.Done>(fingerprint.turnOn(profile, "1234", prompt))
    }

    private fun unlock(of: NuvioProfile = profile) = runBlocking { fingerprint.unlock(of, prompt) }

    @Test
    fun `is off until it is turned on`() {
        assertFalse(fingerprint.canUnlock(profile))
        assertIs<FingerprintUnlock.Failed>(unlock())
        assertEquals(0, vault.prompts)
    }

    @Test
    fun `a fingerprint still goes through the PIN check`() {
        turnOn()
        val outcome = assertIs<FingerprintUnlock.Checked>(unlock())
        assertTrue(outcome.result.unlocked)
        assertEquals(listOf("1234"), asked)
    }

    @Test
    fun `cancelling or failing the fingerprint never reaches the PIN check`() {
        turnOn()
        vault.next = FingerprintResult.Dismissed
        assertIs<FingerprintUnlock.Dismissed>(unlock())
        vault.next = FingerprintResult.Failed("Too many attempts")
        assertIs<FingerprintUnlock.Failed>(unlock())
        assertTrue(asked.isEmpty())
        assertTrue(fingerprint.canUnlock(profile))
    }

    @Test
    fun `a PIN changed on another device refuses the fingerprint and turns it off`() {
        turnOn()
        serverPin = "9876"
        assertIs<FingerprintUnlock.PinChanged>(unlock())
        assertFalse(fingerprint.isOn(profile))
        assertNull(vault.load(2))
    }

    @Test
    fun `the lockout after wrong PINs holds for fingerprints too`() {
        turnOn()
        lockedFor = 40
        val outcome = assertIs<FingerprintUnlock.Checked>(unlock())
        assertFalse(outcome.result.unlocked)
        assertTrue(fingerprint.isOn(profile))
    }

    @Test
    fun `a new fingerprint on the phone turns it off`() {
        turnOn()
        vault.next = FingerprintResult.KeyLost
        assertIs<FingerprintUnlock.PhoneChanged>(unlock())
        assertTrue(asked.isEmpty())
        assertFalse(fingerprint.isOn(profile))
    }

    @Test
    fun `another profile that takes over the number cannot use it`() {
        turnOn()
        val other = profile.copy(id = "b")
        assertFalse(fingerprint.canUnlock(other))
        assertIs<FingerprintUnlock.Failed>(unlock(other))
        assertFalse(fingerprint.canUnlock(profile.copy(userId = "someone else")))
    }

    @Test
    fun `it is forgotten with the PIN or the profile and kept otherwise`() {
        turnOn()
        fingerprint.keepOnly(listOf(profile.copy(name = "Renamed", updatedAt = "later")))
        assertTrue(fingerprint.isOn(profile))
        fingerprint.keepOnly(listOf(profile.copy(pinEnabled = false)))
        assertNull(vault.load(2))
        turnOn()
        fingerprint.keepOnly(emptyList())
        assertNull(vault.load(2))
    }

    @Test
    fun `it stays off when the person cancels turning it on`() {
        vault.next = FingerprintResult.Dismissed
        runBlocking { fingerprint.turnOn(profile, "1234", prompt) }
        assertFalse(fingerprint.isOn(profile))
    }

    @Test
    fun `it is not offered once the phone has no saved fingerprint`() {
        turnOn()
        vault.support = FingerprintSupport.NoneSaved
        assertFalse(fingerprint.canUnlock(profile))
    }

    private class FakeVault : FingerprintVault {
        var support = FingerprintSupport.Ready
        var next: FingerprintResult? = null
        var prompts = 0
        private val saved = mutableMapOf<Int, String>()

        override fun support() = support
        override fun load(profileIndex: Int) = saved[profileIndex]
        override fun save(profileIndex: Int, payload: String) { saved[profileIndex] = payload }
        override fun remove(profileIndex: Int) { saved.remove(profileIndex) }
        override suspend fun seal(profileIndex: Int, value: String, prompt: FingerprintPrompt) =
            answer(FingerprintResult.Done(value.reversed()))
        override suspend fun open(profileIndex: Int, sealed: String, prompt: FingerprintPrompt) =
            answer(FingerprintResult.Done(sealed.reversed()))

        private fun answer(default: FingerprintResult): FingerprintResult {
            prompts++
            return (next ?: default).also { next = null }
        }
    }
}

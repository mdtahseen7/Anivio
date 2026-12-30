package com.nuvio.app.features.profiles

/** Not offered on a computer: the profile keeps its PIN. */
internal actual val fingerprintVault: FingerprintVault = object : FingerprintVault {
    override fun support() = FingerprintSupport.Unavailable
    override fun load(profileIndex: Int): String? = null
    override fun save(profileIndex: Int, payload: String) = Unit
    override fun remove(profileIndex: Int) = Unit
    override suspend fun seal(profileIndex: Int, value: String, prompt: FingerprintPrompt) =
        FingerprintResult.Failed()
    override suspend fun open(profileIndex: Int, sealed: String, prompt: FingerprintPrompt) =
        FingerprintResult.Failed()
}

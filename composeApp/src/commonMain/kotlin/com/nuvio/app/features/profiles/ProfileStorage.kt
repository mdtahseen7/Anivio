package com.nuvio.app.features.profiles

internal expect object ProfileStorage {
    fun loadPayload(): String?
    fun savePayload(payload: String)
    fun loadLastSync(profileIndex: Int): String?
    fun saveLastSync(profileIndex: Int, payload: String)
}

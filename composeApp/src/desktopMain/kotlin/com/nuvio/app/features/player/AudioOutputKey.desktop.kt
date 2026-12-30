package com.nuvio.app.features.player

import androidx.compose.runtime.Composable

/** Windows moves the sound to another speaker by itself, and tells the app nothing about which one is used. */
@Composable
internal actual fun rememberAudioOutputKey(enabled: Boolean): String? = null

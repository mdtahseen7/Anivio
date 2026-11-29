package com.nuvio.app.features.player

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

internal fun Context.canPlayVideo(): Boolean =
    getSystemService(PowerManager::class.java)?.isInteractive != false &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true &&
        !isInCallAudioMode()

internal fun Context.isInCallAudioMode(): Boolean =
    isCallAudioMode(getSystemService(AudioManager::class.java)?.mode)

internal fun isCallAudioMode(mode: Int?): Boolean = when (mode) {
    AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> true
    else -> false
}

internal fun shouldPauseStoppedVideo(inPictureInPicture: Boolean, finishing: Boolean): Boolean =
    !inPictureInPicture || finishing

@Composable
internal fun ObserveVideoPlaybackInterruptions(activity: Activity?, pause: () -> Unit) {
    val context = LocalContext.current
    val owner = (activity as? LifecycleOwner) ?: LocalLifecycleOwner.current
    val latestPause = rememberUpdatedState(pause)

    DisposableEffect(context, owner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (
                    shouldPauseStoppedVideo(
                        inPictureInPicture = activity?.isInPictureInPictureMode == true,
                        finishing = activity?.isFinishing == true,
                    ) || !context.canPlayVideo()
                ) latestPause.value()
                Lifecycle.Event.ON_START -> if (!context.canPlayVideo()) latestPause.value()
                else -> Unit
            }
        }
        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) latestPause.value()
            }
        }
        ContextCompat.registerReceiver(
            context,
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val removeCallObserver = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            observeCallAudioMode(context) { latestPause.value() }
        } else null
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            removeCallObserver?.invoke()
            context.unregisterReceiver(screenReceiver)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun observeCallAudioMode(context: Context, pause: () -> Unit): (() -> Unit)? {
    val audioManager = context.getSystemService(AudioManager::class.java) ?: return null
    val listener = AudioManager.OnModeChangedListener { mode -> if (isCallAudioMode(mode)) pause() }
    audioManager.addOnModeChangedListener(context.mainExecutor, listener)
    return { audioManager.removeOnModeChangedListener(listener) }
}

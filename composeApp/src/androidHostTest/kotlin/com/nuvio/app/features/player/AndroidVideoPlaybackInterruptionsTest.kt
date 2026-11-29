package com.nuvio.app.features.player

import android.media.AudioManager
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidVideoPlaybackInterruptionsTest {
    @Test
    fun phoneAndVoipAudioModesInterruptVideo() {
        assertTrue(isCallAudioMode(AudioManager.MODE_RINGTONE))
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_CALL))
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_COMMUNICATION))
        assertFalse(isCallAudioMode(AudioManager.MODE_NORMAL))
        assertFalse(isCallAudioMode(null))
    }

    @Test
    fun leavingThePlayerPausesUnlessPictureInPictureIsVisible() {
        assertTrue(shouldPauseStoppedVideo(inPictureInPicture = false, finishing = false))
        assertFalse(shouldPauseStoppedVideo(inPictureInPicture = true, finishing = false))
        assertTrue(shouldPauseStoppedVideo(inPictureInPicture = true, finishing = true))
    }
}

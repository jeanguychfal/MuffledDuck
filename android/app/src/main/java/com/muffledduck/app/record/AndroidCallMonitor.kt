package com.muffledduck.app.record

import android.content.Context
import android.media.AudioManager

/**
 * A call, phone or internet, read from the audio mode: every Android version, no permission. Ringing
 * does not count. The redirected modes (Android 13) are numbers that older versions never report.
 */
class AndroidCallMonitor(context: Context) : CallMonitor {
    private val audio: AudioManager = context.getSystemService(AudioManager::class.java)

    override fun inCall(): Boolean = when (audio.mode) {
        AudioManager.MODE_IN_CALL,
        AudioManager.MODE_IN_COMMUNICATION,
        AudioManager.MODE_CALL_REDIRECT,
        AudioManager.MODE_COMMUNICATION_REDIRECT,
        -> true
        else -> false
    }
}

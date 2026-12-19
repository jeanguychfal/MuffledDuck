package com.muffledduck.app

import android.Manifest
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.muffledduck.app.audio.NativeTunerEngine
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Oboe microphone stream: opens, delivers samples to the engine, closes. */
@RunWith(AndroidJUnit4::class)
class MicrophoneInputTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @Test
    fun microphoneDeliversSamples() {
        val engine = NativeTunerEngine()
        try {
            assertTrue("microphone did not open: ${engine.lastError}", engine.startMicrophone())
            Thread.sleep(1500)
            Log.i("MuffledDuck", "mic: ${engine.sampleRate} Hz, ${engine.receivedSamples} samples, ${engine.droppedSamples} dropped")
            assertTrue("sample rate ${engine.sampleRate}", engine.sampleRate >= 8000.0)
            // At least half a second of audio in 1.5 s (streams can take a moment to start).
            assertTrue("only ${engine.receivedSamples} samples", engine.receivedSamples > (engine.sampleRate / 2).toLong())
            assertTrue(engine.droppedSamples == 0L)
        } finally {
            engine.stop()
            engine.close()
        }
    }
}

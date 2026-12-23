package com.muffledduck.app.pc

import androidx.compose.runtime.MonotonicFrameClock
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.ui.TestApp
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PcLoopTest {
    private val app = TestApp()
    private val scope = TestScope()
    private var drains = 0

    /** A turn every 8 ms of the test's time, which it gives as the frame's time. */
    private val frames = object : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(8)
            return onFrame(scope.testScheduler.currentTime * 1_000_000)
        }
    }

    private fun start(): PcLoop {
        // Not yet in the foreground: the loop brings it there.
        app.audio.setForeground(false)
        app.audio.setNeeds(setOf(AudioNeed.InputLevel))
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        return PcLoop(app.audio, app.record, scope.backgroundScope, frames, { drains++ }, dispatcher)
            .apply { start() }
    }

    @Test
    fun startingRecoversTheTakesAndOpensTheMicrophone() {
        FakeRecorderEngine.writeWav(File(app.folder, "cut.wav.part"), 2000)
        assertFalse(app.tuner.running)
        start()
        assertTrue(app.tuner.running)
        assertEquals(listOf("cut"), app.record.recordings.value!!.map { it.name })
    }

    @Test
    fun eachTurnPollsTheRecording() {
        start()
        app.recorder.peak = 0.5f
        scope.advanceTimeBy(9)
        assertNotNull(app.record.level.value.levelDb)
    }

    @Test
    fun onceASecondTheMicrophoneIsCheckedAndTheLogCollected() {
        start()
        scope.advanceTimeBy(900)
        assertEquals(0, drains)
        app.tuner.die()
        assertTrue(app.audio.status.value.inputRunning)
        scope.advanceTimeBy(200)
        scope.runCurrent()
        assertFalse(app.audio.status.value.inputRunning)
        assertEquals(1, drains)
        scope.advanceTimeBy(9000)
        assertTrue("$drains", drains in 9..10)
    }
}

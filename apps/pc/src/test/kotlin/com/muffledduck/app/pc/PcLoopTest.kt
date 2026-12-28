package com.muffledduck.app.pc

import androidx.compose.runtime.MonotonicFrameClock
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.record.RecordNotice
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.TestApp
import com.muffledduck.app.wiring.AppControllers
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
    private var slept = 0L
    private val awake = mutableListOf<Boolean>()
    private var held = false

    /** A turn every 8 ms of the test's time, which it gives as the frame's time. */
    private val frames = object : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(8)
            while (held) {
                delay(8)
            }
            return onFrame(scope.testScheduler.currentTime * 1_000_000)
        }
    }

    private fun start(): PcLoop {
        // Not yet in the foreground: the loop brings it there.
        app.audio.setForeground(false)
        app.audio.setNeeds(setOf(AudioNeed.InputLevel))
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        return PcLoop(
            app.audio, app.controllers, scope.backgroundScope, frames, { slept }, { drains++ }, dispatcher,
            keepAwake = awake::add,
        ).apply { start() }
    }

    @Test
    fun startingRecoversTheTakesAndOpensTheMicrophone() {
        FakeRecorderEngine.writeWav(File(app.folder, "cut.wav.part"), 2000)
        assertFalse(app.tuner.running)
        start()
        assertTrue(app.tuner.running)
        assertEquals(listOf("cut"), app.record.recordings.value!!.map { it.name })
    }

    private fun startTake() {
        app.record.record()
        app.recorder.hear(3000)
        scope.advanceTimeBy(20)
        scope.runCurrent()
        assertEquals(TakePhase.Recording, app.record.state.value.phase)
    }

    @Test
    fun aSleepOfTheComputerEndsTheTakeWithTheNotice() {
        slept = 60_000 // earlier sleeps count for nothing
        start()
        startTake()
        scope.advanceTimeBy(100)
        assertEquals(TakePhase.Recording, app.record.state.value.phase)
        slept += 501
        scope.advanceTimeBy(20)
        scope.runCurrent()
        assertEquals(TakePhase.Idle, app.record.state.value.phase)
        assertTrue(app.record.state.value.notice is RecordNotice.StoppedEarly)
        assertEquals(1, app.recorder.finishes)
    }

    @Test
    fun aPauseOfTheProcessOrASmallStepDoesNotEndTheTake() {
        start()
        startTake()
        // 10 s without a turn: the time slept, which a pause and a change of the clock leave alone, stays.
        held = true
        scope.advanceTimeBy(10_000)
        held = false
        scope.advanceTimeBy(100)
        repeat(20) {
            slept += 500
            scope.advanceTimeBy(8)
        }
        scope.runCurrent()
        assertEquals(TakePhase.Recording, app.record.state.value.phase)
    }

    @Test
    fun theComputerIsKeptAwakeDuringATakeAndPlaybackOnly() {
        FakeRecorderEngine.writeWav(File(app.folder, "old.wav"), 3000)
        start()
        scope.runCurrent()
        assertEquals(listOf(false), awake)
        startTake()
        app.record.stop()
        scope.runCurrent()
        assertEquals(listOf(false, true, false), awake)
        app.record.playback.play(app.record.recordings.value!!.first { it.name == "old" })
        scope.runCurrent()
        app.record.playback.pause()
        scope.runCurrent()
        assertEquals(listOf(false, true, false, true, false), awake)
    }

    @Test
    fun theComputerIsKeptAwakeDuringAnImport() {
        start()
        scope.runCurrent()
        app.importing.onStep = { scope.runCurrent() }
        app.controllers.importer.start(FakePickedSound())
        scope.runCurrent()
        assertEquals(listOf(false, true, false), awake)
    }

    @Test
    fun theComputerIsKeptAwakeFromPlayingTheTracksUntilItIsPausedOrEnds() {
        FakeRecorderEngine.writeWav(File(app.folder, "old.wav"), 3000)
        start()
        val tracks = app.controllers.tracks
        tracks.open(app.record.recordings.value!!.first { it.name == "old" })
        scope.runCurrent()
        // A sound at another level is written before it is heard; one as recorded is heard from its own file.
        tracks.setLevel(tracks.state.value.currentId!!, -3)
        assertEquals(listOf(false), awake)
        // While the sound is written, before anything is heard.
        var whileWritten = emptyList<Boolean>()
        app.tracking.onStep = {
            scope.runCurrent()
            whileWritten = awake.toList()
        }
        tracks.play()
        scope.runCurrent()
        assertEquals(listOf(false, true), whileWritten)
        assertTrue(app.player.playing)
        assertEquals("on all along", listOf(false, true), awake)
        tracks.pause()
        scope.runCurrent()
        assertEquals(listOf(false, true, false), awake)
        tracks.play()
        scope.runCurrent()
        app.player.callbacks.last().invoke(false)
        scope.runCurrent()
        assertFalse(tracks.state.value.playing)
        assertEquals(listOf(false, true, false, true, false), awake)
    }

    @Test
    fun theComputerIsKeptAwakeDuringASave() {
        val disk = StandardTestDispatcher(scope.testScheduler)
        val controllers = AppControllers(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(), scope.backgroundScope,
            engineDispatcher = disk, postToMain = { it() }, previewFile = app.preview, trackEngine = app.tracking,
            projectsFolder = app.projects, safetyFile = app.safety,
        )
        val record = controllers.record
        FakeRecorderEngine.writeWav(File(app.folder, "old.wav"), 3000)
        PcLoop(app.audio, controllers, scope.backgroundScope, frames, { slept }, {}, disk, keepAwake = awake::add).start()
        scope.runCurrent()
        controllers.tracks.open(record.recordings.value!!.single())
        scope.runCurrent()
        controllers.tracks.save()
        scope.runCurrent()
        controllers.tracks.saveNamed("Jam")
        assertTrue(controllers.tracks.state.value.saving)
        scope.runCurrent()
        assertEquals("on during the save, off after it", listOf(false, true, false), awake)
        assertEquals("Jam", controllers.tracks.state.value.savedAs)
    }

    @Test
    fun theComputerIsKeptAwakeWhileTheNotesAreSearched() {
        FakeRecorderEngine.writeWav(File(app.folder, "old.wav"), 10_000)
        start()
        val tracks = app.controllers.tracks
        tracks.open(app.record.recordings.value!!.first { it.name == "old" })
        scope.runCurrent()
        var whileSearched = emptyList<Boolean>()
        app.pitch.onStep = {
            scope.runCurrent()
            whileSearched = awake.toList()
        }
        tracks.openAutotune(440f)
        scope.runCurrent()
        assertEquals(listOf(false, true), whileSearched)
        assertEquals("off once the notes are found", listOf(false, true, false), awake)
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

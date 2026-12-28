package com.muffledduck.app.record

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.audio.InputHold
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {
    private val tuner = FakeTunerEngine()
    private val fake = FakeFilePlayer()

    /** The fake, noting whether the microphone was still open when a file was opened. */
    private val player = object : FilePlayer by fake {
        var micOpenAtOpen: Boolean? = null

        override var positionMs: Long
            get() = fake.positionMs
            set(value) {
                fake.positionMs = value
            }

        override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean {
            micOpenAtOpen = tuner.running
            return fake.open(file, onStopped)
        }
    }
    private val scope = TestScope(StandardTestDispatcher())
    private val audio = AudioController(tuner, FakeToneEngine(), scope, autoPoll = false)
    private val playback = controller(Dispatchers.Unconfined) { it() }

    private val first = Recording("first", File("first.wav"), sizeBytes = 100, durationMs = 3000)
    private val second = Recording("second", File("second.wav"), sizeBytes = 100, durationMs = 3000)

    /** Work waiting for the main thread, when [queued] is used. */
    private val main = ArrayDeque<() -> Unit>()
    private val engine = StandardTestDispatcher(scope.testScheduler)

    /** A controller whose files open only when the test runs the engine thread and then the main thread. */
    private fun queued(): PlaybackController = controller(engine) { main.add(it) }

    private fun controller(dispatcher: CoroutineDispatcher, postToMain: (() -> Unit) -> Unit): PlaybackController {
        audio.setForeground(true)
        audio.setMicPermission(true)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        return PlaybackController(player, audio, scope, dispatcher, postToMain)
    }

    private fun runMain() {
        while (main.isNotEmpty()) {
            main.removeFirst().invoke()
        }
    }

    @Test
    fun playClosesTheMicBeforeTheFileIsOpened() {
        assertTrue(tuner.running)
        playback.play(first)
        assertEquals(false, player.micOpenAtOpen)
        assertEquals(first.file, fake.file)
        assertTrue(fake.playing)
        assertFalse(tuner.running)
        assertEquals(PlaybackState(first, playing = true, durationMs = 3000), playback.state.value)
    }

    @Test
    fun thePositionFollowsThePlayerTenTimesASecond() {
        playback.play(first)
        fake.positionMs = 700
        scope.advanceTimeBy(99)
        assertEquals(0, playback.state.value.positionMs)
        scope.advanceTimeBy(2)
        assertEquals(700, playback.state.value.positionMs)
        fake.positionMs = 800
        scope.advanceTimeBy(100)
        assertEquals(800, playback.state.value.positionMs)
    }

    /** The editor's cursor asks for more than the list's slider, also when it resumes the file that is open. */
    @Test
    fun eachPlayChoosesHowOftenThePositionIsUpdated() {
        playback.play(first)
        playback.pause()
        playback.play(first, positionPeriodMs = 33)
        fake.positionMs = 700
        scope.advanceTimeBy(34)
        assertEquals(700, playback.state.value.positionMs)

        playback.pause()
        playback.play(first)
        fake.positionMs = 800
        scope.advanceTimeBy(99)
        assertEquals(700, playback.state.value.positionMs)
        scope.advanceTimeBy(2)
        assertEquals(800, playback.state.value.positionMs)
    }

    @Test
    fun thePositionOfThisInstantIsAskedOfThePlayer() {
        playback.play(first)
        fake.positionMs = 700
        assertEquals("not the last update", 700, playback.positionNowMs())
        assertEquals(0, playback.state.value.positionMs)
        playback.pause()
        fake.positionMs = 9
        assertEquals(700, playback.positionNowMs())
    }

    @Test
    fun itIsOpeningUntilTheFileIsOpen() {
        val queued = queued()
        queued.play(first)
        assertTrue(queued.isOpening)
        scope.runCurrent()
        runMain()
        assertFalse(queued.isOpening)
    }

    @Test
    fun pauseReopensTheMicAndPlayGoesOnFromThere() {
        playback.play(first)
        fake.positionMs = 1200
        playback.pause()
        assertFalse(fake.playing)
        assertTrue(tuner.running)
        assertEquals(PlaybackState(first, positionMs = 1200, durationMs = 3000), playback.state.value)
        fake.positionMs = 9
        scope.advanceTimeBy(500)
        assertEquals("no updates while paused", 1200, playback.state.value.positionMs)
        fake.positionMs = 1200
        playback.play(first)
        assertEquals(1, fake.opens)
        assertTrue(fake.playing)
        assertFalse(tuner.running)
        assertEquals(1200, playback.state.value.positionMs)
    }

    @Test
    fun playingWhatAlreadyPlaysChangesNothing() {
        playback.play(first)
        playback.play(first)
        assertEquals(1, fake.opens)
        assertEquals(0, fake.closes)
    }

    @Test
    fun theSliderMovesWithinTheRecording() {
        playback.play(first)
        playback.seekTo(2000)
        assertEquals(2000, fake.positionMs)
        assertEquals(2000, playback.state.value.positionMs)
        playback.seekTo(10_000)
        assertEquals(3000, playback.state.value.positionMs)
        playback.seekTo(-1)
        assertEquals(0, playback.state.value.positionMs)
    }

    @Test
    fun atTheEndItIsPausedAtTheStart() {
        playback.play(first)
        fake.positionMs = 2900
        scope.advanceTimeBy(101)
        fake.finish()
        assertEquals(PlaybackState(first, durationMs = 3000), playback.state.value)
        assertTrue(tuner.running)
        playback.play(first)
        assertTrue(fake.playing)
    }

    @Test
    fun whenThePlayerPausesByItselfNothingResumes() {
        // Focus lost (a call, another app) or headphones unplugged.
        playback.play(first)
        fake.positionMs = 500
        fake.stopByItself()
        assertEquals(PlaybackState(first, positionMs = 500, durationMs = 3000), playback.state.value)
        assertTrue(tuner.running)
        fake.positionMs = 900
        scope.advanceTimeBy(1000)
        assertFalse(fake.playing)
        assertEquals("no updates any more", 500, playback.state.value.positionMs)
    }

    @Test
    fun aSecondRecordingStopsTheFirst() {
        playback.play(first)
        fake.positionMs = 1000
        playback.play(second)
        assertEquals(second.file, fake.file)
        assertEquals(1, fake.closes)
        assertTrue(fake.playing)
        assertFalse(tuner.running)
        assertEquals("the microphone was not reopened in between", 1, tuner.startCount)
        assertEquals(PlaybackState(second, playing = true, durationMs = 3000), playback.state.value)
    }

    @Test
    fun aFileThatCannotBeOpenedFailsAndTheMicReopens() {
        fake.canOpen = false
        playback.play(first)
        assertEquals(PlaybackState(first, durationMs = 3000, failed = true), playback.state.value)
        assertTrue(tuner.running)
        fake.canOpen = true
        playback.play(first)
        assertTrue(fake.playing)
        assertFalse(playback.state.value.failed)
    }

    @Test
    fun refusedAudioFocusFails() {
        fake.focusGranted = false
        playback.play(first)
        assertTrue(playback.state.value.failed)
        assertFalse(playback.state.value.playing)
        assertNull(fake.file)
        assertTrue(tuner.running)
    }

    @Test
    fun refusedAudioFocusOnResumeFails() {
        playback.play(first)
        playback.pause()
        fake.focusGranted = false
        playback.play(first)
        assertTrue(playback.state.value.failed)
        assertTrue(tuner.running)
    }

    @Test
    fun anErrorWhilePlayingFails() {
        playback.play(first)
        fake.stopByItself(failed = true)
        assertEquals(PlaybackState(first, durationMs = 3000, failed = true), playback.state.value)
        assertTrue(tuner.running)
        assertNull(fake.file)
        playback.seekTo(100)
        assertEquals(0, playback.state.value.positionMs)
    }

    @Test
    fun closeForgetsTheRecordingAndSaysWhetherOneWasOpen() {
        assertFalse(playback.close())
        playback.play(first)
        assertTrue(playback.close())
        assertEquals(PlaybackState(), playback.state.value)
        assertNull(fake.file)
        assertTrue(tuner.running)
        assertFalse(playback.close())
    }

    @Test
    fun aRecordingThatFailedDoesNotCountAsOpen() {
        fake.canOpen = false
        playback.play(first)
        assertFalse(playback.close())
        assertEquals(PlaybackState(), playback.state.value)
    }

    @Test
    fun pauseAndCloseDuringATakeLeaveItsHoldAlone() {
        playback.play(first)
        playback.close()
        audio.setInputHold(InputHold.KeepOpen)
        audio.setNeeds(emptySet())
        playback.pause()
        playback.close()
        assertTrue(tuner.running)
    }

    @Test
    fun closedWhileOpeningTheFileIsClosedWhenOpenReturns() {
        val playback = queued()
        playback.play(first)
        assertTrue(playback.close())
        scope.runCurrent()
        assertEquals("open() was not cancelled", first.file, fake.file)
        runMain()
        scope.runCurrent()
        assertNull(fake.file)
        assertFalse(fake.playing)
        assertEquals(PlaybackState(), playback.state.value)
        assertTrue(tuner.running)
    }

    @Test
    fun anotherRecordingChosenWhileOpeningIsTheOnlyOneThatPlays() {
        val playback = queued()
        playback.play(first)
        playback.play(second)
        // Both files are opened before the main thread hears of the first.
        scope.runCurrent()
        runMain()
        scope.runCurrent()
        assertEquals(second.file, fake.file)
        assertTrue(fake.playing)
        assertEquals(PlaybackState(second, playing = true, durationMs = 3000), playback.state.value)
        assertFalse(tuner.running)
    }

    @Test
    fun anotherRecordingChosenThenClosedWhileOpeningLeavesNothing() {
        val playback = queued()
        playback.play(first)
        playback.play(second)
        playback.close()
        scope.runCurrent()
        runMain()
        assertNull(fake.file)
        assertEquals(PlaybackState(), playback.state.value)
    }

    @Test
    fun pausedWhileOpeningItDoesNotStartByItself() {
        val playback = queued()
        playback.play(first)
        playback.pause()
        scope.runCurrent()
        runMain()
        assertFalse(fake.playing)
        assertEquals(PlaybackState(first, durationMs = 3000), playback.state.value)
        playback.play(first)
        assertTrue(fake.playing)
        assertEquals(1, fake.opens)
    }

    @Test
    fun movedThenPausedWhileOpeningItKeepsThatPosition() {
        val playback = queued()
        playback.play(first)
        playback.seekTo(1500)
        assertEquals("the player has no file to move in yet", 0, fake.seeks)
        playback.pause()
        assertEquals(PlaybackState(first, positionMs = 1500, durationMs = 3000), playback.state.value)
        scope.runCurrent()
        runMain()
        assertFalse(fake.playing)
        assertEquals(1500, fake.positionMs)
        assertEquals(1500, playback.state.value.positionMs)
    }

    @Test
    fun whatThePlayerReportsAfterACloseIsIgnored() {
        playback.play(first)
        playback.close()
        fake.callbacks[0](true)
        assertEquals(PlaybackState(), playback.state.value)
        playback.play(second)
        fake.callbacks[0](false)
        fake.callbacks[0](true)
        assertEquals(PlaybackState(second, playing = true, durationMs = 3000), playback.state.value)
        assertTrue(fake.playing)
        assertFalse(tuner.running)
    }

    @Test
    fun resumedAndMovedWhileOpeningItStartsThere() {
        val playback = queued()
        playback.play(first)
        playback.pause()
        playback.play(first)
        playback.seekTo(1500)
        assertFalse("nothing to play yet", fake.playing)
        scope.runCurrent()
        runMain()
        assertTrue(fake.playing)
        assertEquals(1, fake.opens)
        assertEquals(1500, fake.positionMs)
        assertEquals(PlaybackState(first, playing = true, positionMs = 1500, durationMs = 3000), playback.state.value)
    }
}

package com.muffledduck.app.audio

import com.muffledduck.app.Note
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.settings.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioControllerTest {
    private val tuner = FakeTunerEngine()
    private val tone = FakeToneEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val controller = AudioController(tuner, tone, scope, autoPoll = false)
    private val tunerNeeds = setOf(AudioNeed.TunerReadings)
    private val spectrumNeeds = setOf(AudioNeed.TunerReadings, AudioNeed.Spectrum)
    private val levelNeeds = setOf(AudioNeed.InputLevel)

    private fun readyForMic() {
        controller.setForeground(true)
        controller.setMicPermission(true)
    }

    @Test
    fun micRunsOnlyInForegroundWithPermissionAndAToolThatNeedsIt() {
        controller.setNeeds(tunerNeeds)
        assertFalse("not in foreground yet", tuner.running)
        controller.setForeground(true)
        assertFalse("no permission yet", tuner.running)
        assertTrue(controller.status.value.needsPermission)
        controller.setMicPermission(true)
        assertTrue(tuner.running)
        assertFalse(controller.status.value.needsPermission)
    }

    @Test
    fun goingToTheBackgroundStopsTheMicAndComingBackRestartsIt() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        assertEquals(1, tuner.startCount)
        controller.setForeground(false)
        assertFalse(tuner.running)
        controller.setForeground(true)
        assertTrue(tuner.running)
        assertEquals(2, tuner.startCount)
    }

    @Test
    fun switchingBetweenTunerAndSpectrumKeepsTheSameStream() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        controller.setNeeds(spectrumNeeds)
        controller.setNeeds(tunerNeeds)
        assertEquals(1, tuner.startCount)
        assertEquals(0, tuner.stops)
    }

    @Test
    fun rotationReportsTheSameNeedsAndChangesNothing() {
        // A rotation recreates the Activity, whose shell reports the visible tool's needs again.
        readyForMic()
        controller.setNeeds(spectrumNeeds)
        controller.setNeeds(spectrumNeeds)
        assertEquals(1, tuner.startCount)
        assertTrue(tuner.running)
    }

    @Test
    fun spectrumIsComputedOnlyWhileAToolShowsIt() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        assertFalse(tuner.spectrumOn)
        controller.setNeeds(spectrumNeeds)
        assertTrue(tuner.spectrumOn)
        controller.setNeeds(tunerNeeds)
        assertFalse(tuner.spectrumOn)
    }

    @Test
    fun aToolWithoutAudioNeedsStopsTheMic() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        controller.setNeeds(emptySet())
        assertFalse(tuner.running)
    }

    @Test
    fun theLevelMeterKeepsTheMicOpenAndAsksForThePermission() {
        controller.setForeground(true)
        controller.setNeeds(levelNeeds)
        assertFalse(tuner.running)
        assertTrue(controller.status.value.needsPermission)
        controller.setMicPermission(true)
        assertTrue(tuner.running)
        assertFalse(controller.status.value.needsPermission)
    }

    @Test
    fun oneStreamThroughRecordAllTabsAndBack() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.KeepOpen)
        // Tuner, Spectrum, Piano, Settings, and back to Record.
        controller.setNeeds(tunerNeeds)
        controller.setNeeds(spectrumNeeds)
        controller.setNeeds(setOf(AudioNeed.ToneOutput))
        assertTrue("a take goes on over the piano", tuner.running)
        controller.setNeeds(emptySet())
        assertTrue("and over Settings", tuner.running)
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.None)
        assertTrue(tuner.running)
        assertEquals(1, tuner.startCount)
        assertEquals(1, controller.status.value.startCount)
        assertEquals(0, tuner.stops)
    }

    @Test
    fun theEndOfATakeClosesTheMicIfTheToolDoesNotNeedIt() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.KeepOpen)
        controller.setNeeds(emptySet())
        controller.setInputHold(InputHold.None)
        assertFalse(tuner.running)
    }

    @Test
    fun theInputCannotBeChangedDuringATake() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.KeepOpen)
        controller.setInput(InputSource.TestTone(220f))
        assertEquals(InputSource.Microphone, controller.inputSource.value)
        assertNull(tuner.usingTestTone)
        assertEquals(1, tuner.startCount)
        controller.setInputHold(InputHold.None)
        controller.setInput(InputSource.TestTone(220f))
        assertEquals(220f, tuner.usingTestTone)
    }

    @Test
    fun theBackgroundClosesTheMicEvenDuringATake() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.KeepOpen)
        controller.setForeground(false)
        assertFalse(tuner.running)
        controller.setInputHold(InputHold.KeepOpen)
        assertFalse(tuner.running)
    }

    @Test
    fun aClosedHoldClosesTheMicUntilItIsReleased() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        controller.setInputHold(InputHold.Closed)
        assertFalse(tuner.running)
        assertFalse(controller.status.value.inputRunning)
        controller.setNeeds(tunerNeeds)
        assertFalse("still playing on another tab", tuner.running)
        controller.setInputHold(InputHold.None)
        assertTrue(tuner.running)
        assertEquals(2, tuner.startCount)
    }

    @Test
    fun withoutATakeADeadStreamStaysClosed() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        tuner.die()
        controller.setInputHold(InputHold.None)
        assertFalse(tuner.running)
        assertEquals(1, tuner.startCount)
    }

    @Test
    fun aTakeReopensADeadStream() {
        readyForMic()
        controller.setNeeds(levelNeeds)
        tuner.die()
        controller.setInputHold(InputHold.KeepOpen)
        assertTrue(tuner.running)
        assertEquals(2, tuner.startCount)
    }

    @Test
    fun aTakeReopensADeadTestToneWithoutRetuningIt() {
        controller.setForeground(true)
        controller.setInput(InputSource.TestTone(220f))
        controller.setNeeds(levelNeeds)
        tuner.die()
        controller.setInputHold(InputHold.KeepOpen)
        assertTrue(tuner.running)
        assertEquals(2, tuner.startCount)
    }

    @Test
    fun aTakeTriesAgainAMicThatCouldNotBeOpened() {
        tuner.micAvailable = false
        readyForMic()
        controller.setNeeds(levelNeeds)
        assertEquals("could not open the microphone", controller.status.value.error)
        controller.setInputHold(InputHold.KeepOpen)
        assertFalse(tuner.running)
        assertEquals("could not open the microphone", controller.status.value.error)
        controller.setInputHold(InputHold.None)
        tuner.micAvailable = true
        controller.setInputHold(InputHold.KeepOpen)
        assertTrue(tuner.running)
        assertEquals("", controller.status.value.error)
    }

    @Test
    fun testToneNeedsNoPermission() {
        controller.setForeground(true)
        controller.setInput(InputSource.TestTone(220f))
        controller.setNeeds(tunerNeeds)
        assertTrue(tuner.running)
        assertEquals(220f, tuner.usingTestTone)
        assertFalse(controller.status.value.needsPermission)
        // Retuning does not restart the input.
        controller.setInput(InputSource.TestTone(330f))
        assertEquals(330f, tuner.usingTestTone)
        assertEquals(1, tuner.startCount)
        // Back to the microphone (no permission): the tone stops, the banner appears.
        controller.setInput(InputSource.Microphone)
        assertFalse(tuner.running)
        assertTrue(controller.status.value.needsPermission)
    }

    @Test
    fun settingsReachTheEngine() {
        controller.applySettings(Settings(instrument = Instrument.TenorSax, a4Hz = 442f, smoothingFrames = 15, readingsPerSecond = 100))
        assertEquals(Instrument.TenorSax, tuner.currentInstrument)
        assertEquals(442f, tuner.currentA4)
        assertEquals(15, tuner.currentSmoothing)
        assertEquals(100, tuner.currentReadingsPerSecond)
        assertEquals("the pitch strip still spans 6 s", 600, controller.pitchHistory.value.size)
    }

    @Test
    fun readingsFlowToTheStateAndHistory() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        tuner.nextReading = TunerReading(hasPitch = true, midi = 69, cents = 3f, frequencyHz = 440.8f)
        controller.pollOnce()
        assertEquals(69, controller.reading.value.midi)
        assertEquals(3f, controller.pitchHistory.value.last())
        tuner.nextReading = TunerReading(hasPitch = false)
        controller.pollOnce()
        assertTrue(controller.pitchHistory.value.last().isNaN())
    }

    @Test
    fun spectrumFramesOnlyReadWhileNeeded() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        tuner.nextSpectrum = FakeTunerEngine.harmonicSpectrum(220f)
        controller.pollOnce()
        assertNull(controller.spectrum.value)
        controller.setNeeds(spectrumNeeds)
        tuner.nextSpectrum = FakeTunerEngine.harmonicSpectrum(220f)
        controller.pollOnce()
        assertNotNull(controller.spectrum.value)
    }

    @Test
    fun autoPollingReadsOncePerFrame() {
        val polling = AudioController(
            tuner, tone, scope, autoPoll = true, pollClock = IntervalFrameClock(16),
            pollDispatcher = StandardTestDispatcher(scope.testScheduler),
        )
        polling.setForeground(true)
        polling.setMicPermission(true)
        polling.setNeeds(tunerNeeds)
        tuner.nextReading = TunerReading(hasPitch = true, midi = 64)
        scope.advanceTimeBy(17)
        assertEquals(64, polling.reading.value.midi)
        tuner.nextReading = TunerReading(hasPitch = true, midi = 65)
        scope.advanceTimeBy(17)
        assertEquals(65, polling.reading.value.midi)
        polling.setForeground(false)  // stops polling and clears the reading
        assertFalse(polling.reading.value.hasPitch)
    }

    @Test
    fun micFailureIsReported() {
        val noMic = FakeTunerEngine(micAvailable = false)
        val failing = AudioController(noMic, tone, scope, autoPoll = false)
        failing.setForeground(true)
        failing.setMicPermission(true)
        failing.setNeeds(tunerNeeds)
        assertFalse(noMic.running)
        assertEquals("could not open the microphone", failing.status.value.error)
    }

    @Test
    fun pianoToolOpensTheToneOutputAndPlaysNotes() {
        controller.setForeground(true)
        controller.setNeeds(setOf(AudioNeed.ToneOutput))
        assertTrue(tone.started)
        assertFalse("the piano does not need the mic", tuner.running)
        controller.playNote(Note.A)
        assertEquals(440f, tone.sounding!!, 0.01f)
        controller.playNote(null)
        assertNull(tone.sounding)
        controller.setNeeds(tunerNeeds)
        assertFalse(tone.started)
    }

    @Test
    fun checkInputShowsAMicThatWasLost() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        tuner.nextReading = TunerReading(hasPitch = true, midi = 69)
        controller.pollOnce()
        tuner.die()
        assertTrue("nothing has looked yet", controller.status.value.inputRunning)
        controller.checkInput()
        scope.runCurrent()
        assertFalse(controller.status.value.inputRunning)
        assertEquals("the input stopped", controller.status.value.error)
        assertFalse(controller.reading.value.hasPitch)
        assertEquals("it does not reopen by itself", 1, tuner.startCount)
    }

    @Test
    fun checkInputShowsAMicThatCameBackByItself() {
        readyForMic()
        controller.setNeeds(tunerNeeds)
        tuner.die()
        controller.checkInput()
        scope.runCurrent()
        tuner.running = true
        controller.checkInput()
        scope.runCurrent()
        assertTrue(controller.status.value.inputRunning)
        assertEquals("", controller.status.value.error)
    }

    @Test
    fun checkInputChangesNothingWhileTheEngineAgreesOrNothingNeedsIt() {
        val lines = mutableListOf<String>()
        val logged = AudioController(tuner, tone, scope, autoPoll = false, log = { lines.add(it) })
        logged.setForeground(true)
        logged.setMicPermission(true)
        logged.setNeeds(tunerNeeds)
        scope.runCurrent()
        val before = lines.size
        logged.checkInput()
        scope.runCurrent()
        assertEquals(before, lines.size)
        logged.setNeeds(emptySet())
        scope.runCurrent()
        val stopped = lines.size
        logged.checkInput()
        scope.runCurrent()
        assertEquals(stopped, lines.size)
        assertEquals("", logged.status.value.error)
    }

    @Test
    fun checkInputShowsAMicLostAndReturnedWhileOnlyATakeHoldsIt() {
        readyForMic()
        controller.setNeeds(emptySet())
        controller.setInputHold(InputHold.KeepOpen)
        scope.runCurrent()
        assertTrue(controller.status.value.inputRunning)
        tuner.die()
        controller.checkInput()
        scope.runCurrent()
        assertFalse(controller.status.value.inputRunning)
        assertEquals("the input stopped", controller.status.value.error)
        tuner.running = true
        controller.checkInput()
        scope.runCurrent()
        assertTrue(controller.status.value.inputRunning)
        assertEquals("", controller.status.value.error)
    }

    @Test
    fun aCheckQueuedWhenTheInputIsClosedSaysNothing() {
        val lines = mutableListOf<String>()
        val queued = AudioController(
            tuner, tone, scope, autoPoll = false, log = { lines.add(it) },
            engineDispatcher = StandardTestDispatcher(scope.testScheduler),
        )
        queued.setForeground(true)
        queued.setMicPermission(true)
        queued.setNeeds(tunerNeeds)
        scope.runCurrent()
        // Neither the check nor the closing has run yet.
        queued.checkInput()
        queued.setNeeds(emptySet())
        tuner.die()
        scope.runCurrent()
        assertTrue(lines.toString(), lines.none { "input lost" in it })
        assertFalse(queued.status.value.inputRunning)
        assertEquals("", queued.status.value.error)
    }

    @Test
    fun retryInputReopensAMicThatCouldNotBeOpened() {
        tuner.micAvailable = false
        readyForMic()
        controller.setNeeds(tunerNeeds)
        controller.retryInput()
        scope.runCurrent()
        assertFalse(tuner.running)
        assertEquals("could not open the microphone", controller.status.value.error)
        tuner.micAvailable = true
        controller.retryInput()
        scope.runCurrent()
        assertTrue(tuner.running)
        assertTrue(controller.status.value.inputRunning)
        assertEquals("", controller.status.value.error)
    }

    @Test
    fun retryInputLeavesARunningOrUnwantedInputAlone() {
        readyForMic()
        controller.retryInput()
        scope.runCurrent()
        assertFalse("no tool needs it", tuner.running)
        controller.setNeeds(tunerNeeds)
        controller.retryInput()
        scope.runCurrent()
        assertEquals(1, tuner.startCount)
        assertEquals(0, tuner.stops)
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"

/** The tempo in BPM (design 010), with fakes. The guitar has 100 BPM and the sax 96, unless a test says otherwise. */
@OptIn(ExperimentalCoroutinesApi::class)
class TempoBpmTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        startApp(beatEngine = beats)
        run()
        beats.lines[recording(GUITAR).file] = beatLines(100f)
        beats.lines[recording(SAX).file] = beatLines(96f)
    }

    /** Opens the [names] as tracks, the last one current, and the Tempo tool. */
    private fun openTempo(vararg names: String) {
        tracks.open(recording(names.first()))
        run()
        if (names.size > 1) {
            tracks.openPicker()
            names.drop(1).forEach { tracks.toggle(recording(it)) }
            tracks.addPicked()
            run()
        }
        tracks.openTempo()
        run()
    }

    private val bpm: Float get() = checkNotNull(state.tempoBpm)

    private fun step(faster: Boolean, goesOn: Boolean = false) {
        tracks.stepTempo(faster, goesOn)
        run()
    }

    private fun set(tempo: Int) {
        tracks.setTempo(tempo)
        run()
    }

    @Test
    fun aFoundBeatHasItsBpmAsSoonAsItsLinesAreThere() {
        openTempo(GUITAR)
        assertEquals(100f, bpm, 0.01f)
        assertEquals("the second line has it too, without a Match", BeatsPerMinute(100f), state.beatsPerMinute)
        assertFalse(state.undoable)
    }

    @Test
    fun aBpmSetsTheTempoThatHasItAndKeepsTheStart() {
        openTempo(GUITAR)
        tracks.moveTo(current.id, 100_000)
        assertEquals(9_000, state.tempoAt(9_000))
        set(checkNotNull(state.tempoAt(9_000)))
        assertEquals(90f, bpm, 0.1f)
        assertEquals(100_000, current.start)
        assertEquals(setOf(current.id), state.byHand)
    }

    @Test
    fun theLimitsAre70And150PercentOfTheRecordingSaidInWholeBpm() {
        openTempo(GUITAR)
        assertEquals(70..150, state.bpmLimits)
        assertEquals(7_000, state.tempoAt(7_000))
        assertEquals(15_000, state.tempoAt(15_000))
        assertNull(state.tempoAt(6_999))
        assertNull(state.tempoAt(15_001))
        beats.lines[recording(SAX).file] = beatLines(96.77f)
        tracks.closeTool()
        tracks.remove(current.id)
        openTempo(SAX)
        // 67.74 to 145.16.
        assertEquals(68..145, state.bpmLimits)
        assertNull(state.tempoAt(6_700))
        assertNull(state.tempoAt(14_600))
    }

    @Test
    fun minusAndPlusGoToTheNextWholeNumberAndStopAtTheLimits() {
        beats.lines[recording(GUITAR).file] = beatLines(96.77f)
        openTempo(GUITAR)
        for ((faster, expected) in listOf(true to 97f, true to 98f, false to 97f, false to 96f)) {
            step(faster)
            assertEquals(expected, bpm, 0.02f)
        }
        set(15_000)
        step(true)
        assertEquals(15_000, current.tempo)
        step(false)
        assertEquals(145f, bpm, 0.02f)
        set(7_000)
        step(false)
        assertEquals(7_000, current.tempo)
    }

    @Test
    fun oneUseOfMinusOrPlusIsOneStepOfUndoHeldOrNot() {
        openTempo(GUITAR)
        step(true)
        step(true)
        step(true, goesOn = true)
        step(true, goesOn = true)
        assertEquals(10_400, current.tempo)
        tracks.undo()
        run()
        assertEquals(10_100, current.tempo)
        tracks.undo()
        run()
        assertEquals(10_000, current.tempo)
    }

    @Test
    fun theNextWholeNumberIsThatOfWhatIsShown() {
        assertEquals(105, Tempos.next(103.998f, true))
        assertEquals(103, Tempos.next(103.998f, false))
        assertEquals(104, Tempos.next(103.5f, true))
        assertEquals(103, Tempos.next(103.5f, false))
    }

    // Counted as near as possible to the reference, the count taken at the tempo of the recording.
    @Test
    fun aStepNeverHalvesTheNumber() {
        openTempo(GUITAR, SAX)
        set(14_700)
        assertEquals(141.12f, bpm, 0.01f)
        step(true)
        assertEquals(142f, bpm, 0.02f)
    }

    @Test
    fun withoutAFoundBeatOrMarksNothingIsSteppedOrSet() {
        beats.noBeat.add(recording(SAX).file)
        openTempo(SAX)
        assertNull(state.tempoBpm)
        assertNull(state.bpmLimits)
        assertNull(state.tempoAt(10_000))
        step(true)
        assertEquals(10_000, current.tempo)
    }

    @Test
    fun aBpmFromTwoMarksAloneIsTypedAndStepped() {
        beats.noBeat.add(recording(SAX).file)
        openTempo(SAX)
        for (second in listOf(1, 3)) {
            tracks.tap(second * TICKS_PER_SECOND.toLong() / 2)
            tracks.markBeat(0)
            run()
        }
        val marked = bpm
        set(checkNotNull(state.tempoAt((marked * 90).toInt())))
        assertEquals(marked * 0.9f, bpm, 0.1f)
        val typed = bpm
        step(true)
        assertEquals(Tempos.next(typed, true).toFloat(), bpm, 0.02f)
    }

    @Test
    fun aTrackThatCouldNotBePlacedKeepsItsBpm() {
        beats.answer = { _, _, _ -> null }
        openTempo(GUITAR, SAX)
        tracks.match()
        run()
        assertNull("the second line says what to mark", state.beatsPerMinute)
        assertEquals(96f, bpm, 0.01f)
    }
}

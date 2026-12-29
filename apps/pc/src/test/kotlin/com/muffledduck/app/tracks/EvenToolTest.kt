package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/**
 * **Even out** and **As played** in the window (ADR 0022). The beats of marks and **Match** are those of the real
 * library; no sound has a found beat. Every recording is 10 s.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvenToolTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val files = FakeBeatEngine()
    private val library = NativeBeatEngine()

    private val beats = object : BeatEngine by files {
        override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>) =
            library.beats(FloatArray(0), sampleRate, pieces)

        override fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean) =
            library.match(reference, track, trackFromMarks)

        override fun marked(
            marks: DoubleArray,
            found: FoundBeats?,
            likely: Double,
            soundSeconds: Double,
            sampleRate: Int,
            pieces: List<Piece>,
        ) = library.marked(marks, found, likely, soundSeconds, sampleRate, pieces)
    }

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        startApp(withProjects = true, beatEngine = beats)
        run()
    }

    private fun openSax(): Int {
        val id = openSound(recording(SAX))
        openTempo()
        return id
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    /** Marks at these seconds of the time line. */
    private fun mark(vararg seconds: Double) {
        for (second in seconds) {
            tracks.tap((second * SECOND).roundToLong())
            tracks.markBeat(0)
            run()
        }
    }

    private fun even() {
        tracks.evenBeats()
        run()
    }

    private fun asPlayed() {
        tracks.playAsPlayed()
        run()
    }

    private fun program(): Program = checkNotNull(programOf(state.tracks, current, only = true, selection = null))

    /** The times at which the marks of [track] are heard. */
    private fun heard(track: Track): List<Long> = track.heardMarks().map { it.ticks }

    private fun lines(id: Int): List<Long> {
        val track = track(id)
        val frames = checkNotNull(state.linesOf(id)).frames
        return frames.map { track.ticksAt(it) }
    }

    /** The largest distance, in seconds, of a mark of the track [id] from the line nearest to it. */
    private fun apart(id: Int, of: Int = id): Double {
        val lines = lines(of)
        return heard(track(id)).maxOf { mark -> lines.minOf { abs(it - mark) } }.toDouble() / SECOND
    }

    /** The line of the track [id] that is nearest to its first mark. */
    private fun firstLine(id: Int): Long {
        val mark = heard(track(id)).first()
        return lines(id).minBy { abs(it - mark) }
    }

    @Test
    fun evenOutPutsEveryMarkOntoItsLineAndAsPlayedTakesItBack() {
        val id = openSax()
        mark(1.0, 2.0)
        assertFalse("two marks", state.canEvenBeats)
        mark(3.07, 4.0, 5.03, 6.0)
        assertTrue(state.canEvenBeats)
        assertFalse(state.evened)
        val before = program()
        val track = current
        val bpm = state.tempoBpm
        val first = firstLine(id)
        assertTrue(apart(id) > 0.02)

        even()
        assertTrue(state.evened)
        assertFalse(state.marksChanged)
        assertNull("nothing large", state.evenSaid)
        assertEquals(track.marks, current.marks)
        assertEquals(bpm!!, checkNotNull(state.tempoBpm), 0.001f)
        assertEquals("its line stays", first.toDouble(), firstLine(id).toDouble(), SECOND / 1000.0)
        assertEquals("and the mark is on it", first.toDouble(), heard(current).first().toDouble(), SECOND / 1000.0)
        assertTrue(apart(id) < 0.001)
        // Heard: planned ahead, then written for ▶.
        val nodes = program().parts.single().nodes
        pass(1_000)
        assertEquals(nodes, engine.plannings.last().nodes)
        play()
        assertEquals(nodes, engine.writes.last().program.parts.single().nodes)
        assertNull(state.problem)
        tracks.pause()

        // As played: the program of before. Undo and Even out again are steps.
        asPlayed()
        assertFalse(state.evened)
        assertEquals(before, program())
        undo()
        assertTrue(state.evened)
        undo()
        assertEquals(track, current)
    }

    @Test
    fun marksChangedAfterwardsChangeNoSampleUntilEvenOutAgain() {
        val id = openSax()
        mark(1.0, 2.0, 3.1, 4.0)
        even()
        val evened = program()

        mark(6.1)
        assertTrue(state.marksChanged)
        assertEquals(evened, program())

        val first = firstLine(id)
        even()
        assertFalse(state.marksChanged)
        assertEquals(first.toDouble(), firstLine(id).toDouble(), SECOND / 500.0)
        assertTrue(apart(id) < 0.002)
    }

    @Test
    fun aCutKeepsTheSpeeds() {
        openSax()
        mark(1.0, 2.0, 3.2, 4.0)
        even()
        val marks = heard(current)
        tracks.closeTool()
        tracks.select(FrameRange(6 * RATE, 7 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        assertEquals(marks, heard(current))
    }

    @Test
    fun theTimeOverTheJointOfARepeatedPartStaysAsItIs() {
        openSax()
        mark(1.0, 2.0, 3.1)
        tracks.closeTool()
        tracks.select(FrameRange(RATE * 3 / 2, RATE * 5 / 2))
        tracks.openRepeat()
        tracks.closeTool()
        openTempo()
        even()
        val (first, second, third) = current.evening
        assertTrue(second.evened - first.evened != second.frame - first.frame)
        assertEquals(third.frame - second.frame, third.evened - second.evened)
    }

    @Test
    fun aLargeChangeIsToldAndAPartOutOfTheLimitsChangesNothing() {
        val id = openSax()
        mark(1.0, 2.0, 3.0, 4.3, 5.3)
        even()
        val said = state.evenSaid as EvenSaid.LargeChange
        assertTrue(said.percent.toString(), said.percent in 11..30)
        assertEquals(id, said.id)

        undo()
        assertNull(state.evenSaid)
        // At 140%, a beat a fifth longer than the others would be at more than 150% of the recording.
        current.heardMarks().forEach { tracks.removeMark(it.mark) }
        tracks.setTempo(14_000)
        run()
        mark(0.5, 1.0, 1.5, 2.1, 2.6, 3.1)
        val track = current
        even()
        val out = state.evenSaid as EvenSaid.OutOfRange
        assertEquals(1.8, out.at.toDouble() / SECOND, 0.01)
        assertEquals(track, current)
    }

    @Test
    fun afterMatchEveryMarkIsOnALineOfTheReference() {
        val guitar = openSound(recording(GUITAR))
        val (sax) = addTracks(recording(SAX))
        openTempo()
        tracks.choose(guitar)
        run()
        mark(0.5, 1.05, 1.6, 2.15)
        tracks.choose(sax)
        run()
        mark(1.0, 1.6, 2.3, 2.8, 3.45, 4.0)
        tracks.setReference(guitar)
        even()

        tracks.match()
        run()

        assertTrue(current.tempo.toString(), current.tempo != 10_000)
        assertTrue(apart(sax, of = guitar).toString(), apart(sax, of = guitar) < 0.02)
        assertTrue(apart(sax) < 0.02)
    }
}

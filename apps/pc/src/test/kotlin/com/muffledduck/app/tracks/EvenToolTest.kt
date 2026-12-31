package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlin.math.abs
import java.util.Random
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

        override fun matchLines(
            leader: List<PlacedSection>,
            leaderStart: Double,
            track: PlacedBeats,
            marks: DoubleArray,
            bend: Boolean,
        ) = library.matchLines(leader, leaderStart, track, marks, bend)

        override fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats) =
            library.apartFrom(leader, leaderStart, track)

        override fun marked(
            marks: DoubleArray,
            found: FoundBeats?,
            likely: Double,
            soundSeconds: Double,
            sampleRate: Int,
            pieces: List<Piece>,
            neighbor: Boolean,
        ) = library.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)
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

    /** The times at which the lines of [track] are heard: in each copy of the part that one is in. */
    private fun lines(id: Int): List<Long> {
        val track = track(id)
        val frames = checkNotNull(state.linesOf(id)).frames
        return EditedTime.pieces(track.recordedFrames, track.edits).flatMap { piece ->
            frames.filter { it >= piece.recorded && it < piece.recorded + piece.length }
                .map { track.ticksAt(piece.first + it - piece.recorded) }
        }.sorted()
    }

    /** In seconds. */
    private fun gaps(times: List<Long>): List<Double> = times.zipWithNext { a, b -> (b - a).toDouble() / SECOND }

    /** The beats between the marks of the current track are equally long, as heard. */
    private fun assertEven(within: Double = 0.002) {
        val gaps = gaps(heard(current))
        assertTrue(gaps.toString(), gaps.max() - gaps.min() < within)
    }

    /** The largest distance, in seconds, of a mark of the track [id] from the line nearest to it. */
    private fun apart(id: Int, of: Int = id): Double {
        val lines = lines(of)
        return heard(track(id)).maxOf { mark -> lines.minOf { abs(it - mark) } }.toDouble() / SECOND
    }

    /**
     * The line of the marks of the track [id], evenly spaced, that is nearest to its first mark. The drawn lines go
     * through the marks (ADR 0024): **Even out** keeps the line of the marks, which its beats are brought onto.
     */
    private fun firstLine(id: Int): Long {
        val track = track(id)
        val mark = heard(track).first()
        val frames = checkNotNull(state.match?.marked?.get(PartId(id))).beats.strongest.frames
        return frames.map { track.ticksAt(it) }.minBy { abs(it - mark) }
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
        assertTrue("uneven", gaps(heard(current)).let { it.max() - it.min() > 0.05 })
        assertTrue("the drawn lines go through the marks", apart(id) < 0.001)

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
        tracks.moveTo(id, SECOND)
        mark(2.0, 3.0, 4.1, 5.0)
        even()
        val evened = program()

        mark(7.1)
        assertTrue(state.marksChanged)
        assertEquals(evened, program())

        val first = firstLine(id)
        even()
        assertFalse(state.marksChanged)
        assertEquals(first.toDouble(), firstLine(id).toDouble(), SECOND / 500.0)
        assertTrue(apart(id) < 0.002)

        // As played goes back over both.
        asPlayed()
        assertEquals(SECOND, current.start)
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
    fun aNewBpmStretchesAllPartsAlikeAndStopsWhereOneReachesItsLimit() {
        openSax()
        mark(1.0, 2.0, 3.0, 3.8, 4.8, 5.8)
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        assertFalse("nothing to write", state.canSaveSound)
        even()
        assertTrue(state.canSaveSound)
        val bpm = checkNotNull(state.tempoBpm)

        tracks.setTempo(9_000)
        run()
        assertEquals(bpm * 0.9f, checkNotNull(state.tempoBpm), 0.001f)
        assertEven()

        // The part of 0.8 s is at 70% well before the others.
        tracks.setTempo(7_000)
        run()
        assertTrue(current.tempo.toString(), current.tempo in 8_000..9_000)
        assertEven()
        assertEquals(current.tempo, Placing.tempo(current, 7_000))
        val limits = checkNotNull(state.bpmLimits)
        assertEquals(checkNotNull(state.tempoBpm), limits.first / 1f, 1f)
        assertNull(state.tempoAt((limits.first - 2) * 100))
        // And the fastest: the others reach 150%.
        assertTrue(Placing.tempo(current, 15_000) < 15_000)
        tracks.setTempo(15_000)
        run()
        assertEven()
    }

    @Test
    fun aMatchOfAnEvenedTrackStartsFromTheRecording() {
        val guitar = openSound(recording(GUITAR))
        val (sax) = addTracks(recording(SAX))
        openTempo()
        tracks.choose(guitar)
        run()
        mark(0.5, 1.8, 3.1, 4.4)
        tracks.choose(sax)
        run()
        mark(1.0, 2.0, 3.0, 3.8, 4.8, 5.8)
        tracks.setReference(guitar)
        tracks.match()
        run()
        val matched = current
        undo()

        even()
        tracks.match()
        run()

        // The last one wins, and nothing of **Even out** is left under it.
        assertEquals(matched, current)
        assertNull(state.evenSaid)
    }

    @Test
    fun theLinesOfAnEvenedSoundGoToItsEnd() {
        val id = openSax()
        mark(2.06, 3.0, 3.98, 4.96, 5.96, 6.96, 7.96, 8.97, 9.985)
        even()
        assertTrue(state.evened)
        assertTrue(apart(id).toString(), apart(id) < 0.02)
    }

    @Test
    fun theLinesOfAnEvenedSoundWithARepeatedPartAreEvenButAtItsJoints() {
        val id = openSax()
        mark(1.0, 2.0, 3.25, 4.0)
        tracks.closeTool()
        tracks.select(FrameRange(RATE * 3 / 2, RATE * 9 / 2))
        tracks.openRepeat()
        tracks.closeTool()
        openTempo()
        even()
        assertTrue(state.evened)
        val gaps = gaps(lines(id))
        val usual = gaps.sorted()[gaps.size / 2]
        assertTrue(gaps.toString(), gaps.count { abs(it - usual) > 0.005 } <= 2)
    }

    @Test
    fun asPlayedGivesBackExactlyTheStart() {
        val id = openSax()
        tracks.moveTo(id, 3 * SECOND)
        val random = Random(1)
        var evened = 0
        repeat(60) {
            val at = DoubleArray(5) { 3.5 + it * 0.9 + random.nextInt(100) / 1_000.0 }
            mark(*at)
            val before = program()
            even()
            if (state.evened) {
                evened++
                asPlayed()
                assertEquals("set $it", before, program())
            }
            current.marks.forEach { mark -> tracks.removeMark(mark) }
            run()
        }
        assertTrue(evened.toString(), evened > 50)
    }

    @Test
    fun theFoundBeatsOfAnEvenedSoundAreAtTheirEvenedTimes() {
        openSax()
        mark(1.0, 2.0, 3.1, 4.0)
        even()
        // One steady grid without beats or lines: a beat every second from the start.
        val grid = doubleArrayOf(1.0, 0.0, 1.0, 1.0, 0.0, 1.0, 60.0, 0.0, 0.0)
        val found = FoundBeats(grid, BeatLines(LongArray(0), 60f))

        val numbers = found.evened(current).grids

        assertEquals("no longer steady", 0.0, numbers[5], 0.0)
        val beats = numbers[7].toInt()
        assertEquals(11, beats)
        for (i in 0 until beats) {
            val evened = current.speedMap.evened(i * RATE).toDouble() / RATE
            assertEquals(evened, numbers[8 + 2 * i], 1e-9)
        }
        assertTrue(abs(numbers[8 + 2 * 3] - 3.0) > 0.01)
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
        assertTrue(apart(sax, of = guitar).toString(), apart(sax, of = guitar) < 0.021)
        assertTrue(apart(sax) < 0.02)
    }
}

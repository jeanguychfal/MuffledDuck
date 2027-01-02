package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.TICKS_PER_SECOND
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val DRUMS = "drum loop"
private const val SECOND = TICKS_PER_SECOND.toLong()

/** A tenth of a second of the time line. */
private const val TENTH = SECOND / 10

/** One frame of 48 kHz, in ticks. */
private const val ONE_FRAME = SECOND / 48_000.0

/**
 * **Match** with a single mark, its reference and what it warns of (design 010, slice 5), with fakes. The guitar has a
 * line every 0.6 s; the sax and the drums have what each test gives them.
 */
class MatchHelpTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

    private val match: MatchState get() = checkNotNull(state.match)

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX, DRUMS)
        startApp(withProjects = true, beatEngine = beats)
        run()
        for ((name, bpm) in listOf(GUITAR to 100f, SAX to 96f, DRUMS to 120f)) {
            beats.lines[recording(name).file] = beatLines(bpm)
        }
    }

    /** Opens the [names] as tracks at 0:00, the last one current, with the Tempo tool. Gives their ids. */
    private fun open(vararg names: String): List<Int> {
        tracks.open(recording(names.first()))
        run()
        tracks.openPicker()
        names.drop(1).forEach { tracks.toggle(recording(it)) }
        tracks.addPicked()
        run()
        val ids = state.tracks.map { it.id }
        ids.forEach { tracks.moveTo(it, 0) }
        tracks.openTempo()
        run()
        return ids
    }

    private fun noBeat(vararg names: String) = names.forEach { beats.noBeat.add(recording(it).file) }

    /** Marks the current track at these places of the time line. */
    private fun mark(vararg ticks: Long) {
        for (at in ticks) {
            tracks.tap(at)
            tracks.markBeat(0)
            run()
        }
    }

    private fun tap(): MatchSaid.Done {
        tracks.match()
        run()
        return match.said as MatchSaid.Done
    }

    // ---- One mark (AC15) ----

    @Test
    fun oneMarkAndNoFoundBeatMovesTheStartAloneToTheNearestLineOfTheReference() {
        noBeat(SAX)
        val (_, sax) = open(GUITAR, SAX)
        tracks.moveTo(sax, 20 * TENTH)
        // Heard 1.1 s into the sax: the line at 3.0 s is nearest.
        mark(31 * TENTH)
        val before = state.tracks
        val done = tap()
        assertEquals(19.0 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
        assertEquals(10_000, track(sax).tempo)
        assertEquals(listOf(sax), done.onBeat)
        assertEquals(emptyList<Int>(), done.matched)
        assertEquals(emptyList<Int>(), done.noBeat)
        tracks.undo()
        run()
        assertEquals("one step", before, state.tracks)
    }

    @Test
    fun theNearestLineThatDoesNotPutTheStartBeforeZeroIsTaken() {
        noBeat(SAX)
        val (_, sax) = open(GUITAR, SAX)
        // The line at 0.0 s is nearest, and would start the sax at -0.2 s.
        mark(2 * TENTH)
        tap()
        assertEquals(4.0 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
    }

    /** A line every 0.6 s in the first 2 s of the guitar only: at 0.0, 0.6 and 1.2 s. */
    private fun shortReference() {
        beats.lines[recording(GUITAR).file] = beatLines(100f, recordedFrames = 96_000)
    }

    @Test
    fun theLinesOfTheReferenceGoOnPastItsEnd() {
        noBeat(SAX)
        shortReference()
        val (_, sax) = open(GUITAR, SAX)
        // The line at 4.8 s is nearest, and would start the sax before 0:00: that at 5.4 s is taken.
        mark(50 * TENTH)
        val done = tap()
        assertEquals(4.0 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
        assertEquals(listOf(sax), done.onBeat)
    }

    @Test
    fun aMarkFarAfterTheEndOfTheReferenceMovesByHalfABeatAtMost() {
        noBeat(SAX)
        shortReference()
        val (_, sax) = open(GUITAR, SAX)
        tracks.moveTo(sax, 600 * TENTH)
        mark(650 * TENTH)
        tap()
        // Onto the line at 64.8 s.
        assertEquals(598.0 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
    }

    @Test
    fun theLinesOfTheReferenceGoOnBeforeItsStart() {
        noBeat(SAX)
        val (guitar, sax) = open(GUITAR, SAX)
        tracks.moveTo(guitar, 100 * TENTH)
        mark(21 * TENTH)
        tap()
        // Its first line is at 10.0 s, so there is one at 2.2 s.
        assertEquals(1.0 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
    }

    @Test
    fun anotherTrackWithOneMarkIsMovedToo() {
        noBeat(SAX)
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        tracks.choose(sax)
        mark(10 * TENTH)
        tracks.choose(drums)
        val done = tap()
        assertEquals(12.0 * TENTH - 10 * TENTH, track(sax).start.toDouble(), ONE_FRAME)
        assertEquals(listOf(sax), done.onBeat)
        assertEquals(listOf(drums), done.matched)
    }

    @Test
    fun oneMarkOnAFoundBeatIsMatchedAtTheFoundTempo() {
        val (_, sax) = open(GUITAR, SAX)
        mark(10 * TENTH)
        val done = tap()
        assertEquals(10_417, track(sax).tempo)
        assertEquals(listOf(sax), done.matched)
        assertEquals(emptyList<Int>(), done.onBeat)
    }

    // ---- The reference chosen in advance ----

    @Test
    fun theReferenceChosenInAdvanceHasAClearBeatOrTwoMarks() {
        noBeat(GUITAR)
        val (guitar, drums, sax) = open(GUITAR, DRUMS, SAX)
        assertEquals("passed over before any tap", drums, match.reference)
        tracks.choose(guitar)
        mark(10 * TENTH)
        tracks.choose(sax)
        assertEquals("one mark is not enough", drums, match.reference)
        tracks.choose(guitar)
        mark(16 * TENTH)
        tracks.choose(sax)
        assertEquals(guitar, match.reference)
        tap()
        assertEquals(guitar, match.reference)
        assertNull(match.matched[PartId(guitar)])
    }

    // ---- A large change (AC17) ----

    @Test
    fun aTempoUnderNinetyOrOverAHundredAndTenPercentIsALargeChange() {
        var tempo = 10_000
        beats.answer = { _, _, match ->
            BeatMatch(tempo, match.startSeconds, match.apart, match.reference, match.track)
        }
        val (_, sax) = open(GUITAR, SAX)
        for ((result, told) in listOf(8_900 to true, 9_100 to false, 10_900 to false, 11_100 to true)) {
            tempo = result
            val done = tap()
            assertEquals("$result", sax.takeIf { told }, state.largeChange(done)?.id)
        }
    }

    @Test
    fun theCurrentTrackIsWarnedOfFirstThenTheOneFurthestFromItsOwnTempo() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.answer = { _, track, match ->
            val tempo = if (track == recording(SAX).file) 7_500 else 11_500
            BeatMatch(tempo, match.startSeconds, match.apart, match.reference, match.track)
        }
        val done = tap()
        assertEquals("the drums are current", drums, state.largeChange(done)?.id)
        assertEquals(sax, state.largeChange(done.copy(matched = listOf(sax)))?.id)
        tracks.choose(state.tracks.first().id)
        assertEquals(sax, state.largeChange(done)?.id)
    }
}

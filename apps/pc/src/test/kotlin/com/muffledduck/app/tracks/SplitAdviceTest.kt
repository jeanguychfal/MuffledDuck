package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.ui.tracks.matchForms
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** Of a mark that the tempo changes on, in seconds of the recording. */
private const val CHANGE = 21.0

/** What **Match** says of the place where the tempo changes. */
private val NAMED = Regex("""Up to \d+\.\d\d s apart\. Split near (\d+:\d\d)\.""")
private val EVEN = Regex("""Up to \d+\.\d\d s apart\. Try . Even out\.""")

/**
 * **Match** names the place where to split (ADR 0023, AC30). The beats of marks, the place and both matches are those
 * of the real library; no sound has a found beat. Every recording is 40 s.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SplitAdviceTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val files = FakeBeatEngine()
    private val library = NativeBeatEngine()

    /** The calls that work out the lines of marks, and with them the place. */
    private var worked = 0

    /** **Match all** is not sure of the track, and leaves it. */
    private var refuses = false

    /**
     * The real library, but a match bends nothing, as with a count that is not sure or a repeated part: the advice is
     * for a track that is left at one speed, or left out. One that a match has bent is evened, which has none.
     */
    private val beats = object : BeatEngine by files {
        override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>) =
            library.beats(FloatArray(0), sampleRate, pieces)

        override fun matchLines(
            leader: List<PlacedSection>,
            leaderStart: Double,
            track: PlacedBeats,
            marks: DoubleArray,
            bend: Boolean,
        ) = if (refuses) null else library.matchLines(leader, leaderStart, track, marks, bend = false)

        override fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats) =
            library.apartFrom(leader, leaderStart, track)

        override fun matchSections(
            reference: List<PlacedSection>,
            referenceStart: Double,
            track: List<PlacedSection>,
            startSeconds: Double,
        ) = library.matchSections(reference, referenceStart, track, startSeconds)

        override fun marked(
            marks: DoubleArray,
            found: FoundBeats?,
            likely: Double,
            soundSeconds: Double,
            sampleRate: Int,
            pieces: List<Piece>,
            neighbor: Boolean,
        ): MarkedLines? {
            worked++
            return library.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)
        }
    }

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        engine.numFrames = 40 * RATE
        startApp(withProjects = true, beatEngine = beats)
        run()
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun tap(seconds: Double) {
        tracks.tap((seconds * SECOND).roundToLong())
        run()
    }

    private fun mark(seconds: List<Double>) {
        for (second in seconds) {
            tap(second)
            tracks.markBeat(0)
            run()
        }
    }

    private fun splitAt(seconds: Double) {
        tap(seconds)
        tracks.splitHere()
        run()
    }

    private fun match() {
        tracks.match()
        run()
    }

    private fun frame(seconds: Double) = (seconds * RATE).roundToLong()

    /** A mark every [every] seconds from [from] up to [to]; after [change], [percent] further apart. */
    private fun played(percent: Double, every: Double = 2.0, change: Double = CHANGE, to: Double = 39.0) =
        generateSequence(1.0) {
            it + if (it < change - 1e-6) every else every * (1 + percent / 100)
        }.takeWhile { it < to }.toList()

    /** A steady guitar, and the sax with [marks], current, both with the Tempo tool. */
    private fun open(marks: List<Double>, seconds: Long = 40): Int {
        engine.numFrames = seconds * RATE
        openSound(recording(GUITAR))
        openTempo()
        mark(played(0.0, to = seconds - 1.0))
        tracks.closeTool()
        val sax = addTracks(recording(SAX)).single()
        tracks.choose(sax)
        openTempo()
        mark(marks)
        return sax
    }

    private fun said(): String = matchForms(state, current).first()

    private fun heardAt(seconds: Double): Long = current.ticksAt(
        EditedTime.pieces(current.recordedFrames, current.edits).first {
            frame(seconds) >= it.recorded && frame(seconds) < it.recorded + it.length
        }.let { it.first + nearestMark(seconds) - it.recorded },
    )

    private fun nearestMark(seconds: Double): Long = current.marks.minBy { abs(it - frame(seconds)) }

    private fun written(ticks: Long): String {
        val seconds = (ticks + SECOND / 2) / SECOND
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    /** The second line names the mark at [seconds] of the recording, where it is heard first. */
    private fun assertNamed(seconds: Double) {
        val named = NAMED.find(said())
        assertNotNull(said(), named)
        assertEquals(said(), written(heardAt(seconds)), checkNotNull(named).groupValues[1])
    }

    /** Goes to the mark at [seconds] of the recording, splits there, and matches again. */
    private fun splitThereAndMatch(seconds: Double) {
        val before = current.sections.size
        tracks.tap(heardAt(seconds))
        run()
        tracks.splitHere()
        run()
        assertEquals(before + 1, current.sections.size)
        match()
    }

    @Test
    fun aChangeOfTwoPercentOrMoreIsNamedAndSplittingThereMatchesBothSections() {
        // Where Match leaves the unsplit track, the place is named all the same.
        for (percent in listOf(2.0, 4.0, 6.0)) {
            setUp()
            refuses = percent == 6.0
            val sax = open(played(percent))
            match()
            refuses = false
            assertNamed(CHANGE)
            assertTrue("nothing is split without a tap", track(sax).sections.isEmpty())
            splitThereAndMatch(CHANGE)
            val done = checkNotNull(state.match).said as MatchSaid.Done
            assertEquals(setOf(PartId(sax), PartId(sax, 1)), done.sections.keys)
            assertTrue("$percent: ${done.sections}", done.sections.values.all { it < 0.01f })
            assertTrue(said(), "apart" !in said())
            assertEquals(percent, 100.0 * (track(sax).sections.single().tempo.toDouble() / track(sax).tempo - 1), 0.3)
        }
    }

    @Test
    fun thePlaceIsNamedWhereMatchRefusesATakeOfTwoMinutes() {
        val change = 61.0
        val sax = open(played(4.0, change = change, to = 119.0), seconds = 120)
        refuses = true
        match()
        refuses = false
        val done = checkNotNull(state.match).said as MatchSaid.Done
        assertEquals("refused", listOf(sax), done.noBeat)
        assertNamed(change)
        splitThereAndMatch(change)
        val both = checkNotNull(state.match).said as MatchSaid.Done
        assertEquals(setOf(PartId(sax), PartId(sax, 1)), both.sections.keys)
        assertTrue("${both.sections}", both.sections.values.all { it < 0.01f })
        assertTrue(said(), "apart" !in said())
    }

    @Test
    fun theTimeNamedIsWhereTheMarkIsHeardAtTheTempoOfTheTrack() {
        val sax = open(played(6.0))
        tracks.setTempo(11_000)
        run()
        refuses = true
        match()
        assertEquals("refused, so as it was", 11_000, track(sax).tempo)
        assertNamed(CHANGE)
        assertTrue(said(), "Split near 0:19." in said())
    }

    @Test
    fun withoutOneClearChangeEvenOutIsNamed() {
        open(played(0.0).mapIndexed { i, it -> if (i == 6 || i == 13) it + 0.12 else it })
        match()
        assertTrue(said(), EVEN.containsMatchIn(said()))
    }

    @Test
    fun aPlaceTooNearTheEndForSplitHereIsNotNamed() {
        val change = 38.5
        open(played(30.0, every = 0.5, change = change, to = 40.0))
        match()
        assertTrue(said(), EVEN.containsMatchIn(said()))
        assertNotNull("a mark is named, but not said", state.match?.marked?.values?.firstNotNullOfOrNull { it.split })
        tracks.tap(heardAt(change))
        run()
        assertNull(state.splitPlace(cursor))
    }

    @Test
    fun aPlaceTooNearAStartForSplitHereIsNotNamed() {
        open(played(8.0, every = 0.5))
        splitAt(CHANGE - 1.0)
        tap(30.0)
        match()
        assertEquals(1, state.section)
        assertTrue(said(), EVEN.containsMatchIn(said()))
        assertNotNull("a mark is named, but not said", state.match?.marked?.get(PartId(state.currentId!!, 1))?.split)
    }

    /** Marks of three tempos: 2 s apart up to 13 s, then 2.1 s apart, and 2.2 s apart from near [CHANGE] on. */
    private fun twoChanges(): List<Double> {
        val first = played(0.0, to = 13.5)
        return first + generateSequence(first.last()) { it + if (it < CHANGE - 0.5) 2.1 else 2.2 }.drop(1)
            .takeWhile { it < 39.0 }
    }

    @Test
    fun theMarksOfTheSectionAtTheCursorAloneNameAPlaceWhereItIsHeardNow() {
        val marks = twoChanges()
        val change = marks.first { it > CHANGE - 0.5 }
        open(marks)
        splitAt(marks[6])
        // A whole beat of the first section is cut away, so all that follows is heard sooner.
        tracks.select(FrameRange(frame(4.0), frame(6.0)))
        tracks.apply(EditKind.Cut)
        run()
        tap(25.0)
        assertEquals(1, state.section)
        match()
        assertNamed(change)
        splitThereAndMatch(change)
        assertTrue(said(), "apart" !in said())
        // In the first section, which has no change, nothing is said of one.
        tap(3.0)
        assertTrue(said(), "apart" !in said())
    }

    @Test
    fun aMarkHeardTwiceIsNamedWhereItIsHeardFirst() {
        open(played(4.0))
        tracks.select(FrameRange(frame(20.0), frame(24.0)))
        tracks.openRepeat()
        run()
        tracks.setCopies(1)
        run()
        tracks.closeTool()
        run()
        openTempo()
        assertTrue(current.numFrames > current.recordedFrames)
        match()
        assertNamed(CHANGE)
    }

    @Test
    fun aPlaceIsNamedBesideAnEvenedSectionAndAfterTheProjectIsOpenedAgain() {
        // The first section wavers, and is evened.
        val marks = played(4.0).mapIndexed { i, it -> if (i == 2) it + 0.1 else it }
        open(marks)
        splitAt(marks[6])
        tap(3.0)
        tracks.evenBeats()
        run()
        assertTrue(current.evening.isNotEmpty())
        tap(25.0)
        match()
        assertNamed(CHANGE)
        val line = said()

        tracks.closeTool()
        tracks.save()
        run()
        tracks.saveNamed("split")
        run()
        startApp(withProjects = true, beatEngine = beats)
        run()
        tracks.openProject("split")
        run()
        tracks.choose(state.tracks[1].id)
        openTempo()
        tap(25.0)
        match()
        assertEquals(line, said())
    }

    @Test
    fun thePlaceIsNotWorkedOutAgainAtEachDrawing() {
        open(played(4.0))
        match()
        val before = worked
        for (second in 1..30) {
            tap(second.toDouble())
            assertNamed(CHANGE)
        }
        assertEquals(before, worked)
    }
}

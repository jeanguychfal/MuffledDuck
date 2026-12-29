package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.Edit
import com.muffledduck.app.record.Recording
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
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

/**
 * Marks in the window, with fakes (ADR 0022). Every recording is 10 s. The fake engine gives the guitar 100 BPM and
 * no clear beat to the sax.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MarkToolTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

    private val match: MatchState get() = checkNotNull(state.match)

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        startApp(withProjects = true, beatEngine = beats)
        run()
        beats.lines[recording(GUITAR).file] = beatLines(100f)
        beats.noBeat.add(recording(SAX).file)
    }

    /** The sax alone, with the Tempo tool. */
    private fun openSax(): Int {
        val id = openSound(recording(SAX))
        openTempo()
        return id
    }

    /** The guitar, then the sax, which is current, with the Tempo tool. */
    private fun openBoth(): Pair<Int, Int> {
        val guitar = openSound(recording(GUITAR))
        val (sax) = addTracks(recording(SAX))
        tracks.choose(sax)
        openTempo()
        return guitar to sax
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    /** Marks at these seconds of the time line. */
    private fun mark(vararg seconds: Double) {
        for (second in seconds) {
            tracks.tap((second * SECOND).toLong())
            tracks.markBeat(0)
            run()
        }
    }

    private fun frames(vararg seconds: Double) = seconds.map { (it * RATE).toLong() }

    private fun lines(id: Int): List<Long>? = state.linesOf(id)?.frames?.toList()

    @Test
    fun aMarkIsAddedAtTheCursorAndRemovedEachInOneStep() {
        openSax()
        val written = engine.writes.size
        mark(1.0, 2.0)
        assertEquals(frames(1.0, 2.0), current.marks)

        assertEquals(RATE, state.markAt(SECOND))
        assertEquals("a little off is on it", RATE, state.markAt(SECOND + SECOND / 250))
        assertNull(state.markAt(SECOND + SECOND / 50))
        tracks.removeMark(RATE)
        assertEquals(frames(2.0), current.marks)
        assertNull(state.markAt(SECOND))
        undo()
        assertEquals(frames(1.0, 2.0), current.marks)
        undo()
        assertEquals(frames(1.0), current.marks)
        undo()
        assertTrue(current.marks.isEmpty())
        assertEquals("no sample", written, engine.writes.size)
    }

    @Test
    fun aMarkLessThan150MillisecondsAwayIsReplaced() {
        openSax()
        mark(1.0, 1.149)
        assertEquals(frames(1.149), current.marks)
        mark(1.3)
        assertEquals("0.151 s is another beat", frames(1.149, 1.3), current.marks)
    }

    @Test
    fun aMarkNeedsTheTempoToolAndSoundUnderIt() {
        openSound(recording(SAX))
        tracks.markBeat(0)
        openTempo()
        tracks.moveTo(current.id, 2 * SECOND)
        mark(1.0)
        assertTrue(current.marks.isEmpty())
        tracks.removeMark(RATE)
        mark(3.0)
        assertEquals(frames(1.0), current.marks)
    }

    @Test
    fun aTrackTakesNoMoreThanTheMostMarks() {
        engine.numFrames = 200 * RATE
        openSax()
        repeat(MAX_MARKS + 1) {
            tracks.tap(it * SECOND * 16 / 100)
            tracks.markBeat(0)
        }
        assertEquals(MAX_MARKS, current.marks.size)
        assertEquals((MAX_MARKS - 1) * RATE * 16 / 100, current.marks.last())
    }

    @Test
    fun aMovedMarkIsOneStepAndChangesNoSample() {
        openSax()
        mark(1.0, 2.0, 3.0)
        val written = engine.writes.size
        tracks.moveMark(2 * RATE, RATE * 5 / 2)
        assertEquals(frames(1.0, 2.5, 3.0), current.marks)
        assertEquals("no sample", written, engine.writes.size)
        undo()
        assertEquals(frames(1.0, 2.0, 3.0), current.marks)
        tracks.moveMark(RATE * 5 / 2, RATE * 5)
        assertEquals("no mark there", frames(1.0, 2.0, 3.0), current.marks)
    }

    @Test
    fun aMovedMarkPassesNoOtherAndStops150MillisecondsBeforeIt() {
        openSax()
        mark(1.0, 2.0, 3.0)
        tracks.moveMark(2 * RATE, 5 * RATE)
        assertEquals(frames(1.0, 2.85, 3.0), current.marks)
        tracks.moveMark(RATE * 285 / 100, 0)
        assertEquals(listOf(RATE, RATE * 115 / 100, 3 * RATE), current.marks)
    }

    @Test
    fun aMarkOfARepeatedPartMovesInEveryCopyAndStaysApartInEach() {
        openSound(recording(SAX))
        tracks.select(FrameRange(0, 2 * RATE))
        tracks.openRepeat()
        run()
        tracks.closeTool()
        openTempo()
        mark(0.02, 1.0)
        // The copy of the first mark is at 2.02 s.
        tracks.moveMark(RATE, RATE * 195 / 100)
        assertEquals(frames(0.02, 1.87), current.marks)
        assertEquals(listOf(2, 187, 202, 387).map { it * SECOND / 100 }, current.heardMarks().map { it.ticks })
    }

    @Test
    fun aMarkStaysOnSoundThatIsHeard() {
        openSax()
        mark(1.5)
        tracks.closeTool()
        tracks.select(FrameRange(2 * RATE, 3 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        tracks.moveMark(RATE * 3 / 2, RATE * 5 / 2)
        assertEquals("the last frame before the cut", listOf(2 * RATE - 1), current.marks)
    }

    /** A drag, or a spoken step, of the mark at [frame] from where it is heard at [from] seconds to [to]. */
    private fun drag(frame: Long, from: Double, to: Double): Long {
        val dragged = current.draggedMark(frame, (from * SECOND).toLong(), (to * SECOND).toLong())
        tracks.moveMark(frame, dragged.mark)
        return dragged.ticks
    }

    /** The sax with 2 s of it, from [part], twice, with the Tempo tool, and marks at [seconds]. */
    private fun openRepeated(vararg seconds: Double, part: Long = 0) {
        openSound(recording(SAX))
        tracks.select(FrameRange(part * RATE, (part + 2) * RATE))
        tracks.openRepeat()
        run()
        tracks.closeTool()
        openTempo()
        mark(*seconds)
    }

    @Test
    fun aMarkStopsAtTheEndOfTheCopyThatItIsHeldInAndAStepThereIsNone() {
        openRepeated(1.995)
        val edge = 2 * RATE - 1
        drag(RATE * 1995 / 1000, from = 1.995, to = 2.005)
        assertEquals(listOf(edge), current.marks)
        drag(edge, from = 2.0 - 1.0 / RATE, to = 2.01)
        assertEquals(listOf(edge), current.marks)
        undo()
        assertEquals("the step at the edge was none", listOf(RATE * 1995 / 1000), current.marks)
    }

    @Test
    fun aMarkStopsAtTheStartOfTheCopyThatItIsHeldIn() {
        openRepeated(0.0)
        drag(0, from = 2.0, to = 1.99)
        assertEquals(listOf(0L), current.marks)
        undo()
        assertTrue("no step but the mark's own", current.marks.isEmpty())
        mark(0.5)
        assertEquals(2 * SECOND, drag(RATE / 2, from = 2.5, to = 1.8))
        assertEquals(listOf(0L), current.marks)
    }

    @Test
    fun aMarkOfAnotherCopyDoesNotStopItBeforeTheEdge() {
        openRepeated(0.5, 1.5)
        assertEquals(2 * SECOND, drag(RATE / 2, from = 2.5, to = 1.8))
        assertEquals(frames(0.0, 1.5), current.marks)
    }

    @Test
    fun aPlaceTooNearThatIsBehindTheMarkDoesNotHoldIt() {
        openRepeated(1.95, 3.9, part = 2)
        drag(RATE * 195 / 100, from = 1.95, to = 1.94)
        assertEquals(listOf(RATE * 194 / 100, RATE * 39 / 10), current.marks)
    }

    @Test
    fun aPlaceTooNearThatIsBeforeTheMarkDoesNotHoldIt() {
        openRepeated(0.1, 4.05)
        drag(RATE * 205 / 100, from = 4.05, to = 4.06)
        assertEquals(listOf(RATE / 10, RATE * 206 / 100), current.marks)
    }

    @Test
    fun whateverTheCutsAndRepeatsADragKeepsToItsRules() {
        val random = Random(9)
        // 100 frames a second: a mark keeps 15 frames from another.
        val gap = 15
        val rate = 100
        repeat(5_000) { round ->
            var length = 400L
            val edits = List(random.nextInt(1, 4)) {
                val first = random.nextLong(0, length - 40)
                val end = first + random.nextLong(10, 40)
                val every = end - first
                if (random.nextBoolean()) {
                    length -= every
                    Edit(EditKind.Cut, FrameRange(first, end))
                } else {
                    length += every
                    Edit(EditKind.Repeat, FrameRange(first, end), copies = 1, every = every)
                }
            }
            val marks = List(4) { random.nextLong(0, 400) }.distinct().sorted()
            val track = Track(
                1, Recording("x", File("x"), 0, null), rate, 400, 1, 1f, edits, length, marks = marks,
            )
            val pieces = EditedTime.pieces(400, edits)
            val (frame, from) = track.heardMarks().randomOrNull(random) ?: return@repeat
            val to = from + track.ticks(random.nextLong(-60, 61))
            if (to == from) {
                return@repeat
            }
            val result = track.draggedMark(frame, from, to)
            val free = track.copy(marks = listOf(frame)).draggedMark(frame, from, to).mark
            val said = "round $round: $edits, $marks, $frame from $from to $to gave ${result.mark}"

            val forward = to > from
            assertTrue(said, if (forward) result.mark >= frame else result.mark <= frame)
            assertTrue(said, if (forward) result.ticks >= from else result.ticks <= from)
            val others = track.copy(marks = marks - frame).heardMarks()
            val between = minOf(frame, result.mark)..maxOf(frame, result.mark)
            assertTrue("$said: past a mark", others.none { it.mark in between })
            val heard = others.map { track.frames(it.ticks) }
            /** The places of the others that [mark] is too near to: the piece it is heard in there, and the place. */
            fun near(mark: Long) = pieces.indices.flatMap { i ->
                val piece = pieces[i]
                val at = piece.first + mark - piece.recorded
                heard.filter { mark >= piece.recorded && mark < piece.recorded + piece.length && abs(at - it) < gap }
                    .map { i to it }
            }.toSet()
            assertEquals("$said: newly too near", emptySet<Pair<Int, Long>>(), near(result.mark) - near(frame))
            val way = minOf(frame, free)..maxOf(frame, free)
            if (way.all { c -> near(c).isEmpty() && others.none { abs(it.mark - c) < gap } }) {
                assertEquals("$said: nothing is near", free, result.mark)
            }
        }
    }

    @Test
    fun aDragCrossesACutBothWays() {
        openSax()
        mark(1.5)
        tracks.closeTool()
        tracks.select(FrameRange(2 * RATE, 3 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        assertEquals(SECOND * 5 / 2, drag(RATE * 3 / 2, from = 1.5, to = 2.5))
        assertEquals(frames(3.5), current.marks)
        assertEquals(SECOND * 3 / 2, drag(RATE * 7 / 2, from = 2.5, to = 1.5))
        assertEquals(frames(1.5), current.marks)
    }

    @Test
    fun whilePlayingTheMarkIsAtWhatWasHeardAtTheTouchAndNothingIsPreparedAgain() {
        openSax()
        play()
        val opens = player.opens
        val written = engine.writes.size
        // Between two updates of the cursor.
        player.positionMs = 3_200
        tracks.markBeat(200)
        pass(1_000)
        assertEquals(frames(3.0), current.marks)
        assertTrue(state.playing)
        assertEquals(opens, player.opens)
        assertEquals(written, engine.writes.size)
        assertNull("the button always adds", state.markAt(cursor))
    }

    @Test
    fun whileAChangedSoundIsOnItsWayNoMarkIsMade() {
        openSax()
        play()
        tracks.setTempo(9_000)
        player.positionMs = 3_000
        tracks.markBeat(0)
        assertTrue(current.marks.isEmpty())
    }

    @Test
    fun aMarkInARepeatedPartIsOneAndHeardInEachCopy() {
        val id = openSound(recording(SAX))
        tracks.select(FrameRange(0, 2 * RATE))
        tracks.openRepeat()
        run()
        tracks.closeTool()
        openTempo()
        // In the copy, which is from 2 to 4 s.
        mark(3.0)
        assertEquals(frames(1.0), current.marks)
        assertEquals(listOf(SECOND, 3 * SECOND), current.heardMarks().map { it.ticks })
        assertEquals(RATE, state.markAt(3 * SECOND))
        assertEquals("once, where it is heard first", listOf(1.0), current.markSeconds().toList())
        mark(1.05)
        assertEquals("near in the copy is near", frames(1.05), track(id).marks)
    }

    @Test
    fun everyPlaceWhereANewMarkIsHeardIsKeptApartFromEveryPlaceOfTheOthers() {
        openSound(recording(SAX))
        tracks.select(FrameRange(0, 2 * RATE))
        tracks.openRepeat()
        run()
        tracks.closeTool()
        openTempo()
        // Heard at 1.95 and 3.95, then tapped at 0.02: its copy at 2.02 is 0.07 s after the first.
        mark(1.95, 0.02)
        assertEquals(frames(0.02), current.marks)
    }

    @Test
    fun marksThatACutBringsNearInTheSoundAreNearThoughFarInTheRecording() {
        openSax()
        mark(1.95)
        tracks.closeTool()
        tracks.select(FrameRange(2 * RATE, 3 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        mark(2.05)
        assertEquals("3.05 s of the recording", frames(3.05), current.marks)
    }

    @Test
    fun marksThatTheLibraryLeavesOutDoNotMakeThreeForAnUnevenPlaying() {
        openSax()
        beats.markedAnswer = { MarkedLines(it.beats, null, it.next, 0.05, 110.0, 130.0) }
        mark(1.0, 1.9, 3.0)
        assertNotNull(state.beatsPerMinute!!.slowest)
        tracks.closeTool()
        tracks.select(FrameRange(2 * RATE, RATE * 296 / 100))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        // The last two are now 0.14 s apart.
        assertNull(state.beatsPerMinute!!.slowest)
    }

    @Test
    fun marksStayOnTheirSoundThroughACut() {
        openSax()
        mark(5.0)
        tracks.closeTool()
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        assertEquals(frames(5.0), current.marks)
        assertEquals(listOf(4.0), current.markSeconds().toList())
        assertEquals("what is left does not move", listOf(5 * SECOND), current.heardMarks().map { it.ticks })
        tracks.closeTool()
        tracks.select(FrameRange(3 * RATE, 5 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        assertTrue("its sound is cut away", current.heardMarks().isEmpty())
        assertNull(state.marking)
        assertEquals(emptyList<Long>(), lines(current.id))
    }

    @Test
    fun twoMarksGiveATrackLinesAndABpmAsHeard() {
        val id = openSax()
        mark(1.0)
        assertEquals("one mark alone: no line yet", emptyList<Long>(), lines(id))
        assertNull(state.beatsPerMinute)
        mark(1.5)
        assertEquals((0L until 20).map { it * RATE / 2 }, lines(id)!!.take(20))
        assertEquals(BeatsPerMinute(120f), state.beatsPerMinute)
        assertEquals(0.6, beats.markedCalls.last().second, 1e-9)
        tracks.setTempo(9_000)
        assertEquals(108f, checkNotNull(state.beatsPerMinute).bpm, 0.01f)

        tracks.closeTool()
        assertNull(state.linesOf(id))
        assertNull(state.marking)
        assertNull(state.markAt(SECOND))
    }

    @Test
    fun oneMarkOnAFoundBeatKeepsItsLinesAndIsNotAskedForTwice() {
        val id = openSound(recording(GUITAR))
        openTempo()
        mark(1.2)
        assertEquals(100f, checkNotNull(state.beatsPerMinute).bpm, 0.01f)
        assertEquals(RATE * 12 / 10 % (RATE * 6 / 10), lines(id)!!.first())
        val asked = beats.markedCalls.size
        tracks.setOnly(true)
        assertEquals(asked, beats.markedCalls.size)
    }

    @Test
    fun theLinesOfMarksComeBeforeThoseOfAMatchAndTheOtherTrackGivesTheLikelyBeat() {
        val (guitar, sax) = openBoth()
        mark(1.0, 3.0)
        // 2 s at the 100 BPM of the guitar: 3 beats of 2/3 s, and 90 BPM.
        assertEquals(0.6, beats.markedCalls.last().second, 1e-6)
        tracks.match()
        run()
        assertEquals(listOf(sax), (match.said as MatchSaid.Done).matched)
        val bpm = checkNotNull(state.beatsPerMinute)
        assertEquals(100f, checkNotNull(bpm.referenceBpm), 0.01f)
        assertEquals(guitar, bpm.reference)
        assertTrue(bpm.asReference)
        val before = lines(sax)
        mark(3.7)
        assertTrue("the marks' own, as they are now", lines(sax) != before)
        assertNull("what was matched before the mark is gone", match.matched[PartId(sax)])
    }

    @Test
    fun theStateSaysWhereToMarkAndHowUnevenThePlayingIs() {
        openSax()
        beats.markedAnswer = { MarkedLines(it.beats, 4.0, it.next, 0.05, 110.0, 130.0) }
        mark(1.0, 1.5)
        val two = checkNotNull(state.marking)
        assertEquals(4 * SECOND, two.unsure)
        assertNotNull(two.next)
        assertEquals(1, two.beats)
        assertNull("two marks say nothing of the playing", state.beatsPerMinute!!.slowest)
        mark(2.0)
        assertEquals(110f, state.beatsPerMinute!!.slowest!!, 0.01f)
        assertEquals(130f, state.beatsPerMinute!!.fastest!!, 0.01f)
        beats.markedAnswer = { MarkedLines(it.beats, null, it.next, 0.01, 110.0, 130.0) }
        mark(2.5)
        assertNull("near enough to its lines", state.beatsPerMinute!!.slowest)
        assertNull(state.marking!!.unsure)
    }

    @Test
    fun aMatchThatChangesNothingLeavesThePlaceForTheNextMark() {
        val (_, sax) = openBoth()
        mark(1.0, 1.5)
        beats.answer = { _, _, _ -> null }
        tracks.match()
        run()
        assertEquals(listOf(sax), (match.said as MatchSaid.Done).noBeat)
        assertNotNull(state.marking!!.next)
    }

    @Test
    fun noPlaceIsNamedAfterAMatchUntilTheMarksChange() {
        openBoth()
        mark(1.0, 1.5)
        assertNotNull(state.marking!!.next)
        tracks.match()
        run()
        assertNull(state.marking!!.next)
        mark(2.0)
        assertNotNull(state.marking!!.next)
    }

    @Test
    fun matchTakesTheBeatsOfTheMarksOfBothTracks() {
        beats.noBeat.add(recording(GUITAR).file)
        val (guitar, sax) = openBoth()
        mark(1.0, 1.5)
        tracks.choose(guitar)
        mark(1.0, 1.6)
        tracks.choose(sax)
        tracks.match()
        run()
        assertEquals(guitar, match.reference)
        assertEquals(listOf(sax), (match.said as MatchSaid.Done).matched)
        // The guitar at 100 BPM, the sax at 120.
        assertEquals(8_333, track(sax).tempo)
        assertNull(state.marking!!.next)
        tracks.choose(guitar)
        assertNull("the reference was part of the match too", state.marking!!.next)
    }

    @Test
    fun matchChangesNoTempoWithOneMarkAndNoFoundBeat() {
        val (_, sax) = openBoth()
        mark(1.0)
        tracks.match()
        run()
        assertEquals(listOf(sax), (match.said as MatchSaid.Done).onBeat)
        assertEquals(10_000, track(sax).tempo)
    }

    @Test
    fun marksAreSavedWithTheProjectAndAChangedOneMakesItUnsaved() {
        openSax()
        mark(1.0, 1.5)
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        assertTrue(!state.unsaved)
        mark(2.0)
        assertTrue(state.unsaved)
        tracks.save()
        run()
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()
        openTempo()
        assertEquals(frames(1.0, 1.5, 2.0), current.marks)
        assertEquals(BeatsPerMinute(120f), state.beatsPerMinute)
        assertTrue(!state.unsaved)
    }

    @Test
    fun saveThisSoundKeepsTheMarksWhereTheyAreHeardAndUndoBringsThemBack() {
        openSax()
        mark(1.8)
        tracks.setTempo(9_000)
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        tracks.saveSound(replace = true, copyName = "")
        run()
        assertEquals("2 s of the sound that was written", frames(2.0), current.marks)
        assertEquals(listOf(2 * SECOND), current.heardMarks().map { it.ticks })
        undo()
        assertEquals(frames(1.8), current.marks)
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.roundToLong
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
 * **Split here**, **Join** and the sections in the window, with fakes (ADR 0023). Every recording is 10 s. The fake
 * engine gives the guitar 100 BPM and no clear beat to the sax.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SplitTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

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

    private fun tap(seconds: Double) {
        tracks.tap((seconds * SECOND).toLong())
        run()
    }

    private fun mark(vararg seconds: Double) {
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

    private fun joinAt(seconds: Double) {
        tap(seconds)
        tracks.joinHere()
        run()
    }

    private fun frames(vararg seconds: Double) = seconds.map { (it * RATE).roundToLong() }

    private fun starts() = current.sections.map { it.start }

    private fun program() = programOf(state.tracks, current, only = false, selection = null)

    private fun setTempo(seconds: Double, tempo: Int) {
        tap(seconds)
        tracks.setTempo(tempo)
        run()
    }

    @Test
    fun aSplitAddsItsMarkInOneStepAndChangesNothingThatIsHeard() {
        val id = openSax()
        val before = program()
        val written = engine.writes.size
        splitAt(4.0)
        assertEquals(frames(4.0), current.marks)
        assertEquals(frames(4.0), starts())
        assertEquals(before, program())
        assertEquals("the section that starts at the cursor", 1, state.section)
        undo()
        assertEquals(emptyList<Long>(), current.marks)
        assertEquals(emptyList<Long>(), starts())
        assertEquals(id, current.id)

        // On a mark, its place is taken, not that of the cursor.
        mark(6.0)
        splitAt(6.004)
        assertEquals(frames(6.0), current.marks)
        assertEquals(frames(6.0), starts())
        joinAt(6.0)
        assertEquals(emptyList<Long>(), starts())
        assertEquals("the mark stays", frames(6.0), current.marks)
        assertEquals(before, program())
        assertEquals("no sample", written, engine.writes.size)
    }

    @Test
    fun aSplitNeedsTwoSecondsOnBothSidesAndSilence() {
        openSax()
        for (none in listOf(0.0, 1.99, 8.01, 10.0)) {
            assertNull("$none", state.splitPlace((none * SECOND).toLong()))
        }
        splitAt(5.0)
        for (none in listOf(3.01, 5.0, 6.99)) {
            assertNull("$none", state.splitPlace((none * SECOND).toLong()))
        }
        assertNotNull(state.splitPlace(3 * SECOND))
        assertNotNull(state.splitPlace(7 * SECOND))

        tap(2.0)
        play()
        tracks.splitHere()
        tracks.joinHere()
        run()
        assertEquals(frames(5.0), starts())
        assertNull(state.splitPlace(cursor))
    }

    @Test
    fun joinIsOfTheSectionThatStartsAtTheCursorAndRemoveMarkJoinsToo() {
        openSax()
        splitAt(3.0)
        splitAt(6.0)
        assertNull(state.joinsWith(4 * SECOND))
        assertEquals(1, state.joinsWith(3 * SECOND))
        assertEquals(2, state.joinsWith(6 * SECOND))
        joinAt(6.0)
        assertEquals(frames(3.0), starts())
        assertEquals(frames(3.0, 6.0), current.marks)
        tap(3.0)
        tracks.removeMark(checkNotNull(state.markAt(cursor)))
        run()
        assertEquals(emptyList<Long>(), starts())
        assertEquals(frames(6.0), current.marks)
        undo()
        assertEquals(frames(3.0), starts())
        assertEquals(frames(3.0, 6.0), current.marks)
    }

    @Test
    fun theBpmAndOriginalTempoAreThoseOfTheSectionAtTheCursor() {
        val id = openSax()
        mark(0.6, 1.2)
        mark(5.6, 6.4)
        splitAt(4.8)
        tap(1.0)
        assertEquals(0, state.section)
        assertEquals(100f, checkNotNull(state.tempoBpm), 0.01f)
        tap(7.0)
        assertEquals(1, state.section)
        assertEquals(2, checkNotNull(state.sectionNumber).number)

        tracks.setTempo(8_000)
        run()
        assertEquals(10_000, current.tempo)
        assertEquals(listOf(8_000), current.sections.map { it.tempo })
        assertEquals(60f, checkNotNull(state.tempoBpm), 0.01f)
        assertEquals(setOf(PartId(id, 1)), state.sectionsByHand)
        assertEquals(setOf(id), state.byHand)
        setTempo(1.0, 12_000)
        assertEquals(12_000, current.tempo)
        assertEquals(setOf(PartId(id, 0), PartId(id, 1)), state.sectionsByHand)
        // The second one starts where the first one ends.
        val parts = current.parts()
        assertEquals(current.ticksAt(parts[1].first), parts[1].track.start)
        assertEquals(4 * SECOND, parts[1].track.start)

        tap(7.0)
        tracks.setTempo(10_000)
        run()
        assertEquals(listOf(10_000), current.sections.map { it.tempo })
        undo()
        undo()
        assertEquals(10_000, current.tempo)
        assertEquals(setOf(PartId(id, 1)), state.sectionsByHand)
    }

    @Test
    fun whatIsSetByHandFollowsItsSectionThroughSplitsAndJoins() {
        val id = openSax()
        mark(3.0, 3.5, 7.0, 7.5)
        splitAt(5.0)
        setTempo(7.0, 9_000)
        splitAt(2.0)
        assertEquals(setOf(PartId(id, 2)), state.sectionsByHand)
        splitAt(8.0)
        assertEquals(setOf(PartId(id, 2), PartId(id, 3)), state.sectionsByHand)
        joinAt(2.0)
        assertEquals(setOf(PartId(id, 1), PartId(id, 2)), state.sectionsByHand)
    }

    @Test
    fun eachSectionHasTheLinesAndTheMarksOfItsOwn() {
        val id = openSax()
        mark(0.6, 1.2)
        mark(5.6, 6.4)
        beats.neighbors.clear()
        beats.markedCalls.clear()
        splitAt(4.8)
        val marked = checkNotNull(state.match).marked
        assertEquals(setOf(PartId(id), PartId(id, 1)), marked.keys)
        // The one with the two nearest marks as a sound of its own, the other beside it, with its period.
        val first = beats.markedCalls.indexOfFirst { it.first.first() == 0.6 }
        assertEquals(false, beats.neighbors[first])
        val second = beats.markedCalls.indexOfLast { it.first.first() == 0.0 }
        assertEquals(true, beats.neighbors[second])
        assertEquals(0.6, beats.markedCalls[second].second, 1e-6)

        val lines = checkNotNull(state.linesOf(id)).frames.toList()
        assertEquals("in order, each once", lines.distinct().sorted(), lines)
        // Every 0.6 s to the split, then every 0.8 s from it.
        assertEquals(frames(4.2, 4.8, 5.6, 6.4), lines.filter { it >= 4 * RATE && it < 7 * RATE })
        tap(1.0)
        assertEquals(100f, checkNotNull(state.tempoBpm), 0.01f)
        tap(9.0)
        assertEquals(75f, checkNotNull(state.tempoBpm), 0.01f)
        assertNotNull(state.marking)
        assertNotNull(state.beatsPerMinute)
    }

    @Test
    fun aFoundBeatGivesEachSectionItsLinesAndACountIsOfAllOfThem() {
        val id = openSound(recording(GUITAR))
        openTempo()
        splitAt(4.8)
        // Each from the mark at the split: every 0.6 s, each line once.
        assertEquals((0L..16).map { it * RATE * 3 / 5 }, checkNotNull(state.linesOf(id)).frames.toList())
        setTempo(7.0, 8_000)
        assertEquals(80f, checkNotNull(state.tempoBpm), 0.01f)
        tracks.countBeats(double = false)
        run()
        assertEquals(40f, checkNotNull(state.tempoBpm), 0.01f)
        // Every other beat, from the first line of each section.
        assertEquals(frames(0.0, 1.2, 2.4, 3.6, 4.8, 6.0, 7.2, 8.4, 9.6), checkNotNull(state.linesOf(id)).frames.toList())
        val sax = addTracks(recording(SAX)).single()
        tracks.choose(sax)
        openTempo()
        splitAt(5.0)
        assertEquals("no clear beat in any section", 0, checkNotNull(state.linesOf(sax)).frames.size)
    }

    @Test
    fun aTrackWithSectionsIsMatchedByPartAndCanBeTheReference() {
        val (guitar, sax) = openBoth()
        mark(0.5, 1.0, 1.5)
        splitAt(5.0)
        assertTrue(state.canMatch && !state.canEvenBeats)
        tracks.match()
        tracks.evenBeats()
        run()
        assertEquals(listOf(sax), (checkNotNull(state.match).said as MatchSaid.Done).matched)
        assertEquals("by section", 1, beats.sectionMatches.size)
        assertEquals(2, beats.sectionMatches.single().second.size)
        assertTrue(current.evening.isEmpty())

        // Not sure: nothing changes, and neither section is placed.
        beats.sectionsAnswer = { null }
        val before = current
        tracks.match()
        run()
        assertEquals(before, current)
        assertEquals(listOf(sax), (checkNotNull(state.match).said as MatchSaid.Done).noBeat)
        assertEquals(setOf(PartId(sax), PartId(sax, 1)), checkNotNull(state.match).unsure)
        beats.sectionsAnswer = { it }

        tracks.closeTool()
        tracks.choose(guitar)
        openTempo()
        tracks.setReference(sax)
        run()
        assertEquals("it can be the reference", sax, checkNotNull(state.match).reference)
        tracks.match()
        run()
        assertEquals(listOf(guitar), (checkNotNull(state.match).said as MatchSaid.Done).matched)
        assertEquals("the reference goes by section", 2, beats.sectionMatches.last().first.size)
        assertEquals(1, beats.sectionMatches.last().second.size)
    }

    @Test
    fun aReferenceChosenBeforeItWasSplitStaysTheReference() {
        val (guitar, sax) = openBoth()
        mark(0.5, 1.0, 1.5)
        tracks.closeTool()
        tracks.choose(guitar)
        openTempo()
        tracks.setReference(sax)
        tracks.closeTool()
        tracks.choose(sax)
        openTempo()
        splitAt(5.0)
        tracks.closeTool()
        tracks.choose(guitar)
        openTempo()
        assertEquals(sax, checkNotNull(state.match).reference)
        tracks.match()
        run()
        assertEquals(listOf(guitar), (checkNotNull(state.match).said as MatchSaid.Done).matched)
    }

    @Test
    fun aDraggedStartGoesWithItsMarkAndPassesNoOther() {
        openSax()
        splitAt(3.0)
        splitAt(6.0)
        val written = engine.writes.size
        tracks.moveMark(3 * RATE, 4 * RATE)
        assertEquals(frames(4.0, 6.0), starts())
        assertEquals(frames(4.0, 6.0), current.marks)
        tracks.moveMark(4 * RATE, 9 * RATE)
        assertEquals(frames(5.85, 6.0), starts())
        assertEquals(frames(5.85, 6.0), current.marks)
        assertEquals("no sample", written, engine.writes.size)
        undo()
        assertEquals(frames(4.0, 6.0), starts())
    }

    @Test
    fun aDraggedStartDoesNotPassOneThatIsCutAway() {
        openSax()
        splitAt(3.0)
        splitAt(6.0)
        tracks.closeTool()
        tracks.select(FrameRange(5 * RATE, 7 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        // The second start is in the sound that was cut: the first one goes no further than the cut.
        tracks.moveMark(3 * RATE, 8 * RATE)
        assertEquals(6 * RATE, starts()[1])
        assertEquals(5 * RATE - 1, starts()[0])
    }

    @Test
    fun aMarkThatReplacesAStartTakesItOver() {
        openSax()
        splitAt(5.0)
        mark(5.1)
        assertEquals(frames(5.1), current.marks)
        assertEquals(frames(5.1), starts())
        undo()
        assertEquals(frames(5.0), current.marks)
        assertEquals(frames(5.0), starts())
    }

    @Test
    fun aJoinThatWouldEndAfter31MinutesKeepsTheMarkAndSaysSo() {
        engine.numFrames = 100 * RATE
        openSax()
        // Uneven, so that the evened track cannot get as fast as its second section.
        mark(1.0, 2.0, 3.0, 4.3)
        tracks.evenBeats()
        run()
        splitAt(6.0)
        setTempo(50.0, 15_000)
        tracks.moveTo(current.id, TimeLine.LONGEST)
        run()
        val before = current
        assertEquals(TimeLine.LONGEST, before.end)
        assertEquals("the case that joined() leaves", before, before.joined(1))
        val start = before.sections.single().start
        tap(before.parts()[1].track.start.toDouble() / SECOND)
        tracks.removeMark(start)
        run()
        assertEquals(before, current)
        assertEquals(EvenSaid.NoRoom(current.id), state.evenSaid)
        tracks.joinHere()
        run()
        assertEquals(before, current)
    }

    @Test
    fun aPlaceOfASectionOfAnEvenedTrackIsOnTheMapOfTheWholeTrack() {
        openSax()
        mark(0.5, 1.0, 1.52, 2.0, 2.47, 3.0)
        mark(6.0, 6.5)
        tracks.evenBeats()
        run()
        assertTrue(current.evening.isNotEmpty())
        splitAt(5.0)
        setTempo(1.0, 9_137)
        tap(7.0)
        val part = current.parts()[1]
        val next = checkNotNull(checkNotNull(state.marking).next)
        val place = checkNotNull(checkNotNull(state.match).marked[part.id]?.next)
        val frame = part.first + part.track.speedMap.unevened((place * RATE).toLong())
        assertEquals(current.ticksAt(frame).toDouble(), next.toDouble(), SECOND / RATE.toDouble())
    }

    @Test
    fun saveThisSoundForgetsWhatWasSetByHandAndUndoBringsItBack() {
        val id = twoSections(7.0)
        tracks.setTempo(9_000)
        run()
        assertEquals(setOf(PartId(id, 1)), state.sectionsByHand)
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        assertTrue(state.canSaveSound)
        tracks.saveSound(true, tracks.proposedCopyName())
        run()
        assertEquals("Jam", state.savedAs)
        assertEquals("its sections are numbered anew", emptySet<PartId>(), state.sectionsByHand)
        undo()
        assertEquals(setOf(PartId(id, 1)), state.sectionsByHand)
    }

    /** The seconds from [from] to [to], once more after themselves; the Tempo tool stays open. */
    private fun repeated(from: Double, to: Double) {
        tracks.closeTool()
        tracks.select(FrameRange((from * RATE).toLong(), (to * RATE).toLong()))
        tracks.openRepeat()
        tracks.setCopies(1)
        tracks.closeTool()
        run()
        openTempo()
    }

    /** A track split at 5 s with marks on both sides, the cursor [at] these seconds. */
    private fun twoSections(at: Double): Int {
        val id = openSax()
        mark(0.6, 1.2)
        mark(6.0, 6.6)
        splitAt(5.0)
        tap(at)
        return id
    }

    @Test
    fun aHeldButtonStaysOnItsSectionAndIsOneStep() {
        twoSections(4.8)
        repeat(8) {
            tracks.stepTempo(faster = true, goesOn = it > 0)
            run()
            assertEquals("press $it", 0, state.section)
        }
        assertEquals(10_000, current.sections.single().tempo)
        assertTrue(current.tempo > 10_500)
        undo()
        assertEquals(10_000, current.tempo)
    }

    @Test
    fun tapsAndATypedBpmLeaveTheCursorOnItsPlaceOfTheRecording() {
        twoSections(4.8)
        val frame = current.frameAt(cursor)
        repeat(8) {
            tracks.stepTempo(faster = true, goesOn = false)
            run()
        }
        assertEquals(0, state.section)
        assertEquals(10_000, current.sections.single().tempo)
        assertEquals(frame.toDouble(), current.frameAt(cursor).toDouble(), 1.0)
        tracks.setTempo(7_000)
        run()
        assertEquals(frame.toDouble(), current.frameAt(cursor).toDouble(), 1.0)
        tracks.setTempo(15_000)
        run()
        assertEquals(0, state.section)
        // Just before the next section, where the sound gets shorter than the cursor's tolerance.
        tracks.setTempo(10_000)
        run()
        tracks.tap(5 * SECOND - SECOND / 170)
        run()
        assertEquals(0, state.section)
        tracks.setTempo(15_000)
        run()
        assertEquals(0, state.section)
    }

    @Test
    fun whilePlayingAHeldButtonKeepsItsSectionAndTheSoundDoesNotJump() {
        twoSections(4.0)
        play()
        tracks.stepTempo(faster = true, goesOn = false)
        run()
        assertEquals("not moved", 4 * SECOND, cursor)
        // The sound goes on into the next section.
        tracks.tap(7 * SECOND)
        run()
        assertEquals(1, state.section)
        tracks.stepTempo(faster = true, goesOn = true)
        run()
        assertEquals(7 * SECOND, cursor)
        assertEquals(10_000, current.sections.single().tempo)
        undo()
        assertEquals(10_000, current.tempo)
    }

    @Test
    fun aSectionHeardInTwoRunsHasItsMarksFromBoth() {
        engine.numFrames = 12 * RATE
        val id = openSax()
        splitAt(5.0)
        repeated(3.0, 6.0)
        assertEquals(listOf(0, 1, 0, 1), current.heardSections().map { it.n })
        // All in the second run of the second section: 7.4, 8 and 8.6 s of the recording.
        mark(10.4, 11.0, 11.6)
        tap(12.0)
        val bpm = checkNotNull(state.tempoBpm)
        assertTrue(checkNotNull(state.marking).beats > 0)
        val lines = checkNotNull(state.linesOf(id)).frames.toList()
        assertTrue("on the marks", lines.containsAll(current.marks.drop(1)))
        assertTrue("in the first run too", lines.any { it >= 5 * RATE && it < 6 * RATE })
        tap(5.5)
        assertEquals(1, state.section)
        assertEquals(bpm, checkNotNull(state.tempoBpm), 0f)
        tracks.setTempo(9_000)
        run()
        assertEquals(9_000, current.sections.single().tempo)
        val next = state.marking?.next
        assertTrue(next == null || current.sectionAt(next) == 1)
    }

    @Test
    fun splitHereKeepsTwoSecondsInEveryCopy() {
        openSax()
        repeated(0.0, 4.0)
        // 1 s and 5 s are one frame of the recording.
        assertNull(state.splitPlace(SECOND))
        assertNull(state.splitPlace(5 * SECOND))
        assertNotNull(state.splitPlace(6 * SECOND))
        splitAt(6.0)
        assertEquals(frames(2.0), starts())
        assertEquals(listOf(0, 1, 0, 1), current.heardSections().map { it.n })
    }

    @Test
    fun splitHereIsDisabledWhereItWouldChangeNothing() {
        openSax()
        mark(0.0)
        repeated(0.0, 4.0)
        assertNull(state.splitPlace(4 * SECOND))
    }

    @Test
    fun oneTapOfCountDoubleMovesEverySectionByOneStep() {
        val (_, sax) = openBoth()
        // The second section is found in half as many beats as the first: beside the guitar, it is shown doubled.
        beats.markedAnswer = { marked ->
            val lines = marked.beats.strongest
            if (lines.frames.none { it == 7 * RATE * 9 / 10 }) {
                marked
            } else {
                val half = BeatLines(lines.frames.filterIndexed { i, _ -> i % 2 == 0 }.toLongArray(), lines.bpm / 2)
                MarkedLines(
                    FoundBeats(marked.beats.grids, half), marked.unsure, marked.next, marked.apart, marked.slowest,
                    marked.fastest,
                )
            }
        }
        mark(0.6, 1.2)
        mark(5.7, 6.3)
        splitAt(5.0)
        fun bpm(seconds: Double): Float {
            tap(seconds)
            return checkNotNull(state.tempoBpm)
        }
        for (from in listOf(1.0, 7.0)) {
            val before = bpm(1.0) to bpm(7.0)
            tap(from)
            tracks.countBeats(double = true)
            run()
            assertEquals("from $from", before.first * 2, bpm(1.0), 0.01f)
            assertEquals("from $from", before.second * 2, bpm(7.0), 0.01f)
            undo()
        }
        assertEquals(sax, current.id)
    }

    /** Starts in order, each on a mark, and every section starts where the one before ends. */
    private fun assertSound(said: String) {
        for (track in state.tracks) {
            val starts = track.sections.map { it.start }
            assertEquals("$said: in order", starts.distinct().sorted(), starts)
            assertTrue("$said: inside", starts.all { it > 0 && it < track.recordedFrames })
            assertTrue("$said: on marks $starts ${track.marks}", track.marks.containsAll(starts))
            val heard = track.heardSections()
            assertEquals("$said: from the start", 0L, heard.first().first)
            assertEquals("$said: to the end", track.numFrames, heard.last().end)
            assertTrue("$said: no gap", heard.zipWithNext().all { (a, b) -> a.end == b.first })
            for (part in track.parts()) {
                assertEquals("$said: ${part.id}", track.ticksAt(part.first), part.track.start)
            }
        }
    }

    @Test
    fun noStartPassesAnotherAndThereIsNoGapThroughDragsCutsCopiesAndUndo() {
        engine.numFrames = 30 * RATE
        var splits = 0
        var drags = 0
        for (seed in 0 until 40) {
            val random = Random(seed)
            if (seed == 0) {
                openSax()
            } else {
                while (state.canUndo) {
                    undo()
                }
                openTempo()
            }
            repeat(60) { step ->
                val said = "seed $seed, step $step"
                if (state.tool != Tool.Tempo) {
                    openTempo()
                }
                val length = current.end
                val frame = { random.nextLong(current.recordedFrames) }
                when (random.nextInt(10)) {
                    0, 1 -> {
                        val count = current.sections.size
                        splitAt(random.nextLong(length).toDouble() / SECOND)
                        splits += current.sections.size - count
                    }
                    2, 3 -> current.sections.randomOrNull(random)?.let {
                        val to = if (random.nextBoolean()) frame() else it.start + random.nextLong(-RATE, RATE)
                        val from = current.heardMarks().firstOrNull { mark -> mark.mark == it.start }
                        val count = current.sections.size
                        // As the screen drags it: to where the finger is, on the time line.
                        val there = from?.let { held ->
                            current.draggedMark(it.start, held.ticks, current.ticksAt(to.coerceAtLeast(0))).mark
                        }
                        val before = current.sections
                        tracks.moveMark(it.start, if (random.nextBoolean()) to else there ?: to)
                        drags += if (current.sections != before) 1 else 0
                        assertEquals(said, count, current.sections.size)
                    }
                    4 -> mark(random.nextLong(length).toDouble() / SECOND)
                    5 -> current.marks.randomOrNull(random)?.let { tracks.removeMark(it) }
                    6, 7 -> {
                        tracks.closeTool()
                        val from = random.nextLong(current.numFrames - RATE)
                        tracks.select(FrameRange(from, from + random.nextLong(RATE / 2, RATE * 4)
                            .coerceAtMost(current.numFrames - from)))
                        if (random.nextBoolean()) {
                            tracks.apply(EditKind.Cut)
                        } else {
                            tracks.openRepeat()
                            tracks.setCopies(1)
                            tracks.closeTool()
                        }
                        run()
                    }
                    8 -> setTempo(random.nextLong(length).toDouble() / SECOND, random.nextInt(7_000, 15_001))
                    else -> if (state.canUndo) {
                        undo()
                    }
                }
                run()
                assertSound(said)
            }
        }
        // The steps did what they are there for.
        assertTrue("$splits splits, $drags drags", splits > 100 && drags > 100)
    }
}

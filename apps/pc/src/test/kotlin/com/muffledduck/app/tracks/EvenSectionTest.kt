package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.ui.tracks.evenForms
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()
private const val FRAME = SECOND / RATE

/** The speed map joins two points under 0.05 s apart, as a mark and a split after it can be: 5 ms, in frames. */
private const val JOINED = 240

/** 12.5 ms in frames. */
private const val SPLICED = 600

/**
 * **Even out** and **As played** of one section (ADR 0023). The beats of marks are those of the real library; no sound
 * has a found beat. The recording is 40 s, and its sections are those that **Split here** makes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvenSectionTest private constructor(private val window: TestWindow) : TrackWindow by window {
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
        writeRecordings(SAX)
        engine.numFrames = 40 * RATE
        startApp(withProjects = true, beatEngine = beats)
        run()
        openSound(recording(SAX))
        openTempo()
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun tap(seconds: Double) {
        tracks.tap((seconds * SECOND).roundToLong())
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

    /** The cursor in the section [n], where it is heard first. */
    private fun go(n: Int) {
        val run = current.heardSections().first { it.n == n }
        tracks.tap(current.ticksAt((run.first + run.end) / 2))
        run()
        assertEquals(n, state.section)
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

    /** When the marks are heard that are of the frames of the recording from [from] to [to]. */
    private fun heard(from: Double, to: Double): List<Long> =
        current.heardMarks().filter { it.mark in (from * RATE).toLong()..(to * RATE).toLong() }.map { it.ticks }

    private fun gaps(times: List<Long>): List<Double> = times.zipWithNext { a, b -> (b - a).toDouble() / SECOND }

    private fun assertEven(times: List<Long>) {
        val gaps = gaps(times)
        assertTrue(gaps.toString(), gaps.max() - gaps.min() < 0.0005)
    }

    private fun assertSame(expected: List<Long>, actual: List<Long>) {
        assertEquals("$expected, $actual", expected.size, actual.size)
        expected.zip(actual).forEach { (a, b) -> assertTrue("$expected, $actual", abs(a - b) <= FRAME) }
    }

    /** Two sections split at 10 s, both played unevenly, in beats of 1 s and of 0.8 s. */
    private fun twoSections() {
        mark(1.0, 2.0, 3.05, 4.0, 4.93, 6.0, 7.0, 8.02, 9.0)
        splitAt(10.0)
        mark(10.8, 11.6, 12.47, 13.2, 14.0, 14.75, 15.6, 16.4)
    }

    @Test
    fun evenOutOfASectionThatAnotherFollowsKeepsItsEndsAndTheNextOnes() {
        twoSections()
        go(0)
        assertTrue(state.canEvenBeats)
        assertFalse(state.evened)
        val track = current
        val before = program()
        val bpm = checkNotNull(state.tempoBpm)
        val first = heard(0.0, 10.0)
        val second = heard(10.5, 40.0)

        even()

        assertTrue(state.evened)
        assertFalse(state.marksChanged)
        assertNull(state.evenSaid)
        assertEquals(track.sections, current.sections)
        assertEquals(track.marks, current.marks)
        assertEquals(track.start, current.start)
        val now = heard(0.0, 10.0)
        assertSame(listOf(first.first(), first.last()), listOf(now.first(), now.last()))
        assertEven(now)
        assertSame(second, heard(10.5, 40.0))
        assertEquals(bpm, checkNotNull(state.tempoBpm), bpm / 100)
        go(1)
        assertFalse(state.evened)
        assertFalse(state.canPlayAsPlayed)

        go(0)
        asPlayed()
        assertFalse(state.evened)
        assertEquals(before, program())
        assertEquals(track, current)
        undo()
        assertTrue(state.evened)
        undo()
        assertEquals(track, current)
        assertEquals(before, program())
    }

    @Test
    fun theLastSectionIsEvenedOnTheAverageFromItsFirstMark() {
        twoSections()
        go(1)
        val track = current
        val bpm = checkNotNull(state.tempoBpm)
        val first = heard(0.0, 9.5)
        val split = heard(10.0, 10.0)

        even()

        assertTrue(state.evened)
        assertEquals(track.start, current.start)
        assertSame(first, heard(0.0, 9.5))
        assertSame(split, heard(10.0, 10.0))
        assertEven(heard(10.0, 40.0))
        assertEquals("the average", bpm, checkNotNull(state.tempoBpm), 0.001f)
        go(0)
        assertFalse(state.evened)
    }

    @Test
    fun asPlayedTakesBackOneSectionAndKeepsTheSpeedsOfTheOthers() {
        twoSections()
        val track = current
        go(1)
        even()
        go(0)
        even()
        val both = current
        val first = heard(0.0, 10.0)

        go(1)
        asPlayed()
        assertFalse(state.evened)
        assertSame(first, heard(0.0, 10.0))
        assertEven(heard(0.0, 10.0))
        go(0)
        assertTrue(state.evened)

        undo()
        assertEquals(both, current)
        asPlayed()
        assertEven(heard(10.0, 40.0))
        go(1)
        asPlayed()
        assertEquals(track, current)
    }

    @Test
    fun aTempoASplitAndAJoinKeepTheSectionEven() {
        twoSections()
        go(0)
        even()

        tracks.setTempo(8_000)
        run()
        assertEven(heard(0.0, 10.0))
        assertTrue(state.evened)

        splitAt(current.ticksAt(5 * RATE).toDouble() / SECOND)
        assertEquals(2, current.sections.size)
        for (n in 0..1) {
            go(n)
            assertTrue("$n", state.evened)
        }
        go(2)
        assertFalse(state.evened)

        // The half that is taken back leaves the other one as it is.
        val kept = heard(0.0, 4.5)
        go(1)
        asPlayed()
        assertSame(kept, heard(0.0, 4.5))
        go(1)
        assertFalse(state.evened)
        go(0)
        assertTrue(state.evened)
        tracks.tap(current.ticksAt(current.sections.first().start))
        tracks.joinHere()
        run()
        assertTrue(state.evened)
        assertTrue(state.marksChanged)
    }

    @Test
    fun aPartOfASectionOutOfItsLimitsChangesNothingAndIsNamed() {
        mark(1.0, 2.0, 3.0)
        splitAt(8.0)
        go(1)
        tracks.setTempo(14_000)
        run()
        val from = current.ticksAt(9 * RATE).toDouble() / SECOND
        mark(from + 1, from + 1.5, from + 2, from + 2.6, from + 3.1, from + 3.6)
        go(1)
        val track = current

        even()

        assertEquals(track, current)
        val out = state.evenSaid as EvenSaid.OutOfRange
        assertEquals(from + 2.3, out.at.toDouble() / SECOND, 0.05)
    }

    @Test
    fun evenOutRefusedInASectionNeverEvenedIsNotSaidToBeDoneAgainWhereAnotherOneIsEvened() {
        mark(1.0, 2.0, 3.05)
        splitAt(8.0)
        go(0)
        even()
        go(1)
        tracks.setTempo(14_000)
        run()
        val from = current.ticksAt(9 * RATE).toDouble() / SECOND
        mark(from + 1, from + 1.5, from + 2, from + 2.6, from + 3.1, from + 3.6)
        go(1)

        even()

        assertNotNull(state.evenSaid as EvenSaid.OutOfRange)
        val line = evenForms(state).single()
        assertTrue(line, "Even out again" !in line)
        go(0)
        assertTrue(state.evened)
    }

    /** A tone with a click every 0.7 s, 40 s long, as the file of the recording. */
    private fun sound(): File {
        val frames = 40 * RATE.toInt()
        val bytes = ByteBuffer.allocate(44 + 3 * frames).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + 3 * frames).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE.toInt())
        bytes.putInt(3 * RATE.toInt()).putShort(3).putShort(24).put("data".toByteArray()).putInt(3 * frames)
        repeat(frames) {
            val t = 2 * PI * it / RATE
            val click = if (it % (RATE * 7 / 10) < RATE / 500) 0.5 else 0.0
            val value = ((0.2 * sin(220 * t) + 0.1 * sin(331 * t) + click) * 8_388_607).roundToInt()
            bytes.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
        }
        return File(folder, "tones.wav").apply { writeBytes(bytes.array()) }
    }

    /** The current track as the real library writes it: its samples, 3 bytes each. */
    private fun written(file: File): ByteArray {
        val track = current.copy(recording = current.recording.copy(file = file))
        val target = File(folder, "mix")
        val program = checkNotNull(programOf(listOf(track), track, only = false, selection = null))
        val writing = checkNotNull(NativeTrackEngine().write(program, target, false))
        var step = writing.step()
        while (step == MixStep.More) {
            step = writing.step()
        }
        assertEquals(MixStep.Done, step)
        writing.close()
        return target.readBytes().copyOfRange(44, target.length().toInt())
    }

    @Test
    fun theSectionsBesideAreWrittenWithTheSameSamples() {
        val file = sound()
        twoSections()
        splitAt(20.0)
        mark(22.0, 24.0, 26.1, 28.0)
        val before = written(file)
        val bounds = current.heardSections().map { 3 * TimeLine.frames(current.ticksAt(it.first), RATE.toInt()).toInt() }
        go(1)
        even()
        assertTrue(state.evened)
        val after = written(file)
        assertEquals(before.size.toDouble(), after.size.toDouble(), 3.0)
        assertFalse(before.copyOfRange(bounds[1], bounds[2]).contentEquals(after.copyOfRange(bounds[1], bounds[2])))
        assertArrayEquals(before.copyOfRange(0, bounds[1]), after.copyOfRange(0, bounds[1]))
        // After it the splices can leave the sound up to 12.5 ms early or late (ADR 0022), the same samples.
        val from = bounds[2] + 3 * SPLICED
        val length = before.size - from - 3 * SPLICED
        val kept = after.copyOfRange(from, from + length)
        assertTrue((-SPLICED..SPLICED).any { kept.contentEquals(before.copyOfRange(from + 3 * it, from + 3 * it + length)) })
    }

    /** Every pair of nodes at 70 to 150% of the recording, with a frame for what was rounded. */
    private fun assertWithinLimits(what: String) {
        val nodes = current.speedMap.nodes
        for (i in 2 until nodes.size step 2) {
            val sound = nodes[i] - nodes[i - 2]
            val heard = nodes[i + 1] - nodes[i - 1]
            assertTrue("$what: $sound in $heard", (heard - 1) * 7_000 <= sound * 10_000)
            assertTrue("$what: $sound in $heard", (heard + 1) * 15_000 >= sound * 10_000)
        }
        assertTrue(what, current.end <= TimeLine.LONGEST)
    }

    /** Of each run of a section but [n]: its number, where it starts and how long it lasts as heard. */
    private fun others(n: Int): List<Triple<Int, Long, Long>> = current.heardSections().filter { it.n != n }
        .map { Triple(it.n, current.ticksAt(it.first), current.ticks(it.end) - current.ticks(it.first)) }

    private fun someEdit(random: Random) {
        val length = current.numFrames
        val from = random.nextLong(0, length - 6 * RATE)
        tracks.closeTool()
        tracks.select(FrameRange(from, from + random.nextLong(RATE, 5 * RATE)))
        if (random.nextBoolean() && length > 25 * RATE) {
            tracks.apply(EditKind.Cut)
        } else if (length < 60 * RATE) {
            tracks.openRepeat()
            tracks.closeTool()
        }
        run()
        openTempo()
    }

    /** Where the cursor can be: the number of a section that is heard. */
    private fun someSection(random: Random): Int = current.heardSections().map { it.n }.distinct().random(random)

    private fun randomTrack(random: Random) {
        var at = 0.3
        val beat = 0.5 + random.nextDouble() * 0.3
        while (at < 39.5) {
            mark(at)
            at += beat * (0.95 + random.nextDouble() * 0.1) * (1 + random.nextInt(3))
        }
        repeat(1 + random.nextInt(3)) { splitAt(2 + random.nextDouble() * 36) }
    }

    @Test
    fun randomTracksKeepTheOtherSectionsAndGiveEverythingBack() {
        var evened = 0
        var followed = 0
        var taken = 0
        repeat(12) { seed ->
            val random = Random(seed)
            randomTrack(random)
            val marked = current.copy(sections = emptyList(), marks = emptyList())
            repeat(30) { step ->
                val what = "seed $seed, step $step"
                when (random.nextInt(9)) {
                    0 -> someEdit(random)
                    1 -> splitAt(random.nextDouble() * current.end / SECOND)
                    2 -> {
                        val starts = current.heardSections().drop(1)
                        if (starts.isNotEmpty()) {
                            tracks.tap(current.ticksAt(starts.random(random).first))
                            tracks.joinHere()
                            run()
                        }
                    }
                    3 -> {
                        go(someSection(random))
                        tracks.setTempo(random.nextInt(7_000, 15_001))
                        run()
                    }
                    else -> {
                        val n = someSection(random)
                        go(n)
                        val even = random.nextInt(3) > 0
                        if (if (even) state.canEvenBeats else state.canPlayAsPlayed) {
                            val track = current
                            val before = program()
                            val others = others(n)
                            val once = current.heardSections().count { it.n == n } == 1
                            val alone = current.sectionCount == 1
                            if (even) even() else asPlayed()
                            assertWithinLimits(what)
                            if (current != track) {
                                if (even) evened++ else taken++
                                assertEquals(what, track.sections, current.sections)
                                assertEquals(what, track.marks, current.marks)
                                assertEquals(what, n, state.section)
                                assertSpeedsOfOthers(what, n, track)
                                val heard = track.heardSections()
                                val another = heard.indexOfFirst { it.n == n } < heard.lastIndex
                                // As long as before: where the section is heard once, evened from its recording.
                                if (!alone && once && even && another && !track.evenedAt(n)) {
                                    followed++
                                    assertSameOthers(what, others, others(n))
                                }
                                undo()
                                assertEquals(what, track, current)
                                assertEquals(what, before, program())
                                if (even) even() else asPlayed()
                            }
                        }
                    }
                }
                assertWithinLimits(what)
            }
            if (seed % 2 == 0) {
                assertReadsBack("seed $seed")
            } else {
                while (state.canUndo) {
                    undo()
                }
                assertEquals("seed $seed", marked, current)
            }
            startAgain()
        }
        assertTrue("$evened $followed $taken", evened > 60 && followed > 20 && taken > 15)
    }

    /** A new window on the recording, as at the start. */
    private fun startAgain() {
        startApp(withProjects = true, beatEngine = beats)
        run()
        openSound(recording(SAX))
        openTempo()
    }

    private fun assertSameOthers(what: String, expected: List<Triple<Int, Long, Long>>, actual: List<Triple<Int, Long, Long>>) {
        assertEquals(what, expected.map { it.first }, actual.map { it.first })
        expected.zip(actual).forEach { (a, b) ->
            assertTrue("$what: $expected, $actual", abs(a.second - b.second) <= 2 * FRAME)
            assertTrue("$what: $expected, $actual", abs(a.third - b.third) <= 2 * FRAME)
        }
    }

    /** Every frame of the recording outside the section [n] has the speed that it had in [former]. */
    private fun assertSpeedsOfOthers(what: String, n: Int, former: Track) {
        val from = if (n == 0) 0 else former.sections[n - 1].start
        val to = former.sections.getOrNull(n)?.start ?: former.recordedFrames
        for (piece in EditedTime.pieces(former.recordedFrames, former.edits)) {
            val parts = listOf(
                piece.recorded to minOf(from, piece.recorded + piece.length),
                maxOf(to, piece.recorded) to piece.recorded + piece.length,
            )
            for ((first, end) in parts) {
                if (end - first < RATE / 10) {
                    continue
                }
                val a = piece.first + first - piece.recorded
                val b = piece.first + end - piece.recorded
                val was = former.speedMap.evened(b) - former.speedMap.evened(a)
                val now = current.speedMap.evened(b) - current.speedMap.evened(a)
                assertTrue("$what: $first to $end lasted $was, $now", abs(was - now) <= JOINED)
            }
        }
    }

    /** Saved and opened again, the track is the same, and *Save this sound* writes it. */
    private fun assertReadsBack(what: String) {
        val track = current
        val name = "Jam ${what.filter { it.isDigit() }}"
        if (state.project == null) tracks.save() else tracks.saveAs()
        run()
        tracks.saveNamed(name)
        run()
        assertNull(what, state.problem)
        tracks.closeTool()
        tracks.openProject(name)
        run()
        assertNull(what, state.problem)
        val read = current
        assertEquals(what, track.edits, read.edits)
        assertEquals(what, track.marks, read.marks)
        assertEquals(what, track.sections, read.sections)
        assertEquals(what, track.evening, read.evening)
        assertEquals(what, track.tempo, read.tempo)
        assertEquals(what, track.start, read.start)
        openTempo()
    }

    @Test
    fun whatWouldEndAfter31MinutesChangesNothingAndSaysSo() {
        var refused = 0
        for (marks in listOf(doubleArrayOf(12.0, 13.0, 14.0, 15.4), doubleArrayOf(12.0, 13.4, 14.4, 15.4))) {
            startAgain()
            splitAt(10.0)
            mark(*marks)
            tracks.moveTo(current.id, TimeLine.LONGEST)
            run()
            go(1)
            val track = current
            even()
            assertTrue(current.end <= TimeLine.LONGEST)
            if (current == track) {
                assertEquals(EvenSaid.NoRoom(track.id), state.evenSaid)
                refused++
            }
        }
        assertEquals("the one that would be longer", 1, refused)
    }

    @Test
    fun saveThisSoundWritesAnEvenedSectionWhereItIsHeard() {
        twoSections()
        go(0)
        even()
        go(1)
        tracks.setTempo(9_000)
        run()
        val marks = current.heardMarks().map { it.ticks }
        assertReadsBack("seed 99")
        assertTrue(state.canSaveSound)
        tracks.saveSound(true, tracks.proposedCopyName())
        run()
        assertNull(state.problem)
        assertTrue(current.evening.isEmpty())
        assertNotNull(current.sections.singleOrNull())
        assertEquals(10_000, current.tempo)
        openTempo()
        assertSame(marks, current.heardMarks().map { it.ticks })
    }
}

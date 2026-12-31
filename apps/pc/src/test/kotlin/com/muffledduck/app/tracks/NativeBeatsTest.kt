package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.pc.PcNative
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

/** Low, so that the sounds are quick to make and to analyse. */
private const val RATE = 16_000

private enum class Kind { Drums, Guitar, Bass }

/** A sound whose beats are at [first] seconds and every [period] after. */
private class Played(val samples: FloatArray, val first: Double, val period: Double) {
    val seconds: Double get() = samples.size.toDouble() / RATE
}

/**
 * The beats with the real library, on files: sounds whose beats are known are written, analysed through
 * NativeBeatEngine and matched (ADR 0019, "Tests").
 */
class NativeBeatsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = NativeBeatEngine()
    private lateinit var folder: File
    private var files = 0

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        // Loads the library, then forgets what other tests have logged.
        assertNotNull(engine.beats(FloatArray(0), RATE, emptyList()))
        PcNative.drainLog()
    }

    // ---- Rises ----

    @Test
    fun theRisesComeByStepsFromTheFileWhichStaysAsItWas() {
        val samples = clicks(listOf(1.0, 2.5, 13.0), 16.0)
        val file = write(samples, ODD_NAME)
        val before = file.readBytes()

        val search = checkNotNull(engine.open(file, RATE, samples.size.toLong()))
        val steps = mutableListOf<Int>()
        do {
            steps.add(checkNotNull(search.step()))
        } while (steps.last() < 1000 && steps.size < 100)
        val rises = search.result()
        search.close()
        search.close()

        assertEquals(4, steps.size)
        assertEquals(steps.sorted().distinct(), steps)
        assertEquals(16 * 200, rises.size)
        for (second in listOf(1.0, 2.5, 13.0)) {
            val at = (second * 200).toInt()
            val peak = (at - 20..at + 20).maxBy { rises[it] }
            assertEquals(second, peak / 200.0, 0.015)
        }
        assertArrayEquals(before, file.readBytes())
        assertNull("closed", search.step())
        assertTrue(file.delete())
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun aFileThatIsGoneOrHasChangedIsRefusedWithOneLogLineWithoutItsName() {
        val file = write(clicks(listOf(1.0), 2.0), ODD_NAME)
        for ((name, wanted) in listOf(
            File(folder, "gone $ODD_NAME.wav") to 32_000L,
            file to 31_999L,
        )) {
            val search = checkNotNull(engine.open(name, RATE, wanted))
            assertNull(search.step())
            search.close()

            val lines = log()
            assertEquals(1, lines.size)
            // On Windows the message of the error cannot hold such a path, and another class is thrown.
            val classes = setOf("WavError", "std::system_error").map { "error: rises cannot be made: $it" }
            assertTrue(lines[0], lines[0] in classes)
            assertTrue(lines[0], ODD_NAME !in lines[0] && folder.path !in lines[0])
        }
        assertNull(engine.open(file, -1, 32_000))
        assertEquals(1, log().size)
    }

    // ---- Through the edits ----

    @Test
    fun theRisesAreMovedThroughThePieces() {
        val rises = FloatArray(1000) { (it + 1).toFloat() }
        val frames = 5L * RATE

        val whole = BeatTime.through(rises, RATE, EditedTime.pieces(frames, emptyList()))
        assertArrayEquals(rises, whole, 0f)

        // A second cut out, then two copies of a second with half a second of silence before each.
        val edits = listOf(
            Edit(EditKind.Cut, FrameRange(RATE.toLong(), 2L * RATE)),
            Edit(EditKind.Repeat, FrameRange(0, RATE.toLong()), copies = 2, every = 3L * RATE / 2),
        )
        val moved = BeatTime.through(rises, RATE, EditedTime.pieces(frames, edits))

        // Of the 4 s left: the first, then 0.5 s of silence, it again, silence, again, and the other 3 s from 4 s on.
        assertEquals(7 * 200, moved.size)
        assertArrayEquals(rises.copyOfRange(0, 200), moved.copyOfRange(0, 200), 0f)
        assertArrayEquals(FloatArray(100), moved.copyOfRange(200, 300), 0f)
        assertArrayEquals(rises.copyOfRange(0, 200), moved.copyOfRange(300, 500), 0f)
        assertArrayEquals(FloatArray(100), moved.copyOfRange(500, 600), 0f)
        assertArrayEquals(rises.copyOfRange(0, 200), moved.copyOfRange(600, 800), 0f)
        assertArrayEquals(rises.copyOfRange(400, 1000), moved.copyOfRange(800, 1400), 0f)
    }

    @Test
    fun aLineIsAFrameOfTheRecordingAndACopyHasNoneOfItsOwn() {
        val frames = 5L * RATE
        val edits = listOf(
            Edit(EditKind.Trim, FrameRange(RATE.toLong(), 4L * RATE)),
            Edit(EditKind.Repeat, FrameRange(0, RATE.toLong()), copies = 1, every = 2L * RATE),
        )
        val pieces = EditedTime.pieces(frames, edits)

        // The sound: 1 to 2 s of the recording, 1 s of silence, that second again, silence, 2 to 4 s.
        val lines = BeatTime.recordingFrames(doubleArrayOf(-0.1, 0.5, 1.5, 2.5, 3.5, 4.5, 5.5, 6.5), RATE, pieces)

        assertArrayEquals(longArrayOf(3L * RATE / 2, 5L * RATE / 2, 7L * RATE / 2), lines)
    }

    /** A copy can hold what was cut or trimmed from the original: its lines are still given in order of the recording. */
    @Test
    fun theLinesAreInOrderOfTheRecordingWhenACopyHoldsWhatTheOriginalHasLost() {
        val frames = 5L * RATE
        val half = RATE / 2L
        val repeat = Edit(EditKind.Repeat, FrameRange(0, 4 * half), copies = 1, every = 4 * half)
        fun lines(second: Edit, count: Int): LongArray {
            val pieces = EditedTime.pieces(frames, listOf(repeat, second))
            return BeatTime.recordingFrames(DoubleArray(count) { 0.5 * it }, RATE, pieces)
        }

        // 0.5 to 1.5 s of the original cut: only the copy has them.
        val cut = lines(Edit(EditKind.Cut, FrameRange(half, 3 * half)), 12)
        assertArrayEquals(LongArray(10) { it * half }, cut)

        // The first second of the original trimmed away.
        val trim = lines(Edit(EditKind.Trim, FrameRange(2 * half, 8 * half)), 6)
        assertArrayEquals(LongArray(4) { it * half }, trim)
    }

    /** At 44100 Hz a value of the rises is 220.5 frames: a piece begins and moves between two values. */
    @Test
    fun theRisesMoveByTheNearestValueWhenAValueIsNotAWholeNumberOfFrames() {
        val rises = FloatArray(1000) { (it + 1).toFloat() }
        // 1000 frames are 4.54 values, and the second piece begins at value 45.35.
        val pieces = EditedTime.pieces(5L * 44_100, listOf(Edit(EditKind.Cut, FrameRange(10_000, 11_000))))

        val moved = BeatTime.through(rises, 44_100, pieces)

        assertEquals(995, moved.size)
        assertArrayEquals(rises.copyOfRange(0, 46), moved.copyOfRange(0, 46), 0f)
        assertArrayEquals(rises.copyOfRange(51, 1000), moved.copyOfRange(46, 995), 0f)
    }

    // ---- Beats ----

    @Test
    fun theLinesAreAtTheBeatsOfTheSoundAlsoAfterACut() {
        val played = play(Kind.Drums, 120.0, 0.25, 20.0, seed = 1)
        val rises = risesOf(played)
        val frames = played.samples.size.toLong()

        val whole = beats(rises, EditedTime.pieces(frames, emptyList()))
        assertEquals(120f, whole.strongest.bpm, 0.1f)
        val lines = whole.strongest.frames
        assertTrue(lines.size >= 36)
        for (frame in lines) {
            assertEquals(0.0, offBeat(frame.toDouble() / RATE, played), 0.03)
        }

        // 2 to 4 s cut away: the lines stay where they are in the recording, and none is in what is gone.
        val cut = listOf(Edit(EditKind.Cut, FrameRange(2L * RATE, 4L * RATE)))
        val after = beats(rises, EditedTime.pieces(frames, cut)).strongest.frames
        assertTrue(after.none { it >= 2L * RATE && it < 4L * RATE })
        assertTrue(after.size >= 30)
        for (frame in after) {
            assertEquals(0.0, offBeat(frame.toDouble() / RATE, played), 0.03)
        }
    }

    @Test
    fun aBarRepeatedFourTimesHasClearBeatsAndOnlyTheLinesOfTheBar() {
        val played = play(Kind.Drums, 100.0, 0.05, 2.5, seed = 2)
        val frames = played.samples.size.toLong()
        val bar = (4 * 0.6 * RATE).toLong()
        val edits = listOf(
            Edit(EditKind.Trim, FrameRange(0, bar)),
            Edit(EditKind.Repeat, FrameRange(0, bar), copies = 4, every = bar),
        )

        val found = beats(risesOf(played), EditedTime.pieces(frames, edits))

        assertEquals(100f, found.strongest.bpm, 0.1f)
        val lines = found.strongest.frames
        assertTrue("lines: ${lines.size}", lines.size in 3..4)
        assertTrue(lines.all { it < bar })
        for (frame in lines) {
            assertEquals(0.0, offBeat(frame.toDouble() / RATE, played), 0.03)
        }
    }

    /** AC43. */
    @Test
    fun noiseAHeldNoteSilenceAndClicksAtRandomHaveNoClearBeat() {
        val random = Random(4)
        val length = 20 * RATE
        val sounds = mapOf(
            "noise" to FloatArray(length) { (0.3 * random.nextGaussian()).toFloat() },
            "held note" to FloatArray(length) { (0.5 * sin(2 * PI * 220 * it / RATE)).toFloat() },
            "silence" to FloatArray(length),
            "seven clicks" to clicks(List(7) { 1.0 + 0.5 * it }, 6.0),
        ) + (1..5).associate { seed ->
            val times = Random(100L + seed)
            "random clicks $seed" to clicks(List(20) { 0.2 + 19.0 * times.nextDouble() }.sorted(), 20.0)
        }
        for ((name, samples) in sounds) {
            val found = beats(samples)
            assertEquals(name, 0, found.strongest.frames.size)
            assertEquals(name, 0f, found.strongest.bpm)
            assertNull(name, engine.match(PlacedBeats(found, 10_000, 0.0), PlacedBeats(found, 10_000, 0.0)))
        }
        assertEquals("not sure is no error", emptyList<String>(), log())
    }

    /** AC43: 8 beats with its copies are enough, fewer are not. */
    @Test
    fun theCopiesCountAsBeats() {
        val played = play(Kind.Drums, 120.0, 0.05, 2.1, seed = 3, hats = false)
        val rises = risesOf(played)
        val frames = played.samples.size.toLong()
        fun repeated(beats: Int, copies: Int): FoundBeats {
            val part = beats * RATE / 2L
            val edits = listOf(
                Edit(EditKind.Trim, FrameRange(0, part)),
                Edit(EditKind.Repeat, FrameRange(0, part), copies, part),
            )
            return beats(rises, EditedTime.pieces(frames, edits))
        }

        assertEquals(0, repeated(3, copies = 1).strongest.frames.size)
        assertTrue(repeated(4, copies = 3).strongest.frames.isNotEmpty())
    }

    // ---- Match ----

    /** AC38: the beats of the two are together afterwards, and the lines are those that the match used. */
    @Test
    fun aMatchPutsTheBeatsOfATrackOnThoseOfTheReference() {
        val drums = play(Kind.Drums, 120.0, 0.5, 30.0, seed = 5)
        val guitar = play(Kind.Guitar, 112.0, 0.2, 30.0, seed = 6)
        val reference = beats(drums.samples)
        val track = beats(guitar.samples)
        // About in place: the first beats a tenth of a beat apart.
        val start = drums.first + 0.05 - guitar.first

        val match = checkNotNull(engine.match(PlacedBeats(reference, 10_000, 0.0), PlacedBeats(track, 10_000, start)))

        assertEquals(120.0 / 112.0 * 10_000, match.tempo.toDouble(), 10.0)
        assertTrue(match.apart in 0f..0.04f)
        assertEquals(0.0, apartAfter(drums, 0.0, 10_000, guitar, match), 0.04)
        assertEquals(120f, match.reference.bpm, 0.1f)
        assertEquals("in the count of the reference, at 100%", 112f, match.track.bpm, 0.1f)
        assertArrayEquals(reference.strongest.frames, match.reference.frames)
        assertTrue(match.track.frames.size > 40)
        for (frame in match.track.frames) {
            assertEquals(0.0, offBeat(frame.toDouble() / RATE, guitar), 0.04)
        }
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun aReferenceAtAnotherTempoAndStartIsMatchedAsItIsHeard() {
        val drums = play(Kind.Drums, 120.0, 0.5, 30.0, seed = 5)
        val guitar = play(Kind.Guitar, 112.0, 0.2, 30.0, seed = 6)
        val start = 3.0 + drums.first / 1.05 + 0.04 - guitar.first
        val reference = PlacedBeats(beats(drums.samples), 10_500, 3.0)

        val match = checkNotNull(engine.match(reference, PlacedBeats(beats(guitar.samples), 10_000, start)))

        assertEquals(1.05 * 120.0 / 112.0 * 10_000, match.tempo.toDouble(), 12.0)
        assertEquals(0.0, apartAfter(drums, 3.0, 10_500, guitar, match), 0.04)
        assertEquals("at 100%", 120f, match.reference.bpm, 0.1f)
        assertEquals(112f, match.track.bpm, 0.1f)
    }

    @Test
    fun aTrackCountedAtHalfTheBeatsHasTheCountOfTheReference() {
        val fast = play(Kind.Drums, 120.0, 0.3, 30.0, seed = 7)
        val slow = play(Kind.Drums, 60.0, 0.3, 30.0, seed = 8, hats = false)
        val reference = beats(fast.samples)
        val track = beats(slow.samples)
        assertEquals(60f, track.strongest.bpm, 0.1f)

        val match = checkNotNull(engine.match(PlacedBeats(reference, 10_000, 0.0), PlacedBeats(track, 10_000, 0.0)))

        assertEquals(10_000.0, match.tempo.toDouble(), 10.0)
        assertEquals(match.reference.bpm, match.track.bpm, 0.1f)
    }

    /**
     * A period over 1.2 s has a line halfway too, and twice the BPM: the track is counted as the reference is. Such
     * grids are written by hand, as BeatJni.cpp lays them out: from sound, half their period counts too.
     */
    @Test
    fun aSlowReferenceAndItsTrackHaveTheSameBpm() {
        fun found(period: Double, linesPerMinute: Double): FoundBeats {
            val beats = List(20) { listOf(0.3 + period * it, it.toDouble()) }.flatten()
            val grid = listOf(0.3, period, 1.0, 0.0, 1.0, linesPerMinute, 20.0) + beats + 0.0
            return FoundBeats((listOf(1.0) + grid).toDoubleArray(), BeatLines(LongArray(0), 0f))
        }

        val match = checkNotNull(
            engine.match(
                PlacedBeats(found(1.3, 120 / 1.3), 10_000, 0.0),
                PlacedBeats(found(1.25, 120 / 1.25), 10_000, 0.0),
            ),
        )

        assertEquals(1.25 / 1.3 * 10_000, match.tempo.toDouble(), 1.0)
        assertEquals((120 / 1.3).toFloat(), match.reference.bpm, 0.01f)
        assertEquals("at 100%", (120 / 1.25).toFloat(), match.track.bpm, 0.01f)
    }

    /** The lines of a track with a cut and copies are not those of the whole recording: a match takes them as well. */
    @Test
    fun aTrackWithEditsIsMatchedAndItsLinesAreThoseOfItsRecording() {
        val drums = play(Kind.Drums, 108.0, 0.3, 30.0, seed = 12, hats = false)
        val bar = play(Kind.Drums, 100.0, 0.05, 2.5, seed = 2, hats = false)
        val frames = bar.samples.size.toLong()
        val length = (4 * 0.6 * RATE).toLong()
        val edits = listOf(
            Edit(EditKind.Trim, FrameRange(0, length)),
            Edit(EditKind.Repeat, FrameRange(0, length), copies = 7, every = length),
        )
        val track = beats(risesOf(bar), EditedTime.pieces(frames, edits))

        val match = checkNotNull(
            engine.match(PlacedBeats(beats(drums.samples), 10_000, 0.0), PlacedBeats(track, 10_000, 0.3 - 0.05)),
        )

        assertEquals(108.0 / 100.0 * 10_000, match.tempo.toDouble(), 10.0)
        assertArrayEquals(track.strongest.frames, match.track.frames)
        assertEquals(100f, match.track.bpm, 0.1f)
    }

    /** AC39, on files. */
    @Test
    fun ofPairsOfSyntheticSoundsNineInTenAreRightAndThreeInFourWithABass() {
        val random = Random(39)
        var plain = 0
        var plainWrong = 0
        var bass = 0
        var bassWrong = 0
        var wrongTempo = 0
        val pairs = 20
        for (i in 0 until 2 * pairs) {
            val withBass = i >= pairs
            val bpm = 80.0 + 60.0 * random.nextDouble()
            val other = bpm * (0.9 + 0.2 * random.nextDouble())
            val drums = play(Kind.Drums, bpm, random.nextDouble(), 30.0, seed = 200 + i)
            val track = play(if (withBass) Kind.Bass else Kind.Guitar, other, random.nextDouble(), 30.0, seed = 300 + i)
            // The first beats within a fifth of a beat of each other before Match.
            val start = 1.0 + drums.first + (0.4 * random.nextDouble() - 0.2) * drums.period - track.first
            val match = engine.match(
                PlacedBeats(beats(drums.samples), 10_000, 1.0),
                PlacedBeats(beats(track.samples), 10_000, start),
            ) ?: continue
            if (abs(match.tempo / (bpm / other * 10_000) - 1) > 0.001) {
                wrongTempo++
            }
            val right = apartAfter(drums, 1.0, 10_000, track, match) <= 0.04
            if (withBass) {
                if (right) bass++ else bassWrong++
            } else {
                if (right) plain++ else plainWrong++
            }
        }
        println("AC39: drums and guitar $plain right, $plainWrong wrong; with a bass $bass right, $bassWrong wrong")
        assertTrue("$plain, $plainWrong", plain >= pairs * 9 / 10 && plainWrong <= pairs / 20)
        assertTrue("$bass, $bassWrong", bass >= pairs * 3 / 4 && bassWrong <= pairs / 5)
        assertTrue(wrongTempo <= 1)
    }

    @Test
    fun aTempoThatNoTrackHasIsRefusedWithALogLine() {
        val found = beats(play(Kind.Drums, 120.0, 0.3, 10.0, seed = 9).samples)

        assertNull(engine.match(PlacedBeats(found, 0, 0.0), PlacedBeats(found, 10_000, 0.0)))
        assertEquals(1, log().size)
        assertNull(engine.match(PlacedBeats(FoundBeats(doubleArrayOf(3.0), found.strongest), 10_000, 0.0),
            PlacedBeats(found, 10_000, 0.0)))
        assertEquals(1, log().size)
    }

    // ---- Marks ----

    /** The rules are tested in C++ (MarksTest): here, what crosses JNI, and the lines in the recording. */
    @Test
    fun marksGiveLinesOfTheRecordingThroughTheEdits() {
        // 2 to 4 s cut away from 30 s: a mark at a time of the sound is 2 s later in the recording from 2 s on.
        val cut = listOf(Edit(EditKind.Cut, FrameRange(2L * RATE, 4L * RATE)))
        val pieces = EditedTime.pieces(30L * RATE, cut)
        val marks = doubleArrayOf(1.0, 1.5, 2.0, 2.5)

        val marked = checkNotNull(engine.marked(marks, null, 0.6, 28.0, RATE, pieces))

        assertEquals(120f, marked.beats.strongest.bpm, 0.01f)
        val lines = marked.beats.strongest.frames
        assertEquals("none at the end itself", 56, lines.size)
        assertArrayEquals(longArrayOf(0, 8_000, 16_000, 24_000, 64_000, 72_000), lines.copyOf(6))
        assertNull(marked.unsure)
        assertEquals(5.5, checkNotNull(marked.next), 1e-6)
        assertEquals(0.0, marked.apart, 1e-6)
        assertEquals(120.0, marked.slowest, 1e-6)
        assertEquals(120.0, marked.fastest, 1e-6)
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun aNeighborCountsTheBeatsBetweenTheMarks() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        fun bpm(neighbor: Boolean) = checkNotNull(
            engine.marked(doubleArrayOf(1.0, 2.5, 4.0), null, 0.53, 30.0, RATE, whole, neighbor),
        ).beats.strongest.bpm

        // Alone, one slow beat between two marks, with a line halfway; by the neighbor, three beats.
        assertEquals(80f, bpm(false), 0.01f)
        assertEquals(120f, bpm(true), 0.01f)
    }

    @Test
    fun marksOnAFoundBeatMoveItAndAMatchTakesThem() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        val grid = listOf(0.3, 0.5, 1.0, 0.0, 1.0, 120.0, 20.0) +
            List(20) { listOf(0.3 + 0.5 * it, it.toDouble()) }.flatten() + 0.0
        val found = FoundBeats((listOf(1.0) + grid).toDoubleArray(), BeatLines(LongArray(0), 0f))

        // One mark: the found beat, moved onto it. Two marks, 8 beats apart: their spacing.
        val one = checkNotNull(engine.marked(doubleArrayOf(1.4), found, 0.6, 30.0, RATE, whole))
        val two = checkNotNull(engine.marked(doubleArrayOf(1.3, 5.46), found, 0.6, 30.0, RATE, whole))

        assertEquals(120f, one.beats.strongest.bpm, 0.01f)
        assertEquals(0.4 * RATE, one.beats.strongest.frames.first().toDouble(), 1.0)
        assertNull(one.next)
        assertEquals(60 / 0.52, two.beats.strongest.bpm.toDouble(), 0.01)
        val match = checkNotNull(
            engine.match(PlacedBeats(found, 10_000, 0.0), PlacedBeats(two.beats, 10_000, 0.3 + 0.5 * 4 - 1.3)),
        )
        assertEquals(10_400.0, match.tempo.toDouble(), 10.0)
        assertArrayEquals(two.beats.strongest.frames, match.track.frames)
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun aTrackFromMarksMovesByWholeBeatsOfASlowReference() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        fun marked(vararg seconds: Double) =
            checkNotNull(engine.marked(seconds, null, 1.0, 30.0, RATE, whole)).beats
        val reference = PlacedBeats(marked(1.0, 2.0, 3.0), 10_000, 0.0)
        // A third of a second late: halfway between two lines is as near in the halved step of 0.5 s.
        val track = PlacedBeats(marked(1.0, 2.0, 3.0), 10_000, 0.33)

        assertEquals(0.0, checkNotNull(engine.match(reference, track, trackFromMarks = true)).startSeconds, 0.005)
        assertEquals(0.5, checkNotNull(engine.match(reference, track)).startSeconds, 0.005)
    }

    @Test
    fun marksOutOfOrderAreRefusedWithALogLine() {
        assertNull(engine.marked(doubleArrayOf(2.0, 1.0), null, 0.6, 30.0, RATE, emptyList()))
        assertEquals(listOf("error: beats not marked: marks out of order"), log())
    }

    // ---- Sections ----

    /** The rules are tested in C++ (SectionsTest): here, what crosses JNI. */
    @Test
    fun theSectionsOfATrackAreMatchedToThoseOfTheReference() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        // A section marked every beat from `first` seconds on, three times.
        fun section(seconds: Double, first: Double, period: Double, tempo: Int = 10_000, kept: Boolean = false) =
            PlacedSection(
                checkNotNull(
                    engine.marked(DoubleArray(3) { first + it * period }, null, period, seconds, RATE, whole),
                ).beats,
                seconds,
                tempo,
                kept,
            )
        // The reference: 0.5 s a beat from 1 s on, and 0.53 s from 10 s on.
        val reference = listOf(section(10.0, 1.0, 0.5), section(10.0, 0.0, 0.53))
        val track = listOf(section(18 * 0.51, 0.0, 0.51), section(11.0, 0.0, 0.55))

        val match = checkNotNull(engine.matchSections(reference, 0.0, track, 1.1))

        assertEquals(listOf(10_200, 10_377), match.tempos)
        assertEquals(1.0, match.startSeconds, 0.002)
        assertEquals(2, match.apart.size)
        assertTrue(match.apart.all { it in 0f..0.002f })

        // The last one, set by hand, keeps its tempo; with both, nothing is left to match.
        val kept = listOf(track[0], section(11.0, 0.0, 0.55, 9_000, kept = true))
        assertEquals(listOf(10_200, 9_000), checkNotNull(engine.matchSections(reference, 0.0, kept, 1.1)).tempos)
        assertNull(engine.matchSections(reference, 0.0, listOf(section(11.0, 0.0, 0.55, kept = true)), 1.1))
        assertEquals("not sure is no error", emptyList<String>(), log())

        assertNull(engine.matchSections(reference, 0.0, listOf(section(11.0, 0.0, 0.55, tempo = 0)), 1.1))
        assertEquals(listOf("error: sections not matched: a tempo that no section has"), log())
    }

    // ---- Line by line ----

    /** The rules are tested in C++ (LinesTest, MarksTest): here, what crosses JNI. */
    @Test
    fun theKnownBeatsOfATrackArePutOnTheLinesOfTheLeader() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        fun marked(vararg seconds: Double) = checkNotNull(engine.marked(seconds, null, 0.5, 30.0, RATE, whole))
        val leader = listOf(PlacedSection(marked(*DoubleArray(20) { 1.0 + it * 0.5 }).known, 30.0, 10_000, false))
        // The mark at 5 s is 0.06 s late: the lines of the known beats go through it, the grid beside it.
        val times = DoubleArray(20) { 1.0 + it * 0.5 + if (it == 8) 0.06 else 0.0 }
        val track = marked(*times)
        assertEquals(5.06, track.known.strongest.frames.map { it.toDouble() / RATE }.first { it > 4.9 }, 0.001)
        assertEquals(track.beats.strongest.bpm, track.known.strongest.bpm, 0f)
        val placed = PlacedBeats(track.known, 10_000, 0.0)

        val apart = checkNotNull(engine.apartFrom(leader, 0.0, placed))
        assertArrayEquals(doubleArrayOf(5.06), apart.far, 1e-9)
        assertEquals(20, apart.known)
        assertTrue(apart.few)
        assertEquals(0.06, apart.most, 0.001)

        val match = checkNotNull(engine.matchLines(leader, 0.0, placed, times, true))
        assertEquals(10_000.0, match.tempo.toDouble(), 2.0)
        assertEquals(0.0, match.startSeconds, 0.01)
        assertEquals(-0.04, match.bends.first { it.time == 5.06 }.by - match.bends.first().by, 0.01)
        assertTrue("${match.most}", match.most in 0.03..0.12)
        assertEquals(0, match.leftOut.size)
        assertEquals(120f, match.track.bpm, 0.1f)
        assertArrayEquals(track.known.strongest.frames, match.track.frames)

        assertTrue(checkNotNull(engine.matchLines(leader, 0.0, placed, times, false)).bends.isEmpty())
        assertNull(engine.matchLines(leader, 0.0, PlacedBeats(marked(3.0).known, 10_000, 0.0), doubleArrayOf(3.0), true))
        assertNull(engine.apartFrom(leader, 0.0, PlacedBeats(marked(3.0).known, 10_000, 0.0)))
        assertEquals("not sure is no error", emptyList<String>(), log())
        assertNull(engine.matchLines(leader, 0.0, placed, doubleArrayOf(2.0, 1.0), true))
        assertEquals(listOf("error: lines not matched: marks out of order"), log())
    }

    @Test
    fun theLeaderCanHaveSectionsAlsoOneWithoutBeatsAndItsMarksAreTrusted() {
        val whole = EditedTime.pieces(30L * RATE, emptyList())
        fun marked(vararg seconds: Double) = checkNotNull(engine.marked(seconds, null, 0.5, 30.0, RATE, whole)).known
        // As NO_BEATS of a section whose sound has none yet: not even the count of grids.
        val none = FoundBeats(DoubleArray(0), BeatLines(LongArray(0), 0f))
        // The first section has no beat; the second one has a beat marked 0.1 s late, 14 s into the leader.
        val times = DoubleArray(20) { 0.5 + it * 0.5 + if (it == 8) 0.1 else 0.0 }
        fun leader(marks: DoubleArray) = listOf(
            PlacedSection(none, 9.5, 10_000, false),
            PlacedSection(marked(*times), 11.0, 10_000, false, marks),
        )
        val track = PlacedBeats(marked(*DoubleArray(20) { 1.0 + it * 0.5 }), 10_000, 9.0)

        val match = checkNotNull(engine.matchLines(leader(DoubleArray(0)), 0.0, track, DoubleArray(0), true))

        assertEquals(10_000.0, match.tempo.toDouble(), 20.0)
        assertEquals(120f, match.track.bpm, 0.5f)
        assertEquals(0, checkNotNull(engine.apartFrom(leader(DoubleArray(0)), 0.0, track)).far.size)
        // The track is as the found beats are, and does not follow a mark of the leader until it is told of it.
        assertEquals(1, checkNotNull(engine.apartFrom(leader(times), 0.0, track)).far.size)
        assertTrue(checkNotNull(engine.matchLines(leader(times), 0.0, track, DoubleArray(0), true)).most > 0.1)
        assertEquals(emptyList<String>(), log())
    }

    // ---- Helpers ----

    private fun log(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    private fun risesOf(samples: FloatArray): FloatArray {
        val file = write(samples, "sound ${files++}")
        val search = checkNotNull(engine.open(file, RATE, samples.size.toLong()))
        var steps = 0
        while (checkNotNull(search.step()) < 1000) {
            assertTrue(steps++ < 1000)
        }
        val rises = search.result()
        search.close()
        return rises
    }

    private fun risesOf(played: Played) = risesOf(played.samples)

    private fun beats(rises: FloatArray, pieces: List<Piece>): FoundBeats = checkNotNull(engine.beats(rises, RATE, pieces))

    private fun beats(samples: FloatArray): FoundBeats =
        beats(risesOf(samples), EditedTime.pieces(samples.size.toLong(), emptyList()))

    /** A mono 16-bit WAV. */
    private fun write(samples: FloatArray, name: String): File {
        val bytes = ByteBuffer.allocate(44 + 2 * samples.size).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + 2 * samples.size).put("WAVEfmt ".toByteArray())
        bytes.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(2 * RATE).putShort(2).putShort(16)
        bytes.put("data".toByteArray()).putInt(2 * samples.size)
        for (sample in samples) {
            bytes.putShort((sample.coerceIn(-1f, 1f) * 32_767).roundToInt().toShort())
        }
        return File(folder, "$name.wav").apply { writeBytes(bytes.array()) }
    }

    /** How far [seconds] of the sound is from its nearest beat. */
    private fun offBeat(seconds: Double, played: Played): Double {
        val beats = (seconds - played.first) / played.period
        return (beats - floor(beats + 0.5)) * played.period
    }

    /** The largest distance between a beat of [track] after [match] and the nearest beat of the reference. */
    private fun apartAfter(reference: Played, start: Double, tempo: Int, track: Played, match: BeatMatch): Double {
        val theirs = reference.period * 10_000 / tempo
        val first = start + reference.first * 10_000 / tempo
        var largest = 0.0
        var at = track.first
        while (at < track.seconds) {
            val heard = match.startSeconds + at * 10_000 / match.tempo
            val beats = (heard - first) / theirs
            largest = maxOf(largest, abs(beats - floor(beats + 0.5)) * theirs)
            at += track.period
        }
        return largest
    }

    private fun clicks(times: List<Double>, seconds: Double): FloatArray {
        val samples = FloatArray((seconds * RATE).toInt())
        val noise = Random(1)
        for (time in times) {
            hit(samples, time, 0.08, 0.5) { _ -> noise.nextGaussian() * 0.5 }
        }
        return samples
    }

    /** Adds [wave] from [at] on for [seconds], dying away. */
    private fun hit(samples: FloatArray, at: Double, seconds: Double, level: Double, wave: (Double) -> Double) {
        val first = (at * RATE).roundToLong().toInt()
        val count = (seconds * RATE).toInt()
        for (i in 0 until count) {
            if (first + i < 0 || first + i >= samples.size) {
                continue
            }
            val t = i.toDouble() / RATE
            val fade = minOf(1.0, (count - i) / (0.01 * RATE))
            samples[first + i] += (level * fade * exp(-t / (seconds / 4)) * wave(t)).toFloat()
        }
    }

    /**
     * Drums (kick, snare, hats), a strummed guitar or a bass, of [bpm], the first beat at [first] seconds. Each hit
     * after the first is up to 5 ms off.
     */
    private fun play(kind: Kind, bpm: Double, first: Double, seconds: Double, seed: Int, hats: Boolean = true): Played {
        val random = Random(seed.toLong())
        val period = 60.0 / bpm
        val samples = FloatArray((seconds * RATE).toInt())
        fun noise(t: Double) = random.nextGaussian() * 0.6
        var beat = 0
        while (first + beat * period < seconds - 0.1) {
            val at = first + beat * period + (if (beat == 0) 0.0 else 0.01 * random.nextDouble() - 0.005)
            when (kind) {
                Kind.Drums -> {
                    if (beat % 2 == 0) {
                        hit(samples, at, 0.25, 0.8) { t -> sin(2 * PI * 60 * t) + if (t < 0.005) noise(t) else 0.0 }
                    } else {
                        hit(samples, at, 0.18, 0.6, ::noise)
                    }
                    if (hats) {
                        hit(samples, at, 0.05, 0.2, ::noise)
                        hit(samples, at + period / 2, 0.05, 0.15, ::noise)
                    }
                }
                Kind.Guitar -> {
                    val root = intArrayOf(40, 45, 47, 43)[beat / 4 % 4]
                    for ((string, above) in intArrayOf(0, 7, 12, 16).withIndex()) {
                        val hertz = 440.0 * 2.0.pow((root + above + 12 - 69) / 12.0)
                        hit(samples, at + 0.004 * string, 0.5, 0.15) { t ->
                            (1..4).sumOf { sin(2 * PI * it * hertz * t) / it }
                        }
                    }
                    hit(samples, at, 0.02, 0.2, ::noise)
                }
                Kind.Bass -> {
                    val note = intArrayOf(40, 40, 43, 45, 47, 45)[(beat + seed) % 6]
                    val hertz = 440.0 * 2.0.pow((note - 69) / 12.0)
                    hit(samples, at, 0.8 * period, 0.6) { t ->
                        sin(2 * PI * hertz * t) + 0.5 * sin(4 * PI * hertz * t) + if (t < 0.004) noise(t) else 0.0
                    }
                }
            }
            beat++
        }
        return Played(samples, first, period)
    }
}

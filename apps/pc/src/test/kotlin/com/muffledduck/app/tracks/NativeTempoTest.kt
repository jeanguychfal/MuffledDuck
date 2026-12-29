package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.pc.PcNative
import com.muffledduck.app.record.Recording
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

private const val RATE = 8_000

/** The tempo with the real library, on files (ADR 0018, "Tests"). */
class NativeTempoTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val plans = SplicePlans()
    private val engine = NativeTrackEngine(plans)
    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        // Loads the library, then forgets what other tests have logged.
        assertNull(engine.read(File(folder, "none"), emptyList()))
        PcNative.drainLog()
    }

    // ---- Lengths ----

    /** TimeLine.heard and tempo::TempoSource: the same number of frames, at every tempo and several rates. */
    @Test
    fun theLengthOfAWrittenSoundIsThatOfTheTimeLineAtEveryTempo() {
        val target = File(folder, "out")
        for ((rate, frames, step) in listOf(
            Triple(8_000, 401, 1), Triple(44_100, 1_003, 97), Triple(48_000, 1_999, 101), Triple(192_000, 4_001, 113),
        )) {
            val sound = recording("length $rate", rate, music(frames, rate))
            val tempos = (7_000..15_000 step step).toList() + listOf(7_000, 9_999, 10_000, 10_001, 15_000)
            for (tempo in tempos) {
                val part = part(sound, rate, frames, tempo)
                write(Program(listOf(part), rate, 0, Long.MAX_VALUE), target)

                assertEquals("$frames at $rate Hz, $tempo", TimeLine.heard(frames.toLong(), tempo).toInt(),
                    (target.length().toInt() - 44) / 3)
            }
        }
        assertEquals(emptyList<String>(), log())
    }

    // ---- Nodes ----

    /** The nodes reach the library, in a writing and in a planning, and a plan is kept for them alone. */
    @Test
    fun theNodesOfASoundSayWhereItIsHeardAndItsPlanIsKeptByThem() {
        val sound = recording(ODD_NAME, RATE, music(12 * RATE))
        val part = part(sound, RATE, 12 * RATE, SAME_TEMPO)
            .copy(nodes = listOf(0L, 0L, 6L * RATE, 7L * RATE, 12L * RATE, 13L * RATE))
        val planning = checkNotNull(engine.planning(part))
        while (planning.step() == false) {
            // Each step plans a piece.
        }
        planning.close()
        assertEquals(13.0 * RATE, checkNotNull(plans.of(part))[0], 0.0)
        assertNull(plans.of(part.copy(nodes = emptyList())))

        val out = File(folder, "out")
        write(programOf(part), out)

        assertEquals(13L * RATE, (out.length() - 44) / 3)
        assertEquals(emptyList<String>(), log())
    }

    /** What [SpeedMap] gives for sections at the limits, and for a few frames of one, is taken. */
    @Test
    fun theNodesOfATrackWithSectionsAreTakenByTheLibrary() {
        val sound = recording("sections", RATE, music(10 * RATE))
        val track = Track(
            1, sound, RATE, 10L * RATE, RATE / 20L, 1f,
            edits = listOf(Edit(EditKind.Cut, FrameRange(10_005, 3L * RATE))), numFrames = 10L * RATE - 13_995,
            tempo = 15_000,
            sections = listOf(Section(10_001, 7_000), Section(3L * RATE, 15_000), Section(40_003, 7_000)),
        )
        val out = File(folder, "out")
        write(checkNotNull(programOf(listOf(track), track, only = false, selection = null)), out)

        assertEquals(track.speedMap.nodes.last(), (out.length() - 44) / 3)
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun wrongNodesAreRefusedAndLoggedWithoutAName() {
        val sound = recording(ODD_NAME, RATE, music(RATE))
        val part = part(sound, RATE, RATE, SAME_TEMPO)
        val end = RATE.toLong()
        for (nodes in listOf(
            listOf(0L, 0L, end), listOf(0L, 0L, end, -1L), listOf(0L, 0L, end - 1, end),
            List(200_002) { 0L },
        )) {
            val target = File(folder, "out")
            val writing = engine.write(programOf(part.copy(nodes = nodes)), target, false)
            writing?.let {
                assertEquals(MixStep.NotWritten, it.step())
                it.close()
            }
            val planning = engine.planning(part.copy(nodes = nodes))
            planning?.let {
                assertNull(it.step())
                it.close()
            }

            assertEquals("${nodes.size}", 2, log().size)
            assertFalse(target.exists())
        }
    }

    // ---- What is written ----

    @Test
    fun atTheSameTempoTheFileIsTheRecordingByteForByte() {
        val sound = recording(ODD_NAME, RATE, music(3 * RATE + 1))
        val part = part(sound, RATE, 3 * RATE + 1, SAME_TEMPO)
        plans.keep(part, doubleArrayOf(200.0, 100.0, 5_000.0, 0.5)) // never sent
        val bytes = sound.file.readBytes()

        for (durable in listOf(false, true)) {
            val target = File(folder, "out$durable")
            write(Program(listOf(part), RATE, 0, Long.MAX_VALUE), target, durable)

            assertArrayEquals(bytes, target.readBytes())
        }
        assertNull("nothing to plan", engine.planning(part))
        assertArrayEquals(bytes, sound.file.readBytes())
        assertEquals(emptyList<String>(), log())
    }

    /** AC33 and AC34: every way to a tempo gives the same samples; the recording keeps its bytes. */
    @Test
    fun theSamplesAtATempoDependOnNothingThatWasHeardBefore() {
        val sound = recording(ODD_NAME, RATE, music(12 * RATE))
        val bytes = sound.file.readBytes()
        val part = part(sound, RATE, 12 * RATE, 9_500)
        val direct = File(folder, "direct")
        write(programOf(part), direct, NativeTrackEngine())

        for (tempo in listOf(SAME_TEMPO, 9_000, 12_000, 9_500)) {
            write(programOf(part.copy(tempo = tempo)), File(folder, "out"))
        }
        val export = File(folder, "$ODD_NAME.wav.saving")
        write(programOf(part), export, durable = true)

        assertArrayEquals(direct.readBytes(), export.readBytes())
        assertArrayEquals(direct.readBytes(), File(folder, "out").readBytes())
        assertEquals(TimeLine.heard(12L * RATE, 9_500), (export.length() - 44) / 3)
        assertArrayEquals(bytes, sound.file.readBytes())
        assertNotOpen(sound.file)
        assertEquals(emptyList<String>(), log())
    }

    /** AC31: the tempo never sees which edits made the sound that it stretches. */
    @Test
    fun editsGiveTheSameSamplesAtATempoAsBuiltIntoTheSound() {
        val sound = recording("sound", RATE, music(3 * RATE))
        val edits = listOf(
            Edit(EditKind.Trim, FrameRange(1_000, 20_000)),
            Edit(EditKind.FadeIn, FrameRange(0, 4_000)),
            Edit(EditKind.Repeat, FrameRange(0, 8_000), 1, 9_000),
        )
        val built = File(folder, "built.wav")
        write(programOf(part(sound, RATE, 3 * RATE, SAME_TEMPO).copy(edits = edits)), built)
        val frames = ((built.length() - 44) / 3).toInt()

        val before = File(folder, "before")
        write(programOf(part(sound, RATE, 3 * RATE, 10_800).copy(edits = edits)), before)
        val after = File(folder, "after")
        write(programOf(part(Recording("built", built, built.length(), 0), RATE, frames, 10_800)), after)

        // The file of the edited sound is rounded to 24 bits.
        val one = samplesOf(before)
        val other = samplesOf(after)
        assertEquals(one.size, other.size)
        one.indices.forEach { assertEquals("frame $it", one[it], other[it], 4e-7f) }
    }

    /** Two tracks of one recording have their own tempos, and their own plans. */
    @Test
    fun twoTracksOfOneRecordingHaveIndependentTempos() {
        val sound = recording("sound", RATE, music(3 * RATE, level = 0.2))
        val slow = part(sound, RATE, 3 * RATE, 9_000)
        val fast = part(sound, RATE, 3 * RATE, 12_000)
        val out = File(folder, "both")
        write(programOf(slow, fast), out)

        val one = File(folder, "one")
        write(programOf(slow), one, NativeTrackEngine())
        val other = File(folder, "other")
        write(programOf(fast), other, NativeTrackEngine())

        val mixed = samplesOf(out)
        val first = samplesOf(one)
        val second = samplesOf(other)
        mixed.indices.forEach {
            assertEquals("frame $it", first[it] + second.getOrElse(it) { 0f }, mixed[it], 4e-7f)
        }
        assertTrue(checkNotNull(plans.of(slow))[0] > checkNotNull(plans.of(fast))[0])
    }

    /**
     * A steady tone cut in two tracks that stay joined on the time line: in samples the second can start one frame
     * early or late, as each length is a whole number of them (ADR 0018). Both sides fade to 0 there (the last 5 ms of
     * a stretched sound, the start of a trimmed one), so that frame of silence or of overlap does not click.
     */
    @Test
    fun aJointThatIsOneFrameOffAddsNothingToIt() {
        val frames = 2 * RATE
        val sound = recording("tone", RATE, FloatArray(frames) { (0.4 * sin(2 * PI * 173 * it / RATE)).toFloat() })
        val seen = mutableSetOf<Pair<Int, Long>>()
        for (tempo in listOf(7_000, 9_300, 10_700, 15_000)) {
            // Where the first track starts on the time line: not always on a frame.
            for (at in 0L until TICKS_PER_SECOND / RATE step 441) {
                for (cut in 4_012L until 4_020L) { // the tone is near its highest there
                    val joint = TimeLine.heard(cut, tempo)
                    val startA = TimeLine.frames(at, RATE)
                    val startB = TimeLine.frames(at + TimeLine.heard(TimeLine.ticks(cut, RATE), tempo), RATE)
                    val off = startB - startA - joint
                    if (!seen.add(tempo to off)) {
                        continue
                    }
                    val first = part(sound, RATE, frames, tempo).copy(
                        edits = listOf(Edit(EditKind.Trim, FrameRange(0, cut))), startFrame = startA,
                    )
                    val second = first.copy(edits = listOf(Edit(EditKind.Trim, FrameRange(cut, frames.toLong()))))
                    fun joined(start: Long): FloatArray {
                        val out = File(folder, "joint")
                        write(programOf(first, second.copy(startFrame = start)), out)
                        return samplesOf(out)
                    }
                    fun largestStep(samples: FloatArray) = (-80..80).maxOf {
                        abs(samples[(startA + joint).toInt() + it] - samples[(startA + joint).toInt() + it - 1])
                    }

                    val out = joined(startB)
                    val join = (startA + joint).toInt()
                    val step = (join - 80..join + 80).maxOf { abs(out[it] - out[it - 1]) }

                    // No step larger than those of the tone itself: no click.
                    assertTrue("$tempo, $cut, $off: $step", step <= 1.01 * 0.4 * 2 * PI * 173 / RATE)
                }
            }
        }
        assertEquals(setOf(-1L, 0L, 1L), seen.map { it.second }.toSet())
    }

    // ---- Planning ahead ----

    @Test
    fun aPlanningGoesStepByStepAndItsPlanIsThatOfTheWriting() {
        val sound = recording(ODD_NAME, RATE, music(12 * RATE))
        val part = part(sound, RATE, 12 * RATE, 9_000)
        val planning = checkNotNull(engine.planning(part))
        assertNull("nothing is kept before a step", plans.of(part))

        assertEquals(false, planning.step())
        val first = checkNotNull(plans.of(part))
        assertEquals(false, planning.step())
        assertEquals(true, planning.step())
        planning.close()
        planning.close()
        assertNull("closed", planning.step())

        val whole = checkNotNull(plans.of(part))
        assertEquals(TimeLine.heard(12L * RATE, 9_000).toDouble(), whole[0], 0.0)
        assertTrue(first[0] < whole[0] && first.size < whole.size)
        assertArrayEquals(first.copyOfRange(1, first.size), whole.copyOfRange(1, first.size), 0.0)
        assertNotOpen(sound.file)

        val other = SplicePlans()
        write(programOf(part), File(folder, "out"), NativeTrackEngine(other))
        assertArrayEquals(whole, other.of(part), 0.0)
        // The writing takes what was planned: there is only the writing left to do.
        val writing = engine.write(programOf(part), File(folder, "out"), false)!!
        writing.step()
        // 1 s of the two passes, and no plan to make.
        assertEquals(RATE * 1_000 / (2 * TimeLine.heard(12L * RATE, 9_000)), writing.permille.toLong())
        writing.close()
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun aPlanningGivenUpLeavesTheFileClosedAndIsGoneOnWithByPlay() {
        val sound = recording("sound", RATE, music(30 * RATE))
        val part = part(sound, RATE, 30 * RATE, 9_000)
        val planning = checkNotNull(engine.planning(part))
        assertEquals(false, planning.step())
        planning.close()
        assertNotOpen(sound.file)
        val half = checkNotNull(plans.of(part))
        val again = checkNotNull(engine.planning(part))
        assertEquals(false, again.step())
        again.close()
        assertTrue("it goes on", checkNotNull(plans.of(part))[0] > 1.5 * half[0])

        val out = File(folder, "out")
        write(programOf(part), out)
        val direct = File(folder, "direct")
        write(programOf(part), direct, NativeTrackEngine())

        assertArrayEquals(direct.readBytes(), out.readBytes())
        assertTrue(checkNotNull(plans.of(part))[0] > half[0])
    }

    @Test
    fun aWritingSaysHowFarItIsAndKeepsItsPlanEvenWhenItIsGivenUp() {
        val sound = recording("sound", RATE, music(30 * RATE))
        val part = part(sound, RATE, 30 * RATE, 9_000)
        val given = engine.write(programOf(part), File(folder, "given"), false)!!
        assertEquals(0, given.permille)
        repeat(3) { assertEquals(MixStep.More, given.step()) }
        val at = given.permille
        given.close()
        assertEquals(at, given.permille)
        assertTrue("$at", at in 1..999)
        assertTrue(checkNotNull(plans.of(part))[0] > 0)
        assertNotOpen(sound.file)

        val writing = engine.write(programOf(part), File(folder, "out"), false)!!
        var previous = 0
        do {
            val step = writing.step()
            assertTrue("${writing.permille} after $previous", writing.permille >= previous)
            previous = writing.permille
        } while (step == MixStep.More)
        assertEquals(1_000, previous)
        writing.close()
    }

    /** A plan is filed under the sound that was there when its file was opened, not under one renamed over it. */
    @Test
    fun aPlanOfASoundThatWasReplacedWhileItWasPlannedIsNotUsedForTheNewOne() {
        for (ahead in listOf(true, false)) {
            val sound = recording("replaced $ahead", RATE, music(12 * RATE))
            val part = part(sound, RATE, 12 * RATE, 9_000)
            val planning = if (ahead) checkNotNull(engine.planning(part)) else null
            val writing = if (ahead) null else engine.write(programOf(part), File(folder, "old"), false)!!
            planning?.step()
            writing?.step()
            val other = recording("other $ahead", RATE, music(12 * RATE, level = 0.2).reversedArray()).file
            other.setLastModified(sound.file.lastModified() - 60_000)
            // Windows refuses to rename over an open file.
            assumeTrue(other.renameTo(sound.file))
            while (planning?.step() == false) {
                // The file that is open is the old one still.
            }
            planning?.close()
            writing?.close()

            assertNull(plans.of(part))
            val out = File(folder, "out")
            write(programOf(part), out)
            val direct = File(folder, "direct")
            write(programOf(part), direct, NativeTrackEngine())
            assertArrayEquals(direct.readBytes(), out.readBytes())
        }
    }

    // ---- What is refused ----

    @Test
    fun aSoundThatCannotBeReadWhilePlanningGivesOneLogLineWithoutItsName() {
        val gone = File(folder, "$ODD_NAME missing.wav")
        val part = part(Recording(ODD_NAME, gone, 0, 0), RATE, RATE, 9_000)

        val planning = checkNotNull(engine.planning(part))
        assertNull(planning.step())
        planning.close()

        assertEquals(listOf("error: splices not planned: SoundReadError"), log())
        assertNull(plans.of(part))
        val writing = engine.write(programOf(part), File(folder, "out"), false)!!
        assertEquals(MixStep.SoundGone, writing.step())
        assertEquals(0, writing.goneIndex)
        writing.close()
    }

    @Test
    fun aTempoOutsideTheLimitsIsRefused() {
        val sound = recording("sound", RATE, music(RATE))
        for (tempo in listOf(-1, 0, 6_999, 15_001, Int.MAX_VALUE)) {
            val part = part(sound, RATE, RATE, tempo)

            assertNull("$tempo", engine.planning(part))
            assertNull("$tempo", engine.write(programOf(part), File(folder, "out"), false))

            assertEquals(2, log().size)
        }
    }

    /** Plans that Kotlin would never make: refused and logged without a name, never played. */
    @Test
    fun aWrongPlanIsRefusedAndLoggedWithoutAName() {
        val sound = recording(ODD_NAME, RATE, music(3 * RATE))
        val part = part(sound, RATE, 3 * RATE, 9_000)
        val other = NativeTrackEngine()
        val longer = part(recording("longer", RATE, music(20 * RATE)), RATE, 20 * RATE, 9_000)
        val slower = part.copy(tempo = 7_000)
        for (made in listOf(longer, slower, part)) {
            write(programOf(made), File(folder, "out"), other)
        }
        val right = checkNotNull(planned(part))
        assertTrue(right.size >= 7)
        fun changed(at: Int, value: Double) = right.clone().also { it[at] = value }
        val wrong = listOf(
            right.clone().also { // unordered
                right.copyInto(it, 1, 4, 7)
                right.copyInto(it, 4, 1, 4)
            },
            checkNotNull(planned(longer)), // of another sound
            checkNotNull(planned(slower)), // of another tempo
            changed(0, 1e12), changed(0, -1.0), changed(0, 0.5), changed(0, Double.NaN),
            changed(1, -1.0), changed(1, 1.5), changed(1, 1e300), changed(1, Double.NaN),
            changed(2, 1e300), changed(2, -1e300), changed(2, 0.5), changed(2, Double.NaN), changed(2, 5_000.0),
            changed(3, -0.1), changed(3, 1.5), changed(3, 1e300), changed(3, Double.NaN),
            right.copyOf(right.size - 1), right.copyOf(right.size + 1),
            DoubleArray(0),
            DoubleArray(1 + 3 * 1_000_001), // of a huge size
        )
        val bytes = sound.file.readBytes()

        // Not one tempo and one plan for each sound.
        for ((at, array) in listOf(
            17 - 2 to intArrayOf(), 17 - 2 to intArrayOf(9_000, 9_000),
            17 - 1 to arrayOf<DoubleArray?>(), 17 - 1 to arrayOfNulls<DoubleArray>(2),
        )) {
            val numbers = nativeArguments(part, right, File(folder, "uneven"))
            numbers[at] = array
            assertEquals(0L, native("nativeOpen").invoke(null, *numbers))
            assertEquals(listOf("error: mix refused: std::invalid_argument"), log())
        }

        wrong.forEachIndexed { i, plan ->
            val target = File(folder, "target$i")
            val numbers = nativeArguments(part, plan, target)

            val handle = native("nativeOpen").invoke(null, *numbers) as Long
            if (handle != 0L) {
                assertEquals("case $i", 2, native("nativeStep").invoke(null, handle)) // not written
                native("nativeClose").invoke(null, handle)
            }
            val opened = log()
            assertEquals("case $i: $opened", 1, opened.size)
            assertTrue(opened[0], opened[0] in listOf("mix refused", "mix failed")
                .map { "error: $it: std::invalid_argument" })
            assertFalse("case $i", target.exists())

            val planning = native("nativePlanOpen").invoke(
                null, sound.file.absolutePath.toByteArray(), RATE, 3L * RATE, LongArray(0),
                null, null, null, null, part.tempo, plan, LongArray(0),
            ) as Long
            if (planning != 0L) {
                assertEquals("case $i", -1, native("nativePlanStep").invoke(null, planning))
                native("nativePlanClose").invoke(null, planning)
            }
            val lines = log()
            assertEquals("case $i: $lines", 1, lines.size)
            assertTrue(lines[0], lines[0] in listOf("splices refused", "splices not planned")
                .map { "error: $it: std::invalid_argument" })
        }
        assertArrayEquals(bytes, sound.file.readBytes())
        assertNotOpen(sound.file)
    }

    @Test
    fun aWrongPlanThatIsKeptDoesNotCrashAndIsNotPlayed() {
        val sound = recording("sound", RATE, music(3 * RATE))
        val part = part(sound, RATE, 3 * RATE, 9_000)
        plans.keep(part, doubleArrayOf(200.0, 100.0, 5_000.0, 0.5))
        val target = File(folder, "out")

        val writing = engine.write(programOf(part), target, false)!!
        assertEquals(MixStep.NotWritten, writing.step())
        writing.close()
        assertFalse(target.exists())
        val planning = checkNotNull(engine.planning(part))
        assertNull(planning.step())
        planning.close()

        assertEquals(
            listOf("mix failed", "splices not planned").map { "error: $it: std::invalid_argument" }, log(),
        )
    }

    // ---- SplicePlans ----

    @Test
    fun thePlansKeptAreTheMoreCompleteOnesOfTheLast16Sounds() {
        val sound = recording("sound", RATE, music(100))
        val part = part(sound, RATE, 100, 9_000)
        val kept = SplicePlans()
        kept.keep(part, doubleArrayOf(0.0)) // nothing planned
        assertNull(kept.of(part))
        kept.keep(part, doubleArrayOf(50.0))
        kept.keep(part, doubleArrayOf(40.0))
        assertEquals(50.0, kept.of(part)!![0], 0.0)
        kept.keep(part, doubleArrayOf(60.0))
        assertEquals(60.0, kept.of(part)!![0], 0.0)

        // Neither the start nor the level is part of a plan.
        assertNotNull(kept.of(part.copy(startFrame = 7, levelDb = -3, name = "other")))
        val others = listOf(
            part.copy(tempo = 9_001), part.copy(edits = listOf(Edit(EditKind.FadeIn, FrameRange(0, 10)))),
            part.copy(recordedFrames = 99), part.copy(sampleRate = 8_001),
            part.copy(file = File(folder, "other.wav")), part.copy(nodes = listOf(0L, 0L, 100L, 111L)),
            part.copy(tuning = Tuning(PitchMap(RATE, 100, DoubleArray(0), FloatArray(0), emptyList(), 0.0, 0.0), emptyList())),
        )
        others.forEach { assertNull("$it", kept.of(it)) }
        // Another sound under the same name.
        val before = sound.file.lastModified()
        sound.file.setLastModified(before - 60_000)
        assertNull(kept.of(part))
        sound.file.setLastModified(before)

        for (i in 1..15) {
            kept.keep(part.copy(tempo = 10_000 + i), doubleArrayOf(1.0))
        }
        assertNotNull(kept.of(part)) // used: the oldest is now the first of the others
        kept.keep(part.copy(tempo = 12_000), doubleArrayOf(1.0))
        assertNotNull(kept.of(part))
        assertNull(kept.of(part.copy(tempo = 10_001)))
        assertNotNull(kept.of(part.copy(tempo = 10_002)))
    }

    // ---- Helpers ----

    private fun planned(part: MixPart): DoubleArray? {
        val kept = SplicePlans()
        val planning = checkNotNull(NativeTrackEngine(kept).planning(part))
        while (planning.step() == false) {
            // Each step plans a piece.
        }
        planning.close()
        return kept.of(part)
    }

    private fun nativeArguments(part: MixPart, plan: DoubleArray, target: File): Array<Any?> = arrayOf(
        arrayOf(part.file.absolutePath.toByteArray()), intArrayOf(part.sampleRate), longArrayOf(part.recordedFrames),
        arrayOf(LongArray(0)), arrayOfNulls<DoubleArray>(1), arrayOfNulls<FloatArray>(1),
        arrayOfNulls<DoubleArray>(1), arrayOfNulls<FloatArray>(1), longArrayOf(0), floatArrayOf(0f),
        part.sampleRate, 0L, Long.MAX_VALUE, target.absolutePath.toByteArray(), false, intArrayOf(part.tempo),
        arrayOf<DoubleArray?>(plan), arrayOf(LongArray(0)),
    )

    private fun native(name: String) =
        NativeTrackEngine::class.java.declaredMethods.single { it.name == name }.apply { isAccessible = true }

    private fun log(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    private fun part(sound: Recording, rate: Int, frames: Int, tempo: Int) =
        MixPart(sound.file, rate, frames.toLong(), emptyList(), 0, 0, tempo = tempo)

    private fun programOf(vararg parts: MixPart) = Program(parts.toList(), parts[0].sampleRate, 0, Long.MAX_VALUE)

    private fun write(program: Program, target: File, by: NativeTrackEngine = engine, durable: Boolean = false) {
        val writing = by.write(program, target, durable)!!
        var step = writing.step()
        while (step == MixStep.More) {
            step = writing.step()
        }
        assertEquals("${log()}", MixStep.Done, step)
        writing.close()
    }

    private fun write(program: Program, target: File, durable: Boolean) = write(program, target, engine, durable)

    private fun samplesOf(file: File): FloatArray {
        val bytes = file.readBytes()
        val size = ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() / 3
        return FloatArray(size) {
            val at = 44 + 3 * it
            val value = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                (bytes[at + 2].toInt() shl 16)
            value / 8_388_608f
        }
    }

    private fun assertNotOpen(file: File) {
        // Only Linux can tell; Windows refuses to delete an open file instead.
        val open = File("/proc/self/fd").listFiles().orEmpty().map { runCatching { it.canonicalPath }.getOrNull() }
        assertFalse("$file is open", file.canonicalPath in open)
    }

    /** Tones that do not repeat soon and a click every 0.7 s. */
    private fun music(frames: Int, rate: Int = RATE, level: Double = 0.4) = FloatArray(frames) {
        val t = 2 * PI * it / rate
        val click = if (it % (rate * 7 / 10) < rate / 500) 0.5 else 0.0
        (level * (0.5 * sin(220 * t) + 0.25 * sin(331 * t) + 0.12 * sin(87.3 * t) + click)).toFloat()
    }

    /** A mono 24-bit WAV with the header that the library writes. */
    private fun recording(name: String, sampleRate: Int, samples: FloatArray): Recording {
        val data = samples.size * 3
        val bytes = ByteBuffer.allocate(44 + data + data % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data + data % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(data)
        for (sample in samples) {
            val value = (sample * 8_388_608).roundToInt().coerceIn(-8_388_608, 8_388_607)
            bytes.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
        }
        val file = File(folder, "$name.wav").apply { writeBytes(bytes.array()) }
        return Recording(name, file, file.length(), samples.size * 1_000L / sampleRate)
    }
}

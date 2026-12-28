package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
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

private const val FULL_SCALE = 8_388_607

/** The tracks' engine with the real library, built beforehand (ADR 0007, "Tests"), without a controller. */
class NativeTracksTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = NativeTrackEngine()
    private lateinit var folder: File
    private var ids = 0

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        // Loads the library, then forgets what other tests have logged.
        assertNull(engine.read(File(folder, "none"), emptyList()))
        PcNative.drainLog()
    }

    @Test
    fun aSoundIsReadWithItsFactsAndThePeaksOfItsEditedSound() {
        val sound = recording(ODD_NAME, 48_000, IntArray(48_000) { 4_194_304 })

        val whole = engine.read(sound.file, emptyList())!!

        assertEquals(48_000, whole.sampleRate)
        assertEquals(48_000L, whole.recordedFrames)
        assertEquals(48_000L, whole.numFrames)
        assertEquals(2_400L, whole.minFrames)
        assertArrayEquals(FloatArray(750) { 0.5f }, whole.peaks, 0f)
        val quarter = FrameRange(0, 12_000)
        fun read(kind: EditKind) = engine.read(sound.file, listOf(Edit(kind, quarter)))!!
        assertEquals(12_000L, read(EditKind.Trim).numFrames)
        assertEquals(36_000L, read(EditKind.Cut).numFrames)
        val fadedIn = read(EditKind.FadeIn).peaks
        assertTrue(fadedIn[0] < 0.01f && fadedIn[200] == 0.5f)
        val fadedOut = read(EditKind.FadeOut).peaks
        // The fade ends inside the sound: its last 5 ms rise back to what follows.
        assertTrue(fadedOut[0] > 0.49f && fadedOut[182] < 0.01f && fadedOut[200] == 0.5f)
        // In order: the second edit is in frames of what the first one leaves.
        val both = listOf(Edit(EditKind.Cut, quarter), Edit(EditKind.Trim, FrameRange(24_000, 36_000)))
        assertEquals(12_000L, engine.read(sound.file, both)!!.numFrames)
        assertEquals(48_000L, engine.read(sound.file, emptyList())!!.recordedFrames)
    }

    @Test
    fun whatCannotBeReadGivesNullAndTheLogNamesNoFile() {
        val damaged = File(folder, "$ODD_NAME damaged.wav").apply { writeText("not a sound") }
        val missing = File(folder, "$ODD_NAME missing.wav")
        val sound = recording(ODD_NAME, 48_000, IntArray(48_000) { 1 })

        assertNull(engine.read(damaged, emptyList()))
        assertNull(engine.read(missing, emptyList()))
        for (edit in listOf(
            Edit(EditKind.Trim, FrameRange(0, 48_000)),
            Edit(EditKind.Cut, FrameRange(-1, 24_000)),
            Edit(EditKind.FadeIn, FrameRange(0, -1)),
            Edit(EditKind.FadeOut, FrameRange(0, 48_001)),
        )) {
            assertNull("$edit", engine.read(sound.file, listOf(edit)))
        }

        val lines = nativeLines()
        assertEquals(lines.toString(), 6, lines.size)
        assertTrue(lines.toString(), lines.all { it.startsWith("error: track cannot be read: ") })
        assertEquals("error: track cannot be read: std::invalid_argument", lines.last())
        assertTrue(lines.toString(), lines.none { "Répétition" in it || temporary.root.path in it })
    }

    /** The engine never sends these: the private functions are called as they are. */
    @Test
    fun numbersThatDoNotFitTogetherAreRefused() {
        val sound = recording("sound", 48_000, IntArray(48_000) { 1 })
        val path = sound.file.absolutePath.toByteArray()
        val target = File(folder, "out")

        // Each edit is kind, first, end, count and then count numbers: two for a Repeat, none for the others.
        val bytes = sound.file.readBytes()
        val refusedEdits = listOf(
            longArrayOf(0, 0), longArrayOf(0, 0, 24_000), // too few numbers
            longArrayOf(5, 0, 24_000, 0), longArrayOf(-1, 0, 24_000, 0), // no such kind
            longArrayOf(4, 0, 24_000, 0), longArrayOf(4, 0, 24_000, 1, 1), // a Repeat without its two numbers
            longArrayOf(4, 0, 24_000, 3, 1, 24_000, 0), longArrayOf(1, 0, 24_000, 2, 1, 24_000),
            longArrayOf(4, 0, 24_000, 2, 1), longArrayOf(1, 0, 24_000, -1), longArrayOf(1, 0, 24_000, Long.MAX_VALUE),
            longArrayOf(4, 0, 24_000, 2, -1, 24_000), longArrayOf(4, 0, 24_000, 2, 1, -1),
            longArrayOf(4, 0, 24_000, 2, 4_294_967_297, 24_000), // 1 once cut to 32 bits
        )
        for (edits in refusedEdits) {
            assertNull(edits.contentToString(), native("nativeRead").invoke(null, path, edits, LongArray(4)))
        }
        val facts = LongArray(4)
        assertNotNull(native("nativeRead").invoke(null, path, longArrayOf(4, 0, 24_000, 2, 2, 30_000), facts))
        assertEquals(108_000L, facts[2])
        assertArrayEquals(bytes, sound.file.readBytes())

        fun open(
            rates: IntArray = intArrayOf(48_000),
            frames: LongArray = longArrayOf(48_000),
            edits: Array<LongArray> = arrayOf(LongArray(0)),
            starts: LongArray = longArrayOf(0),
            levels: FloatArray = floatArrayOf(0f),
            rate: Int = 48_000,
            first: Long = 0,
            end: Long = Long.MAX_VALUE,
        ): Long = native("nativeOpen").invoke(
            null, arrayOf(path), rates, frames, edits, arrayOfNulls<DoubleArray>(1), arrayOfNulls<FloatArray>(1),
            arrayOfNulls<DoubleArray>(1), arrayOfNulls<FloatArray>(1), starts, levels, rate, first, end,
            target.absolutePath.toByteArray(), false, intArrayOf(10_000), arrayOfNulls<DoubleArray>(1),
            arrayOf(LongArray(0)),
        ) as Long
        val refused = listOf(
            open(rates = intArrayOf()), open(frames = longArrayOf(1, 1)), open(edits = emptyArray()),
            open(starts = longArrayOf()), open(levels = floatArrayOf()), open(rates = intArrayOf(-1)),
            open(frames = longArrayOf(-1)), open(starts = longArrayOf(-1)), open(rate = -1), open(first = -1),
            open(end = -1), open(edits = arrayOf(longArrayOf(0, 0))),
            open(edits = arrayOf(longArrayOf(4, 0, 24_000, 0))), open(edits = arrayOf(longArrayOf(1, -1, 24_000, 0))),
        )

        assertEquals(List(refused.size) { 0L }, refused)
        assertFalse(target.exists())
        val handle = open()
        assertTrue(handle != 0L)
        native("nativeClose").invoke(null, handle)
    }

    @Test
    fun whatCannotBeWrittenIsSaidAndTheLogNamesNoFile() {
        val sound = recording(ODD_NAME, 48_000, IntArray(48_000) { 100 })
        val part = MixPart(sound.file, 48_000, 48_000, emptyList(), 0, 0)
        val target = File(folder, "out")
        fun program(vararg parts: MixPart, rate: Int = 48_000, first: Long = 0, end: Long = Long.MAX_VALUE) =
            Program(parts.toList(), rate, first, end)

        assertNull(engine.write(program(), target, false))
        assertNull(engine.write(program(part, rate = 44_100), target, false))
        val unwritable = File(folder, "$ODD_NAME none/x.wav")
        assertEquals(MixStep.NotWritten, stepOnce(program(part), unwritable))
        assertEquals(MixStep.NotWritten, stepOnce(program(part, first = 48_000), target))
        assertFalse(target.exists())

        val lines = nativeLines()
        assertEquals(lines.toString(), 4, lines.size)
        assertEquals(List(2) { "error: mix refused: std::invalid_argument" }, lines.take(2))
        // On Windows the message of the error cannot hold such a path, and another class is thrown.
        assertTrue(lines[2], lines[2] in setOf("error: mix failed: WavError", "error: mix failed: std::system_error"))
        assertEquals("error: mix failed: std::invalid_argument", lines[3])
    }

    @Test
    fun aSoundThatIsGoneChangedOrDamagedIsNamedByItsPlace() {
        val kept = recording("kept", 48_000, IntArray(48_000) { 100 })
        val gone = recording("$ODD_NAME gone", 48_000, IntArray(48_000) { 100 })
        val damaged = File(folder, "damaged.wav").apply { writeText("not a sound") }
        val good = MixPart(kept.file, 48_000, 48_000, emptyList(), 0, 0)
        assertTrue(gone.file.delete())
        val target = File(folder, "out")

        val bad = listOf(
            good.copy(file = gone.file),
            good.copy(file = damaged),
            good.copy(recordedFrames = 47_999),
            good.copy(sampleRate = 44_100),
            good.copy(edits = listOf(Edit(EditKind.Trim, FrameRange(0, 48_000)))),
        )
        for (part in bad) {
            val writing = engine.write(Program(listOf(good, part), 48_000, 0, Long.MAX_VALUE), target, false)!!
            assertEquals("$part", MixStep.SoundGone, writing.step())
            assertEquals(1, writing.goneIndex)
            writing.close()
            assertFalse(target.exists())
        }

        // The first one too.
        val firstGone = Program(listOf(good.copy(file = gone.file), good), 48_000, 0, Long.MAX_VALUE)
        val first = engine.write(firstGone, target, false)!!
        assertEquals(MixStep.SoundGone, first.step())
        assertEquals(0, first.goneIndex)
        first.close()

        assertEquals(List(bad.size + 1) { "error: mix failed: SoundReadError" }, nativeLines())
        // The one that was read is closed.
        assertNotOpen(kept.file)
        assertTrue(kept.file.delete())
    }

    @Test
    fun aWritingByStepsIsDoneAfterItsLastSecondAndDoesNothingOnceClosed() {
        val sound = recording("steps", 8_000, IntArray(20_000) { 1 })
        val target = File(folder, "out")
        val writing = engine.write(programOf(listOf(track(sound)))!!, target, true)!!

        assertEquals(MixStep.More, writing.step())
        assertEquals(MixStep.More, writing.step())
        assertEquals(MixStep.Done, writing.step())
        assertEquals(0f, writing.turnedDownDb)
        assertNotOpen(sound.file)
        writing.close()
        writing.close()

        assertEquals(MixStep.NotWritten, writing.step())
        assertEquals(0f, writing.turnedDownDb)
        assertArrayEquals(sound.file.readBytes(), target.readBytes())
    }

    @Test
    fun theLevelReachesTheNativeSide() {
        val sound = recording("level", 8_000, IntArray(100) { 1_000_000 })
        val target = File(folder, "out")

        write(programOf(listOf(track(sound).copy(levelDb = -6)))!!, target)

        // 1 000 000 at -6 dB.
        assertTrue(samplesOf(target).all { abs(it - 501_187) <= 1 })
    }

    /** /dev/null takes the writes and refuses the sync: it shows that "durable" reaches the native side. */
    @Test
    fun onlyADurableWritingIsSynced() {
        val target = File("/dev/null")
        assumeTrue(System.getProperty("os.name") == "Linux")
        val sound = recording("durable", 8_000, IntArray(100) { 1 })
        val program = programOf(listOf(track(sound)))!!

        for ((durable, expected) in listOf(false to MixStep.Done, true to MixStep.NotWritten)) {
            val writing = engine.write(program, target, durable)!!
            assertEquals(expected, writing.step())
            writing.close()
        }
    }

    @Test
    fun aReadOnlyFolderIsNotWritten() {
        val sound = recording("sound", 48_000, IntArray(48_000) { 1 })
        val closed = temporary.newFolder("read only")
        val canBeMadeReadOnly = closed.setWritable(false) && !canCreateIn(closed)
        try {
            // Not for root, nor on Windows.
            assumeTrue(canBeMadeReadOnly)
            assertEquals(MixStep.NotWritten, stepOnce(programOf(listOf(track(sound)))!!, File(closed, "out.wav")))
        } finally {
            closed.setWritable(true)
        }
    }

    /** AC11: the click of a track is looked for in the file that is written. */
    @Test
    fun trimAndCutAtTheStartLeaveTheSoundAtItsMoment() {
        for (rate in listOf(48_000, 44_100)) {
            val click = IntArray(3 * rate).also { it[2 * rate + 7] = FULL_SCALE / 2 }
            // At 48 kHz and from 0:00: it gives the mix its rate, and its frame 0 is the time 0.
            val anchor = track(recording("anchor $rate", 48_000, IntArray(5 * 48_000)))
            val clicked = track(recording("click $rate", rate, click)).copy(start = TimeLine.ofMs(1_234) + 17)
            val before = clickAt(anchor, clicked)

            for (removed in listOf(rate / 10L, rate / 3L + 1, rate + 12_345L)) {
                val trim = Edit(EditKind.Trim, FrameRange(removed, clicked.numFrames))
                val cut = Edit(EditKind.Cut, FrameRange(0, removed))
                for (edit in listOf(trim, cut)) {
                    val after = clickAt(anchor, edited(clicked, edit))
                    val allowed = if (rate == 48_000) 0 else 1
                    assertTrue("$rate Hz, $edit: $before, then $after", abs(after - before) <= allowed)
                }
            }
            // After a cut in the middle, what is before it has not moved.
            val middle = Edit(EditKind.Cut, FrameRange(2L * rate + rate / 2, 2L * rate + rate / 2 + rate / 4))
            assertEquals(before, clickAt(anchor, edited(clicked, middle)))
        }
    }

    /** AC24. */
    @Test
    fun theSameProgramWritesTheSameBytesDurableOrNot() {
        var low = track(recording("$ODD_NAME low", 44_100, tone(44_100 * 2, 5_000.0, 0.5, 44_100)))
        low = edited(low, Edit(EditKind.FadeIn, FrameRange(0, 44_100)))
        val high = track(recording("$ODD_NAME high", 48_000, tone(48_000, 440.0, 0.5, 48_000)))
        val muted = track(recording("muted", 48_000, tone(48_000, 300.0, 0.9, 48_000))).copy(muted = true)
        val program = programOf(listOf(low, high.copy(start = TimeLine.ofMs(1_500), levelDb = -6), muted))!!
        val preview = File(folder, "preview")
        val exported = File(folder, "$ODD_NAME.wav.saving")

        write(program, preview, durable = false)
        write(program, exported, durable = true)

        assertArrayEquals(preview.readBytes(), exported.readBytes())
        assertEquals(48_000, rateOf(exported))
        // The 48 kHz sound starts at 1.5 s and lasts 1 s; the other one ends before it.
        assertEquals(120_000, samplesOf(exported).size)
    }

    /** AC25. */
    @Test
    fun anUntouched24BitTrackAloneKeepsItsSamples() {
        val noise = noise(100_000)
        noise[1] = -8_388_608
        noise[2] = FULL_SCALE
        val only = track(recording(ODD_NAME, 44_100, noise)).copy(start = TimeLine.ofMs(2_000))
        val other = track(recording("other", 48_000, tone(48_000, 440.0, 0.5, 48_000)))
        val target = File(folder, "out")

        write(programOf(listOf(only))!!, target)
        assertArrayEquals(only.recording.file.readBytes(), target.readBytes())

        write(programOf(listOf(other, only), current = only, only = true)!!, target)
        assertArrayEquals(only.recording.file.readBytes(), target.readBytes())

        // Wherever no edit changed it: the two sides of a cut fade over 5 ms.
        write(programOf(listOf(edited(only, Edit(EditKind.Cut, FrameRange(10_000, 20_000)))))!!, target)
        val cut = samplesOf(target)
        assertEquals(noise.size - 10_000, cut.size)
        assertArrayEquals(noise.copyOfRange(0, 9_700), cut.copyOfRange(0, 9_700))
        assertArrayEquals(noise.copyOfRange(20_300, noise.size), cut.copyOfRange(10_300, cut.size))
    }

    /** AC12. */
    @Test
    fun theRecordingsKeepTheirBytesAndAreClosedAfterEachCall() {
        val values = tone(48_000 * 3, 440.0, 0.9, 48_000)
        val source = recording("$ODD_NAME source", 48_000, values)
        val bytes = source.file.readBytes()
        val edit = Edit(EditKind.FadeOut, FrameRange(0, 48_000))
        fun afterwards(call: (Track) -> Unit) {
            val copy = File(folder, "copy.wav").apply { writeBytes(bytes) }
            call(Track(1, Recording("copy", copy, copy.length(), 3_000), 48_000, 144_000, 2_400, 1f, listOf(edit)))
            assertArrayEquals(bytes, copy.readBytes())
            assertNotOpen(copy)
            assertTrue(copy.delete())
        }
        val target = File(folder, "out")

        afterwards { assertNotNull(engine.read(it.recording.file, it.edits)) }
        afterwards { assertNull(engine.read(it.recording.file, listOf(Edit(EditKind.Cut, FrameRange(0, 1))))) }
        afterwards { write(programOf(listOf(it))!!, target, durable = true) }
        // Too loud: read twice.
        afterwards { assertTrue(write(programOf(listOf(it, it.copy(id = 2)))!!, target) > 0f) }
        afterwards {
            assertEquals(MixStep.NotWritten, stepOnce(programOf(listOf(it))!!, File(folder, "none/x.wav")))
        }
        afterwards {
            // Given up after its first second.
            val writing = engine.write(programOf(listOf(it))!!, target, false)!!
            assertEquals(MixStep.More, writing.step())
            writing.close()
        }
        assertArrayEquals(bytes, source.file.readBytes())
    }

    /** AC26. */
    @Test
    fun aSumThatIsTooLoudIsTurnedDownByTheDbItSays() {
        val full = tone(48_000, 440.0, 1.0, 48_000)
        val tracks = listOf(track(recording("one", 48_000, full)), track(recording("two", 48_000, full)))
        val target = File(folder, "out")

        val db = write(programOf(tracks)!!, target)

        // 20 log10(2 / 0.99).
        assertEquals(6.108f, db, 0.01f)
        val loudest = samplesOf(target).maxOf { abs(it) } / 8_388_608.0
        assertTrue("$loudest", loudest > 0.98 && loudest < 1.0)
    }

    @Test
    fun aSelectionThatBeginsInAFadeIsThatPartOfTheWhole() {
        var low = track(recording("low", 44_100, tone(44_100 * 4, 440.0, 0.4, 44_100)))
        low = edited(low, Edit(EditKind.FadeIn, FrameRange(0, 2 * 44_100)))
        low = low.copy(start = TimeLine.ofMs(500))
        val high = track(recording("high", 48_000, tone(48_000 * 3, 700.0, 0.4, 48_000)))
        val tracks = listOf(low, high)
        val whole = File(folder, "whole")
        val part = File(folder, "part")
        val all = programOf(tracks, current = low)!!
        val selected = programOf(tracks, current = low, selection = FrameRange(12_345, 3 * 44_100 + 1))!!

        assertEquals(0f, write(all, whole))
        assertEquals(0f, write(selected, part))

        val expected = samplesOf(whole).copyOfRange((selected.first - all.first).toInt(), (selected.end - all.first).toInt())
        assertTrue(expected.any { it != 0 })
        assertArrayEquals(expected, samplesOf(part))
    }

    @Test
    fun eightTracksOfTwoMinutesAreWrittenInUnderThreeSeconds() {
        val tracks = MutableList(8) {
            val rate = if (it % 2 == 0) 48_000 else 44_100
            track(recording("sound $it", rate, tone(rate * 120, 440.0, 0.1, rate)))
        }
        for (edit in listOf(
            Edit(EditKind.Cut, FrameRange(48_000, 96_000)),
            Edit(EditKind.FadeIn, FrameRange(0, 480_000)),
            Edit(EditKind.FadeOut, FrameRange(4_800_000, 5_000_000)),
            Edit(EditKind.Cut, FrameRange(960_000, 1_000_000)),
            Edit(EditKind.Trim, FrameRange(4_800, 5_500_000)),
        )) {
            tracks[0] = edited(tracks[0], edit)
        }
        val program = programOf(tracks)!!
        val target = File(folder, "out")

        val start = System.nanoTime()
        write(program, target)
        val ms = (System.nanoTime() - start) / 1_000_000

        println("8 tracks of 2 minutes written in $ms ms")
        assertTrue("$ms ms", ms < 3_000)
        assertEquals(48_000, rateOf(target))
    }

    /** AC5 and AC6, in the file that is exported. */
    @Test
    fun aRepeatedPartIsExportedWithItsCopiesExactSilenceAndShortJoints() {
        for (rate in listOf(48_000, 44_100)) {
            val h = (rate + 100) / 200 // 5 ms
            val values = IntArray(2 * rate) { noise(2 * rate)[it] / 4 }
            val only = track(recording("$ODD_NAME noise $rate", rate, values))
            val bytes = only.recording.file.readBytes()
            val part = FrameRange(rate / 2L, rate.toLong())
            val length = (part.end - part.first).toInt()
            for (gap in listOf(0, 1, h, rate / 4)) {
                val every = length + gap
                val target = File(folder, "out")

                write(programOf(listOf(edited(only, repeat(part, 3, every.toLong()))))!!, target)

                val result = samplesOf(target)
                val label = "$rate Hz, gap $gap"
                assertEquals(label, values.size + 3 * every, result.size)
                val first = part.first.toInt()
                val end = part.end.toInt()
                assertArrayEquals(label, values.copyOfRange(0, end - h), result.copyOfRange(0, end - h))
                assertArrayEquals(
                    label,
                    values.copyOfRange(end + h, values.size),
                    result.copyOfRange(end + 3 * every + h, result.size),
                )
                for (copy in 1..3) {
                    val start = first + copy * every
                    assertArrayEquals(
                        "$label, copy $copy",
                        values.copyOfRange(first + h, end - h),
                        result.copyOfRange(start + h, start + length - h),
                    )
                    if (gap > 2 * h) {
                        val silence = result.copyOfRange(start - gap + h, start - h)
                        assertTrue("$label, copy $copy", silence.all { it == 0 })
                    }
                }
            }
            assertArrayEquals(bytes, only.recording.file.readBytes())
        }
    }

    /** A part that starts in the first 5 ms, and a gap of one frame: the two clicks of the first rules. */
    @Test
    fun noJointOfARepeatedToneIsAClickInTheExport() {
        for (rate in listOf(48_000, 44_100)) {
            val only = track(recording("tone $rate", rate, tone(rate, 220.0, 0.5, rate)))
            val largest = largestStep(tone(rate, 220.0, 0.5, rate))
            for (first in listOf(0L, 25L, 125L, rate / 4L)) {
                for (gap in listOf(0, 1, 20, rate / 10)) {
                    val part = FrameRange(first, first + rate / 2)
                    val every = rate / 2L + gap
                    val target = File(folder, "out")

                    write(programOf(listOf(edited(only, repeat(part, 2, every))))!!, target)

                    val result = samplesOf(target)
                    // A copy of the start of the sound starts as the sound starts.
                    if (first == 0L) {
                        for (copy in 1..2) {
                            result[(copy * every).toInt() - 1] = result[(copy * every).toInt()]
                        }
                    }
                    val step = largestStep(result)
                    assertTrue("$rate Hz, first $first, gap $gap: $step for $largest", step <= 1.2 * largest)
                }
            }
        }
    }

    @Test
    fun aRefusedRepeatGivesNullAndTheLogNamesNoFile() {
        val sound = recording(ODD_NAME, 48_000, IntArray(48_000) { 100 })
        val bytes = sound.file.readBytes()
        val part = FrameRange(0, 24_000)
        val refused = listOf(
            repeat(part, 0, 24_000), repeat(part, 100, 24_000), repeat(part, 1, 23_999),
            repeat(part, 99, 48_000L * 60), repeat(FrameRange(0, 2_399), 1, 24_000),
        )

        for (edit in refused) {
            assertNull("$edit", engine.read(sound.file, listOf(edit)))
        }

        assertEquals(List(refused.size) { "error: track cannot be read: std::invalid_argument" }, nativeLines())
        assertArrayEquals(bytes, sound.file.readBytes())
    }

    /**
     * The shape that is drawn from memory against the one read from the file: never lower, and never more than the
     * loudest of the peak itself and its two neighbours. Left out: the groups within 5 ms of a joint, since
     * Shapes.repeated does not know the blends and fades there, and the real peak can be higher or lower.
     */
    @Test
    fun theShapeWorkedOutFromMemoryAgreesWithTheFileAwayFromTheJoints() {
        val rate = 48_000
        val h = 240L
        // A quiet floor with a click every 1 000 frames, away from the ends of the part.
        val values = IntArray(2 * rate) { if (it % 1_000 == 500) 4_000_000 + it else 1_000 + it % 7 }
        val sound = recording("clicks", rate, values)
        val whole = engine.read(sound.file, emptyList())!!
        for ((part, every) in listOf(
            FrameRange(10_000, 30_000) to 20_000L,
            FrameRange(10_000, 30_000) to 20_001L,
            FrameRange(10_000, 30_000) to 33_333L,
            FrameRange(48_000, 96_000) to 50_017L,
        )) {
            val edit = repeat(part, 3, every)
            val drawn = Shapes.repeated(whole.peaks, whole.numFrames, edit)

            val real = engine.read(sound.file, listOf(edit))!!.peaks

            assertEquals(real.size, drawn.size)
            val gap = every - (part.end - part.first)
            val joints = (1..3).flatMap { copy ->
                val start = part.first + copy * every
                listOf(start - gap, start)
            }
            var compared = 0
            for (group in real.indices) {
                if (joints.any { 64L * group < it + h && 64L * group + 64 > it - h }) {
                    continue
                }
                compared++
                val label = "$part every $every, peak $group: ${drawn[group]} for ${real[group]}"
                assertTrue(label, drawn[group] >= real[group])
                val near = maxOf(0, group - 1)..minOf(real.size - 1, group + 1)
                assertTrue(label, drawn[group] <= near.maxOf { real[it] })
            }
            assertTrue("$compared of ${real.size}", compared > real.size * 9 / 10)
        }
    }

    private fun repeat(part: FrameRange, copies: Int, every: Long) = Edit(EditKind.Repeat, part, copies, every)

    private fun largestStep(samples: IntArray): Int =
        (1 until samples.size).maxOf { abs(samples[it] - samples[it - 1]) }

    private fun track(recording: Recording): Track {
        val shape = engine.read(recording.file, emptyList())!!
        return Track(++ids, recording, shape.sampleRate, shape.recordedFrames, shape.minFrames, 1f)
    }

    /** As the controller: the length comes from the engine, the new start from Placing. */
    private fun edited(track: Track, edit: Edit): Track {
        val shape = engine.read(track.recording.file, track.edits + edit)!!
        return Placing.edited(track, edit, shape.numFrames)
    }

    private fun programOf(
        tracks: List<Track>,
        current: Track = tracks.first(),
        only: Boolean = false,
        selection: FrameRange? = null,
    ): Program? = com.muffledduck.app.tracks.programOf(tracks, current, only, selection)

    /** Steps to the end. Returns by how many dB it was turned down. */
    private fun write(program: Program, target: File, durable: Boolean = false): Float {
        val writing = engine.write(program, target, durable)!!
        var step = writing.step()
        while (step == MixStep.More) {
            step = writing.step()
        }
        assertEquals(MixStep.Done, step)
        val db = writing.turnedDownDb
        writing.close()
        return db
    }

    private fun stepOnce(program: Program, target: File): MixStep {
        val writing = engine.write(program, target, false)!!
        return writing.step().also { writing.close() }
    }

    /** The frame of the loudest sample of the mix of both. */
    private fun clickAt(anchor: Track, clicked: Track): Int {
        val target = File(folder, "clicked")
        write(programOf(listOf(anchor, clicked))!!, target)
        val samples = samplesOf(target)
        return samples.indices.maxBy { abs(samples[it]) }
    }

    /** Only Linux can tell; Windows refuses to delete an open file instead. */
    private fun assertNotOpen(file: File) {
        val open = File("/proc/self/fd").listFiles().orEmpty().map { runCatching { it.canonicalPath }.getOrNull() }
        assertFalse("$file is open", file.canonicalPath in open)
    }

    private fun native(name: String) =
        NativeTrackEngine::class.java.declaredMethods.single { it.name == name }.apply { isAccessible = true }

    private fun canCreateIn(folder: File): Boolean {
        val probe = File(folder, "probe")
        return runCatching { probe.createNewFile() }.getOrDefault(false).also { probe.delete() }
    }

    private fun nativeLines(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    private fun tone(frames: Int, hz: Double, amplitude: Double, sampleRate: Int) =
        IntArray(frames) { (amplitude * FULL_SCALE * sin(2 * PI * hz * it / sampleRate)).roundToInt() }

    private fun noise(frames: Int) = IntArray(frames) { (it * 7919 % 16_777_216) - 8_388_608 }

    /** A mono 24-bit WAV with the header that the library writes. */
    private fun recording(name: String, sampleRate: Int, samples: IntArray): Recording {
        val data = samples.size * 3
        val bytes = ByteBuffer.allocate(44 + data + data % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data + data % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(data)
        for (sample in samples) {
            bytes.put(sample.toByte()).put((sample shr 8).toByte()).put((sample shr 16).toByte())
        }
        val file = File(folder, "$name.wav").apply { writeBytes(bytes.array()) }
        return Recording(name, file, file.length(), samples.size * 1_000L / sampleRate)
    }

    private fun rateOf(file: File): Int =
        ByteBuffer.wrap(file.readBytes(), 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt()

    private fun samplesOf(file: File): IntArray {
        val bytes = file.readBytes()
        val size = ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() / 3
        return IntArray(size) {
            val at = 44 + 3 * it
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
        }
    }
}

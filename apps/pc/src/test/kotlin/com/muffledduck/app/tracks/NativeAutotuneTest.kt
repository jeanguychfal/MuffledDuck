package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.pc.PcNative
import com.muffledduck.app.record.Recording
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

private const val RATE = 48_000

/** A note to synthesize, from [start] to [end] in seconds. Two without a gap between them are joined. */
private class Sung(val start: Double, val end: Double, val midi: Double, val vibratoCents: Double = 0.0)

private typealias Synth = (List<Sung>, Int, Double) -> FloatArray

/**
 * The autotune with the real library, on files: sounds whose pitch is known are written, searched through
 * NativePitchEngine, corrected with programOf, written by NativeTrackEngine and read again (ADR 0014, "Tests").
 */
class NativeAutotuneTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = NativeTrackEngine()
    private val pitch = NativePitchEngine()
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
    fun theNotesFoundAreThoseThatWereSynthesized() {
        val notes = scale(joined = true)
        // Then noise, which has sound but no note: the two times differ.
        val samples = voice(notes, RATE, 6.0)
        val random = Random(9)
        for (i in (4.5 * RATE).toInt() until samples.size) {
            samples[i] = (0.1 * random.nextGaussian()).toFloat()
        }
        val sound = recording(ODD_NAME, RATE, samples)

        val map = search(sound)

        assertEquals(RATE, map.sampleRate)
        assertEquals(samples.size.toLong(), map.recordedFrames)
        assertEquals(8, map.notes.size)
        assertEquals(map.marks.size, map.pitches.size)
        var next = 0
        map.notes.forEachIndexed { i, note ->
            assertEquals(next, note.firstMark)
            next = note.endMark
            assertEquals("note $i", notes[i].midi, note.midi, 0.05)
            assertEquals("note $i", i > 0, note.joined)
            // Away from the slides: one mark for each period that was synthesized, at its pitch.
            val period = RATE / hertz(notes[i].midi)
            var held = 0
            for (mark in note.firstMark until note.endMark - 1) {
                if (map.marks[mark] > (notes[i].start + 0.05) * RATE && map.marks[mark] < (notes[i].end - 0.05) * RATE) {
                    assertEquals("mark $mark", period, map.marks[mark + 1] - map.marks[mark], 0.03 * period)
                    assertEquals("mark $mark", notes[i].midi, map.pitches[mark].toDouble(), 0.3)
                    held++
                }
            }
            assertTrue("note $i: $held", held > 30)
        }
        assertEquals(map.marks.size, next)
        assertEquals(4.0, map.clearSeconds, 0.2)
        assertEquals(5.5, map.soundSeconds, 0.2)

        val apart = search(recording("apart", 44_100, voice(scale(joined = false), 44_100, 4.9)))
        assertEquals(44_100, apart.sampleRate)
        assertEquals((4.9 * 44_100).toInt().toLong(), apart.recordedFrames)
        assertEquals(List(8) { false }, apart.notes.map { it.joined })
    }

    /** AC3. */
    @Test
    fun theNotesOfTheThreeSoundsGoToTheNearestNoteWithinFiveCents() {
        val notes = scale(joined = true)
        for ((name, synth) in SOUNDS) {
            for (rate in listOf(44_100, RATE)) {
                val sound = recording("$name $rate", rate, synth(notes, rate, 4.3))
                val track = tuned(sound, Autotune())

                val out = export(track.first, track.second)

                assertEquals("$name $rate", sound.numFrames(), out.size.toLong())
                notes.forEachIndexed { i, note ->
                    val off = centsOff(out, rate, note.midi.roundToInt().toDouble(), note.start + 0.06, note.end - 0.06)
                    assertEquals("$name at $rate Hz, note $i", 0.0, off, 5.0)
                }
            }
        }
    }

    /** AC6. */
    @Test
    fun theStrengthSaysHowFarTheNotesGoAndHowFlatTheyAre() {
        // 40 cents off, apart.
        val notes = List(4) { Sung(0.1 + 0.8 * it, 0.7 + 0.8 * it, 55.0 + 2 * it + if (it % 2 == 0) 0.4 else -0.4) }
        for ((name, synth) in SOUNDS) {
            val (track, maps) = tuned(recording(name, RATE, synth(notes, RATE, 3.4)), Autotune(strength = 25))

            val out = export(track, maps)

            notes.forEachIndexed { i, note ->
                val half = (note.midi + note.midi.roundToInt()) / 2
                val off = centsOff(out, RATE, half, note.start + 0.06, note.end - 0.06)
                assertEquals("$name, note $i", 0.0, off, 5.0)
            }
        }
        for (cents in listOf(50.0, 100.0)) {
            val vibrato = listOf(Sung(0.1, 2.1, 57.35, cents))
            val (track, maps) =
                tuned(recording("vibrato $cents", RATE, voice(vibrato, RATE, 2.2)), Autotune(strength = 100))

            val flat = readings(export(track, maps), RATE, 57.0, 0.4, 1.9)

            assertTrue(flat.size > 200)
            assertTrue("$cents: ${flat.maxOf { abs(it) }}", flat.all { abs(it) < 10.0 })

            // At 0 %, without corrections by hand: the very same program, and the samples of the recording.
            val none = track.copy(autotune = Autotune(strength = 0))
            assertEquals(programOf(listOf(track.copy(autotune = null))), programOf(listOf(none), maps))
            assertArrayEquals(track.recording.file.readBytes(), bytes(none, maps))
        }
    }

    /**
     * The strength above 50 % flattens a note by its periods in seconds, so the mixer must take the map at the rate
     * of the recording, also when that is not 48 kHz.
     */
    @Test
    fun aRecordingAt44100IsFlattenedToItsNoteAtFullStrength() {
        val vibrato = listOf(Sung(0.1, 2.1, 57.35, 100.0))
        val sound = recording("vibrato", 44_100, voice(vibrato, 44_100, 2.2))
        val (track, maps) = tuned(sound, Autotune(strength = 100))

        val flat = readings(export(track, maps), 44_100, 57.0, 0.4, 1.9)

        assertTrue(flat.size > 200)
        assertTrue("${flat.maxOf { abs(it) }}", flat.all { abs(it) < 10.0 })
    }

    /** AC7. */
    @Test
    fun theSoundKeepsItsLengthAndAnAttackItsMoment() {
        val notes = List(8) { Sung(0.2 + 0.4 * it, 0.6 + 0.4 * it, 52 + (it % 3) * 2 + 0.3) }
        val sound = recording("plucks", RATE, guitar(notes, RATE, 3.5))
        val map = search(sound)
        assertEquals(8, map.notes.size)
        val before = samplesOf(sound.file)
        for (by in listOf(-5, -2, 2, 5)) {
            // Every note by hand, `by` semitones from where it was played.
            val fixes = map.notes.map { NoteFix(middle(map, it), it.midi.roundToInt() + by) }
            val (track, maps) = track(sound) to mapOf(sound.file to map)

            val out = export(track.copy(autotune = Autotune(fixes = fixes)), maps)

            assertEquals(before.size, out.size)
            assertFalse(before.contentEquals(out))
            for (note in notes) {
                assertEquals("by $by at ${note.start}", attack(before, note.start), attack(out, note.start), 0.010)
            }
        }
    }

    /** AC9. */
    @Test
    fun aTuningOf442TakesTheNotesToThoseOf442() {
        val offset = 12 * log2(442.0 / 440.0)
        val notes = scale(joined = true)
        val (track, maps) = tuned(recording("scale", RATE, sax(notes, RATE, 4.3)), Autotune(a4Hz = 442f))

        val out = export(track, maps)

        notes.forEachIndexed { i, note ->
            val target = (note.midi - offset).roundToInt() + offset
            assertEquals("note $i", 0.0, centsOff(out, RATE, target, note.start + 0.06, note.end - 0.06), 5.0)
        }
    }

    /** AC11: what trim, cut and fades give is what they give on the sound already tuned. */
    @Test
    fun theEditsComeAfterTheTuning() {
        val notes = scale(joined = true)
        val sound = recording("source", RATE, voice(notes, RATE, 4.3))
        val (track, maps) = tuned(sound, Autotune(key = MusicalKey(7, false), strength = 80))
        // The tuned whole, as a recording of its own.
        val whole = File(folder, "whole.wav").apply { writeBytes(bytes(track, maps)) }
        val plain = track(Recording("whole", whole, whole.length(), 4_300))

        var edited = track
        var expected = plain
        for (edit in listOf(
            Edit(EditKind.Trim, FrameRange(2_000, 180_000)),
            // From the middle of the third note to the middle of the fifth.
            Edit(EditKind.Cut, FrameRange((1.35 * RATE).toLong(), (2.35 * RATE).toLong())),
            Edit(EditKind.FadeIn, FrameRange(0, 20_000)),
            Edit(EditKind.FadeOut, FrameRange(100_000, 125_000)),
        )) {
            edited = edited(edited, edit)
            expected = edited(expected, edit)
        }
        val result = export(edited, maps)
        val wanted = export(expected, emptyMap())

        assertEquals(wanted.size, result.size)
        // The whole was rounded to 24 bits before its edits, the track was not.
        val far = result.indices.filter { abs(result[it] - wanted[it]) > 1.5f / 8_388_608 }
        assertTrue("${far.size} from ${far.firstOrNull()}", far.isEmpty())
        val untuned = export(edited, emptyMap())
        assertFalse(result.contentEquals(untuned))
        // The rest of the cut third note is in tune, at its new place.
        val third = notes[2]
        val off = centsOff(result, RATE, third.midi.roundToInt().toDouble(), third.start, 1.35 - 2_000.0 / RATE - 0.05)
        assertEquals(0.0, off, 6.0)
    }

    /** AC12. */
    @Test
    fun theSwitchOffGivesTheSoundAsItWasAndOnAgainTheSameSound() {
        val sound = recording("source", RATE, voice(scale(joined = true), RATE, 4.3))
        val (track, maps) = tuned(sound, Autotune(strength = 75))
        val placed = track.copy(start = TimeLine.ofMs(700), levelDb = -3)
        val on = bytes(placed, maps)
        val off = placed.copy(autotune = placed.autotune!!.copy(on = false))

        assertArrayEquals(bytes(placed.copy(autotune = null), emptyMap()), bytes(off, maps))
        assertFalse(on.contentEquals(bytes(off, maps)))
        assertArrayEquals(on, bytes(off.copy(autotune = off.autotune!!.copy(on = true)), maps))
    }

    /** AC14: the preview and the export are the same samples, and the recording keeps its bytes. */
    @Test
    fun thePreviewAndTheExportAreTheSameAndTheRecordingIsUntouched() {
        val sound = recording(ODD_NAME, RATE, sax(scale(joined = true), RATE, 4.3))
        val before = sound.file.readBytes()
        val (track, maps) = tuned(sound, Autotune())
        val program = programOf(listOf(track), maps)

        val preview = File(folder, "preview")
        val exported = File(folder, "$ODD_NAME.wav.saving")
        write(program, preview, durable = false)
        write(program, exported, durable = true)

        assertArrayEquals(preview.readBytes(), exported.readBytes())
        assertArrayEquals(before, sound.file.readBytes())
        assertNotOpen(sound.file)
    }

    /** AC15, and each note of a track moved by its own numbers. */
    @Test
    fun twoTracksOfOneRecordingAreTunedEachInItsOwnWay() {
        val notes = scale(joined = false)
        val sound = recording("source", RATE, voice(notes, RATE, 4.9))
        val map = search(sound)
        assertEquals(8, map.notes.size)
        val maps = mapOf(sound.file to map)
        // By hand: the second note 3 semitones up, the fifth left as played, the others 2 down.
        val fixes = map.notes.mapIndexed { i, note ->
            val midi = note.midi.roundToInt() + if (i == 1) 3 else -2
            NoteFix(middle(map, note), if (i == 4) null else midi)
        }
        val first = track(sound).copy(autotune = Autotune(fixes = fixes))
        val second = track(sound).copy(start = TimeLine.ofMs(5_000), autotune = Autotune(key = MusicalKey(0, false)))

        val out = export(listOf(first, second), maps)

        notes.forEachIndexed { i, note ->
            val from = note.start + 0.06
            val to = note.end - 0.06
            val played = note.midi.roundToInt()
            val byHand = when (i) {
                1 -> played + 3.0
                4 -> note.midi
                else -> played - 2.0
            }
            assertEquals("first track, note $i", 0.0, centsOff(out, RATE, byHand, from, to), 5.0)
            // C major: F#4 is not in it, and 65.70 is nearer to F than to G.
            val inKey = if (i == 6) 65.0 else played.toDouble()
            assertEquals("second track, note $i", 0.0, centsOff(out, RATE, inKey, 5.0 + from, 5.0 + to), 5.0)
        }
    }

    /** Joined notes are moved as one phrase, with a passage from one to the next. */
    @Test
    fun whetherNotesAreJoinedReachesTheMixer() {
        val sound = recording("source", RATE, voice(scale(joined = true), RATE, 4.3))
        val (track, maps) = tuned(sound, Autotune())
        val map = maps.getValue(sound.file)
        val apart = PitchMap(
            map.sampleRate, map.recordedFrames, map.marks, map.pitches, map.notes.map { it.copy(joined = false) },
            map.clearSeconds, map.soundSeconds,
        )

        assertFalse(bytes(track, maps).contentEquals(bytes(track, mapOf(sound.file to apart))))
    }

    /** AC24: what a command leaves without a correction by hand is, sample for sample, the sound of part 1. */
    @Test
    fun withoutACorrectionByHandTheSoundIsThatOfTheAutomaticCorrection() {
        for ((name, synth) in SOUNDS) {
            val sound = recording(name, RATE, synth(scale(joined = true), RATE, 4.3))
            for (strength in listOf(25, 80)) {
                val (track, maps) = tuned(sound, Autotune(key = MusicalKey(7, false), strength = strength))
                val map = maps.getValue(sound.file)
                val automatic = bytes(track, maps)

                val moved = track.copy(autotune = NoteBars.moved(setOf(1, 2), 2, track, map))
                val original = moved.copy(autotune = NoteBars.original(setOf(4), moved, map))
                assertFalse(name, automatic.contentEquals(bytes(moved, maps)))
                assertFalse(name, bytes(moved, maps).contentEquals(bytes(original, maps)))
                val back = original.copy(autotune = NoteBars.automatic(setOf(1, 2, 4), original, map))

                assertEquals(name, track, back)
                assertArrayEquals(name, automatic, bytes(back, maps))
                // A fix that is in no note.
                val elsewhere = track.copy(autotune = track.autotune!!.copy(fixes = listOf(NoteFix(1, 70))))
                assertArrayEquals(name, automatic, bytes(elsewhere, maps))
            }
        }
    }

    /** AC27. */
    @Test
    fun aNoteMovedByHandIsInTuneAtAnyStrengthAndTheOthersKeepTheirPitch() {
        val notes = scale(joined = true)
        // Played 58.85 and 64.35: from the notes 59 and 64 to 62 and 62.
        val places = mapOf(2 to 62, 5 to 62)
        for ((name, synth) in SOUNDS) {
            val sound = recording(name, RATE, synth(notes, RATE, 4.3))
            val map = search(sound)
            val maps = mapOf(sound.file to map)
            for (strength in listOf(0, 25, 50, 75, 100)) {
                val track = track(sound).copy(autotune = Autotune(strength = strength))
                val up = track.copy(autotune = NoteBars.moved(setOf(2), 3, track, map))
                val moved = up.copy(autotune = NoteBars.moved(setOf(5), -2, up, map))
                val before = export(track, maps)

                val out = export(moved, maps)

                notes.forEachIndexed { i, note ->
                    val from = note.start + 0.06
                    val to = note.end - 0.06
                    val place = places[i]
                    val say = "$name at $strength %, note $i"
                    if (place != null) {
                        assertEquals(say, 0.0, centsOff(out, RATE, place.toDouble(), from, to), 5.0)
                    } else {
                        val target = note.midi.roundToInt()
                        val heard = note.midi + min(1.0, strength / 50.0) * (target - note.midi)
                        val kept = centsOff(before, RATE, heard, from, to)
                        assertEquals(say, kept, centsOff(out, RATE, heard, from, to), 2.0)
                    }
                }
            }
        }
    }

    /** AC28. */
    @Test
    fun originalGivesTheNoteItsPitchBack() {
        val notes = scale(joined = true)
        for ((name, synth) in SOUNDS) {
            val sound = recording(name, RATE, synth(notes, RATE, 4.3))
            val recorded = samplesOf(sound.file)
            for (strength in listOf(50, 100)) {
                val (track, maps) = tuned(sound, Autotune(strength = strength))
                val map = maps.getValue(sound.file)
                // 40 cents off the nearest note, and 35.
                val original = track.copy(autotune = NoteBars.original(setOf(3, 5), track, map))

                val out = export(original, maps)

                for (i in listOf(3, 5)) {
                    val from = notes[i].start + 0.06
                    val to = notes[i].end - 0.06
                    val played = centsOff(recorded, RATE, notes[i].midi, from, to)
                    assertEquals("$name, note $i", played, centsOff(out, RATE, notes[i].midi, from, to), 2.0)
                }
            }
        }
    }

    /** AC29. */
    @Test
    fun aNewKeyOrStrengthDoesNotMoveCorrectionsAndTheyStayOnTheirSoundAfterTrimAndCut() {
        val notes = scale(joined = true)
        for ((name, synth) in SOUNDS) {
            val sound = recording(name, RATE, synth(notes, RATE, 4.3))
            val (track, maps) = tuned(sound, Autotune())
            val map = maps.getValue(sound.file)
            val up = track.copy(autotune = NoteBars.moved(setOf(2), 3, track, map))
            val corrected = up.copy(autotune = NoteBars.original(setOf(5), up, map))
            val recorded = samplesOf(sound.file)
            // Trimmed to 4_000 frames on, then a cut within the second note and one within the fifth.
            val edits = listOf(
                Edit(EditKind.Trim, FrameRange(4_000, 200_000)),
                Edit(EditKind.Cut, FrameRange(34_000, 42_000)),
                Edit(EditKind.Cut, FrameRange(98_000, 104_000)),
            )
            // Where 2 to 3 and 5 are then, in seconds of the recording less what was taken before them.
            val before = (4_000 + 8_000).toDouble() / RATE
            val after = (4_000 + 8_000 + 6_000).toDouble() / RATE
            for (autotune in listOf(
                corrected.autotune!!,
                corrected.autotune!!.copy(key = MusicalKey(0, false)),
                corrected.autotune!!.copy(strength = 100),
                corrected.autotune!!.copy(key = MusicalKey(6, true), strength = 0),
            )) {
                var edited = corrected.copy(autotune = autotune)
                val whole = export(edited, maps)
                edits.forEach { edited = edited(edited, it) }
                val out = export(edited, maps)
                val say = "$name, ${autotune.key}, ${autotune.strength} %"
                for ((samples, taken) in listOf(whole to listOf(0.0, 0.0), out to listOf(before, after))) {
                    val third = notes[2]
                    val hand = centsOff(samples, RATE, 62.0, third.start + 0.06 - taken[0], third.end - 0.06 - taken[0])
                    assertEquals("$say, by hand", 0.0, hand, 5.0)
                    val sixth = notes[5]
                    val from = sixth.start + 0.06
                    val to = sixth.end - 0.06
                    val played = centsOff(recorded, RATE, sixth.midi, from, to)
                    val left = centsOff(samples, RATE, sixth.midi, from - taken[1], to - taken[1])
                    assertEquals("$say, original", played, left, 2.0)
                }
            }
        }
    }

    /** AC29: the bars are drawn where EditedTime says the recording goes, which is where the library puts it. */
    @Test
    fun afterATrimAndACutTheSamplesAreThoseOfThePieces() {
        // Noise: a sample is found nowhere else.
        val random = Random(5)
        val samples = FloatArray(2 * RATE) { (0.2 * random.nextGaussian()).toFloat() }
        val sound = recording("noise", RATE, samples)
        val recorded = samplesOf(sound.file)
        var track = track(sound)
        for (edit in listOf(
            Edit(EditKind.Trim, FrameRange(5_000, 90_000)),
            Edit(EditKind.Cut, FrameRange(20_000, 31_000)),
            Edit(EditKind.Cut, FrameRange(50_000, 50_000 + track.minFrames)),
        )) {
            track = edited(track, edit)
        }

        val out = export(track, emptyMap())
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)

        assertEquals(3, pieces.size)
        assertEquals(pieces.sumOf { it.length }, out.size.toLong())
        // The library blends 5 ms on each side of the joint of a cut, and fades as long the two ends of a trim.
        val blended = RATE / 200
        for (piece in pieces) {
            val wrong = (blended until piece.length - blended).count {
                out[(piece.first + it).toInt()] != recorded[(piece.recorded + it).toInt()]
            }
            assertEquals("$piece", 0, wrong)
        }
    }

    @Test
    fun theSearchGoesByStepsAndGivesItsMapToNoteSearch() {
        val sound = recording("source", RATE, voice(scale(joined = true), RATE, 4.3))
        val lines = mutableListOf<String>()
        val search = NoteSearch(pitch, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { it() }) {
            lines.add(it)
        }
        val percents = mutableListOf<Int>()
        var found: PitchMap? = null

        search.start(track(sound), percents::add) { found = it }

        assertEquals(8, found!!.notes.size)
        assertEquals(percents.sorted().distinct(), percents)
        assertTrue("$percents", percents.size >= 4 && percents.all { it in 1..99 })
        assertTrue(lines.toString(), lines.single().contains("notes: 8, clear: "))
        assertNotOpen(sound.file)
    }

    @Test
    fun aRecordingThatCannotBeSearchedSaysSoAndTheLogNamesNoFile() {
        val samples = voice(scale(joined = true), RATE, 4.3)
        val sound = recording(ODD_NAME, RATE, samples)
        val damaged = File(folder, "$ODD_NAME damaged.wav").apply { writeText("not a sound") }

        assertNull(pitch.open(sound.file, -1, samples.size.toLong()))
        assertNull(pitch.open(sound.file, RATE, -1))
        fun fails(file: File, rate: Int = RATE, frames: Long = samples.size.toLong()) {
            val search = pitch.open(file, rate, frames)!!
            assertNull("$file $rate $frames", search.step())
            search.close()
            search.close()
            assertNull(search.step())
        }
        fails(damaged)
        fails(File(folder, "$ODD_NAME missing.wav"))
        fails(sound.file, rate = 44_100)
        fails(sound.file, frames = samples.size - 1L)
        // Deleted before it is read.
        val deleted = recording("$ODD_NAME deleted", RATE, samples)
        val search = pitch.open(deleted.file, RATE, samples.size.toLong())!!
        assertTrue(deleted.file.delete())
        assertNull(search.step())
        search.close()

        val lines = nativeLines()
        assertEquals(lines.toString(), 7, lines.size)
        assertEquals(List(2) { "error: search refused: std::invalid_argument" }, lines.take(2))
        // On Windows the message of the error cannot hold such a path, and another class is thrown.
        val classes = setOf("WavError", "std::system_error").map { "error: notes cannot be searched: $it" }
        assertTrue(lines.toString(), lines.drop(2).all { it in classes })
        assertTrue(lines.toString(), lines.none { "Répétition" in it || temporary.root.path in it })
        assertNotOpen(sound.file)
    }

    @Test
    fun aRecordingCutShortDuringASearchFails() {
        val sound = recording("cut short", RATE, voice(scale(joined = true), RATE, 4.3))
        val search = pitch.open(sound.file, RATE, sound.numFrames())!!
        assertNotNull(search.step())
        // Windows may refuse to shorten a file that is open.
        assumeTrue(runCatching { RandomAccessFile(sound.file, "rw").use { it.setLength(100) } }.isSuccess)

        var step: Int? = 0
        var steps = 0
        while (step != null && step < 1_000 && steps++ < 100) {
            step = search.step()
        }

        assertNull(step)
        assertEquals(listOf("error: notes cannot be searched: WavError"), nativeLines())
        assertNotOpen(sound.file)
        search.close()
    }

    @Test
    fun aMapThatDoesNotFitItsSoundNamesThatSound() {
        val sound = recording("source", RATE, voice(scale(joined = true), RATE, 4.3))
        val (track, maps) = tuned(sound, Autotune())
        val good = programOf(listOf(track), maps).parts.single()
        val tuning = good.tuning!!
        val shorter = recording("shorter", RATE, FloatArray(RATE))
        val bad = listOf(
            // More moves than notes: the sizes do not match, and the program is refused.
            null to good.copy(tuning = tuning.copy(moves = tuning.moves + NoteMove(0f, 0f))),
            // Marks outside the sound.
            1 to good.copy(file = shorter.file, recordedFrames = RATE.toLong()),
            1 to good.copy(tuning = tuning.copy(moves = tuning.moves.map { NoteMove(13f, 0f) })),
        )
        for ((index, part) in bad) {
            val writing = engine.write(Program(listOf(good, part), RATE, 0, Long.MAX_VALUE), File(folder, "out"), false)
            if (index == null) {
                assertNull(writing)
            } else {
                assertEquals(MixStep.SoundGone, writing!!.step())
                assertEquals(index, writing.goneIndex)
                writing.close()
            }
        }
        assertFalse(File(folder, "out").exists())
    }

    /** The engine never sends these: the private function is called as it is. */
    @Test
    fun arraysOfATuningThatDoNotFitTogetherAreRefused() {
        val sound = recording("source", RATE, FloatArray(RATE))
        val path = sound.file.absolutePath.toByteArray()
        val marks = doubleArrayOf(100.0, 200.0, 300.0)
        val pitches = floatArrayOf(60f, 60f, 60f)
        val notes = doubleArrayOf(0.0, 3.0, 60.0, 0.0)
        val moves = floatArrayOf(1f, 0f)

        fun open(
            marksOf: Array<DoubleArray?> = arrayOf(marks),
            pitchesOf: Array<FloatArray?> = arrayOf(pitches),
            notesOf: Array<DoubleArray?> = arrayOf(notes),
            movesOf: Array<FloatArray?> = arrayOf(moves),
        ): Long = NativeTrackEngine::class.java.declaredMethods.single { it.name == "nativeOpen" }
            .apply { isAccessible = true }
            .invoke(
                null, arrayOf(path), intArrayOf(RATE), longArrayOf(RATE.toLong()), arrayOf(LongArray(0)), marksOf,
                pitchesOf, notesOf, movesOf, longArrayOf(0), floatArrayOf(0f), RATE, 0L, Long.MAX_VALUE,
                File(folder, "out").absolutePath.toByteArray(), false, intArrayOf(10_000), arrayOfNulls<DoubleArray>(1),
                arrayOf(LongArray(0)),
            ) as Long

        fun note(first: Double, end: Double) = arrayOf<DoubleArray?>(doubleArrayOf(first, end, 60.0, 0.0))
        val refused = listOf(
            // Only some of the four.
            open(marksOf = arrayOf(null)), open(pitchesOf = arrayOf(null)), open(notesOf = arrayOf(null)),
            open(movesOf = arrayOf(null)),
            // Not one entry for each sound.
            open(marksOf = arrayOf()), open(pitchesOf = arrayOf()), open(notesOf = arrayOf()),
            open(movesOf = arrayOf()),
            // Sizes that do not match.
            open(pitchesOf = arrayOf(floatArrayOf(60f, 60f))),
            open(notesOf = arrayOf(doubleArrayOf(0.0, 3.0, 60.0, 0.0, 3.0))),
            open(movesOf = arrayOf(floatArrayOf(1f))), open(movesOf = arrayOf(floatArrayOf(1f, 0f, 1f, 0f))),
            // Indices that are negative, not whole or too large.
            open(notesOf = note(-1.0, 3.0)), open(notesOf = note(0.0, -3.0)), open(notesOf = note(0.5, 3.0)),
            open(notesOf = note(0.0, 2.5)), open(notesOf = note(0.0, Double.NaN)), open(notesOf = note(0.0, 1e10)),
        )

        assertEquals(List(refused.size) { 0L }, refused)
        assertEquals(List(refused.size) { "error: mix refused: std::invalid_argument" }, nativeLines())
        for (handle in listOf(open(), open(arrayOf(null), arrayOf(null), arrayOf(null), arrayOf(null)))) {
            assertTrue(handle != 0L)
            NativeTrackEngine::class.java.declaredMethods.single { it.name == "nativeClose" }
                .apply { isAccessible = true }.invoke(null, handle)
        }
    }

    @Test
    fun twoMinutesAreSearchedInUnderFiveSecondsAndWrittenTunedInUnderTwo() {
        val notes = List(240) { Sung(0.5 * it, 0.5 * it + 0.45, 50 + it % 12 + 0.3) }
        val sound = recording("long", RATE, voice(notes, RATE, 120.0))

        val searched = System.nanoTime()
        val map = search(sound)
        val searchMs = (System.nanoTime() - searched) / 1_000_000
        val track = track(sound).copy(autotune = Autotune())
        val written = System.nanoTime()
        write(programOf(listOf(track), mapOf(sound.file to map)), File(folder, "out"))
        val writeMs = (System.nanoTime() - written) / 1_000_000

        println("2 minutes searched in $searchMs ms, written tuned in $writeMs ms")
        assertEquals(240, map.notes.size)
        assertTrue("$searchMs ms", searchMs < 5_000)
        assertTrue("$writeMs ms", writeMs < 2_000)
    }

    private fun search(recording: Recording): PitchMap {
        val search = pitch.open(recording.file, rateOf(recording.file), recording.numFrames())!!
        var step: Int? = 0
        var before = 0
        var steps = 0
        while (step != null && step < 1_000) {
            assertTrue("$before, then $step", step >= before && steps++ < 1_000)
            before = step
            step = search.step()
        }
        assertEquals(1_000, step)
        return search.result().also { search.close() }
    }

    private fun track(recording: Recording): Track {
        val shape = engine.read(recording.file, emptyList())!!
        return Track(++ids, recording, shape.sampleRate, shape.recordedFrames, shape.minFrames, 1f)
    }

    /** A track of [recording] with [autotune], and the map that its search found. */
    private fun tuned(recording: Recording, autotune: Autotune): Pair<Track, Map<File, PitchMap>> =
        track(recording).copy(autotune = autotune) to mapOf(recording.file to search(recording))

    private fun edited(track: Track, edit: Edit): Track {
        val shape = engine.read(track.recording.file, track.edits + edit)!!
        return Placing.edited(track, edit, shape.numFrames)
    }

    private fun programOf(tracks: List<Track>, maps: Map<File, PitchMap> = emptyMap()): Program =
        programOf(tracks, tracks.first(), only = false, selection = null, pitchMaps = maps)!!

    private fun write(program: Program, target: File, durable: Boolean = false) {
        val writing = engine.write(program, target, durable)!!
        var step = writing.step()
        while (step == MixStep.More) {
            step = writing.step()
        }
        assertEquals(MixStep.Done, step)
        assertEquals(0f, writing.turnedDownDb)
        writing.close()
    }

    /** The bytes of the export of [track] alone. */
    private fun bytes(track: Track, maps: Map<File, PitchMap>): ByteArray {
        val target = File(folder, "bytes")
        write(programOf(listOf(track), maps), target)
        return target.readBytes()
    }

    private fun export(tracks: List<Track>, maps: Map<File, PitchMap>): FloatArray {
        val target = File(folder, "export")
        write(programOf(tracks, maps), target)
        return samplesOf(target)
    }

    /** The samples of the export of [track] alone, from its start on. */
    private fun export(track: Track, maps: Map<File, PitchMap>): FloatArray = export(listOf(track), maps)

    private fun middle(map: PitchMap, note: FoundNote): Long =
        ((map.marks[note.firstMark] + map.marks[note.endMark - 1]) / 2).roundToLong()

    private fun Recording.numFrames(): Long = (file.length() - 44) / 3

    private fun assertNotOpen(file: File) {
        // Only Linux can tell; Windows refuses to delete an open file instead.
        val open = File("/proc/self/fd").listFiles().orEmpty().map { runCatching { it.canonicalPath }.getOrNull() }
        assertFalse("$file is open", file.canonicalPath in open)
    }

    private fun nativeLines(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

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

    private fun rateOf(file: File): Int =
        ByteBuffer.wrap(file.readBytes(), 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt()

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
}

// The sounds and the measures of ADR 0013, "Tests", as tests/support/MelodySynth.hpp and PitchMeter.hpp.

private val SOUNDS: List<Pair<String, Synth>> = listOf("voice" to ::voice, "sax" to ::sax, "guitar" to ::guitar)

/** A major scale of 8 notes of half a second, 10 to 40 cents off. */
private fun scale(joined: Boolean): List<Sung> {
    val steps = doubleArrayOf(0.10, 1.60, 3.85, 5.40, 7.25, 9.35, 10.70, 12.22)
    val every = if (joined) 0.5 else 0.58
    return steps.mapIndexed { i, step ->
        val start = 0.1 + every * i
        // A joined note ends exactly where the next one starts.
        Sung(start, if (joined) 0.1 + every * (i + 1) else start + 0.5, 55.0 + step)
    }
}

private fun hertz(midi: Double): Double = 440.0 * 2.0.pow((midi - 69) / 12)

private const val SLIDE = 0.030

private fun joinedToNext(notes: List<Sung>, i: Int): Boolean =
    i + 1 < notes.size && notes[i + 1].start - notes[i].end < 1e-9

private fun ownMidi(note: Sung, seconds: Double): Double =
    note.midi + note.vibratoCents / 100 * sin(2 * PI * 5.5 * (seconds - note.start))

private fun slide(seconds: Double, boundary: Double): Double =
    0.5 * (1 - cos(PI * ((seconds - boundary) / SLIDE + 0.5).coerceIn(0.0, 1.0)))

/** The pitch at [seconds], with its vibrato and slides; null in silence. */
private fun midiAt(notes: List<Sung>, seconds: Double): Double? {
    for ((i, note) in notes.withIndex()) {
        if (seconds < note.start || seconds >= note.end) {
            continue
        }
        var midi = ownMidi(note, seconds)
        if (joinedToNext(notes, i) && seconds > note.end - SLIDE / 2) {
            val weight = slide(seconds, note.end)
            midi = (1 - weight) * midi + weight * ownMidi(notes[i + 1], notes[i + 1].start)
        }
        if (i > 0 && joinedToNext(notes, i - 1) && seconds < note.start + SLIDE / 2) {
            val weight = slide(seconds, note.start)
            midi = (1 - weight) * ownMidi(notes[i - 1], notes[i - 1].end) + weight * midi
        }
        return midi
    }
    return null
}

/** The level of the phrase at [seconds], with a ramp at its start and its end. */
private fun gate(notes: List<Sung>, seconds: Double, ramp: Double): Double {
    var i = 0
    while (i < notes.size) {
        val start = notes[i].start
        while (joinedToNext(notes, i)) {
            i++
        }
        val end = notes[i].end
        if (seconds >= start && seconds < end) {
            return minOf(1.0, (seconds - start) / ramp, (end - seconds) / ramp)
        }
        i++
    }
    return 0.0
}

/** A peak of 0.5, with a little noise. */
private fun finish(samples: FloatArray): FloatArray {
    val loudest = samples.maxOf { abs(it) }
    val random = Random(1_001)
    for (i in samples.indices) {
        samples[i] = samples[i] * 0.5f / loudest + (0.0003 * random.nextGaussian()).toFloat()
    }
    return samples
}

/** Glottal pulses through 4 formants, computed at 4 times the rate. */
private fun voice(notes: List<Sung>, sampleRate: Int, seconds: Double): FloatArray {
    val over = 4
    val rate = sampleRate.toDouble() * over
    val formants = doubleArrayOf(700.0, 1220.0, 2600.0, 3500.0)
    val bandwidths = doubleArrayOf(80.0, 90.0, 120.0, 150.0)
    val a1 = DoubleArray(4) { 2 * exp(-PI * bandwidths[it] / rate) * cos(2 * PI * formants[it] / rate) }
    val a2 = DoubleArray(4) { -exp(-2 * PI * bandwidths[it] / rate) }
    val y1 = DoubleArray(4)
    val y2 = DoubleArray(4)
    val random = Random(1)
    var phase = 0.0
    var length = 1.0
    var level = 1.0
    var previousFlow = 0.0
    var low1 = 0.0
    var low2 = 0.0
    val out = FloatArray((seconds * sampleRate).toInt())
    for (i in out.indices) {
        val time = i.toDouble() / sampleRate
        val midi = midiAt(notes, time)
        val gate = gate(notes, time, 0.015)
        val frequency = if (midi == null) 0.0 else hertz(midi)
        var sum = 0.0
        repeat(over) {
            var flow = 0.0
            if (midi != null) {
                phase += frequency / length / rate
                if (phase >= 1) {
                    phase -= 1
                    length = 1 + 0.003 * random.nextGaussian()
                    level = 1 + 0.03 * random.nextGaussian()
                }
                if (phase < 0.4) {
                    flow = 0.5 * (1 - cos(PI * phase / 0.4))
                } else if (phase < 0.56) {
                    flow = cos(PI / 2 * (phase - 0.4) / 0.16)
                }
            } else {
                phase = 0.0
            }
            var value = (flow - previousFlow) * rate / 4_000 * level * gate
            previousFlow = flow
            if (gate > 0) {
                value += 0.02 * random.nextGaussian() * (0.3 + flow) * gate
            }
            for (q in 0 until 4) {
                val y = (1 - a1[q] - a2[q]) * value + a1[q] * y1[q] + a2[q] * y2[q]
                y2[q] = y1[q]
                y1[q] = y
                value = y
            }
            low1 += 0.45 * (value - low1)
            low2 += 0.45 * (low1 - low2)
            sum += low2
        }
        out[i] = (sum / over).toFloat()
    }
    return finish(out)
}

/** Partials under a broad resonance, with breath. */
private fun sax(notes: List<Sung>, sampleRate: Int, seconds: Double): FloatArray {
    val random = Random(2)
    var phase = 0.0
    var breath = 0.0
    val out = FloatArray((seconds * sampleRate).toInt())
    for (i in out.indices) {
        val time = i.toDouble() / sampleRate
        val midi = midiAt(notes, time)
        if (midi == null) {
            phase = 0.0
            continue
        }
        val frequency = hertz(midi)
        phase += frequency / sampleRate
        phase -= floor(phase)
        var sum = 0.0
        var k = 1
        while (k <= 24 && k * frequency < min(0.45 * sampleRate, 10_000.0)) {
            val partial = k * frequency
            val level = (0.35 + exp(-((partial - 550) / 400).pow(2))) / (1 + (partial / 1_100).pow(2))
            sum += level * sin(2 * PI * k * phase + 0.7 * k * k)
            k++
        }
        breath += 0.3 * (random.nextGaussian() - breath)
        out[i] = (gate(notes, time, 0.030) * (0.3 * sum + 0.012 * breath)).toFloat()
    }
    return finish(out)
}

/** A plucked string for each note: decaying, slightly inharmonic partials, a click, damped after the note's end. */
private fun guitar(notes: List<Sung>, sampleRate: Int, seconds: Double): FloatArray {
    val random = Random(3)
    val damp = 0.020
    val out = FloatArray((seconds * sampleRate).toInt())
    for (note in notes) {
        val frequency = hertz(note.midi)
        val first = (note.start * sampleRate).toInt()
        val end = min(out.size, ((note.end + 5 * damp) * sampleRate).toInt())
        val phases = DoubleArray(26)
        for (i in first until end) {
            val since = (i - first).toDouble() / sampleRate
            val after = since - (note.end - note.start)
            val envelope = min(1.0, since / 0.001) * if (after > 0) exp(-after / damp) else 1.0
            var sum = 0.0
            for (k in 1..25) {
                val partial = k * frequency * sqrt((1 + 6e-5 * k * k) / (1 + 6e-5))
                if (partial > 0.45 * sampleRate || partial > 9_000) {
                    break
                }
                phases[k] += partial / sampleRate
                val level = abs(sin(0.18 * PI * k)) / k.toDouble().pow(1.3) *
                    exp(-since * (0.8 + 0.35 * k * frequency / 200))
                sum += level * sin(2 * PI * phases[k])
            }
            val click = if (since < 0.004) 0.25 * random.nextGaussian() * exp(-since / 0.0012) else 0.0
            out[i] += (0.4 * envelope * sum + click).toFloat()
        }
    }
    return finish(out)
}

/**
 * Every 5 ms from [from] to [to], how far the pitch is from [midi] in cents: the lag near a multiple of the expected
 * period with the best normalized correlation, with a parabola.
 */
private fun readings(samples: FloatArray, sampleRate: Int, midi: Double, from: Double, to: Double): List<Double> {
    val period = sampleRate / hertz(midi)
    val expected = max(1.0, (0.010 * sampleRate / period).roundToInt().toDouble()) * period
    val reach = max(2, min(0.045 * expected, 0.45 * period).toInt())
    val centre = expected.roundToInt()
    val window = max(2 * period, 0.008 * sampleRate).roundToInt()
    val scores = DoubleArray(2 * reach + 3)
    val result = mutableListOf<Double>()
    var step = 0
    while (from + 0.005 * step <= to) {
        val first = ((from + 0.005 * step) * sampleRate).roundToInt() - (window + centre) / 2
        step++
        if (first < 0 || first + window + centre + reach + 1 > samples.size) {
            continue
        }
        for (j in scores.indices) {
            val lag = centre - reach - 1 + j
            var xy = 0.0
            var xx = 0.0
            var yy = 0.0
            for (n in first until first + window) {
                val x = samples[n].toDouble()
                val y = samples[n + lag].toDouble()
                xy += x * y
                xx += x * x
                yy += y * y
            }
            scores[j] = xy / sqrt(xx * yy + 1e-18)
        }
        var best = 1
        for (j in 2 until scores.size - 1) {
            if (scores[j] > scores[best]) {
                best = j
            }
        }
        val bend = scores[best - 1] - 2 * scores[best] + scores[best + 1]
        val offset = if (bend < 0) (0.5 * (scores[best - 1] - scores[best + 1]) / bend).coerceIn(-0.5, 0.5) else 0.0
        result.add(1_200 * log2(expected / (centre - reach - 1 + best + offset)))
    }
    return result
}

/** The mean of [readings]. */
private fun centsOff(samples: FloatArray, sampleRate: Int, midi: Double, from: Double, to: Double): Double {
    val found = readings(samples, sampleRate, midi, from, to)
    assertTrue("nothing to measure from $from to $to", found.isNotEmpty())
    return found.average()
}

/** The time of the largest rise of the energy of the differences over 2 ms, within 25 ms of [seconds], at 48 kHz. */
private fun attack(samples: FloatArray, seconds: Double): Double {
    val length = RATE / 500
    var best = -1.0
    var found = 0.0
    var time = seconds - 0.025
    while (time < seconds + 0.025) {
        val at = (time * RATE).toInt()
        var rise = 0.0
        for (n in 0 until length) {
            val before = (samples[at - length + n] - samples[at - length + n - 1]).toDouble()
            val after = (samples[at + n] - samples[at + n - 1]).toDouble()
            rise += after * after - before * before
        }
        if (rise > best) {
            best = rise
            found = time
        }
        time += 0.00025
    }
    return found
}

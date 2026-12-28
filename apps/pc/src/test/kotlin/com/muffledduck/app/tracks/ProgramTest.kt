package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
private const val LAST = Long.MAX_VALUE

class ProgramTest {
    private val edits = listOf(Edit(EditKind.FadeIn, FrameRange(0, 4_800)))

    private val guitar = Track(
        1, Recording("guitar", File("guitar.wav"), 1, 10_000), 44_100, 441_000, 2_205, 1f,
        edits = edits, start = 2 * SECOND, levelDb = -3,
    )
    private val sax = Track(
        2, Recording("sax", File("sax.wav"), 1, 5_000), 48_000, 240_000, 2_400, 1f, start = SECOND,
    )
    private val drums = Track(
        3, Recording("drums", File("drums.wav"), 1, 1_000), 96_000, 96_000, 4_800, 1f, start = 0, muted = true,
    )
    private val all = listOf(guitar, sax, drums)

    private fun guitarPart(rate: Int) =
        MixPart(File("guitar.wav"), 44_100, 441_000, edits, 2L * rate, -3)

    private fun saxPart(rate: Int) = MixPart(File("sax.wav"), 48_000, 240_000, emptyList(), rate.toLong(), 0)

    @Test
    fun everythingIsTheTracksNotMutedAtTheHighestRateOfAll() {
        val expected = Program(listOf(guitarPart(96_000), saxPart(96_000)), 96_000, 96_000, LAST)
        assertEquals(expected, programOf(all, guitar, only = false, selection = null))
    }

    @Test
    fun thisTrackOnlyIsTheCurrentOneAtItsOwnRateFromItsStart() {
        val expected = Program(listOf(guitarPart(44_100)), 44_100, 88_200, LAST)
        assertEquals(expected, programOf(all, guitar, only = true, selection = null))
    }

    @Test
    fun thisTrackOnlyHearsAMutedTrack() {
        val part = MixPart(File("drums.wav"), 96_000, 96_000, emptyList(), 0, 0)
        assertEquals(Program(listOf(part), 96_000, 0, LAST), programOf(all, drums, only = true, selection = null))
    }

    @Test
    fun withOneTrackThereIsNoThisTrackOnly() {
        assertEquals(
            Program(listOf(saxPart(48_000)), 48_000, 48_000, LAST),
            programOf(listOf(sax), sax, only = true, selection = null),
        )
        assertNull(programOf(listOf(drums), drums, only = true, selection = null))
    }

    @Test
    fun aSelectionIsThatStretchOfTime() {
        // One second of the guitar, from its third one: seconds 4 to 5 of the mix.
        val selection = FrameRange(2 * 44_100, 3 * 44_100)
        val everything = Program(listOf(guitarPart(96_000), saxPart(96_000)), 96_000, 4L * 96_000, 5L * 96_000)
        assertEquals(everything, programOf(all, guitar, only = false, selection = selection))
        val alone = Program(listOf(guitarPart(44_100)), 44_100, 4L * 44_100, 5L * 44_100)
        assertEquals(alone, programOf(all, guitar, only = true, selection = selection))
    }

    @Test
    fun thereIsNothingToHearWithEveryTrackMutedOrAStretchAfterTheLastSound() {
        assertNull(programOf(listOf(drums, drums.copy(id = 4)), drums, only = false, selection = null))
        assertNull(programOf(emptyList(), drums, only = false, selection = null))
        val late = drums.copy(start = 20 * SECOND)
        assertNull(programOf(listOf(sax, late), late, only = false, selection = FrameRange(0, 9_600)))
    }

    /** A muted track from 5.5 s on, after the sax, which ends at 6 s: its frames are at 96000 Hz. */
    private val overTheEnd = drums.copy(start = 11 * SECOND / 2)

    private fun stretch(current: Track, first: Long, end: Long) =
        programOf(listOf(sax, current), current, only = false, selection = FrameRange(first, end))

    @Test
    fun aStretchOverTheLastHeardEndIsKeptWhole() {
        val expected = Program(listOf(saxPart(96_000)), 96_000, 11L * 48_000, 13L * 48_000)
        assertEquals(expected, stretch(overTheEnd, 0, 96_000))
    }

    @Test
    fun aStretchFromTheLastHeardEndOnHasNothingToHear() {
        assertNull(stretch(overTheEnd, 48_000, 57_600))
        val justBefore = Program(listOf(saxPart(96_000)), 96_000, 6L * 96_000 - 1, 6L * 96_000 + 9_599)
        assertEquals(justBefore, stretch(overTheEnd, 47_999, 57_599))
    }

    @Test
    fun aStretchOfAMutedTrackBeforeTheFirstHeardSoundIsItsSilence() {
        // The sax starts at 1 s.
        val expected = Program(listOf(saxPart(96_000)), 96_000, 0, 48_000)
        assertEquals(expected, stretch(drums, 0, 48_000))
    }

    @Test
    fun aMutedTrackThatIsMovedGivesAnEqualProgram() {
        val moved = listOf(guitar, sax, drums.copy(start = 30 * SECOND, levelDb = 5))
        assertEquals(programOf(all, guitar, false, null), programOf(moved, guitar, false, null))
    }

    @Test
    fun aPartHasTheShownNameOfItsSound() {
        val renamed = sax.copy(recording = sax.recording.copy(name = "sax solo"))
        val program = checkNotNull(programOf(listOf(renamed), renamed, only = false, selection = null))
        assertEquals("sax solo", program.parts.single().name)
        assertEquals("sax", MixPart(File("sax.wav"), 48_000, 48_000, emptyList(), 0, 0).name)
    }

    @Test
    fun theLengthAfterTheEditsOfASound() {
        fun edit(kind: EditKind, first: Long, end: Long) = Edit(kind, FrameRange(first, end))
        val all = listOf(edit(EditKind.Trim, 100, 900), edit(EditKind.Cut, 0, 200), edit(EditKind.FadeOut, 0, 600))
        assertEquals(1_000L, lengthAfter(1_000, emptyList()))
        assertEquals(600L, lengthAfter(1_000, all))
        assertNull("past the end that the trim left", lengthAfter(1_000, all + edit(EditKind.FadeIn, 0, 601)))
        assertNull(lengthAfter(1_000, listOf(edit(EditKind.Cut, -1, 5))))
        assertNull(lengthAfter(1_000, listOf(edit(EditKind.Trim, 5, 5))))
        val repeated = Edit(EditKind.Repeat, FrameRange(100, 300), 3, 250)
        assertEquals(1_750L, lengthAfter(1_000, listOf(repeated)))
        assertEquals("the copies count", 250L, lengthAfter(1_000, listOf(repeated, edit(EditKind.Trim, 1_500, 1_750))))
    }


    /** One note, 40 cents high. */
    private fun map() = PitchMap(
        48_000, 240_000, doubleArrayOf(0.0, 100.0), floatArrayOf(60.4f, 60.4f),
        listOf(FoundNote(0, 2, 60.4, false)), 1.0, 1.0,
    )

    private val tuned = sax.copy(autotune = Autotune())

    @Test
    fun aTrackWithItsAutotuneOnIsTunedByTheMapOfItsRecording() {
        val map = map()
        val maps = mapOf(sax.recording.file to map)
        val part = saxPart(48_000).copy(tuning = NoteRules.tuning(tuned.autotune, map))
        assertEquals(
            Program(listOf(guitarPart(48_000), part), 48_000, 48_000, LAST),
            programOf(listOf(guitar, tuned), guitar, only = false, selection = null, pitchMaps = maps),
        )
        assertEquals(
            Program(listOf(part), 48_000, 48_000, LAST),
            programOf(listOf(tuned), tuned, only = false, selection = null, pitchMaps = maps),
        )
    }

    @Test
    fun twoTracksOfARecordingAreTunedEachByItsOwnSettings() {
        val map = map()
        val robot = tuned.copy(id = 4, autotune = Autotune(strength = 100))
        val program = programOf(listOf(tuned, robot), tuned, false, null, mapOf(sax.recording.file to map))!!
        assertEquals(
            listOf(NoteRules.tuning(tuned.autotune, map), NoteRules.tuning(robot.autotune, map)),
            program.parts.map { it.tuning },
        )
        assertNotEquals(program.parts[0], program.parts[1])
    }

    @Test
    fun withoutAMoveTheProgramIsThatOfTheTrackWithoutAutotune() {
        val maps = mapOf(sax.recording.file to map())
        val plain = programOf(all, sax, only = false, selection = null)
        fun with(autotune: Autotune, pitchMaps: Map<File, PitchMap> = maps) =
            programOf(listOf(guitar, sax.copy(autotune = autotune), drums), sax, false, null, pitchMaps)
        assertEquals("switch off", plain, with(Autotune(on = false)))
        assertEquals("strength 0", plain, with(Autotune(strength = 0)))
        assertEquals("left as played", plain, with(Autotune(fixes = listOf(NoteFix(50, null)))))
        assertEquals("not searched", plain, with(Autotune(), emptyMap()))
        // The file was overwritten: a map of what it held before is not used.
        fun mapOfAnother(sampleRate: Int, recordedFrames: Long) = map().let {
            val other = PitchMap(sampleRate, recordedFrames, it.marks, it.pitches, it.notes, 1.0, 1.0)
            mapOf(sax.recording.file to other)
        }
        assertEquals("another rate", plain, with(Autotune(), mapOfAnother(44_100, 240_000)))
        assertEquals("another length", plain, with(Autotune(), mapOfAnother(48_000, 240_001)))
        assertNotEquals(plain, with(Autotune()))
    }
}

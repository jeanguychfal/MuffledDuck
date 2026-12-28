package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val C4 = 60

/** The length of each of the four notes of [map]: the middle of note i is at i * PART + PART / 2. */
private const val PART = 120_000L

class NoteBarsTest {
    /** Note i has its marks a quarter and three quarters into the part i of the recording. */
    private val map = pitchMap(midis = listOf(60.3, 62.0, 63.8, 67.0))

    private fun track(autotune: Autotune? = Autotune(), vararg edits: Edit) = Track(
        1, Recording("s", File("s.wav"), 1, 1000), 48_000, 480_000, 2_400, 1f, edits.toList(), autotune = autotune,
    )

    private fun fix(note: Int, midi: Int?) = NoteFix(note * PART + PART / 2, midi)

    private fun cut(first: Long, end: Long) = Edit(EditKind.Cut, FrameRange(first, end))

    private fun trim(first: Long, end: Long) = Edit(EditKind.Trim, FrameRange(first, end))

    /** The recorded frames of a note: from its first mark to its last, both included. */
    private fun whole(note: Int) = FrameRange(note * PART + 30_000, note * PART + 90_001)

    private fun bars(autotune: Autotune? = Autotune(), vararg edits: Edit) = NoteBars.of(track(autotune, *edits), map)

    private fun List<NoteBar>.heard() = map { it.heard }

    private fun assertPitches(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 1e-5) }
    }

    @Test
    fun eachNoteIsABarFromItsFirstMarkToItsLast() {
        val bars = bars()
        assertEquals(listOf(0, 1, 2, 3), bars.map { it.note })
        assertEquals(List(4) { whole(it) }, bars.map { it.range })
        assertPitches(listOf(60.3, 62.0, 63.8, 67.0), bars.map { it.played })
        assertPitches(listOf(60.0, 62.0, 64.0, 67.0), bars.heard())
        assertEquals(List(4) { BarKind.Automatic }, bars.map { it.kind })
        val scale = pitchMap(midis = List(8) { 60.0 + 2 * it })
        assertEquals("AC23: 8 notes, 8 bars", 8, NoteBars.of(track(), scale).size)
    }

    @Test
    fun aBarIsAtTheHeightOfThePitchThatIsHeard() {
        assertPitches(listOf(60.15, 62.0, 63.9, 67.0), bars(Autotune(strength = 25)).heard())
        assertPitches(listOf(60.3, 62.0, 63.8, 67.0), bars(Autotune(strength = 0)).heard())
        val tuned = bars(Autotune(a4Hz = 442f))
        assertEquals(60.3 - 0.07851, tuned[0].played, 1e-4)
        assertEquals(60.0, tuned[0].heard, 1e-5)
    }

    @Test
    fun aNoteIsAutomaticByHandOrOriginal() {
        val bars = bars(Autotune(fixes = listOf(fix(0, 65), fix(1, null))))
        val kinds = listOf(BarKind.ByHand, BarKind.Original, BarKind.Automatic, BarKind.Automatic)
        assertEquals(kinds, bars.map { it.kind })
        assertPitches(listOf(65.0, 62.0, 64.0, 67.0), bars.heard())
    }

    @Test
    fun withTheSwitchOffOrWithoutAnAutotuneTheBarsAreAtThePitchPlayed() {
        val off = bars(Autotune(on = false, fixes = listOf(fix(0, 65))))
        assertPitches(listOf(60.3, 62.0, 63.8, 67.0), off.heard())
        assertEquals("what was placed is kept", BarKind.ByHand, off[0].kind)
        assertPitches(listOf(60.3, 62.0, 63.8, 67.0), bars(null).heard())
    }

    private fun repeated(first: Long, end: Long, copies: Int, every: Long = end - first) =
        Edit(EditKind.Repeat, FrameRange(first, end), copies, every)

    @Test
    fun eachCopyHasTheNotesOfThePartOnceEach() {
        // The part holds note 1 whole, and the end of note 0 (30000 to 90001).
        val bars = bars(Autotune(), repeated(60_000, 240_000, copies = 2))
        assertEquals(listOf(0, 1, 0, 1, 0, 1, 2, 3), bars.map { it.note })
        assertEquals(
            listOf(
                FrameRange(30_000, 90_001), FrameRange(150_000, 210_001),
                FrameRange(240_000, 270_001), FrameRange(330_000, 390_001),
                FrameRange(420_000, 450_001), FrameRange(510_000, 570_001),
                FrameRange(630_000, 690_001), FrameRange(750_000, 810_001),
            ),
            bars.map { it.range },
        )
    }

    @Test
    fun aNoteCorrectedByHandChangesInAllCopies() {
        val copied = track(Autotune(), repeated(120_000, 240_000, copies = 3))
        val autotune = checkNotNull(NoteBars.moved(setOf(1), 2, copied, map))
        val bars = NoteBars.of(copied.copy(autotune = autotune), map).filter { it.note == 1 }
        assertEquals(4, bars.size)
        assertEquals(List(4) { BarKind.ByHand }, bars.map { it.kind })
        assertPitches(List(4) { 64.0 }, bars.heard())
        // Choosing it in the third copy chooses the note.
        assertEquals(setOf(1), NoteBars.chosen(NoteBars.of(copied, map), bars[2].range))
    }

    /** With thousands of pieces, the first note of each is found by bisection: none may be missed. */
    @Test
    fun theBarsOfManyPiecesAreThoseOfEveryNoteComparedWithEveryPiece() {
        val many = pitchMap(midis = List(200) { 55.0 + it % 12 })
        val random = Random(16)
        repeat(20) { run ->
            var length = 480_000L
            val edits = mutableListOf<Edit>()
            for (step in 0 until 4) {
                val first = random.nextLong(length - 3_000)
                val end = first + 2_400 + random.nextLong(minOf(20_000L, length - first - 2_400))
                val edit = if (step == 1) cut(first, end) else repeated(first, end, 1 + random.nextInt(20))
                edits.add(edit)
                length = checkNotNull(lengthAfter(480_000, edits))
            }
            val tracked = Track(
                1, Recording("s", File("s.wav"), 1, 1000), 48_000, 480_000, 2_400, 1f, edits, autotune = Autotune(),
            )
            val whole = NoteBars.of(tracked.copy(edits = emptyList(), autotune = Autotune()), many)
            val expected = EditedTime.pieces(480_000, edits).flatMap { piece ->
                whole.mapNotNull {
                    val first = maxOf(it.range.first, piece.recorded)
                    val end = minOf(it.range.end, piece.recorded + piece.length)
                    val shift = piece.first - piece.recorded
                    if (end > first) it.copy(range = FrameRange(first + shift, end + shift)) else null
                }
            }
            assertEquals("run $run $edits", expected, NoteBars.of(tracked, many))
        }
    }

    @Test(timeout = 10_000)
    fun thirtySevenThousandPiecesAndSixteenThousandNotesAreWorkedOutInTime() {
        val recorded = 16_000L * 3_000
        val many = pitchMap(recordedFrames = recorded, midis = List(16_000) { 60.0 })
        val copies = List(2) { repeated(0, 2_400, copies = 99) } + repeated(0, 2_400 * 100, copies = 99) +
            repeated(0, 2_400 * 100, copies = 99) + repeated(0, 2_400 * 100, copies = 99)
        val tracked = Track(
            1, Recording("s", File("s.wav"), 1, 1000), 48_000, recorded, 2_400, 1f, copies, autotune = Autotune(),
        )
        assert(EditedTime.pieces(recorded, copies).size > 29_000)
        assert(NoteBars.of(tracked, many).size > 16_000)
    }

    @Test
    fun aNoteCutInTwoHasTwoBarsAndARemovedOneNone() {
        val bars = bars(Autotune(), cut(50_000, 60_000), cut(140_000, 210_000))
        assertEquals(listOf(0, 0, 2, 3), bars.map { it.note })
        assertEquals(
            listOf(
                FrameRange(30_000, 50_000), FrameRange(50_000, 80_001),
                FrameRange(190_000, 250_001), FrameRange(310_000, 370_001),
            ),
            bars.map { it.range },
        )
    }

    @Test
    fun aTrimClipsTheBarsAndMovesThemToTheStart() {
        val bars = bars(Autotune(), trim(70_000, 180_000))
        assertEquals(listOf(0, 1), bars.map { it.note })
        assertEquals(listOf(FrameRange(0, 20_001), FrameRange(80_000, 110_000)), bars.map { it.range })
        assertEquals("ends where the sound kept starts: nothing is left", emptyList<NoteBar>(),
            bars(Autotune(), trim(90_001, 150_000)))
    }

    @Test
    fun correctionsStayOnTheSameSoundAfterTrimAndCut() {
        val autotune = Autotune(fixes = listOf(fix(1, 65), fix(2, null)))
        val bars = bars(autotune, cut(0, 100_000), trim(20_000, 300_000))
        assertEquals(listOf(1, 2, 3), bars.map { it.note })
        assertEquals(listOf(BarKind.ByHand, BarKind.Original, BarKind.Automatic), bars.map { it.kind })
        assertPitches(listOf(65.0, 63.8, 67.0), bars.heard())
    }

    @Test
    fun aNewKeyOrStrengthDoesNotMoveNotesPlacedByHandOrOriginal() {
        val fixes = listOf(fix(0, 61), fix(2, null))
        for (key in listOf(null, MusicalKey(0, minor = false), MusicalKey(6, minor = true))) {
            for (strength in listOf(0, 25, 50, 100)) {
                val bars = bars(Autotune(key = key, strength = strength, fixes = fixes))
                assertPitches(listOf(61.0, 63.8), listOf(bars[0].heard, bars[2].heard))
            }
        }
    }

    @Test
    fun theChosenNotesAreThoseWithABarWhoseMiddleIsSelected() {
        val bars = bars()
        assertEquals(emptySet<Int>(), NoteBars.chosen(bars, null))
        // The middle of note 0 is at 60_000, of note 1 at 180_000.
        assertEquals(setOf(0, 1), NoteBars.chosen(bars, FrameRange(60_000, 180_001)))
        assertEquals("an end is not in it", setOf(0), NoteBars.chosen(bars, FrameRange(60_000, 180_000)))
        assertEquals(emptySet<Int>(), NoteBars.chosen(bars, FrameRange(60_001, 180_000)))
        val cutInTwo = bars(Autotune(), cut(50_000, 60_000))
        assertEquals("by its first bar", setOf(0), NoteBars.chosen(cutInTwo, FrameRange(35_000, 45_000)))
        assertEquals("by its second bar", setOf(0), NoteBars.chosen(cutInTwo, FrameRange(60_000, 70_000)))
    }

    private val view = FrameRange(0, 480_000)

    @Test
    fun theRowsHaveTwoMoreOnEachSideOfWhatIsHeardAndPlayed() {
        // Played 60.3 to 67, heard 60 to 67.
        assertEquals(58..69, NoteBars.rows(bars(), view))
        val moved = bars(Autotune(fixes = listOf(fix(0, 55), fix(3, 72))))
        assertEquals(53..74, NoteBars.rows(moved, view))
        // The pitch played counts, though the bar is elsewhere: 67 played, 62 heard.
        assertEquals(58..69, NoteBars.rows(bars(Autotune(fixes = listOf(fix(3, 62)))), view))
        // Note 0 alone, moved up: 60.3 played, 65 heard.
        assertEquals(58..67, NoteBars.rows(bars(Autotune(fixes = listOf(fix(0, 65)))), FrameRange(0, 100_000)))
        val justAbove = pitchMap(midis = listOf(60.0, 67.0000001))
        assertEquals("in tune within a rounding", 58..69, NoteBars.rows(NoteBars.of(track(), justAbove), view))
    }

    @Test
    fun thereAreAtLeastEightRowsAddedAboveAndBelowInTurn() {
        fun rows(midi: Double) = NoteBars.rows(NoteBars.of(track(), pitchMap(midis = listOf(midi))), view)
        // 58 to 62, then 63, 57 and 64.
        assertEquals(57..64, rows(C4.toDouble()))
        // 58 to 63, then 64 and 57.
        assertEquals(57..64, rows(60.3))
        assertEquals("a note in tune within a rounding is on its row", 57..64, rows(60.0000001))
    }

    @Test
    fun theRowsAreThoseOfTheBarsInViewOrOfTheTrackWithoutOne() {
        val bars = bars()
        // Note 3 alone: 65 to 69, then 70, 64 and 71.
        assertEquals(64..71, NoteBars.rows(bars, FrameRange(360_000, 480_000)))
        assertEquals("a bar partly in view counts", 64..71, NoteBars.rows(bars, FrameRange(450_000, 460_000)))
        assertEquals("none in view", 58..69, NoteBars.rows(bars, FrameRange(100_000, 140_000)))
        assertEquals("none touches the view", 58..69, NoteBars.rows(bars, FrameRange(90_001, 150_000)))
        assertEquals("every note cut away", 57..64, NoteBars.rows(emptyList(), view))
    }

    private fun moved(notes: Set<Int>, by: Int, autotune: Autotune = Autotune()) =
        NoteBars.moved(notes, by, track(autotune), map)

    private fun fixes(notes: Set<Int>, by: Int, autotune: Autotune = Autotune()) = moved(notes, by, autotune)?.fixes

    @Test
    fun aMoveStartsFromTheFixTheTargetOrTheNotePlayed() {
        assertEquals(Autotune(fixes = listOf(fix(0, 61))), moved(setOf(0), 1))
        assertEquals("the target at any strength", listOf(fix(2, 63)), fixes(setOf(2), -1, Autotune(strength = 0)))
        val dMajor = Autotune(key = MusicalKey(2, minor = false))
        assertEquals("the target of the key", listOf(fix(0, 60)), fixes(setOf(0), -1, dMajor))
        assertEquals("from the fix", listOf(fix(0, 64)), fixes(setOf(0), 2, Autotune(fixes = listOf(fix(0, 62)))))
        assertEquals("played 63.8", listOf(fix(2, 65)), fixes(setOf(2), 1, Autotune(fixes = listOf(fix(2, null)))))
        val original = dMajor.copy(fixes = listOf(fix(0, null)))
        assertEquals("the note played, not the target", listOf(fix(0, 61)), fixes(setOf(0), 1, original))
    }

    @Test
    fun aMoveKeepsTheOtherFixesAndReplacesThoseOfTheNote() {
        val inNoNote = NoteFix(5, 70)
        val old = listOf(NoteFix(31_000, 50), inNoNote, fix(1, null), NoteFix(89_000, 62))
        assertEquals(listOf(inNoNote, fix(1, null), fix(0, 63)), fixes(setOf(0), 1, Autotune(fixes = old)))
    }

    @Test
    fun aFixMadeForMarksThatAreNotWholeNumbersIsFoundAgain() {
        // One mark at 10.7: its frame is 11, also that of the fix.
        val notes = listOf(FoundNote(0, 1, 60.3, joined = false))
        val between = PitchMap(48_000, 480_000, doubleArrayOf(10.7), floatArrayOf(200f), notes, 10.0, 10.0)
        val autotune = NoteBars.moved(setOf(0), 1, track(), between)!!
        assertEquals(BarKind.ByHand, NoteBars.of(track(autotune), between).single().kind)
        assertPitches(listOf(61.0), NoteBars.of(track(autotune), between).heard())
    }

    @Test
    fun theReachIsWhereEachNoteIsMovedFromAndHowFarTheyAllGo() {
        fun reach(notes: Set<Int>, autotune: Autotune? = Autotune()) = NoteBars.reach(notes, track(autotune), map)
        // Note 0, played 60.3, from its target 60; 5 semitones from 60.
        assertEquals(Reach(mapOf(0 to 60), -5..5), reach(setOf(0)))
        // By hand from its fix, original from the note played; the first at its limit stops them all.
        val placed = Autotune(fixes = listOf(fix(0, 64), fix(3, null)))
        assertEquals(Reach(mapOf(0 to 64, 3 to 67), -5..1), reach(setOf(3, 0), placed))
        assertEquals("past its limit: no further", Reach(mapOf(0 to 70), -15..0), reach(setOf(0),
            Autotune(fixes = listOf(fix(0, 70)))))
        assertEquals(Reach(emptyMap(), 0..0), reach(emptySet()))
        assertEquals(Reach(emptyMap(), 0..0), reach(setOf(0), autotune = null))
    }

    @Test
    fun aNoteStopsFiveSemitonesFromWhatWasPlayed() {
        // Played 60.3: from 55 to 65. Played 63.8: from 59 to 69.
        assertEquals(listOf(fix(0, 65)), fixes(setOf(0), 12))
        assertEquals(listOf(fix(0, 55)), fixes(setOf(0), -12))
        assertEquals(listOf(fix(2, 69)), fixes(setOf(2), 12))
        assertEquals(listOf(fix(2, 59)), fixes(setOf(2), -12))
        assertNull(moved(setOf(0), 1, Autotune(fixes = listOf(fix(0, 65)))))
        assertNull(moved(setOf(0), -1, Autotune(fixes = listOf(fix(0, 55)))))
    }

    @Test
    fun theFirstNoteToReachItsLimitStopsThemAll() {
        // Note 0 is at 60 and can go up 5, note 2 at 64 and up 5, note 1 at 66 and up 1.
        val autotune = Autotune(fixes = listOf(fix(1, 66)))
        assertEquals(listOf(fix(0, 61), fix(1, 67), fix(2, 65)), fixes(setOf(2, 0, 1), 3, autotune))
        // Down: note 0 to 55 is 5, note 2 to 59 is 5, note 1 to 57 is 9.
        assertEquals(listOf(fix(0, 55), fix(1, 61), fix(2, 59)), fixes(setOf(0, 1, 2), -8, autotune))
        assertNull("one at its limit holds the others", moved(setOf(0, 1), 1, Autotune(fixes = listOf(fix(1, 67)))))
    }

    @Test
    fun aNotePastItsLimitSinceAnotherA4GoesNoFurtherButMayComeBack() {
        // With A4 = 466.16 Hz note 0 was played 59.3, and may go from 54 to 64.
        val above = Autotune(a4Hz = 466.16f, fixes = listOf(fix(0, 66)))
        assertNull(moved(setOf(0), 1, above))
        assertEquals("one tap, one semitone", listOf(fix(0, 65)), fixes(setOf(0), -1, above))
        val below = Autotune(a4Hz = 466.16f, fixes = listOf(fix(0, 52)))
        assertNull(moved(setOf(0), -1, below))
        assertEquals(listOf(fix(0, 53)), fixes(setOf(0), 1, below))
    }

    @Test
    fun nothingChangesWithoutAMoveANoteOrAnAutotune() {
        assertNull(moved(setOf(0), 0))
        assertNull(moved(emptySet(), 1))
        assertNull(NoteBars.moved(setOf(0), 1, track(null), map))
    }

    private fun original(notes: Set<Int>, autotune: Autotune = Autotune()) =
        NoteBars.original(notes, track(autotune), map)

    private fun automatic(notes: Set<Int>, autotune: Autotune = Autotune()) =
        NoteBars.automatic(notes, track(autotune), map)

    @Test
    fun originalPutsAFixWithoutANoteAtTheMiddleOfEachNote() {
        val autotune = Autotune(key = MusicalKey(2, minor = false), strength = 80, a4Hz = 442f)
        assertEquals(autotune.copy(fixes = listOf(fix(0, null), fix(2, null))), original(setOf(2, 0), autotune))
        val cut = NoteBars.original(setOf(0), track(Autotune(), cut(50_000, 90_001)), map)
        assertEquals("of the whole note, also if a part was cut", listOf(fix(0, null)), cut?.fixes)
    }

    @Test
    fun originalAndAutomaticReplaceTheOlderFixesOfTheirNotesOnly() {
        val inNoNote = NoteFix(5, 70)
        val old = listOf(NoteFix(31_000, 50), inNoNote, fix(1, 65), NoteFix(89_000, 62))
        assertEquals(listOf(inNoNote, fix(1, 65), fix(0, null)), original(setOf(0), Autotune(fixes = old))?.fixes)
        assertEquals(listOf(inNoNote, fix(1, 65)), automatic(setOf(0), Autotune(fixes = old))?.fixes)
        val some = Autotune(fixes = listOf(fix(0, null), inNoNote))
        assertEquals("one already original", listOf(inNoNote, fix(0, null), fix(1, null)),
            original(setOf(0, 1), some)?.fixes)
        assertEquals("one without a fix", listOf(inNoNote), automatic(setOf(0, 1), some)?.fixes)
    }

    @Test
    fun originalAndAutomaticGiveNullWhenNothingChanges() {
        assertNull(original(setOf(0, 1), Autotune(fixes = listOf(fix(0, null), fix(1, null)))))
        assertNull("the last fix is the one that counts",
            original(setOf(0), Autotune(fixes = listOf(NoteFix(31_000, 50), fix(0, null)))))
        assertNull(automatic(setOf(0, 1), Autotune(fixes = listOf(fix(2, 65), NoteFix(5, 70)))))
        assertNull(original(emptySet()))
        assertNull(automatic(emptySet(), Autotune(fixes = listOf(fix(0, 65)))))
        assertNull(NoteBars.original(setOf(0), track(null), map))
        assertNull(NoteBars.automatic(setOf(0), track(null), map))
    }
}

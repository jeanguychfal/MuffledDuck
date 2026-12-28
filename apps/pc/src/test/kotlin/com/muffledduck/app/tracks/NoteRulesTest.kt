package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import java.io.File
import kotlin.math.abs
import kotlin.math.log2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val C4 = 60
private const val CSHARP4 = 61
private const val D4 = 62
private const val D2 = 38
private const val E6 = 88

class NoteRulesTest {
    private val cMajor = MusicalKey(0, minor = false)

    /** Notes of 100 frames, 1000 frames apart, with a mark every 100 frames: note i is from 1000 i to 1000 i + 100. */
    private fun map(vararg pitches: Double, clearSeconds: Double = 1.0, soundSeconds: Double = 1.0): PitchMap {
        val marks = DoubleArray(2 * pitches.size) { (it / 2) * 1000.0 + (it % 2) * 100.0 }
        val notes = pitches.mapIndexed { i, midi -> FoundNote(2 * i, 2 * i + 2, midi, joined = false) }
        return PitchMap(48_000, 48_000, marks, FloatArray(marks.size), notes, clearSeconds, soundSeconds)
    }

    private fun move(midi: Double, autotune: Autotune): NoteMove {
        val map = map(midi)
        return NoteRules.move(map.notes[0], map, autotune)
    }

    private fun assertMove(semitones: Double, flatten: Double, move: NoteMove) {
        assertEquals("semitones", semitones, move.semitones.toDouble(), 1e-5)
        assertEquals("flatten", flatten, move.flatten.toDouble(), 1e-6)
    }

    @Test
    fun aMajorAndANaturalMinorKeyHaveSevenNotes() {
        fun notes(key: MusicalKey?) = (0 until 12).filter { NoteRules.allowed(C4 + it, key) }
        assertEquals(listOf(0, 2, 4, 5, 7, 9, 11), notes(cMajor))
        assertEquals(listOf(0, 2, 3, 5, 7, 8, 10), notes(MusicalKey(0, minor = true)))
        // A minor has the notes of C major; D major has two sharps.
        assertEquals(notes(cMajor), notes(MusicalKey(9, minor = true)))
        assertEquals(listOf(1, 2, 4, 6, 7, 9, 11), notes(MusicalKey(2, minor = false)))
        assertEquals((0 until 12).toList(), notes(null))
        assertTrue("below the tonic too", NoteRules.allowed(-1, cMajor))
        assertFalse(NoteRules.allowed(-2, cMajor))
    }

    @Test
    fun theTargetIsTheNearestAllowedNote() {
        assertEquals(C4, NoteRules.target(CSHARP4 - 0.2, cMajor))
        assertEquals(D4, NoteRules.target(CSHARP4 + 0.2, cMajor))
        assertEquals(CSHARP4, NoteRules.target(CSHARP4 - 0.2, null))
        assertEquals(C4, NoteRules.target(C4 + 0.49, null))
        assertEquals(CSHARP4, NoteRules.target(C4 + 0.51, null))
    }

    @Test
    fun ofTwoNotesAsNearTheLowerOneIsTheTarget() {
        assertEquals(C4, NoteRules.target(CSHARP4.toDouble(), cMajor))
        assertEquals(C4, NoteRules.target(C4 + 0.5, null))
        // E and F, a semitone apart in C major.
        assertEquals(64, NoteRules.target(64.5, cMajor))
    }

    @Test
    fun inEveryKeyNoPlayedPitchGoesOutsideTheScaleNorFurtherThanNeeded() {
        val keys = (0 until 12).flatMap { listOf(MusicalKey(it, false), MusicalKey(it, true)) }
        for (key in keys) {
            val allowed = (D2 - 12..E6 + 12).filter { NoteRules.allowed(it, key) }
            for (step in 0..(E6 - D2) * 20) {
                val played = D2 + step / 20.0
                val target = NoteRules.target(played, key)
                val nearest = allowed.minOf { abs(it - played) }
                assertTrue("$key $played gives $target", target in allowed && abs(target - played) <= nearest + 1e-9)
            }
        }
    }

    @Test
    fun thePlayedPitchIsInTheTuningOfTheTrack() {
        val note = FoundNote(0, 2, 69.0, false)
        assertEquals(69.0, NoteRules.played(note, 440f), 1e-9)
        assertEquals(69.0 - 12 * log2(442.0 / 440.0), NoteRules.played(note, 442f), 1e-9)
        assertEquals(57.0, NoteRules.played(note, 880f), 1e-9)
    }

    @Test
    fun withA4At442TheNotesGoToTheNotesOf442() {
        val offset = 12 * log2(442.0 / 440.0)
        val midi = 69.1
        val move = move(midi, Autotune(a4Hz = 442f))
        assertEquals("heard", 69 + offset, midi + move.semitones, 1e-5)
    }

    @Test
    fun theStrengthFirstBringsTheNoteInPlaceAndThenFlattensIt() {
        val played = C4 + 0.4
        for (strength in 0..100 step 5) {
            val share = minOf(1.0, strength / 50.0)
            val flatten = maxOf(0.0, (strength - 50) / 50.0)
            assertMove(share * -0.4, flatten, move(played, Autotune(strength = strength)))
        }
        assertMove(-0.2, 0.0, move(played, Autotune(strength = 25)))
    }

    @Test
    fun theKeyDecidesWhereANoteGoes() {
        assertMove(-0.8, 0.0, move(CSHARP4 - 0.2, Autotune(key = cMajor)))
        assertMove(0.8, 0.0, move(CSHARP4 + 0.2, Autotune(key = cMajor)))
        assertMove(0.2, 0.0, move(CSHARP4 - 0.2, Autotune()))
    }

    @Test
    fun aFixAppliesToTheNoteThatContainsItsFrame() {
        val map = map(60.0, 62.0)
        val (first, second) = map.notes
        for (frame in listOf(1000L, 1050L, 1100L)) {
            val fix = NoteFix(frame, 64)
            assertSame(fix, NoteRules.fixOf(second, map, listOf(fix)))
            assertNull(NoteRules.fixOf(first, map, listOf(fix)))
        }
        for (frame in listOf(101L, 500L, 999L, 1101L, 40_000L)) {
            assertNull("in no note: $frame", NoteRules.fixOf(first, map, listOf(NoteFix(frame, 64))))
            assertNull("in no note: $frame", NoteRules.fixOf(second, map, listOf(NoteFix(frame, 64))))
        }
    }

    @Test
    fun theMiddleOfANoteIsInItEvenWhenItsMarksAreBetweenFrames() {
        val note = FoundNote(0, 1, 60.0, false)
        val map = PitchMap(48_000, 48_000, doubleArrayOf(100.4), FloatArray(1), listOf(note), 1.0, 1.0)
        assertEquals(64, NoteRules.fixOf(note, map, listOf(NoteFix(100, 64)))?.midi)
    }

    @Test
    fun theLastFixOfANoteWins() {
        val map = map(60.0)
        val fixes = listOf(NoteFix(10, 62), NoteFix(90, 64), NoteFix(500, 65))
        assertSame(fixes[1], NoteRules.fixOf(map.notes[0], map, fixes))
        assertMove(4.0, 0.0, move(60.0, Autotune(fixes = fixes)))
    }

    @Test
    fun aNotePlacedByHandIsFullyInPlaceAtAnyStrengthAndInAnyKey() {
        for (strength in 0..100 step 5) {
            val autotune = Autotune(key = cMajor, strength = strength, fixes = listOf(NoteFix(50, CSHARP4 + 5)))
            assertMove(5 - 0.3, maxOf(0.0, (strength - 50) / 50.0), move(CSHARP4 + 0.3, autotune))
        }
        val offset = 12 * log2(442.0 / 440.0)
        val move = move(60.0, Autotune(a4Hz = 442f, fixes = listOf(NoteFix(50, 62))))
        assertEquals(62 + offset, 60.0 + move.semitones, 1e-5)
    }

    @Test
    fun aNoteLeftAsOriginalIsNotMovedNorFlattened() {
        for (strength in listOf(0, 50, 100)) {
            assertEquals(
                NoteMove(0f, 0f),
                move(60.3, Autotune(strength = strength, fixes = listOf(NoteFix(50, null)))),
            )
        }
    }

    @Test
    fun aTuningHasOneMoveForEachNote() {
        val map = map(60.4, 62.0)
        val tuning = NoteRules.tuning(Autotune(), map)!!
        assertSame(map, tuning.map)
        assertEquals(2, tuning.moves.size)
        assertMove(-0.4, 0.0, tuning.moves[0])
        assertEquals("a note in tune is not moved", NoteMove(0f, 0f), tuning.moves[1])
    }

    @Test
    fun thereIsNoTuningWithoutAnAutotuneThatIsOnAMapAndAMove() {
        val map = map(60.4, 62.3)
        assertNull(NoteRules.tuning(null, map))
        assertNull(NoteRules.tuning(Autotune(on = false), map))
        assertNull(NoteRules.tuning(Autotune(), null))
        assertNull(NoteRules.tuning(Autotune(strength = 0), map))
        assertNull(NoteRules.tuning(Autotune(), map(60.0, 62.0)))
        assertNull(NoteRules.tuning(Autotune(), map()))
        val original = Autotune(fixes = listOf(NoteFix(50, null), NoteFix(1050, null)))
        assertNull(NoteRules.tuning(original, map))
        // In tune, but flattened.
        assertNotEquals(null, NoteRules.tuning(Autotune(strength = 100), map(60.0)))
        // At 0 %, a note placed by hand moves.
        val byHand = NoteRules.tuning(Autotune(strength = 0, fixes = listOf(NoteFix(50, 64))), map)!!
        assertMove(3.6, 0.0, byHand.moves[0])
        assertEquals(NoteMove(0f, 0f), byHand.moves[1])
    }

    @Test
    fun aMapSaysHowClearItsRecordingIs() {
        assertEquals(Clarity.None, map().clarity)
        assertEquals(Clarity.None, map(clearSeconds = 0.0, soundSeconds = 0.0).clarity)
        assertEquals(Clarity.Few, map(60.0, clearSeconds = 4.9, soundSeconds = 10.0).clarity)
        assertEquals(Clarity.Good, map(60.0, clearSeconds = 5.0, soundSeconds = 10.0).clarity)
    }

    @Test
    fun twoMapsAreEqualOnlyIfTheyAreTheSameObject() {
        val map = map(60.4)
        assertNotEquals(map, map(60.4))
        assertEquals(NoteRules.tuning(Autotune(), map), NoteRules.tuning(Autotune(), map))
        assertNotEquals(NoteRules.tuning(Autotune(), map), NoteRules.tuning(Autotune(), map(60.4)))
    }

    @Test
    fun theSearchThatAnAppWithoutOneHasRefusesEveryRecording() {
        assertNull(NoPitchEngine.open(File("voice.wav"), 48_000, 48_000))
    }
}

package com.muffledduck.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteTest {
    @Test
    fun aIsConcertPitch() {
        assertEquals(440.0f, Note.A.frequencyHz, 1e-3f)
    }

    @Test
    fun allTwelveNotesMatchEqualTemperament() {
        val expected = mapOf(
            Note.C to 261.626f, Note.C_SHARP to 277.183f, Note.D to 293.665f, Note.D_SHARP to 311.127f,
            Note.E to 329.628f, Note.F to 349.228f, Note.F_SHARP to 369.994f, Note.G to 391.995f,
            Note.G_SHARP to 415.305f, Note.A to 440.000f, Note.A_SHARP to 466.164f, Note.B to 493.883f,
        )
        assertEquals(12, Note.entries.size)
        for ((note, hz) in expected) {
            assertEquals(note.label, hz, note.frequencyHz, 1e-2f)
        }
    }

    @Test
    fun keyboardHasSevenWhiteAndFiveBlackKeys() {
        assertEquals(listOf(Note.C, Note.D, Note.E, Note.F, Note.G, Note.A, Note.B), Note.whiteKeys)
        assertEquals(5, Note.blackKeys.size)
    }

    @Test
    fun blackKeysHaveSharpAndFlatNames() {
        assertEquals("C\u266F4 / D\u266D4", Note.C_SHARP.label)
        assertEquals("B\u266D", Note.A_SHARP.flatName)
        assertEquals("E4", Note.E.label)
        assertNull(Note.E.flatName)
    }
}

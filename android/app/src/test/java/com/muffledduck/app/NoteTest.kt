package com.muffledduck.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteTest {
    @Test
    fun aIsConcertPitch() {
        assertEquals(440.0f, Note.A.frequencyHz, 1e-3f)
    }

    @Test
    fun naturalNotesMatchEqualTemperament() {
        val expected = mapOf(
            Note.C to 261.626f, Note.D to 293.665f, Note.E to 329.628f, Note.F to 349.228f,
            Note.G to 391.995f, Note.A to 440.000f, Note.B to 493.883f,
        )
        for ((note, hz) in expected) {
            assertEquals(note.label, hz, note.frequencyHz, 1e-2f)
        }
    }
}

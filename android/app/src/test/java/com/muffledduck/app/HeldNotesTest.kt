package com.muffledduck.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeldNotesTest {
    private val notes = HeldNotes()

    @Test
    fun pressAndReleaseOneKey() {
        notes.set(0, Note.C)
        assertEquals(Note.C, notes.sounding)
        notes.release(0)
        assertNull(notes.sounding)
    }

    @Test
    fun lastPressedNoteSounds() {
        notes.set(0, Note.C)
        notes.set(1, Note.E)
        assertEquals(Note.E, notes.sounding)
    }

    @Test
    fun releasingNewestFallsBackToKeyStillHeld() {
        notes.set(0, Note.C)
        notes.set(1, Note.E)
        notes.release(1)
        assertEquals(Note.C, notes.sounding)
    }

    @Test
    fun slidingOntoAnotherKeyMakesItSound() {
        notes.set(0, Note.C)
        notes.set(1, Note.E)
        notes.set(0, Note.D)  // first finger slides from C to D
        assertEquals(Note.D, notes.sounding)
        assertEquals(setOf(Note.D, Note.E), notes.held)
    }

    @Test
    fun stayingOnTheSameKeyKeepsItsOrder() {
        notes.set(0, Note.C)
        notes.set(1, Note.E)
        notes.set(0, Note.C)  // finger moved but stayed on C
        assertEquals(Note.E, notes.sounding)
    }

    @Test
    fun slidingOffTheKeyboardReleases() {
        notes.set(0, Note.C)
        notes.set(0, null)
        assertNull(notes.sounding)
    }

    @Test
    fun releaseAllSilences() {
        notes.set(0, Note.C)
        notes.set(1, Note.G_SHARP)
        notes.releaseAll()
        assertNull(notes.sounding)
        assertEquals(emptySet<Note>(), notes.held)
    }
}

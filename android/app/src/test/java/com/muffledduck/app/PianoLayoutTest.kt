package com.muffledduck.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PianoLayoutTest {
    // 7 white keys of 100 px; black keys are 60 px wide and 124 px tall.
    private val layout = PianoLayout(700f, 200f)

    @Test
    fun whiteKeysSplitTheWidthEvenly() {
        assertEquals(KeyBounds(0f, 0f, 100f, 200f), layout.bounds(Note.C))
        assertEquals(KeyBounds(600f, 0f, 700f, 200f), layout.bounds(Note.B))
    }

    @Test
    fun blackKeysSitOnTheLineAfterTheirWhiteKey() {
        assertEquals(KeyBounds(70f, 0f, 130f, 124f), layout.bounds(Note.C_SHARP))
        assertEquals(KeyBounds(370f, 0f, 430f, 124f), layout.bounds(Note.F_SHARP))
        assertEquals(KeyBounds(570f, 0f, 630f, 124f), layout.bounds(Note.A_SHARP))
    }

    @Test
    fun blackKeyWinsInTheUpperPart() {
        assertEquals(Note.C_SHARP, layout.keyAt(95f, 50f))
        assertEquals(Note.C, layout.keyAt(95f, 150f))
    }

    @Test
    fun noBlackKeyBetweenEAndF() {
        assertEquals(Note.E, layout.keyAt(295f, 50f))
        assertEquals(Note.F, layout.keyAt(305f, 50f))
    }

    @Test
    fun outsideTheKeyboardIsNoKey() {
        assertNull(layout.keyAt(-1f, 50f))
        assertNull(layout.keyAt(700f, 50f))
        assertNull(layout.keyAt(50f, 200f))
    }
}

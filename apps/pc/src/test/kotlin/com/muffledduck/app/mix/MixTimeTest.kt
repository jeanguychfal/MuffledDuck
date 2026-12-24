package com.muffledduck.app.mix

import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

private const val RATE = 48_000

class MixTimeTest {
    private fun sound(id: Int, seconds: Long, startCs: Long = 0, muted: Boolean = false, rate: Int = RATE) = MixSound(
        id, Recording("s$id", File("s$id.wav"), 1, seconds * 1000), rate, seconds * rate, FloatArray(0), 1f,
        startCs = startCs, muted = muted,
    )

    @Test
    fun theLengthIsRoundedUp() {
        assertEquals(0, MixTime.lengthCs(0, RATE))
        assertEquals(1, MixTime.lengthCs(1, RATE))
        assertEquals(1, MixTime.lengthCs(480, RATE))
        assertEquals(2, MixTime.lengthCs(481, RATE))
        assertEquals(100, MixTime.lengthCs(44_100, 44_100))
    }

    @Test
    fun framesAreRounded() {
        assertEquals(480, MixTime.frames(1, RATE))
        assertEquals(441, MixTime.frames(1, 44_100))
        // 110.25 and 110.5 frames.
        assertEquals(110, MixTime.frames(1, 11_025))
        assertEquals(111, MixTime.frames(1, 11_050))
        assertEquals(892_800_000, MixTime.frames(MixTime.LONGEST_CS, RATE) * 10)
    }

    @Test
    fun aSoundStartsAtZeroAtTheEarliestAndEndsAt31MinutesAtTheLatest() {
        val sound = sound(1, 10)
        assertEquals(0, MixTime.placed(sound, -5))
        assertEquals(1234, MixTime.placed(sound, 1234))
        assertEquals(185_000, MixTime.placed(sound, 200_000))
        assertEquals(0, MixTime.placed(sound(2, 1861), 100))
    }

    @Test
    fun aStartSticksToZeroAndToTheStartsAndEndsOfTheOthers() {
        val sound = sound(1, 10, startCs = 7000)
        val others = listOf(sound, sound(2, 20, startCs = 500), sound(3, 1, startCs = 5000, muted = true))
        fun snapped(cs: Long) = MixTime.snapped(sound, cs, others, 50)
        assertEquals(0, snapped(50))
        assertEquals(51, snapped(51))
        assertEquals(500, snapped(460))
        assertEquals(2500, snapped(2549))
        assertEquals("a muted one too", 5100, snapped(5080))
        assertEquals("the nearest of 5000 and 5100", 5000, MixTime.snapped(sound, 5040, others, 70))
        assertEquals("not its own place", 6990, snapped(6990))
        assertEquals(0, snapped(-300))
    }

    @Test
    fun aStartNeverSticksWhereTheSoundWouldEndTooLate() {
        val sound = sound(1, 10)
        val late = listOf(sound(2, 1, startCs = 185_010))
        assertEquals(185_000, MixTime.snapped(sound, 190_000, late, 50))
    }

    @Test
    fun theScaleIsAQuarterMoreThanTheLastEndAndAtLeastASecond() {
        assertEquals(100, MixTime.scaleCs(emptyList()))
        assertEquals(100, MixTime.scaleCs(listOf(sound(1, 0))))
        assertEquals(2500, MixTime.scaleCs(listOf(sound(1, 10), sound(2, 5, startCs = 1500, muted = true))))
    }

    @Test
    fun theStateDescribesItsSounds() {
        val empty = MixState()
        assertEquals(0, empty.sampleRate)
        assertEquals(0, empty.lengthMs)
        val state = MixState(listOf(sound(1, 2, rate = 44_100), sound(2, 5, startCs = 100, muted = true)), unsaved = true)
        assertEquals("muted ones count", RATE, state.sampleRate)
        assertEquals("muted ones do not", 2000, state.lengthMs)
        assertEquals(listOf(true, true, true, true), with(state) { listOf(ready, canPlay, canSave, canAdd) })
        assertEquals(false, state.copy(unsaved = false).canSave)
        for (busy in listOf(state.copy(blocked = true), state.copy(saving = true), state.copy(adding = true))) {
            assertEquals(listOf(false, false, false, false), with(busy) { listOf(ready, canPlay, canSave, canAdd) })
        }
        val full = state.copy(sounds = List(MAX_MIX_SOUNDS) { sound(it, 1) })
        assertEquals(false, full.canAdd)
    }
}

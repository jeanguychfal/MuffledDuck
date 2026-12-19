package com.muffledduck.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchHistoryTest {
    @Test
    fun snapshotIsOldestFirstAndPaddedWithNaN() {
        val history = PitchHistory(4)
        history.add(1f)
        history.add(null)
        history.add(3f)
        val values = history.snapshot()
        assertTrue(values[0].isNaN())
        assertEquals(1f, values[1])
        assertTrue(values[2].isNaN())
        assertEquals(3f, values[3])
    }

    @Test
    fun oldValuesDropOut() {
        val history = PitchHistory(3)
        for (v in 1..5) history.add(v.toFloat())
        assertEquals(listOf(3f, 4f, 5f), history.snapshot().toList())
        history.clear()
        assertTrue(history.snapshot().all { it.isNaN() })
    }
}

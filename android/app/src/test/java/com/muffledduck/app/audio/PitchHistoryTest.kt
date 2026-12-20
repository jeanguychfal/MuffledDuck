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

    @Test
    fun snapshotOfTheLastFewValues() {
        val history = PitchHistory(10)
        for (v in 1..5) history.add(v.toFloat())
        assertEquals(listOf(4f, 5f), history.snapshot(2).toList())
        val padded = history.snapshot(7)
        assertTrue(padded[0].isNaN() && padded[1].isNaN())
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), padded.drop(2))
    }
}

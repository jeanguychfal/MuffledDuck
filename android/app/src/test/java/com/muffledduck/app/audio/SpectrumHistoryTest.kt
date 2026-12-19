package com.muffledduck.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpectrumHistoryTest {
    @Test
    fun keepsTheLastFramesAndCountsAll() {
        val history = SpectrumHistory(capacity = 3)
        for (i in 0 until 5) history.add(floatArrayOf(i.toFloat()))
        assertEquals(5L, history.total)
        assertNull(history.get(1))                 // dropped: only the last 3 are kept
        assertEquals(2f, history.get(2)!![0])
        assertEquals(4f, history.get(4)!![0])
        assertNull(history.get(5))                 // not added yet
        history.clear()
        assertEquals(0L, history.total)
        assertNull(history.get(0))
    }
}

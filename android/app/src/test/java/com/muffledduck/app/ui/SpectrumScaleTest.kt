package com.muffledduck.app.ui

import com.muffledduck.app.ui.spectrum.SpectrogramBuffer
import com.muffledduck.app.ui.spectrum.SpectrumScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SpectrumScaleTest {
    @Test
    fun logFrequencyAxis() {
        assertEquals(0f, SpectrumScale.xFraction(20f, 20f, 20000f), 1e-6f)
        assertEquals(1f, SpectrumScale.xFraction(20000f, 20f, 20000f), 1e-6f)
        assertEquals(1f / 3f, SpectrumScale.xFraction(200f, 20f, 20000f), 1e-5f)  // one decade of three
        assertEquals(0f, SpectrumScale.xFraction(5f, 20f, 20000f), 1e-6f)          // clamped
    }

    @Test
    fun levelAxis() {
        assertEquals(0f, SpectrumScale.yFraction(-120f), 1e-6f)
        assertEquals(0.5f, SpectrumScale.yFraction(-50f), 1e-6f)
        assertEquals(1f, SpectrumScale.yFraction(0f), 1e-6f)
    }

    @Test
    fun gridAndLabels() {
        assertEquals(listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f), SpectrumScale.gridFrequencies(20f, 16000f))
        assertEquals("2k", SpectrumScale.label(2000f))
        assertEquals("500", SpectrumScale.label(500f))
    }

    @Test
    fun spectrogramScrollsLeftAndPutsLowFrequenciesAtTheBottom() {
        val buffer = SpectrogramBuffer(columns = 3, rows = 2)
        val quiet = SpectrumScale.heatColor(-100f)
        val loud = SpectrumScale.heatColor(0f)
        assertNotEquals(quiet, loud)
        buffer.push(floatArrayOf(0f, -100f))  // loud low band, quiet high band
        assertEquals(loud, buffer.pixels[1 * 3 + 2])   // bottom row, newest column
        assertEquals(quiet, buffer.pixels[0 * 3 + 2])  // top row
        buffer.push(floatArrayOf(-100f, -100f))
        assertEquals(loud, buffer.pixels[1 * 3 + 1])   // moved one column left
    }
}

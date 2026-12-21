package com.muffledduck.app.model

import com.muffledduck.app.settings.InMemorySettingsStore
import com.muffledduck.app.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test
    fun noteNames() {
        assertEquals("A4", NoteNames.name(69))
        assertEquals("C4", NoteNames.name(60))
        assertEquals("B3", NoteNames.name(59))
        assertEquals("C\u266F4", NoteNames.name(61))
        assertEquals("A0", NoteNames.name(21))
        assertEquals("E2", NoteNames.guitarStringName(6))
        assertEquals("E4", NoteNames.guitarStringName(1))
    }

    @Test
    fun instrumentIdsMatchTheNativeEngine() {
        // Must match profiles::InstrumentId in C++.
        assertEquals(0, Instrument.Guitar.nativeId)
        assertEquals(1, Instrument.TenorSax.nativeId)
        assertEquals(Instrument.TenorSax, Instrument.fromKey("tenor-sax"))
        assertEquals(Instrument.Guitar, Instrument.fromKey("banjo"))
        assertEquals(14, Instrument.TenorSax.transpositionSemitones)
    }

    @Test
    fun tunerReadingDecodesTheNativeLayout() {
        val fields = floatArrayOf(1f, 233.08f, 58f, 72f, -3f, 0.97f, -18f, 0f, 0f, 1f, 42f)
        val reading = TunerReading.fromFields(fields)
        assertTrue(reading.hasPitch)
        assertEquals(58, reading.midi)
        assertEquals(72, reading.writtenMidi)
        assertEquals(Instrument.TenorSax, reading.instrument)
        assertEquals(72, reading.displayMidi(preferWritten = true))
        assertEquals(58, reading.displayMidi(preferWritten = false))
        assertEquals(42L, reading.sequence)
        assertEquals(TunerReading.FIELD_COUNT, fields.size)
    }

    @Test
    fun spectrumFrameDecodesTheNativeLayout() {
        val bands = 4
        val fields = floatArrayOf(16000f, 220f, 7f, bands.toFloat(), -10f, -20f, -30f, -40f, -1f, -2f, -3f, -4f, -5f, -6f, -7f, -8f)
        val frame = SpectrumFrame.fromFields(fields)
        assertEquals(listOf(-10f, -20f, -30f, -40f), frame.bandsDb.toList())
        assertEquals(8, frame.harmonicLevelsDb.size)
        assertEquals(220f, frame.fundamentalHz)
        assertEquals(16000f, frame.bandMaxHz)
    }

    @Test
    fun settingsClampA4() {
        val store = InMemorySettingsStore()
        store.update { it.copy(a4Hz = 500f) }
        assertEquals(Settings.MAX_A4_HZ, store.settings.value.a4Hz)
        store.update { it.copy(a4Hz = 438.5f, instrument = Instrument.TenorSax) }
        assertEquals(438.5f, store.settings.value.a4Hz)
        assertEquals(Instrument.TenorSax, store.settings.value.instrument)
        assertFalse(Settings.clampA4(Float.NaN).isNaN())
        store.update { it.copy(smoothingFrames = 0) }
        assertEquals(Settings.MIN_SMOOTHING_FRAMES, store.settings.value.smoothingFrames)
        store.update { it.copy(smoothingFrames = 99) }
        assertEquals(Settings.MAX_SMOOTHING_FRAMES, store.settings.value.smoothingFrames)
        assertEquals(20, Settings().smoothingFrames)
        store.update { it.copy(readingsPerSecond = 1) }
        assertEquals(Settings.MIN_READINGS_PER_SECOND, store.settings.value.readingsPerSecond)
        store.update { it.copy(readingsPerSecond = 1000, smoothingFrames = 10) }
        assertEquals(Settings.MAX_READINGS_PER_SECOND, store.settings.value.readingsPerSecond)
        assertEquals(50, store.settings.value.smoothingMs)  // 10 readings at 200 per second
    }
}

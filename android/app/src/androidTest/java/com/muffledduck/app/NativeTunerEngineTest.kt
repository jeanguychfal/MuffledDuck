package com.muffledduck.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.NoteNames
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The C++ engine through JNI, on the device's own CPU (x86_64 emulator or arm64 phone). */
@RunWith(AndroidJUnit4::class)
class NativeTunerEngineTest {
    private val engine = NativeTunerEngine()

    @After
    fun tearDown() {
        engine.stop()
        engine.close()
    }

    private fun waitForReading(timeoutMs: Long = 4000, accept: (TunerReading) -> Boolean): TunerReading? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            engine.readTuner()?.let { if (accept(it)) return it }
            Thread.sleep(20)
        }
        return null
    }

    @Test
    fun testToneA4IsReadAsA4() {
        engine.setInstrument(Instrument.Guitar)
        assertTrue(engine.startTestTone(440f))
        val reading = waitForReading { it.hasPitch }
        assertNotNull("no reading within 4 s", reading)
        assertEquals("A4", NoteNames.name(reading!!.midi))
        assertEquals(0f, reading.cents, 2f)
        assertEquals(48000.0, engine.sampleRate, 0.0)
    }

    @Test
    fun tenorSaxReadsTheWrittenNote() {
        engine.setInstrument(Instrument.TenorSax)
        assertTrue(engine.startTestTone(233.08f))  // concert A♯3
        val reading = waitForReading { it.hasPitch && it.instrument == Instrument.TenorSax }
        assertNotNull(reading)
        assertEquals("A\u266F3", NoteNames.name(reading!!.midi))
        assertEquals("C5", NoteNames.name(reading.writtenMidi))
    }

    @Test
    fun a4SettingAndRetuning() {
        engine.setA4(442f)
        assertTrue(engine.startTestTone(440f))
        val flat = waitForReading { it.hasPitch }
        assertNotNull(flat)
        assertEquals(-7.85f, flat!!.cents, 2f)
        engine.setA4(440f)
        engine.setTestTone(329.63f)
        assertNotNull(waitForReading { it.hasPitch && NoteNames.name(it.midi) == "E4" })
        assertEquals(1, engine.startCount)  // retuning did not restart the input
    }

    @Test
    fun spectrumOnlyWhenEnabled() {
        assertTrue(engine.startTestTone(220f))
        Thread.sleep(500)
        assertEquals(null, engine.readSpectrum())
        engine.setSpectrumEnabled(true)
        var frame: SpectrumFrame? = null
        val deadline = System.currentTimeMillis() + 3000
        while (frame == null && System.currentTimeMillis() < deadline) {
            frame = engine.readSpectrum()
            Thread.sleep(20)
        }
        assertNotNull(frame)
        assertEquals(256, frame!!.bandsDb.size)
        assertEquals(220f, frame.fundamentalHz, 2f)
    }

    @Test
    fun stopStopsTheInput() {
        assertTrue(engine.startTestTone(440f))
        assertTrue(engine.isRunning)
        engine.stop()
        assertFalse(engine.isRunning)
        assertEquals(0L, engine.droppedSamples)
    }
}

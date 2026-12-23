package com.muffledduck.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.record.TakeResult
import java.io.File
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Takes through JNI, fed by the built-in 440 Hz test tone. */
@RunWith(AndroidJUnit4::class)
class NativeRecorderTest {
    private val engine = NativeTunerEngine()
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "recorder-test")

    @Before
    fun setUp() {
        folder.deleteRecursively()
        assertTrue(folder.mkdirs())
    }

    @After
    fun tearDown() {
        engine.finishTake()
        engine.stop()
        engine.close()
        folder.deleteRecursively()
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what" }
            Thread.sleep(20)
        }
    }

    /** The samples of a mono 24-bit file with a 44-byte header, as the recorder writes it. */
    private fun samples(file: File): FloatArray {
        val bytes = file.readBytes()
        return FloatArray((bytes.size - 44) / 3) { i ->
            val at = 44 + 3 * i
            val value = (bytes[at].toInt() and 0xff) or
                ((bytes[at + 1].toInt() and 0xff) shl 8) or
                (bytes[at + 2].toInt() shl 16)
            value / 8_388_608f
        }
    }

    /** The period in samples: the best autocorrelation around the first lag that nearly repeats the signal. */
    private fun period(signal: FloatArray, from: Int): Int {
        val window = 4096
        fun similarity(lag: Int): Double {
            var cross = 0.0
            var first = 0.0
            var second = 0.0
            for (i in from until from + window) {
                cross += signal[i] * signal[i + lag].toDouble()
                first += signal[i] * signal[i].toDouble()
                second += signal[i + lag] * signal[i + lag].toDouble()
            }
            return cross / kotlin.math.sqrt(first * second)
        }
        val start = (48..480).firstOrNull { similarity(it) > 0.9 } ?: return 0
        return (start..start + 20).maxBy { similarity(it) }
    }

    @Test
    fun threeSecondsOfTestToneHaveTheRightLengthAndPitch() {
        assertTrue(engine.startTestTone(440f))
        val file = File(folder, "tone \uD83E\uDD86.wav") // an emoji: the path crosses JNI as UTF-8
        assertTrue(engine.startTake(file, 1800.0))
        assertTrue("no file with that exact name", file.exists())
        waitFor("3 s of sound") { (engine.takeElapsedMs() ?: 0) >= 3000 }
        assertTrue("no peak", engine.takePeak() > 0.05f)
        assertEquals(TakeResult.Saved, engine.finishTake())
        assertNull(engine.takeElapsedMs())

        val durationMs = engine.wavDurationMs(file)
        assertNotNull(durationMs)
        Log.i("MuffledDuck", "take: $durationMs ms, ${file.length()} bytes")
        assertTrue("length $durationMs ms", durationMs!! in 3000..3600)
        val signal = samples(file)
        assertEquals(durationMs.toDouble(), signal.size / 48.0, 1.0)
        for (from in listOf(4800, signal.size / 2, signal.size - 6000)) {
            val period = period(signal, from)
            assertTrue("440 Hz is 109 samples, got $period at $from", period in 108..110)
        }
        assertEquals(0L, engine.droppedSamples)
    }

    @Test
    fun partFileCopiedDuringATakeIsRecovered() {
        assertTrue(engine.startTestTone(440f))
        val store = RecordingStore(File(folder, "live"), engine::wavDurationMs)
        val take = store.newTake(LocalDateTime.of(2026, 12, 22, 10, 0, 0))
        assertTrue(engine.startTake(take.partFile, 1800.0))
        // The writer writes twice a second: by 2 s of sound, more than 1 s is in the file.
        waitFor("2 s of sound") { (engine.takeElapsedMs() ?: 0) >= 2000 }
        val after = File(folder, "after-kill").apply { mkdirs() }
        take.partFile.copyTo(File(after, take.partFile.name)) // what a killed app would leave

        val recovered = RecordingStore(after, engine::wavDurationMs).recover()

        assertEquals(listOf(take.name), recovered.map { it.name })
        assertTrue("length ${recovered[0].durationMs}", (recovered[0].durationMs ?: 0) >= 1000)
        assertTrue(recovered[0].file.name.endsWith(".wav"))
        assertEquals(TakeResult.Saved, engine.finishTake())
    }

    @Test
    fun aTakeAtItsTimeLimitEndsByItself() {
        assertTrue(engine.startTestTone(440f))
        val file = File(folder, "limit.wav")
        assertTrue(engine.startTake(file, 0.5))
        waitFor("the time limit") { engine.takeElapsedMs() == null }
        assertEquals(TakeResult.EndedEarly, engine.finishTake())
        assertEquals(500L, engine.wavDurationMs(file))
    }

    @Test
    fun aVeryShortFileWithSoundIsNotZeroLong() {
        assertTrue(engine.startTestTone(440f))
        val file = File(folder, "short.wav")
        assertTrue(engine.startTake(file, 0.0001)) // 5 samples
        waitFor("the time limit") { engine.takeElapsedMs() == null }
        engine.finishTake()
        assertEquals(1L, engine.wavDurationMs(file))
    }

    @Test
    fun refusalsAndUnreadableFiles() {
        assertFalse("no input yet", engine.startTake(File(folder, "a.wav"), 1800.0))
        assertNull(engine.takeElapsedMs())
        assertEquals(TakeResult.NoSound, engine.finishTake())
        assertTrue(engine.startTestTone(440f))
        assertFalse("no such folder", engine.startTake(File(folder, "missing/a.wav"), 1800.0))
        assertNull(engine.wavDurationMs(File(folder, "missing.wav")))
        val text = File(folder, "text.wav").apply { writeText("not a sound file") }
        assertNull(engine.wavDurationMs(text))
    }
}

package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.wiring.createRecordController
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.log2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val TONE_HZ = 440.0

/** Takes of the built-in tone with the real library, the controllers and the store, as the PC app wires them. */
class PcRecordingTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val lines = mutableListOf<String>()

    private fun log(line: String) {
        synchronized(lines) { lines.add(line) }
    }

    /** One run of the app. Its main thread is a thread of its own, as Swing's is. */
    private inner class Run(folder: File) : AutoCloseable {
        private val main = Executors.newSingleThreadExecutor()
        val engineThread = Executors.newSingleThreadExecutor()
        private val scope = CoroutineScope(main.asCoroutineDispatcher())
        private val engine = NativeTunerEngine()
        private val tone = NativeAudioEngine()
        private val postToMain: (() -> Unit) -> Unit = { main.execute(it) }
        val audio = AudioController(
            engine, tone, scope, log = ::log, engineDispatcher = engineThread.asCoroutineDispatcher(),
            postToMain = postToMain,
        )
        val record: RecordController = createRecordController(
            audio, engine, folder, CallMonitor { false }, PcFilePlayer(scope, ::log), RecordingSharer {}, scope,
            engineThread.asCoroutineDispatcher(), postToMain, ::log,
        )

        fun <T> onMain(work: () -> T): T = main.submit(work).get(10, TimeUnit.SECONDS)

        fun start() = onMain {
            audio.setInput(InputSource.TestTone(TONE_HZ.toFloat()))
            audio.setForeground(true)
            record.start()
        }

        fun recordFor(ms: Long) {
            onMain { record.record() }
            val end = System.nanoTime() + ms * 1_000_000
            while (System.nanoTime() < end) {
                record.pollOnce(System.nanoTime())
                Thread.sleep(8)
            }
            onMain { assertEquals(TakePhase.Recording, record.state.value.phase) }
        }

        fun waitFor(what: String, limitMs: Long = 5000, condition: () -> Boolean) {
            val end = System.nanoTime() + limitMs * 1_000_000
            while (!onMain(condition)) {
                assertTrue("not within $limitMs ms: $what", System.nanoTime() < end)
                Thread.sleep(10)
            }
        }

        override fun close() {
            // Nothing may still be reading an engine when it is destroyed: the poll loop and the work of the
            // controllers, then the audio-control thread, then the main thread, which the others post to.
            val work = scope.coroutineContext[Job]!!
            work.cancel()
            runBlocking { withTimeout(10_000) { work.join() } }
            engineThread.shutdown()
            assertTrue("the audio thread goes on", engineThread.awaitTermination(10, TimeUnit.SECONDS))
            main.shutdown()
            assertTrue("the main thread goes on", main.awaitTermination(10, TimeUnit.SECONDS))
            engine.close()
            tone.close()
        }
    }

    private fun folder(): File = File(temporary.newFolder("Musique été 🎷"), "MuffledDuck")

    @Test
    fun aTakeIsFirstInTheListWithinASecondOfStop() {
        Run(folder()).use { app ->
            app.start()
            app.waitFor("the list") { app.record.recordings.value != null }
            app.recordFor(3000)
            app.onMain { app.record.stop() }
            app.waitFor("the take in the list", limitMs = 1000) { app.record.recordings.value?.size == 1 }
            val take = app.record.recordings.value!!.first()
            assertNull(app.record.state.value.notice)
            check(take.file, take.durationMs!!, 3000)

            // The player loads it, and renaming and deleting work on it.
            app.onMain { app.record.rename(take, "Été à l'ombre #1") }
            app.waitFor("the new name") { app.record.recordings.value?.single()?.name == "Été à l'ombre #1" }
            app.onMain { app.record.delete(app.record.recordings.value!!.single()) }
            app.waitFor("an empty list") { app.record.recordings.value?.isEmpty() == true }
        }
        assertTrue(lines.toString(), lines.none { "Été" in it || temporary.root.path in it })
    }

    @Test
    fun closingDuringATakeSavesIt() {
        val folder = folder()
        val ended = CountDownLatch(1)
        Run(folder).use { app ->
            app.start()
            app.recordFor(3000)
            app.onMain {
                Closing(app.audio, app.record, app.engineThread, finish = {}, log = ::log) { ended.countDown() }.close()
            }
            assertTrue(ended.await(5, TimeUnit.SECONDS))
        }
        Run(folder).use { app ->
            app.start()
            app.waitFor("the list") { app.record.recordings.value != null }
            val take = app.record.recordings.value!!.single()
            assertNull(app.record.state.value.notice)
            check(take.file, take.durationMs!!, 3000)
        }
        assertTrue(lines.toString(), lines.none { "gave up" in it || temporary.root.path in it })
    }

    private fun check(file: File, durationMs: Long, expectedMs: Long) {
        assertTrue("$durationMs ms", abs(durationMs - expectedMs) <= 1000)
        val (rate, samples) = readMono24(file)
        // The length of the file is that of the take.
        assertTrue(abs(samples.size * 1000L / rate - durationMs) <= 1)
        val cents = 1200 * log2(pitchHz(samples, rate) / TONE_HZ)
        assertTrue("$cents cents", abs(cents) < 1.0)
    }

    /** From the autocorrelation around ten periods of the tone, its peak placed between samples. */
    private fun pitchHz(samples: DoubleArray, rate: Int): Double {
        val periods = 10
        val expected = periods * rate / TONE_HZ
        fun match(lag: Int): Double {
            var sum = 0.0
            for (i in rate until 2 * rate) {
                sum += samples[i] * samples[i + lag]
            }
            return sum
        }
        val lags = (expected.toInt() - 20)..(expected.toInt() + 20)
        val best = lags.maxBy { match(it) }
        val before = match(best - 1)
        val peak = match(best)
        val after = match(best + 1)
        val lag = best + 0.5 * (before - after) / (before - 2 * peak + after)
        return periods * rate / lag
    }

    /** The rate and the samples of a take: mono, 24-bit. */
    private fun readMono24(file: File): Pair<Int, DoubleArray> {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var chunk = 12
        var rate = 0
        while (String(bytes, chunk, 4, Charsets.US_ASCII) != "data") {
            if (String(bytes, chunk, 4, Charsets.US_ASCII) == "fmt ") {
                assertEquals(1, buffer.getShort(chunk + 10).toInt())
                assertEquals(24, buffer.getShort(chunk + 22).toInt())
                rate = buffer.getInt(chunk + 12)
            }
            val size = buffer.getInt(chunk + 4)
            chunk += 8 + size + size % 2
        }
        val start = chunk + 8
        return rate to DoubleArray(buffer.getInt(chunk + 4) / 3) { i ->
            val at = start + 3 * i
            val value = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                (bytes[at + 2].toInt() shl 16)
            value / 8_388_608.0
        }
    }
}

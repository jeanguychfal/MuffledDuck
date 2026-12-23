package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.record.TakeResult
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.log2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48000
private const val TONE_HZ = 440.0

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

/**
 * The child of the killed-process test: records the test tone until it is killed, into the folder it is given. The name
 * is not an argument: the Windows launcher reads the command line in the ANSI code page, which has no emoji.
 */
internal object KilledRecorder {
    @JvmStatic
    fun main(args: Array<String>) {
        val engine = NativeTunerEngine()
        check(engine.startTestTone(TONE_HZ.toFloat()))
        check(engine.startTake(File(args[0], "$ODD_NAME.wav.part"), 60.0))
        println("recording")
        System.out.flush()
        Thread.sleep(60_000) // the parent kills it long before
    }
}

/** The real native library, built beforehand (ADR 0007, "Tests"). CI machines have no microphone and no speakers. */
class NativeLibraryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val onCi = System.getenv("CI") != null

    @Test
    fun opensA441KhzStereoFileAtItsLength() {
        val file = wav(temporary.newFile("$ODD_NAME.wav"), sampleRate = 44100, channels = 2, frames = 44100)
        val clip = PcNative.clipOpen(file.utf8())
        assertNotEquals(0L, clip)
        try {
            assertEquals(1000L, PcNative.clipDurationMs(clip))
            assertEquals(0L, PcNative.clipPositionMs(clip))
            assertEquals(0, PcNative.clipState(clip))
            PcNative.clipSeekMs(clip, 250)
            assertEquals(250L, PcNative.clipPositionMs(clip))
            PcNative.clipPause(clip)
            PcNative.clipSeekMs(clip, 5000)
            assertEquals(1000L, PcNative.clipPositionMs(clip))
            assertEquals(2, PcNative.clipState(clip))
            PcNative.clipSeekMs(clip, 0)
            assertEquals(0, PcNative.clipState(clip))
        } finally {
            PcNative.clipClose(clip)
        }
    }

    @Test
    fun refusesWhatItCannotPlayAndLogsItWithoutTheName() {
        val threeChannels = wav(temporary.newFile("$ODD_NAME three.wav"), channels = 3, frames = 100)
        val damaged = temporary.newFile("$ODD_NAME damaged.wav").apply { writeText("not a sound") }
        val missing = File(temporary.root, "$ODD_NAME missing.wav")
        PcNative.drainLog()
        for (file in listOf(threeChannels, damaged, missing)) {
            assertEquals(0L, PcNative.clipOpen(file.utf8()))
        }
        val lines = logLines()
        assertEquals(3, lines.size)
        assertTrue(lines.toString(), lines.all { it.startsWith("error: file cannot be played: ") })
        assertTrue(lines.toString(), lines.none { "Répétition" in it || temporary.root.path in it })
        assertNull(PcNative.drainLog())
    }

    @Test
    fun keepsThe200NewestLogLines() {
        val missing = File(temporary.root, "missing.wav").utf8()
        PcNative.drainLog()
        repeat(250) { PcNative.clipOpen(missing) }
        assertEquals(200, logLines().size)
    }

    @Test
    fun countsNoSleepWhileAwake() {
        val before = PcNative.sleptMs()
        Thread.sleep(1000)
        val added = PcNative.sleptMs() - before
        assertTrue("$added ms", added in -50L..50L)
    }

    @Test
    fun answersAboutTheSystem() {
        PcNative.keepAwake(true)
        PcNative.keepAwake(true)
        PcNative.keepAwake(false)
        val music = PcNative.musicFolder()?.toString(Charsets.UTF_8)
        if (windows) {
            assertTrue(music.toString(), music != null && File(music).isAbsolute)
        } else {
            assertNull(music)
            assertFalse(PcNative.showInFolder(temporary.newFile("$ODD_NAME.wav").utf8()))
        }
    }

    @Test
    fun recordsTheTestToneAtItsLengthAndPitch() {
        val file = File(temporary.root, "$ODD_NAME.wav")
        NativeTunerEngine().use { engine ->
            assertTrue(engine.startTestTone(TONE_HZ.toFloat()))
            assertTrue(engine.startTake(file, 60.0))
            Thread.sleep(3000)
            assertEquals(TakeResult.Saved, engine.finishTake())
            assertEquals(0L, engine.droppedSamples)
            val length = engine.wavDurationMs(file)!!
            assertTrue("$length ms", abs(length - 3000) <= 100)
        }
        val samples = readMono24(file)
        val cents = 1200 * log2(pitchHz(samples) / TONE_HZ)
        assertTrue("$cents cents", abs(cents) < 1.0)

        // And the file is one that can be played.
        val clip = PcNative.clipOpen(file.utf8())
        assertNotEquals(0L, clip)
        PcNative.clipClose(clip)
    }

    @Test
    fun aTakeOfAKilledProcessIsRecovered() {
        val folder = temporary.newFolder("recordings")
        val java = File(System.getProperty("java.home"), "bin/java").path
        val child = ProcessBuilder(
            java,
            "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
            "-cp",
            System.getProperty("java.class.path"),
            KilledRecorder::class.java.name,
            folder.path,
        ).redirectErrorStream(true).start()
        try {
            val output = child.inputStream.bufferedReader()
            val said = mutableListOf<String>()
            while (said.lastOrNull() != "recording") {
                said.add(output.readLine() ?: throw AssertionError("the recorder ended: $said"))
            }
            Thread.sleep(3000)
        } finally {
            child.destroyForcibly()
            assertTrue(child.waitFor(10, TimeUnit.SECONDS))
        }

        NativeTunerEngine().use { engine ->
            val recovered = RecordingStore(folder, engine::wavDurationMs).recover()
            assertEquals(1, recovered.size)
            assertEquals(ODD_NAME, recovered.single().name)
            val length = recovered.single().durationMs!!
            // At most the last writes are missing: the file is appended to every 500 ms.
            assertTrue("$length ms", length in 2000L..4000L)
        }
    }

    @Test
    fun withoutSoundDevicesNothingStartsAndNothingCrashes() {
        NativeTunerEngine().use { engine ->
            val started = engine.startMicrophone()
            if (onCi) {
                assertFalse(started)
                assertTrue(engine.lastError.isNotEmpty())
            }
            engine.stop()
        }
        NativeAudioEngine().use { piano ->
            val started = piano.start()
            if (onCi) {
                assertFalse(started)
            }
            piano.noteOn()
            piano.noteOff()
            piano.stop()
        }
        val clip = PcNative.clipOpen(wav(temporary.newFile("silence.wav"), frames = 4800).utf8())
        assertNotEquals(0L, clip)
        try {
            val started = PcNative.clipPlay(clip)
            if (onCi) {
                assertFalse(started)
                assertEquals(0, PcNative.clipState(clip))
            }
            PcNative.clipPause(clip)
        } finally {
            PcNative.clipClose(clip)
        }
    }

    private val windows = System.getProperty("os.name").startsWith("Windows")

    private fun File.utf8(): ByteArray = absolutePath.toByteArray(Charsets.UTF_8)

    private fun logLines(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    /** A silent 16-bit file. */
    private fun wav(file: File, sampleRate: Int = RATE, channels: Int = 1, frames: Int): File {
        val dataSize = frames * channels * 2
        val bytes = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(sampleRate)
        bytes.putInt(sampleRate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        bytes.put("data".toByteArray()).putInt(dataSize)
        file.writeBytes(bytes.array())
        return file
    }

    /** The samples of a take: mono, 24-bit. */
    private fun readMono24(file: File): DoubleArray {
        val bytes = file.readBytes()
        var chunk = 12
        fun id(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        fun size(at: Int) = ByteBuffer.wrap(bytes, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        while (id(chunk) != "data") {
            if (id(chunk) == "fmt ") {
                assertArrayEquals(byteArrayOf(1, 0, 24, 0), byteArrayOf(bytes[chunk + 10], 0, bytes[chunk + 22], 0))
            }
            chunk += 8 + size(chunk) + size(chunk) % 2
        }
        val start = chunk + 8
        return DoubleArray(size(chunk) / 3) { i ->
            val at = start + 3 * i
            val value = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                (bytes[at + 2].toInt() shl 16)
            value / 8_388_608.0
        }
    }

    /** From the autocorrelation around ten periods of the tone, its peak placed between samples. */
    private fun pitchHz(samples: DoubleArray): Double {
        val periods = 10
        val expected = periods * RATE / TONE_HZ
        fun match(lag: Int): Double {
            var sum = 0.0
            for (i in RATE until 2 * RATE) {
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
        return periods * RATE / lag
    }
}

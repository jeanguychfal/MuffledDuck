package com.muffledduck.app.edit

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.pc.PcNative
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

/** The shared test sounds (tests/sounds/README.md), from the folder of the PC's Gradle build. */
private val sounds = File("../../tests/sounds")

/**
 * The child of the killed-process test: stops in the middle of an import and waits to be killed. Its arguments are the
 * folder of recordings and the sound.
 */
internal object KilledImport {
    @JvmStatic
    fun main(args: Array<String>) {
        val pending = RecordingStore(File(args[0]), { null }).newImport("killed")
        val session = checkNotNull(NativeImportEngine().open(File(args[1]), pending.partFile))
        repeat(3) { check(session.step() == ImportStep.More) }
        check(pending.partFile.length() > 40_000)
        println("importing")
        System.out.flush()
        Thread.sleep(60_000) // the parent kills it long before
    }
}

/** What the user chose: a local file, as on the PC, or one that has to be copied first, as on the phone. */
private class Chosen(private val source: File, private val local: Boolean) : PickedSound {
    override val file: File? get() = source.takeIf { local }
    override fun name(): String = source.name
    override fun open(): InputStream = source.inputStream()
    override fun cancel() = Unit
}

/** A 24-bit or 16-bit sound as it is in a WAV file: integers, interleaved. */
private class Wav(val sampleRate: Int, val channels: Int, val bits: Int, val samples: IntArray)

/** The import with the real library, built beforehand (ADR 0007, "Tests"), from the chosen file to the window. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeImportTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val tuner = NativeTunerEngine()
    private val lines = mutableListOf<String>()
    private val sessions = mutableListOf<ImportSession>()
    private lateinit var folder: File
    private lateinit var copies: File
    private lateinit var controllers: AppControllers
    private val record get() = controllers.record

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        copies = File(temporary.newFolder("cache"), "import")
        val audio =
            AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)
        controllers = AppControllers(
            audio, tuner, folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), scope, dispatcher,
            { it() }, log = lines::add, trackEngine = NativeTrackEngine(), importEngine = NativeImportEngine(),
            importCopies = copies, importDispatcher = dispatcher,
        )
        controllers.start()
        settle()
        PcNative.drainLog()
    }

    /** An open file cannot be deleted on Windows. */
    @After
    fun tearDown() {
        controllers.tracks.leave()
        settle()
        sessions.forEach { it.close() }
        tuner.close()
    }

    @Test
    fun wavMp3AndFlacArriveInTheWindowAsAMono24BitCopy() {
        // 1 s of 440 Hz, as the two other files: 0.5 on the left, 0.25 on the right.
        val tone = IntArray(88_200) {
            val amplitude = if (it % 2 == 0) 16_384 else 8_192
            (amplitude * sin(2 * PI * 440 * (it / 2) / 44_100)).roundToInt()
        }
        val stereo = wav("tone wav.wav", 44_100, 2, 16, tone)
        val files = listOf(stereo, sound("tone.mp3", "tone mp3"), sound("tone.flac", "tone flac"))
        for (source in files) {
            for (local in listOf(true, false)) {
                lines.clear()
                val before = source.readBytes()
                val known = files()

                val state = import(Chosen(source, local))

                assertEquals(ImportState(), state)
                val copy = added(known)
                assertTrue(copy.name, copy.name.startsWith(source.nameWithoutExtension))
                val result = read(copy.file)
                assertEquals(listOf(44_100, 1, 24), listOf(result.sampleRate, result.channels, result.bits))
                // 1 s; an MP3 may keep a part of its encoder's padding.
                assertTrue("${result.samples.size}", result.samples.size in 44_100..47_000)
                // The mean of 0.5 and 0.25, or of 0.5 and 0.25 of a full scale.
                val peak = result.samples.maxOf { abs(it) } / 8_388_608.0
                assertEquals(source.name, 0.375, peak, 0.02)
                val cents = 1200 * log2(frequency(result.samples, result.sampleRate) / 440)
                assertTrue("${source.name}: $cents cents from 440 Hz", abs(cents) <= 1)
                val track = controllers.tracks.state.value.current
                assertEquals(copy.file, track?.recording?.file)
                assertEquals(44_100, track?.sampleRate)
                assertEquals(result.samples.size.toLong(), track?.numFrames)
                assertArrayEquals(before, source.readBytes())
                assertTrue(copies.list().orEmpty().isEmpty())
                val native = nativeLines()
                assertEquals(listOf("info: import: decoded, 44100 Hz, 2 channel(s)"), native)
                controllers.tracks.leave()
                settle()
            }
        }
        assertEquals(6, record.recordings.value!!.size)
        assertTrue(folder.list()!!.all { it.endsWith(".wav") })
    }

    @Test
    fun aMonoWavKeepsItsSamplesAndAStereoOneGivesTheAverage() {
        val mono16 = IntArray(10_000) { (it * 7919 % 65_536) - 32_768 }
        val mono24 = IntArray(10_000) { (it * 7919 % 16_777_216) - 8_388_608 }
        val stereo24 = IntArray(20_000) { (it * 104_729 % 16_777_216) - 8_388_608 }

        assertArrayEquals(IntArray(mono16.size) { mono16[it] * 256 }, imported("mono16.wav", 1, 16, mono16))
        assertArrayEquals(mono24, imported("mono24.wav", 1, 24, mono24))
        val average = imported("stereo24.wav", 2, 24, stereo24)
        assertEquals(10_000, average.size)
        for (i in average.indices) {
            val exact = (stereo24[2 * i] + stereo24[2 * i + 1]) / 2.0
            assertTrue("frame $i: ${average[i]} for $exact", abs(average[i] - exact) <= 1.0)
        }
    }

    @Test
    fun aCutSoundIsPartlyReadAbove90PercentAndRefusedBelow() {
        val whole = wav("long wav.wav", 8_000, 1, 16, IntArray(64_000) { (it % 100) * 100 })
        for (source in listOf(whole, sound("long.mp3", "long mp3"), sound("long.flac", "long flac"))) {
            val bytes = source.readBytes()
            val most = temporary.newFile("93 ${source.name}").apply { writeBytes(bytes.copyOf(bytes.size * 93 / 100)) }
            val less = temporary.newFile("70 ${source.name}").apply { writeBytes(bytes.copyOf(bytes.size * 70 / 100)) }
            val known = files()

            val kept = import(Chosen(most, local = true))

            val partly = kept.partlyRead
            assertNotNull(source.name, partly)
            assertNull(source.name, kept.problem)
            assertEquals(8_000, partly!!.sampleRate)
            assertTrue("$partly", partly.framesStated in 64_000L..67_000L)
            assertTrue("$partly", partly.framesStated - partly.framesRead > 4_000)
            assertTrue("$partly", partly.framesRead * 10 >= partly.framesStated * 9)
            val copy = added(known)
            assertTrue(copy.name, copy.name.startsWith("93 "))
            assertEquals(partly.framesRead, read(copy.file).samples.size.toLong())
            assertNull(controllers.tracks.state.value.current)

            val refused = import(Chosen(less, local = true))

            assertEquals(source.name, ImportState(problem = ImportProblem.NotASound), refused)
            assertEquals(known.size + 1, record.recordings.value!!.size)
            assertNoPartialFile()
        }
    }

    @Test
    fun whatIsNotASoundOrTooLongAddsNothingAndTheLogNamesNoFile() {
        val text = temporary.newFile("$ODD_NAME text.wav").apply { writeText("not a sound") }
        val missing = File(temporary.root, "$ODD_NAME missing.mp3")
        // Its header states 1861 s; refused before the sound is read.
        val long = wav("$ODD_NAME long.wav", 8_000, 1, 16, IntArray(10), statedBytes = 1861 * 16_000)
        val cases = listOf(
            text to ImportProblem.NotASound,
            missing to ImportProblem.NotASound,
            long to ImportProblem.TooLong,
        )
        for ((source, problem) in cases) {
            assertEquals(source.name, ImportState(problem = problem), import(Chosen(source, local = true)))
            assertTrue(record.recordings.value!!.isEmpty())
            assertNoPartialFile()
        }

        // A file that is not a sound creates no target.
        val target = File(folder, "target")
        assertNull(NativeImportEngine().open(text, target))
        assertTrue(!target.exists())

        val native = nativeLines()
        assertEquals(native.toString(), 3, native.size)
        assertTrue(native.toString(), native.all { it.startsWith("error: import refused: ") })
        assertTrue((lines + native).none { "Répétition" in it || temporary.root.path in it })
    }

    @Test
    fun aTargetThatCannotBeWrittenIsNotSaved() {
        val source = sound("tone.flac", ODD_NAME)
        val session = open(source, File(temporary.root, "$ODD_NAME gone/$ODD_NAME.wav.saving"))

        assertEquals(ImportStep.NotSaved, session.step())

        val native = nativeLines()
        // On Windows the message of the error cannot hold such a path, and another class is thrown.
        assertTrue(
            native.toString(),
            native == listOf("error: import failed: WavError") ||
                native == listOf("error: import failed: std::system_error"),
        )
    }

    @Test
    fun aFullDiskIsNotSavedAndLeavesNoFile() {
        val full = File("/dev/full")
        assumeTrue(full.exists()) // Linux only.
        // The partial file of the first import leads to the full device.
        Files.createSymbolicLink(File(folder, "import-1.wav.saving").toPath(), full.toPath())

        val state = import(Chosen(sound("tone.mp3", "tone"), local = true))

        assertEquals(ImportState(problem = ImportProblem.NotSaved), state)
        assertTrue(record.recordings.value!!.isEmpty())
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        assertEquals(listOf("error: import failed: WavError"), nativeLines())
    }

    @Test
    fun aSessionReportsItsProgressAndDoesNothingOnceClosed() {
        val session = open(sound("long.flac", "long"), File(folder, "out"))
        assertEquals(0f, session.progress)
        assertEquals(ImportStep.More, session.step())
        assertEquals(1f / 8, session.progress!!, 0.001f)
        var steps = 1
        while (session.step() == ImportStep.More) {
            steps++
        }
        assertEquals(8, steps)
        assertEquals(1f, session.progress)
        assertNull(session.partlyRead)

        session.close()
        session.close()

        assertNull(session.progress)
        assertNull(session.partlyRead)
        assertEquals(ImportStep.NotSaved, session.step())
    }

    @Test
    fun afterAProcessKilledDuringAnImportTheNextStartShowsNothing() {
        val source = temporary.newFile("long source")
        File(sounds, "long.flac").copyTo(source, overwrite = true)
        // Plain names: the Windows launcher reads the command line in the ANSI code page.
        val recordings = temporary.newFolder("killed")
        val child = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
            "-cp",
            System.getProperty("java.class.path"),
            KilledImport::class.java.name,
            recordings.path,
            source.path,
        ).redirectErrorStream(true).start()
        try {
            val output = child.inputStream.bufferedReader()
            val said = mutableListOf<String>()
            while (said.lastOrNull() != "importing") {
                said.add(output.readLine() ?: throw AssertionError("the import ended: $said"))
            }
        } finally {
            child.destroyForcibly()
            assertTrue(child.waitFor(10, TimeUnit.SECONDS))
        }
        assertEquals(listOf("import-1.wav.saving"), recordings.list()!!.toList())

        val store = RecordingStore(recordings, tuner::wavDurationMs)

        // Windows may free the files of a killed process a moment after it has ended: the next start is later still.
        // Elsewhere, the first start has to do it.
        val waitSeconds = if (System.getProperty("os.name").startsWith("Windows")) 10L else 0L
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds)
        assertEquals(emptyList<Recording>(), store.recover())
        while (recordings.list()!!.isNotEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(50)
            assertEquals(emptyList<Recording>(), store.recover())
        }
        assertEquals(emptyList<Recording>(), store.list())
        assertEquals(emptyList<String>(), recordings.list()!!.toList())
    }

    /** Of a tone: from its rising zero crossings, away from the ends, where an MP3 pads. */
    private fun frequency(samples: IntArray, sampleRate: Int): Double {
        val crossings = (samples.size / 5 until samples.size * 4 / 5).mapNotNull {
            if (samples[it - 1] < 0 && samples[it] >= 0) {
                it - 1 + samples[it - 1].toDouble() / (samples[it - 1] - samples[it])
            } else {
                null
            }
        }
        return (crossings.size - 1) * sampleRate / (crossings.last() - crossings.first())
    }

    private fun settle() {
        scope.runCurrent()
    }

    private fun import(sound: PickedSound): ImportState {
        controllers.importer.start(sound)
        settle()
        return controllers.importer.state.value
    }

    private fun files(): Set<File> = record.recordings.value!!.map { it.file }.toSet()

    /** The only recording that is not in [known]. Not the first of the list: two quick imports can have the same date. */
    private fun added(known: Set<File>): Recording = record.recordings.value!!.single { it.file !in known }

    private fun open(source: File, target: File): ImportSession =
        NativeImportEngine().open(source, target)!!.also { sessions.add(it) }

    private fun assertNoPartialFile() {
        assertTrue(folder.list()!!.all { it.endsWith(".wav") })
    }

    private fun nativeLines(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    /** A copy of a test sound under [name] and an odd folder. */
    private fun sound(file: String, name: String): File =
        File(temporary.root, "$name.${file.substringAfter('.')}").also {
            File(sounds, file).copyTo(it, overwrite = true)
        }

    /** The samples of the import of a WAV file with [samples]. */
    private fun imported(name: String, channels: Int, bits: Int, samples: IntArray): IntArray {
        assertEquals(ImportState(), import(Chosen(wav(name, 48_000, channels, bits, samples), local = true)))
        val result = read(controllers.tracks.state.value.current!!.recording.file)
        controllers.tracks.leave()
        settle()
        assertEquals(listOf(48_000, 1, 24), listOf(result.sampleRate, result.channels, result.bits))
        return result.samples
    }

    /** A 16 or 24-bit file. [statedBytes]: what its header states for the sound. */
    private fun wav(
        name: String,
        sampleRate: Int,
        channels: Int,
        bits: Int,
        samples: IntArray,
        statedBytes: Int = samples.size * (bits / 8),
    ): File {
        val width = bits / 8
        val bytes = ByteBuffer.allocate(44 + samples.size * width).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + statedBytes).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(sampleRate)
        bytes.putInt(sampleRate * channels * width).putShort((channels * width).toShort()).putShort(bits.toShort())
        bytes.put("data".toByteArray()).putInt(statedBytes)
        for (sample in samples) {
            for (byte in 0 until width) {
                bytes.put((sample shr (8 * byte)).toByte())
            }
        }
        return temporary.newFile(name).apply { writeBytes(bytes.array()) }
    }

    /** A WAV file as the library writes it, with its 44 bytes of header. */
    private fun read(file: File): Wav {
        val bytes = file.readBytes()
        val header = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        val bits = header.getShort(34).toInt()
        val samples = IntArray(header.getInt(40) / 3) { i ->
            val at = 44 + 3 * i
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
        }
        return Wav(header.getInt(24), header.getShort(22).toInt(), bits, samples)
    }
}

package com.muffledduck.app.mix

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.NativeEditEngine
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.pc.PcNative
import com.muffledduck.app.record.RecordController
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

private const val FULL_SCALE = 8_388_607

/** The mix with the real library, built beforehand (ADR 0007, "Tests"), from the recordings to the saved file. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeMixTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val tuner = NativeTunerEngine()
    private val player = FakeFilePlayer()
    private val lines = mutableListOf<String>()
    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var mixer: MixController

    private val state: MixState get() = mixer.state.value
    private val mixFile: File get() = preview.resolveSibling("mix.wav")

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        preview = File(temporary.newFolder("$ODD_NAME cache"), "preview.wav")
        val audio =
            AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)
        record = createRecordController(
            audio, tuner, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher, { it() },
            log = lines::add, editEngine = NativeEditEngine(), previewFile = preview, mixEngine = NativeMixEngine(),
        )
        mixer = record.mixer
        player.durationMs = 10_000_000
        audio.setForeground(true)
        record.start()
        settle()
        PcNative.drainLog()
    }

    @After
    fun tearDown() {
        tuner.close()
    }

    @Test
    fun whatIsPlayedIsWhatSaveWritesAndTheSoundsStayUnchanged() {
        val low = recording("$ODD_NAME low", 44_100, tone(44_100 * 2, 5_000.0, 0.5, 44_100))
        val high = recording("$ODD_NAME high", 48_000, tone(48_000, 440.0, 0.5, 48_000))
        val before = listOf(low.readBytes(), high.readBytes())
        add(low, high)
        mixer.moveTo(state.sounds[1].id, 150)
        mixer.setLevel(state.sounds[1].id, -6)
        settle()

        mixer.play()
        settle()

        assertNull(state.problem)
        assertEquals(mixFile, player.file)
        val played = mixFile.readBytes()
        mixer.save()
        settle()
        assertEquals("Mix", state.savedAs)
        assertEquals(0, state.turnedDownDb)
        val saved = File(folder, "Mix.wav")
        assertArrayEquals(played, saved.readBytes())
        assertArrayEquals(before[0], low.readBytes())
        assertArrayEquals(before[1], high.readBytes())
        // The 48 kHz sound starts at 1.5 s and lasts 1 s; the other one ends before it.
        assertEquals(48_000, rateOf(saved))
        assertEquals(120_000, samplesOf(saved).size)
        assertEquals("Mix", record.recordings.value!!.first().name)
        val editor = NativeEditEngine().open(saved)!!
        assertEquals(120_000L, editor.numFrames)
        editor.close()

        mixer.setMuted(state.sounds[0].id, true)
        mixer.save()
        settle()
        assertEquals("Mix (2)", state.savedAs)
        assertTrue(folder.list()!!.all { it.endsWith(".wav") })
        assertTrue(lines.none { "Répétition" in it || temporary.root.path in it })
    }

    @Test
    fun oneSoundAtZeroDbIsSavedSampleForSample() {
        val noise = IntArray(100_000) { (it * 7919 % 16_777_216) - 8_388_608 }
        noise[1] = -8_388_608
        noise[2] = FULL_SCALE
        val only = recording(ODD_NAME, 44_100, noise)
        add(only)

        mixer.save()
        settle()

        assertEquals(0, state.turnedDownDb)
        assertArrayEquals(only.readBytes(), File(folder, "Mix.wav").readBytes())
    }

    @Test
    fun twoFullScaleTonesAreTurnedDownAsAWhole() {
        val full = tone(48_000, 440.0, 1.0, 48_000)
        add(recording("one", 48_000, full), recording("two", 48_000, full))

        mixer.play()
        settle()

        assertEquals(7, state.turnedDownDb)
        val played = mixFile.readBytes()
        mixer.save()
        settle()
        assertEquals(7, state.turnedDownDb)
        assertArrayEquals(played, File(folder, "Mix.wav").readBytes())
        val loudest = samplesOf(File(folder, "Mix.wav")).maxOf { abs(it) } / 8_388_608.0
        assertTrue("$loudest", loudest > 0.98 && loudest < 1.0)
    }

    @Test
    fun theLevelReachesTheNativeSide() {
        val sound = recording("level", 8_000, IntArray(100) { 1_000_000 })
        val target = File(folder, "out")
        val writing = NativeMixEngine().open(listOf(MixPart(sound, 8_000, 100, 0, -6)), 8_000, target, false)!!

        assertEquals(MixStep.Done, writing.step())
        writing.close()

        // 1 000 000 at -6 dB.
        assertTrue(samplesOf(target).all { abs(it - 501_187) <= 1 })
    }

    /** /dev/null takes the writes and refuses the sync: it shows that "durable" reaches the native side. */
    @Test
    fun onlyADurableMixIsSynced() {
        val target = File("/dev/null")
        assumeTrue(System.getProperty("os.name") == "Linux")
        val sound = recording("durable", 8_000, IntArray(100) { 1 })
        val parts = listOf(MixPart(sound, 8_000, 100, 0, 0))

        for ((durable, expected) in listOf(false to MixStep.Done, true to MixStep.NotWritten)) {
            val writing = NativeMixEngine().open(parts, 8_000, target, durable)!!
            assertEquals(expected, writing.step())
            writing.close()
        }
    }

    @Test
    fun aFileThatIsGoneIsNamedOnPlayAndSaveAndTheMixWorksWithoutIt() {
        val kept = recording("kept", 48_000, IntArray(48_000) { 100 })
        val gone = recording("$ODD_NAME gone", 48_000, IntArray(48_000) { 100 })
        add(kept, gone)
        assertTrue(gone.delete())

        mixer.play()
        settle()

        assertEquals(MixProblem.SoundGone(gone.nameWithoutExtension), state.problem)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        mixer.save()
        settle()
        assertEquals(MixProblem.SoundGone(gone.nameWithoutExtension), state.problem)
        assertNull(state.savedAs)
        assertTrue(folder.list()!!.all { it == "kept.wav" })
        assertEquals(List(2) { "error: mix failed: SoundReadError" }, nativeLines())
        assertTrue(lines.none { "Répétition" in it || temporary.root.path in it })

        mixer.remove(state.sounds[1].id)
        mixer.save()
        settle()
        assertEquals("Mix", state.savedAs)
    }

    @Test
    fun fourSoundsOfTwoMinutesArePlayedAndSavedInUnderTwoSecondsEach() {
        val values = tone(48_000 * 120, 440.0, 0.2, 48_000)
        add(*Array(4) { recording("sound $it", 48_000, values) })

        var start = System.nanoTime()
        mixer.play()
        settle()
        val playMs = (System.nanoTime() - start) / 1_000_000
        start = System.nanoTime()
        mixer.save()
        settle()
        val saveMs = (System.nanoTime() - start) / 1_000_000

        assertEquals("Mix", state.savedAs)
        assertEquals(44L + 3 * values.size, File(folder, "Mix.wav").length())
        assertTrue("play: $playMs ms, save: $saveMs ms", playMs < 2_000 && saveMs < 2_000)
    }

    @Test
    fun whatCannotBeOpenedOrWrittenIsSaidAndTheLogNamesNoFile() {
        val sound = recording(ODD_NAME, 48_000, IntArray(48_000) { 100 })
        val part = MixPart(sound, 48_000, 48_000, 0, 0)
        val engine = NativeMixEngine()

        assertNull(engine.open(emptyList(), 48_000, mixFile, durable = false))
        assertNull(engine.open(listOf(part), 44_100, mixFile, durable = false))
        val unwritable = engine.open(listOf(part), 48_000, File(temporary.root, "$ODD_NAME none/x.wav"), true)!!
        assertEquals(MixStep.NotWritten, unwritable.step())
        unwritable.close()
        val changed = engine.open(listOf(part, MixPart(sound, 48_000, 47_999, 0, 0)), 48_000, mixFile, false)!!
        assertEquals(MixStep.SoundGone, changed.step())
        assertEquals(1, changed.goneIndex)
        changed.close()
        assertFalse(mixFile.exists())

        val native = nativeLines()
        assertEquals(native.toString(), 4, native.size)
        assertEquals(List(2) { "error: mix refused: std::invalid_argument" }, native.take(2))
        // On Windows the message of the error cannot hold such a path, and another class is thrown.
        assertTrue(native[2], native[2] in setOf("error: mix failed: WavError", "error: mix failed: std::system_error"))
        assertEquals("error: mix failed: SoundReadError", native[3])
    }

    @Test
    fun aMixWrittenByStepsIsDoneAfterItsLastSecondAndDoesNothingOnceClosed() {
        val sound = recording("steps", 8_000, IntArray(20_000) { 1 })
        val target = File(folder, "out")
        val writing = NativeMixEngine().open(listOf(MixPart(sound, 8_000, 20_000, 0, 0)), 8_000, target, true)!!

        assertEquals(MixStep.More, writing.step())
        assertEquals(MixStep.More, writing.step())
        assertEquals(MixStep.Done, writing.step())
        assertEquals(0f, writing.turnedDownDb)
        writing.close()
        writing.close()

        assertEquals(MixStep.NotWritten, writing.step())
        assertArrayEquals(sound.readBytes(), target.readBytes())
        assertNotNull(target.takeIf { it.delete() })
    }

    private fun settle() {
        scope.runCurrent()
    }

    private fun add(vararg files: File) {
        record.start()
        settle()
        for (file in files) {
            val recording = record.recordings.value!!.single { it.file.name == file.name }
            mixer.add(recording)
            settle()
        }
        assertEquals(files.size, state.sounds.size)
        PcNative.drainLog()
    }

    private fun nativeLines(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    private fun tone(frames: Int, hz: Double, amplitude: Double, sampleRate: Int) =
        IntArray(frames) { (amplitude * FULL_SCALE * sin(2 * PI * hz * it / sampleRate)).roundToInt() }

    /** A mono 24-bit WAV in the folder of the recordings, as the app writes them. */
    private fun recording(name: String, sampleRate: Int, samples: IntArray): File {
        val data = samples.size * 3
        val bytes = ByteBuffer.allocate(44 + data + data % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data + data % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(data)
        for (sample in samples) {
            bytes.put(sample.toByte()).put((sample shr 8).toByte()).put((sample shr 16).toByte())
        }
        val file = File(folder, "$name.wav").apply { writeBytes(bytes.array()) }
        // Older than what is saved: the list shows the newest first.
        assertTrue(file.setLastModified(1_700_000_000_000L))
        return file
    }

    private fun rateOf(file: File): Int =
        ByteBuffer.wrap(file.readBytes(), 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt()

    private fun samplesOf(file: File): IntArray {
        val bytes = file.readBytes()
        val size = ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() / 3
        return IntArray(size) {
            val at = 44 + 3 * it
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
        }
    }
}

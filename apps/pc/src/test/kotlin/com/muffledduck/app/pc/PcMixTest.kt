package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.edit.NativeEditEngine
import com.muffledduck.app.edit.NativeImportEngine
import com.muffledduck.app.mix.MixController
import com.muffledduck.app.mix.MixProblem
import com.muffledduck.app.mix.MixState
import com.muffledduck.app.mix.NativeMixEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48_000

/** The clip state "at the end" of [Clips.state]. */
private const val AT_THE_END = 2

/** 20 minutes: its save takes long enough to be interrupted. */
private const val LONG_FRAMES = 20L * 60 * RATE

private const val TWO_MINUTES = 2L * 60 * RATE

/** The status of a child that ends itself in the middle of a save, as a killed process would. */
private const val KILLED = 3

/**
 * The child of the tests of a save cut short: the app as PcApp wires it, its mix of the one recording saved, then
 * either closed at once ("close", which ends as the app does, with Closing) or killed with the file half written
 * ("kill"). Its arguments are that word, the data folder and the folder of recordings.
 */
internal object EndedDuringSave {
    @JvmStatic
    fun main(args: Array<String>) {
        val data = File(args[1])
        val recordings = File(args[2])
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val record = app.context.record
        fun waitFor(condition: () -> Boolean) {
            var met = false
            while (!met) {
                SwingUtilities.invokeAndWait { met = condition() }
                Thread.sleep(5)
            }
        }
        SwingUtilities.invokeAndWait { record.start() }
        waitFor { record.recordings.value != null }
        SwingUtilities.invokeAndWait { record.mixer.add(record.recordings.value!!.single()) }
        waitFor { record.mixer.state.value.sounds.size == 1 }
        println("saving")
        System.out.flush()
        if (args[0] == "close") {
            // In one turn of the main thread: the save is queued before what the closing waits for.
            SwingUtilities.invokeLater {
                record.mixer.save()
                app.close()
            }
        } else {
            SwingUtilities.invokeLater { record.mixer.save() }
            while (recordings.listFiles().orEmpty().none { it.name.endsWith(".saving") && it.length() > 100_000 }) {
                Thread.sleep(2)
            }
            Runtime.getRuntime().halt(KILLED)
        }
        Thread.sleep(60_000)
        exitProcess(1)
    }
}

/** The mix through the controllers, the store, the player and the real library, as the PC app wires them. */
class PcMixTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val lines = mutableListOf<String>()

    private fun log(line: String) {
        synchronized(lines) { lines.add(line) }
    }

    /**
     * The native clips, which load the file, without their output: playing changes only what [state] says, and the test
     * moves the position. Used by the player, under its lock, and by the test on the main thread.
     */
    private class SilentClips : Clips by NativeClips {
        /** A clip is an address, which a later one can get again: the plays are counted, not the clips compared. */
        var plays = 0
            private set

        /** The clip that was played last. */
        var played = 0L
            private set
        private val playing = mutableSetOf<Long>()

        override fun play(clip: Long): Boolean {
            played = clip
            plays++
            playing.add(clip)
            return true
        }

        override fun pause(clip: Long) {
            playing.remove(clip)
            NativeClips.pause(clip)
        }

        override fun state(clip: Long): Int {
            val native = NativeClips.state(clip)
            return if (native == AT_THE_END) native else if (clip in playing) 1 else 0
        }

        override fun close(clip: Long) {
            playing.remove(clip)
            NativeClips.close(clip)
        }
    }

    /** One run of the app. Its main thread is a thread of its own, as Swing's is. */
    private inner class Run(val folder: File) : AutoCloseable {
        private val main = Executors.newSingleThreadExecutor()
        private val engineThread = Executors.newSingleThreadExecutor()
        private val scope = CoroutineScope(main.asCoroutineDispatcher())
        private val engine = NativeTunerEngine()
        private val tone = NativeAudioEngine()
        private val postToMain: (() -> Unit) -> Unit = { main.execute(it) }
        val clips = SilentClips()
        val preview = File(temporary.root, "mix.wav")
        private val audio = AudioController(
            engine, tone, scope, log = ::log, engineDispatcher = engineThread.asCoroutineDispatcher(),
            postToMain = postToMain,
        )
        val record: RecordController = createRecordController(
            audio, engine, folder, CallMonitor { false }, PcFilePlayer(scope, ::log, clips), RecordingSharer {}, scope,
            engineThread.asCoroutineDispatcher(), postToMain, ::log,
            editEngine = NativeEditEngine(), previewFile = File(temporary.root, "preview.wav"),
            importEngine = NativeImportEngine(), mixEngine = NativeMixEngine(),
        )
        val editor = record.editor
        val mixer: MixController = record.mixer

        fun <T> onMain(work: () -> T): T = main.submit(work).get(10, TimeUnit.SECONDS)

        fun start() {
            onMain {
                audio.setInput(InputSource.TestTone(440f))
                audio.setForeground(true)
                record.start()
            }
            waitFor("the list") { record.recordings.value != null }
        }

        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 30_000_000_000
            while (!onMain(condition)) {
                assertTrue(
                    "not within 30 s: $what (${mixer.state.value}, ${record.state.value}, ${editor.state.value})",
                    System.nanoTime() < end,
                )
                Thread.sleep(5)
            }
        }

        fun state(): MixState = onMain { mixer.state.value }

        /** A flow can be read from any thread, the main one included. */
        fun list(): List<Recording> = record.recordings.value!!

        fun files(): List<String> = folder.list().orEmpty().sorted()

        fun recording(name: String): Recording = list().single { it.name == name }

        fun add(vararg names: String) {
            for (name in names) {
                val sounds = state().sounds.size
                onMain { mixer.add(recording(name)) }
                waitFor("$name added") { mixer.state.value.sounds.size == sounds + 1 }
            }
        }

        /** Waits until the mix is in the player, which plays it. */
        fun play() {
            val before = clips.plays
            onMain { mixer.play() }
            waitFor("playback") { clips.plays != before && record.playback.state.value.playing }
        }

        /** The name of the new recording. */
        fun save(): String {
            onMain { mixer.save() }
            waitFor("the save") { !mixer.state.value.saving }
            assertNull(state().problem)
            return state().savedAs!!
        }

        fun takeStarted() {
            val end = System.nanoTime() + 20_000_000_000
            while (onMain { record.state.value.elapsedSeconds } < 1) {
                assertTrue("no sound in the take", System.nanoTime() < end)
                record.pollOnce(System.nanoTime())
                Thread.sleep(8)
            }
        }

        fun stopTake() {
            onMain { record.stop() }
            waitFor("the take saved") { record.state.value.phase == TakePhase.Idle }
        }

        override fun close() {
            onMain {
                record.importer.cancel()
                editor.discard()
                mixer.pause()
            }
            scope.cancel()
            engineThread.shutdown()
            engineThread.awaitTermination(30, TimeUnit.SECONDS)
            main.shutdown()
            engine.close()
            tone.close()
        }
    }

    private fun folder(): File = File(temporary.newFolder("Musique été 🎷"), "MuffledDuck").apply { mkdirs() }

    /** Two recordings of a tone, 2 s at 44.1 kHz and 1 s at 48 kHz. */
    private fun twoRecordings(): File {
        val folder = folder()
        tone(File(folder, "guitare été.wav"), 44_100, 2 * 44_100, 440.0)
        tone(File(folder, "sax.wav"), RATE, RATE, 660.0)
        return folder
    }

    // AC13, AC17

    @Test
    fun soundsAreAddedMovedHeardAndSavedAsNewRecordings() {
        val folder = twoRecordings()
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        Run(folder).use { app ->
            app.start()
            app.onMain { app.mixer.show() }
            app.add("guitare été", "sax")
            val sax = app.state().sounds[1].id
            app.onMain {
                app.mixer.moveTo(sax, 150)
                app.mixer.nudge(sax, 1)
                app.mixer.setLevel(sax, -6)
            }
            assertEquals(2_510L, app.state().lengthMs)

            app.play()
            assertEquals(2_510L, app.onMain { app.clips.durationMs(app.clips.played) })
            app.onMain { app.clips.seekMs(app.clips.played, 1_000) }
            app.waitFor("the line with the sound") { app.mixer.positionMs.value == 1_000L }

            // Moved while playing: worked out again, and heard from the same position.
            val plays = app.clips.plays
            val before = app.preview.readBytes()
            app.onMain { app.mixer.nudge(sax, 100) }
            app.waitFor("the mix again") { app.clips.plays == plays + 1 && app.record.playback.state.value.playing }
            assertTrue(app.state().playing)
            assertEquals(1_000L, app.onMain { app.mixer.positionMs.value })
            assertEquals(3_510L, app.onMain { app.clips.durationMs(app.clips.played) })
            assertFalse("the same sound", before.contentEquals(app.preview.readBytes()))
            val heard = app.preview.readBytes()

            app.onMain { app.mixer.pause() }
            assertEquals("Mix", app.save())

            val saved = File(folder, "Mix.wav")
            assertArrayEquals(heard, saved.readBytes())
            assertEquals("Mix", app.list().first().name)
            assertEquals(2, app.state().sounds.size)
            app.onMain { app.editor.open(app.recording("Mix")) }
            app.waitFor("the mix in the editor") { app.editor.state.value?.phase == EditPhase.Ready }
            app.onMain {
                assertEquals(RATE, app.editor.state.value!!.sampleRate)
                assertEquals(3_510L * RATE / 1000, app.editor.state.value!!.numFrames)
                app.editor.discard()
            }

            app.onMain {
                app.mixer.show()
                app.mixer.setMuted(sax, true)
            }
            assertEquals("Mix (2)", app.save())
            assertEquals("Mix (2)", app.list().first().name)
            assertTrue(app.files().toString(), app.files().all { it.endsWith(".wav") })
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertEquals(2, lines.count { it.startsWith("mix: saved") })
        assertTrue(lines.toString(), lines.none { "été" in it || "sax" in it || temporary.root.path in it })
    }

    // AC5, AC21

    @Test
    fun aTakeAnEditAndAnImportLeaveTheMixAsItWas() {
        val chosen = temporary.newFile("imported.wav")
        tone(chosen, RATE, RATE / 2, 220.0)
        Run(twoRecordings()).use { app ->
            app.start()
            app.onMain { app.mixer.show() }
            app.add("guitare été", "sax")
            val (guitar, sax) = app.state().sounds.map { it.id }
            app.onMain {
                app.mixer.moveTo(sax, 75)
                app.mixer.setLevel(guitar, -3)
                app.mixer.setMuted(sax, true)
                app.mixer.seekTo(500)
            }
            val before = app.state()
            fun assertUnchanged() {
                assertEquals(before, app.state())
                assertEquals(500L, app.onMain { app.mixer.positionMs.value })
            }

            app.onMain {
                app.record.record()
                // From the tap on, nothing works in the mix.
                app.mixer.nudge(sax, 1)
                app.mixer.setLevel(guitar, 6)
                app.mixer.setMuted(sax, false)
                app.mixer.remove(guitar)
                app.mixer.select(guitar)
                app.mixer.choose()
                app.mixer.add(app.recording("sax"))
                app.mixer.seekTo(0)
                app.mixer.play()
                app.mixer.save()
                app.mixer.back()
                assertEquals(before.copy(blocked = true), app.mixer.state.value)
                assertTrue(app.mixer.shown.value)
            }
            app.takeStarted()
            assertEquals(before.copy(blocked = true), app.state())
            app.stopTake()
            assertUnchanged()
            val take = app.list().first().name
            assertEquals(3, app.list().size)

            app.onMain { app.record.edit(app.recording("sax")) }
            app.waitFor("the editor") { app.editor.state.value?.phase == EditPhase.Ready }
            app.onMain {
                assertFalse(app.mixer.shown.value)
                app.editor.select(FrameRange(0, RATE / 4L))
                app.editor.apply(EditKind.Cut)
            }
            app.waitFor("the cut") { app.editor.state.value?.edits == 1 }
            app.onMain {
                app.editor.discard()
                app.mixer.show()
            }
            assertUnchanged()

            app.onMain { app.record.importer.start(FileSound(chosen)) }
            app.waitFor("the import") {
                app.record.importer.state.value == ImportState() && app.editor.state.value?.phase == EditPhase.Ready
            }
            assertEquals(ImportPhase.Idle, app.onMain { app.record.importer.state.value.phase })
            app.onMain {
                app.editor.discard()
                app.mixer.show()
            }
            assertUnchanged()

            app.add(take, "imported")
            app.play()
            assertNull(app.state().problem)
            assertEquals(4, app.state().sounds.size)
        }
    }

    // AC21

    @Test
    fun recordDuringASaveGivesBothTheMixAndTheTake() {
        val folder = folder()
        silence(File(folder, "old.wav"), TWO_MINUTES)
        Run(folder).use { app ->
            app.start()
            app.add("old")
            app.onMain {
                app.mixer.save()
                app.record.record()
                assertTrue(app.mixer.state.value.saving)
                assertEquals(TakePhase.Starting, app.record.state.value.phase)
            }
            app.takeStarted()
            app.waitFor("the mix saved") { !app.mixer.state.value.saving }
            assertEquals("Mix", app.state().savedAs)
            app.stopTake()

            assertEquals(3, app.list().size)
            assertEquals(44 + TWO_MINUTES * 3, File(folder, "Mix.wav").length())
            assertTrue(app.files().toString(), app.files().all { it.endsWith(".wav") })
        }
    }

    // AC19

    @Test
    fun aSaveThatFailsKeepsTheMixAndSaveWorksAfter() {
        val folder = twoRecordings()
        Run(folder).use { app ->
            app.start()
            app.add("guitare été", "sax")
            val files = app.files()
            // Windows and root write all the same.
            val refused = folder.setWritable(false) && !canWriteIn(folder)
            try {
                assumeTrue("the folder cannot be made read-only", refused)
                val sounds = app.state().sounds

                app.onMain { app.mixer.save() }
                app.waitFor("the failure") { app.mixer.state.value.problem == MixProblem.NotSaved }

                assertEquals(sounds, app.state().sounds)
                assertNull(app.state().savedAs)
                assertTrue(app.onMain { app.mixer.state.value.canSave })
                assertEquals(files, app.files())
                assertEquals(2, app.list().size)
            } finally {
                folder.setWritable(true)
            }
            assertEquals("Mix", app.save())
        }
        assertTrue(lines.toString(), lines.none { "été" in it || temporary.root.path in it })
    }

    private fun canWriteIn(folder: File): Boolean {
        val probe = File(folder, "probe")
        val written = runCatching { probe.createNewFile() }.getOrDefault(false)
        probe.delete()
        return written
    }

    @Test
    fun closedDuringASaveTheMixIsComplete() {
        // Plain names: the Windows launcher reads the command line in the ANSI code page.
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        silence(File(recordings, "private.wav"), TWO_MINUTES)

        endDuringSave("close", data, recordings, expectedStatus = 0)

        assertEquals(listOf("Mix.wav", "private.wav"), recordings.list()!!.sorted())
        assertEquals(44 + TWO_MINUTES * 3, File(recordings, "Mix.wav").length())
        val logged = logged(data)
        assertTrue(logged, "closed" in logged && "mix: saved" in logged)
        assertTrue(logged, "gave up" !in logged && "private" !in logged && recordings.path !in logged)
    }

    // AC20

    @Test
    fun killedDuringASaveTheNextStartShowsNothingOfIt() {
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        silence(File(recordings, "private.wav"), LONG_FRAMES)

        endDuringSave("kill", data, recordings, expectedStatus = KILLED)

        assertEquals(listOf("Mix.wav.saving", "private.wav"), recordings.list()!!.sorted())
        Run(recordings).use { app ->
            app.start()
            // Windows may free the files of an ended process a moment late: a later start is later still.
            val waitSeconds = if (System.getProperty("os.name").startsWith("Windows")) 10L else 0L
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds)
            while (app.files() != listOf("private.wav") && System.nanoTime() < deadline) {
                Thread.sleep(50)
                app.onMain { app.record.start() }
            }

            assertEquals(listOf("private.wav"), app.files())
            assertEquals(listOf("private"), app.list().map { it.name })
            assertNull(app.onMain { app.record.state.value.notice })
        }
    }

    /** Runs [EndedDuringSave] to its end. */
    private fun endDuringSave(how: String, data: File, recordings: File, expectedStatus: Int) {
        val output = File(temporary.root, "child.txt")
        val child = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
            "-cp",
            System.getProperty("java.class.path"),
            EndedDuringSave::class.java.name,
            how,
            data.path,
            recordings.path,
        ).redirectErrorStream(true).redirectOutput(output).start()
        try {
            assertTrue("the app did not end: ${output.readText()}", child.waitFor(60, TimeUnit.SECONDS))
        } finally {
            child.destroyForcibly()
        }
        val said = output.readText()
        assertEquals(said, expectedStatus, child.exitValue())
        assertTrue(said, "saving" in said)
    }

    private fun logged(data: File): String =
        data.walk().filter { it.isFile && it.name.endsWith(".log") }.joinToString { it.readText() }

    /** The header that the library writes, for a mono 24-bit file of [frames]. */
    private fun header(sampleRate: Int, frames: Long): ByteArray {
        val dataSize = (frames * 3).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize + dataSize % 2).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        header.putInt(sampleRate * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        return header.array()
    }

    /** A recording of silence, written without its samples: the file is extended to its length. */
    private fun silence(file: File, frames: Long) {
        RandomAccessFile(file, "rw").use {
            it.write(header(RATE, frames))
            it.setLength(44 + frames * 3 + frames * 3 % 2)
        }
        older(file)
    }

    /** A recording of a tone at a quarter of the maximum, with an even number of [frames]. */
    private fun tone(file: File, sampleRate: Int, frames: Int, hz: Double) {
        val samples = ByteArray(frames * 3)
        for (i in 0 until frames) {
            val value = (2_000_000 * sin(2 * PI * hz * i / sampleRate)).roundToInt()
            samples[3 * i] = value.toByte()
            samples[3 * i + 1] = (value shr 8).toByte()
            samples[3 * i + 2] = (value shr 16).toByte()
        }
        file.writeBytes(header(sampleRate, frames.toLong()) + samples)
        older(file)
    }

    /** Older than what is saved during the test: the list shows the newest first. */
    private fun older(file: File) {
        assertTrue(file.setLastModified(1_700_000_000_000L))
    }
}

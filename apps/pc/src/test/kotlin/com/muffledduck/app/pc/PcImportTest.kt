package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.edit.NativeImportEngine
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val SOURCE_RATE = 48_000

/** 20 minutes: its import takes long enough to be interrupted. */
private const val LONG_FRAMES = 20L * 60 * SOURCE_RATE

/** The shared test sounds (tests/sounds/README.md), from the folder of the PC's Gradle build. */
private val sounds = File("../../tests/sounds")

/**
 * The child of the closed-window test: the app as PcApp wires it, closed in the middle of an import. Its arguments are
 * the data folder, the folder of recordings and the sound. It ends as the app does, with Closing.
 */
internal object ClosedDuringImport {
    @JvmStatic
    fun main(args: Array<String>) {
        val data = File(args[0])
        val recordings = File(args[1])
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val controllers = app.context.controllers
        val record = controllers.record
        SwingUtilities.invokeAndWait {
            controllers.start()
            controllers.importer.start(FileSound(File(args[2])))
        }
        while (recordings.listFiles().orEmpty().none { it.name.endsWith(".saving") && it.length() > 100_000 }) {
            Thread.sleep(2)
        }
        println("closing")
        System.out.flush()
        SwingUtilities.invokeLater { app.close() }
        Thread.sleep(30_000)
        exitProcess(1)
    }
}

/** The import with the real library, as the PC app wires it: files of the PC, read in place. */
class PcImportTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val lines = mutableListOf<String>()

    private fun log(line: String) {
        synchronized(lines) { lines.add(line) }
    }

    /** One run of the app. Its main thread is a thread of its own, as Swing's is. */
    private inner class Run(val folder: File) : AutoCloseable {
        private val main = Executors.newSingleThreadExecutor()
        private val engineThread = Executors.newSingleThreadExecutor()
        private val scope = CoroutineScope(main.asCoroutineDispatcher())
        private val engine = NativeTunerEngine()
        private val tone = NativeAudioEngine()
        private val postToMain: (() -> Unit) -> Unit = { main.execute(it) }
        private val audio = AudioController(
            engine, tone, scope, log = ::log, engineDispatcher = engineThread.asCoroutineDispatcher(),
            postToMain = postToMain,
        )
        val controllers = AppControllers(
            audio, engine, folder, CallMonitor { false }, FakeFilePlayer(), RecordingSharer {}, scope,
            engineThread.asCoroutineDispatcher(), postToMain, ::log,
            previewFile = File(temporary.root, "preview.wav"), trackEngine = NativeTrackEngine(),
            importEngine = NativeImportEngine(),
        )
        val record = controllers.record
        val tracks: TracksController = controllers.tracks

        fun <T> onMain(work: () -> T): T = main.submit(work).get(10, TimeUnit.SECONDS)

        fun start() {
            onMain {
                audio.setInput(InputSource.TestTone(440f))
                audio.setForeground(true)
                controllers.start()
            }
            waitFor("the list") { record.recordings.value != null }
        }

        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 20_000_000_000
            while (!onMain(condition)) {
                assertTrue(
                    "not within 20 s: $what (${controllers.importer.state.value}, ${tracks.state.value})",
                    System.nanoTime() < end,
                )
                Thread.sleep(5)
            }
        }

        /** Until the window has opened the copy. */
        fun import(source: File) {
            onMain { controllers.importer.start(FileSound(source)) }
            waitFor("the import of ${source.extension}") {
                controllers.importer.state.value == ImportState() && tracks.state.value.current != null
            }
        }

        fun track(): Track = onMain { tracks.state.value.current!! }

        fun edit(kind: EditKind, range: FrameRange) {
            val edits = track().edits.size
            onMain {
                tracks.select(range)
                tracks.apply(kind)
            }
            waitFor("the edit") { tracks.state.value.current?.edits?.size == edits + 1 }
        }

        fun take() {
            onMain { record.record() }
            val end = System.nanoTime() + 20_000_000_000
            while (onMain { record.state.value.elapsedSeconds } < 1) {
                assertTrue("no sound in the take", System.nanoTime() < end)
                record.pollOnce(System.nanoTime())
                Thread.sleep(8)
            }
            onMain { record.stop() }
            waitFor("the take saved") { record.state.value.phase == TakePhase.Idle }
        }

        /** Exports the track, then closes the window, which has nothing left to lose. */
        fun exportAndClose() {
            val name = onMain { tracks.proposedName(only = false) }
            onMain { tracks.export(name, only = false) }
            waitFor("the export") { tracks.state.value.exportedAs == name }
            onMain { tracks.leave() }
            assertTrue(onMain { tracks.state.value.tracks.isEmpty() })
        }

        fun names(): List<String> = onMain { record.recordings.value!!.map { it.name } }

        fun files(): List<String> = folder.list().orEmpty().sorted()

        override fun close() {
            onMain {
                controllers.importer.cancel()
                tracks.pause()
            }
            // Nothing may still be reading an engine when it is destroyed: the poll loop and the work of the
            // controllers, then the audio-control thread, then the main thread, which the others post to.
            val work = scope.coroutineContext[Job]!!
            work.cancel()
            runBlocking { withTimeout(20_000) { work.join() } }
            engineThread.shutdown()
            assertTrue("the audio thread goes on", engineThread.awaitTermination(20, TimeUnit.SECONDS))
            main.shutdown()
            assertTrue("the main thread goes on", main.awaitTermination(20, TimeUnit.SECONDS))
            engine.close()
            tone.close()
        }
    }

    private fun folder(): File = File(temporary.newFolder("Musique été 🎷"), "MuffledDuck")

    // AC10, AC14, AC25

    @Test
    fun eachFormatIsImportedEditedAndExportedAndATakeInBetweenKeepsTheEdits() {
        val chosen = temporary.newFolder("Téléchargements 🎷")
        val wav = File(chosen, "été.wav").apply { silentStereo(this, SOURCE_RATE.toLong()) }
        val mp3 = File(sounds, "tone.mp3").copyTo(File(chosen, "été mp3.mp3"))
        val flac = File(sounds, "tone.flac").copyTo(File(chosen, "été flac.flac"))
        val originals = listOf(wav, mp3, flac).map { it.readBytes() }

        Run(folder()).use { app ->
            app.start()
            app.import(mp3)
            val length = app.track().numFrames
            app.edit(EditKind.Cut, FrameRange(0, length / 4))
            app.onMain { app.tracks.select(FrameRange(0, length / 4)) }
            val before = app.onMain { app.tracks.state.value }

            app.take()

            assertEquals(before, app.onMain { app.tracks.state.value })
            assertEquals(2, app.names().size)
            app.onMain { app.tracks.undo() }
            app.waitFor("the undo") { app.tracks.state.value.current?.edits?.isEmpty() == true }
            assertEquals(length, app.track().numFrames)
            app.edit(EditKind.Trim, FrameRange(length / 4, length / 2))
            app.exportAndClose()
            assertEquals("été mp3 edited", app.names().first())

            for (source in listOf(flac, wav)) {
                app.import(source)
                val frames = app.track().numFrames
                app.edit(EditKind.FadeIn, FrameRange(0, frames / 2))
                app.exportAndClose()
                assertEquals("${source.nameWithoutExtension} edited", app.names().first())
            }

            assertEquals(7, app.names().size)
            assertTrue(app.files().toString(), app.files().all { it.endsWith(".wav") })
        }
        listOf(wav, mp3, flac).zip(originals).forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertEquals(3, lines.count { it.startsWith("import: done") })
        assertTrue(lines.toString(), lines.none { "été" in it || temporary.root.path in it })
    }

    // AC19

    @Test
    fun cancelledNothingIsAddedAndAnotherImportWorksAtOnce() {
        val long = temporary.newFile("long.wav").apply { silentStereo(this, LONG_FRAMES) }
        Run(folder()).use { app ->
            app.start()
            app.onMain { app.controllers.importer.start(FileSound(long)) }
            val end = System.nanoTime() + 20_000_000_000
            while (app.files().none { it.endsWith(".saving") }) {
                assertTrue("no partial file", System.nanoTime() < end)
                Thread.sleep(2)
            }

            app.onMain {
                assertEquals(ImportPhase.Importing, app.controllers.importer.state.value.phase)
                app.controllers.importer.cancel()
                assertEquals(ImportState(), app.controllers.importer.state.value)
            }
            app.import(File(sounds, "tone.flac"))

            app.waitFor("the partial file removed") { app.files() == listOf("tone.wav") }
            assertEquals(listOf("tone"), app.names())
            assertNull(app.onMain { app.record.state.value.notice })
        }
    }

    // AC21

    @Test
    fun closedDuringAnImportTheNextStartShowsNothingOfIt() {
        // Plain names: the Windows launcher reads the command line in the ANSI code page.
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        val long = temporary.newFile("private.wav").apply { silentStereo(this, LONG_FRAMES) }
        val child = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
            "-cp",
            System.getProperty("java.class.path"),
            ClosedDuringImport::class.java.name,
            data.path,
            recordings.path,
            long.path,
        ).redirectErrorStream(true).redirectOutput(File(temporary.root, "child.txt")).start()
        try {
            assertTrue("the app did not end", child.waitFor(60, TimeUnit.SECONDS))
        } finally {
            child.destroyForcibly()
        }
        val said = File(temporary.root, "child.txt").readText()
        assertEquals(said, 0, child.exitValue())
        assertTrue(said, "closing" in said)
        assertEquals(listOf("import-1.wav.saving"), recordings.list()!!.toList())

        Run(recordings).use { app ->
            app.start()
            // Windows may free the files of an ended process a moment late: a later start is later still.
            val waitSeconds = if (System.getProperty("os.name").startsWith("Windows")) 10L else 0L
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds)
            while (app.files().isNotEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(50)
                app.onMain { app.controllers.start() }
            }

            assertEquals(emptyList<String>(), app.files())
            assertEquals(emptyList<String>(), app.names())
            assertNull(app.onMain { app.record.state.value.notice })
        }
        val logged = data.walk().filter { it.isFile && it.name.endsWith(".log") }.joinToString { it.readText() }
        assertTrue(logged, "closed" in logged)
        assertTrue(logged, "private" !in logged && recordings.path !in logged)
    }

    /** A 16-bit stereo WAV of [frames] of silence, written without its samples: the file is extended to its length. */
    private fun silentStereo(file: File, frames: Long) {
        val dataSize = (frames * 4).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(SOURCE_RATE)
        header.putInt(SOURCE_RATE * 4).putShort(4).putShort(16)
        header.put("data".toByteArray()).putInt(dataSize)
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataSize)
        }
    }
}

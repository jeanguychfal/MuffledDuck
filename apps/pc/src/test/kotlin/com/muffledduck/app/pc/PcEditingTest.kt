package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditProblem
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.NativeEditEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48_000

/** The clip state "at the end" of [Clips.state]. */
private const val AT_THE_END = 2

/** The blend that an edit makes at a new start or end: 5 ms. */
private const val BLEND = RATE / 200

/** Editing through the controllers, the store, the player and the real library, as the PC app wires them. */
class PcEditingTest {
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
        var canPlay = true

        var plays = 0
            private set

        /** The clip that was played last. */
        var played = 0L
            private set
        private val playing = mutableSetOf<Long>()

        override fun play(clip: Long): Boolean {
            if (canPlay) {
                played = clip
                plays++
                playing.add(clip)
            }
            return canPlay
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
    private inner class Run(folder: File) : AutoCloseable {
        private val main = Executors.newSingleThreadExecutor()
        val engineThread = Executors.newSingleThreadExecutor()
        private val scope = CoroutineScope(main.asCoroutineDispatcher())
        private val engine = NativeTunerEngine()
        private val tone = NativeAudioEngine()
        private val postToMain: (() -> Unit) -> Unit = { main.execute(it) }
        val clips = SilentClips()
        val preview = File(temporary.root, "preview.wav")
        val audio = AudioController(
            engine, tone, scope, log = ::log, engineDispatcher = engineThread.asCoroutineDispatcher(),
            postToMain = postToMain,
        )
        val record: RecordController = createRecordController(
            audio, engine, folder, CallMonitor { false }, PcFilePlayer(scope, ::log, clips), RecordingSharer {}, scope,
            engineThread.asCoroutineDispatcher(), postToMain, ::log,
            editEngine = NativeEditEngine(), previewFile = preview,
        )
        val editor = record.editor

        fun <T> onMain(work: () -> T): T = main.submit(work).get(10, TimeUnit.SECONDS)

        fun start() = onMain {
            audio.setInput(InputSource.TestTone(440f))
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
                assertTrue("not within $limitMs ms: $what (${editor.state.value})", System.nanoTime() < end)
                Thread.sleep(10)
            }
        }

        fun list(): List<Recording> {
            waitFor("the list") { record.recordings.value != null }
            return record.recordings.value!!
        }

        fun state(): EditState = onMain { editor.state.value!! }

        fun open(recording: Recording, limitMs: Long = 5000): EditState {
            onMain { editor.open(recording) }
            waitFor("the editor", limitMs) { editor.state.value?.phase == EditPhase.Ready }
            return state()
        }

        fun edit(kind: EditKind, range: FrameRange, limitMs: Long = 5000) {
            val edits = state().edits
            onMain {
                editor.select(range)
                editor.apply(kind)
            }
            waitFor("the edit", limitMs) { editor.state.value?.edits == edits + 1 }
        }

        fun save(limitMs: Long = 5000) {
            onMain { editor.save() }
            waitFor("the save", limitMs) { editor.state.value == null }
        }

        /** Waits until the sound is in the player, which plays it. */
        fun play() {
            val before = clips.played
            val plays = clips.plays
            onMain { editor.play() }
            waitFor("playback") { clips.plays != plays && record.playback.state.value.playing }
            println("PROBE before=$before played=${clips.played} sameAddress=${before == clips.played}")
        }

        override fun close() {
            onMain { editor.discard() }
            scope.cancel()
            engineThread.shutdown()
            engineThread.awaitTermination(10, TimeUnit.SECONDS)
            main.shutdown()
            engine.close()
            tone.close()
        }
    }

    private var folders = 0

    private fun folder(): File = File(temporary.newFolder("Musique été 🎷 ${folders++}"), "MuffledDuck")

    // AC23, AC24, AC29

    @Test
    fun aTakeOfTheTestToneIsEditedHeardAndSaved() {
        Run(folder()).use { app ->
            app.start()
            app.list()
            app.recordFor(2500)
            app.onMain { app.record.stop() }
            app.waitFor("the take in the list") { app.record.recordings.value?.size == 1 }
            val take = app.list().single()
            val originalBytes = take.file.readBytes()
            val original = samplesOf(take.file)

            val opened = app.open(take)
            assertEquals(RATE, opened.sampleRate)
            assertEquals(original.size.toLong(), opened.numFrames)
            val second = RATE.toLong()
            app.edit(EditKind.Trim, FrameRange(second / 2, second * 3 / 2))
            app.edit(EditKind.FadeIn, FrameRange(0, second / 4))
            app.edit(EditKind.Cut, FrameRange(second / 2, second * 3 / 4))
            app.onMain { app.editor.undo() }
            app.waitFor("the undo") { app.editor.state.value?.edits == 2 }
            assertEquals(second, app.state().numFrames)

            // A selection: only its sound is given to the player, and it ends where it started.
            val part = FrameRange(second / 4, second / 2)
            app.onMain { app.editor.select(part) }
            app.play()
            assertEquals(part.end - part.first, samplesOf(app.preview).size.toLong())
            assertEquals(250L, app.onMain { app.clips.durationMs(app.clips.played) })
            app.onMain { app.clips.seekMs(app.clips.played, 100) }
            app.waitFor("the cursor with the sound") { app.editor.state.value?.cursor == part.first + RATE / 10 }
            app.onMain { app.clips.seekMs(app.clips.played, 250) }
            app.waitFor("the end of the selection") { app.editor.state.value?.playing == false }
            assertEquals(part.first, app.state().cursor)
            assertNull(app.state().problem)

            // Without a selection: the whole edited sound, which is what is saved.
            app.onMain { app.editor.removeSelection() }
            app.play()
            val heard = app.preview.readBytes()
            app.onMain { app.editor.pause() }
            app.save()

            val saved = app.list().first()
            assertEquals("${take.name} edited", saved.name)
            assertArrayEquals(heard, saved.file.readBytes())
            assertArrayEquals(originalBytes, take.file.readBytes())
            val edited = samplesOf(saved.file)
            assertEquals(RATE, edited.size)
            // Between the fade and the new end, the samples of the take, half a second on.
            val untouched = RATE / 4 + BLEND until RATE - BLEND
            assertArrayEquals(
                original.copyOfRange(untouched.first + RATE / 2, untouched.last + 1 + RATE / 2),
                edited.copyOfRange(untouched.first, untouched.last + 1),
            )
            assertTrue("the tone", untouched.any { edited[it] != 0 })
            app.waitFor("the preview deleted") { !app.preview.exists() }
        }
        assertTrue(lines.toString(), lines.none { "été" in it || temporary.root.path in it })
    }

    @Test
    fun probe() {
        repeat(30) {
            try {
                aTakeOfTheTestToneIsEditedHeardAndSaved()
            } catch (e: Throwable) {
                println("PROBE run $it failed: ${e.message}")
            }
        }
    }

    // AC26

    @Test
    fun withoutSpeakersItSaysSoAndStillEditsAndSaves() {
        val folder = folder().apply { mkdirs() }
        silence(File(folder, "old.wav"), 2L * RATE)
        Run(folder).use { app ->
            app.clips.canPlay = false
            app.start()
            app.open(app.list().single())
            app.onMain {
                app.editor.select(FrameRange(0, RATE.toLong()))
                app.editor.play()
            }
            app.waitFor("the refusal") { app.editor.state.value?.problem == EditProblem.CannotPlay }
            assertFalse(app.state().playing)

            app.edit(EditKind.Cut, FrameRange(0, RATE.toLong()))
            app.save()

            assertEquals(listOf("old edited", "old"), app.list().map { it.name })
        }
    }

    // AC3

    @Test
    fun aTakeOf30MinutesIsOpenedEditedAndSaved() {
        val folder = folder().apply { mkdirs() }
        val frames = 30L * 60 * RATE
        silence(File(folder, "long.wav"), frames)
        Run(folder).use { app ->
            app.start()
            assertEquals(frames, app.open(app.list().single(), limitMs = 60_000).numFrames)
            app.edit(EditKind.Cut, FrameRange(0, RATE.toLong()), limitMs = 60_000)
            app.save(limitMs = 60_000)

            assertEquals(44 + (frames - RATE) * 3, app.list().first().file.length())
        }
    }

    // AC32

    @Test
    fun closedDuringTheSaveOfTwoMinutesTheRecordingIsComplete() {
        val folder = folder().apply { mkdirs() }
        val frames = 120L * RATE
        silence(File(folder, "old.wav"), frames)
        val ended = CountDownLatch(1)
        Run(folder).use { app ->
            app.start()
            app.open(app.list().single())
            app.edit(EditKind.FadeOut, FrameRange(0, frames))
            app.onMain {
                app.editor.save()
                Closing(app.audio, app.record, app.engineThread, finish = {}, log = ::log) { ended.countDown() }.close()
            }
            assertTrue("the app did not end", ended.await(8, TimeUnit.SECONDS))
            assertEquals(listOf("old edited.wav", "old.wav"), folder.list()!!.sorted())
            assertEquals(44 + frames * 3, File(folder, "old edited.wav").length())
        }
        assertTrue(lines.toString(), lines.none { "gave up" in it || "old" in it })
    }

    /** The app's own wiring, not started: no window, no microphone and no sound. */
    @Test
    fun thePcAppEditsWithTheRealLibrary() {
        val data = temporary.newFolder("data")
        val recordings = File(data, "recordings").apply { mkdirs() }
        silence(File(recordings, "old.wav"), 2L * RATE)
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val record = app.context.record
        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 5_000_000_000
            var met = false
            while (!met) {
                assertTrue("not within 5 s: $what (${record.editor.state.value})", System.nanoTime() < end)
                Thread.sleep(10)
                SwingUtilities.invokeAndWait { met = condition() }
            }
        }

        SwingUtilities.invokeAndWait { record.start() }
        waitFor("the list") { record.recordings.value != null }
        SwingUtilities.invokeAndWait { record.editor.open(record.recordings.value!!.single()) }
        waitFor("the editor") { record.editor.state.value?.phase == EditPhase.Ready }
        SwingUtilities.invokeAndWait {
            record.editor.select(FrameRange(0, RATE.toLong()))
            record.editor.apply(EditKind.Cut)
        }
        waitFor("the cut") { record.editor.state.value?.edits == 1 }
        SwingUtilities.invokeAndWait { record.editor.save() }
        waitFor("the save") { record.editor.state.value == null }

        assertEquals(44 + RATE * 3L, File(recordings, "old edited.wav").length())
    }

    /** A mono 24-bit file of [frames] of silence, with the header that the library writes. */
    private fun silence(file: File, frames: Long) {
        val dataSize = (frames * 3).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize + dataSize % 2).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataSize + dataSize % 2)
        }
    }

    /** The samples of a mono 24-bit file. */
    private fun samplesOf(file: File): IntArray {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var chunk = 12
        while (String(bytes, chunk, 4, Charsets.US_ASCII) != "data") {
            val size = buffer.getInt(chunk + 4)
            chunk += 8 + size + size % 2
        }
        val start = chunk + 8
        return IntArray(buffer.getInt(chunk + 4) / 3) { i ->
            val at = start + 3 * i
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
        }
    }
}

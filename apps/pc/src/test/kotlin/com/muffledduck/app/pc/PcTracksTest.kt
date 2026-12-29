package com.muffledduck.app.pc

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.edit.NativeImportEngine
import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.heardMarks
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.NativeBeatEngine
import com.muffledduck.app.tracks.NativePitchEngine
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.VolumeState
import com.muffledduck.app.tracks.beatsPerMinute
import com.muffledduck.app.tracks.changeTempo
import com.muffledduck.app.tracks.tempoAt
import com.muffledduck.app.tracks.tempoBpm
import com.muffledduck.app.ui.waitFor
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48_000

/** The length of the blend of a cut's joint, in frames: 5 ms. */
private const val BLEND = RATE / 200

/** The clip state "at the end" of [Clips.state]. */
private const val AT_THE_END = 2

/** 20 minutes: its export takes long enough to be interrupted. */
private const val LONG_FRAMES = 20L * 60 * RATE

private const val TWO_MINUTES = 2L * 60 * RATE

/** What is played by [melody], as MIDI numbers: each 30 to 40 cents off the note it goes to. */
private val PLAYED = listOf(57.35, 59.70, 62.30, 63.70)

/** The frames from one note of [melody] to the next, of which the last tenth of a second is silent. */
private const val NOTE_FRAMES = RATE * 6 / 10

/** 4 minutes of [melody]: its search is still running long after it has started. */
private const val LONG_MELODIES = 100

private fun hertz(midi: Double): Double = 440.0 * 2.0.pow((midi - 69) / 12)

/** A time of the line, in ticks. */
private fun ms(ms: Long): Long = ms * TICKS_PER_SECOND / 1000

/** The part of the sound that the tests of Repeat take: a quarter of a second, from a quarter of a second in. */
private val REPEATED = FrameRange(RATE / 4L, RATE / 2L)

/**
 * The sounds of the tests of Volume: where each begins, in ms, and its highest sample, in dB under the maximum. Each
 * lasts [SOUND_MS] and has a pitch of its own, that of [PLAYED]: a change made on another one than asked for is seen.
 */
private val SOUNDS = listOf(300L to -8.5, 1_200L to -20.0, 2_100L to -14.0, 3_000L to -11.0)

private const val SOUND_MS = 500L

private const val PHRASES_FRAMES = RATE * 38 / 10

private fun frames(ms: Long): Int = (ms * RATE / 1000).toInt()

/** Where the marks of the sound "beats" of the tests of Tempo are, in ms: unevenly, so that none is another. */
private val MARKS = listOf(400L, 1_100L, 2_000L, 3_300L)

private const val BEATS_FRAMES = 4 * RATE

private const val BEATS_HERTZ = 440.0

private const val OTHER_FRAMES = 3 * RATE

/** A beat of the reference and of the other track of the tests of Match: 100 and 107 a minute. */
private const val BEAT = 0.6
private const val FASTER_BEAT = 60.0 / 107
private const val FIRST_BEAT = 0.5
private const val OTHER_FIRST_BEAT = 0.3

/** Where the first beat of the reference is heard, and the other track's before it is matched: 80 ms beside it. */
private const val REFERENCE_AT_MS = 2_000L
private const val OTHER_AT_MS = 2_280L

/** The status of a child that ends itself in the middle of an export, as a killed process would. */
private const val KILLED = 3

/**
 * The child of the tests of an app that ends: the app as PcApp wires it and the one recording opened. It is then
 * exported, and the app closed at once ("close", which ends as the app does, with Closing) or killed with the file half
 * written ("kill"); or its notes are searched, and the app closed during the search ("search"); or a part of it is
 * repeated and exported, and the app killed with that work unsaved ("repeat, kill"); or one of its sounds is made
 * louder, the same way ("volume, kill"). Its arguments are that word, the data folder and the folder of recordings.
 */
internal object EndedDuringExport {
    @JvmStatic
    fun main(args: Array<String>) {
        val data = File(args[1])
        val recordings = File(args[2])
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val controllers = app.context.controllers
        val record = controllers.record
        fun waitFor(condition: () -> Boolean) {
            var met = false
            while (!met) {
                SwingUtilities.invokeAndWait { met = condition() }
                Thread.sleep(5)
            }
        }
        SwingUtilities.invokeAndWait { controllers.start() }
        waitFor { record.recordings.value != null }
        SwingUtilities.invokeAndWait { controllers.edit(record.recordings.value!!.single()) }
        waitFor { controllers.tracks.state.value.tracks.size == 1 }
        println(if (args[0] == "search") "searching" else "exporting")
        System.out.flush()
        if (args[0] == "repeat, kill") {
            // A part repeated and exported, then the app killed once the safety copy is on the disk.
            SwingUtilities.invokeAndWait {
                controllers.tracks.select(REPEATED)
                controllers.tracks.openRepeat()
                controllers.tracks.setCopies(3)
                controllers.tracks.closeTool()
                controllers.tracks.export("Mix", only = false)
            }
            waitFor { controllers.tracks.state.value.exportedAs == "Mix" }
            // Once exported, nothing would be lost: a change after it is work that only the safety copy has.
            SwingUtilities.invokeAndWait { controllers.tracks.setLevel(controllers.tracks.state.value.currentId!!, -3) }
            check(controllers.awaitSafetyCopy(5_000))
            Runtime.getRuntime().halt(KILLED)
        } else if (args[0] == "volume, kill") {
            // The second sound made 9 dB louder and exported, then the app killed as above.
            SwingUtilities.invokeAndWait { controllers.tracks.openVolume() }
            waitFor { controllers.tracks.state.value.volume?.finding == false }
            SwingUtilities.invokeAndWait {
                controllers.tracks.tap(ms(SOUNDS[1].first + SOUND_MS / 2))
                controllers.tracks.changeVolume(9)
                controllers.tracks.closeTool()
                controllers.tracks.export("Mix", only = false)
            }
            waitFor { controllers.tracks.state.value.exportedAs == "Mix" }
            SwingUtilities.invokeAndWait { controllers.tracks.setLevel(controllers.tracks.state.value.currentId!!, -3) }
            check(controllers.awaitSafetyCopy(5_000))
            Runtime.getRuntime().halt(KILLED)
        } else if (args[0] == "tempo, kill") {
            // At 80 % and exported, then the app killed as above.
            SwingUtilities.invokeAndWait {
                controllers.tracks.openTempo()
                controllers.tracks.setTempo(8_000)
                controllers.tracks.closeTool()
                controllers.tracks.export("Mix", only = false)
            }
            waitFor { controllers.tracks.state.value.exportedAs == "Mix" }
            SwingUtilities.invokeAndWait { controllers.tracks.setLevel(controllers.tracks.state.value.currentId!!, -3) }
            check(controllers.awaitSafetyCopy(5_000))
            Runtime.getRuntime().halt(KILLED)
        } else if (args[0] == "search") {
            SwingUtilities.invokeLater { controllers.tracks.openAutotune(440f) }
            waitFor {
                val tracks = controllers.tracks.state.value
                if (tracks.problem != null) {
                    exitProcess(2)
                }
                // In the same turn of the main thread as the progress that was seen.
                val running = (tracks.finding ?: 0) > 0
                if (running) {
                    app.close()
                }
                running
            }
        } else if (args[0] == "close") {
            // In one turn of the main thread: the export is queued before what the closing waits for.
            SwingUtilities.invokeLater {
                controllers.tracks.export("Mix", only = false)
                app.close()
            }
        } else {
            SwingUtilities.invokeLater { controllers.tracks.export("Mix", only = false) }
            while (recordings.listFiles().orEmpty().none { it.name.endsWith(".saving") && it.length() > 100_000 }) {
                Thread.sleep(2)
            }
            Runtime.getRuntime().halt(KILLED)
        }
        Thread.sleep(60_000)
        exitProcess(1)
    }
}

/**
 * The window of the tracks through the controllers, the store, the player and the real library, as the PC app wires
 * them: what a user edits, mixes, hears and exports.
 */
@OptIn(ExperimentalTestApi::class)
class PcTracksTest {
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

        /** A clip is an address, which a later one can get again: the plays are counted, not the clips compared. */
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

    /**
     * One run of the app. Its main thread is a thread of its own, as Swing's is. With [data], it has projects, in the
     * folder of the recordings, and the safety copy, in [data], where the PC app has them.
     */
    private inner class Run(val folder: File, data: File? = null) : AutoCloseable {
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
        val controllers = AppControllers(
            audio, engine, folder, CallMonitor { false }, PcFilePlayer(scope, ::log, clips), RecordingSharer {}, scope,
            engineThread.asCoroutineDispatcher(), postToMain, ::log,
            previewFile = preview, importEngine = NativeImportEngine(), trackEngine = NativeTrackEngine(),
            pitchEngine = NativePitchEngine(), beatEngine = NativeBeatEngine(),
            projectsFolder = data?.let { File(folder, "Projects") },
            safetyFile = data?.let { File(it, "unsaved.muffledduck") },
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

        fun waitFor(what: String, limitMs: Long = 20_000, condition: () -> Boolean) {
            val end = System.nanoTime() + limitMs * 1_000_000
            while (!onMain(condition)) {
                assertTrue(
                    "not within $limitMs ms: $what (${tracks.state.value}, ${record.state.value})",
                    System.nanoTime() < end,
                )
                Thread.sleep(5)
            }
        }

        fun state(): TracksState = onMain { tracks.state.value }

        fun cursor(): Long = onMain { tracks.cursor.value }

        /** A flow can be read from any thread, the main one included. */
        fun list(): List<Recording> = record.recordings.value!!

        fun files(): List<String> = folder.list().orEmpty().sorted()

        fun recording(name: String): Recording = list().single { it.name == name }

        /** As a tap on its row: the window opens on it. */
        fun open(name: String, limitMs: Long = 20_000): TracksState {
            onMain { controllers.edit(recording(name)) }
            waitFor("$name opened", limitMs) { tracks.state.value.current?.recording?.name == name }
            return state()
        }

        /** As Add track, a tick on each and Add. */
        fun add(vararg names: String) {
            val before = state().tracks.size
            onMain {
                tracks.openPicker()
                names.forEach { tracks.toggle(recording(it)) }
                tracks.addPicked()
            }
            waitFor("$names added") { tracks.state.value.tracks.size == before + names.size }
        }

        fun edit(kind: EditKind, range: FrameRange, limitMs: Long = 20_000) {
            val edits = state().current!!.edits.size
            onMain {
                tracks.select(range)
                tracks.apply(kind)
            }
            waitFor("the edit", limitMs) { tracks.state.value.current?.edits?.size == edits + 1 }
        }

        /** Waits until the sound is in the player, which plays it. */
        fun play() {
            val before = clips.plays
            onMain { tracks.play() }
            waitFor("playback") { clips.plays != before && record.playback.state.value.playing }
        }

        /** Repeats [part] of the current track, or with null its whole sound, [copies] times, and taps Done. */
        fun repeat(part: FrameRange?, copies: Int) {
            onMain {
                part?.let(tracks::select)
                tracks.openRepeat()
                tracks.setCopies(copies)
                tracks.closeTool()
            }
            assertEquals(copies, state().current!!.edits.last().copies)
        }

        /** Save, the name [name] and Save. */
        fun saveAsProject(name: String) {
            onMain { tracks.save() }
            waitFor("the dialog of the name") { tracks.state.value.naming != null }
            onMain { tracks.saveNamed(name) }
            waitFor("saved") { !tracks.state.value.saving && tracks.state.value.savedAs == name }
        }

        /** Tools, then Volume: the tool once it has found the sounds. */
        fun openVolume(): VolumeState {
            onMain { tracks.openVolume() }
            waitFor("the sounds found") { tracks.state.value.volume?.finding == false }
            return volume()
        }

        fun volume(): VolumeState = state().volume!!

        /** A tap in the middle of the sound [index] of [SOUNDS], which selects it. */
        fun chooseSound(index: Int) {
            onMain { tracks.tap(ms(SOUNDS[index].first + SOUND_MS / 2)) }
            assertEquals(volume().sounds[index], state().selection)
        }

        /** Undo, and waits for it. */
        fun undo(what: String, done: (Track) -> Boolean) {
            onMain { tracks.undo() }
            waitFor("the undo of $what") {
                !tracks.state.value.busy && tracks.state.value.current?.let(done) == true
            }
        }

        /** Exports under the proposed name, which it gives back. */
        fun export(limitMs: Long = 20_000, only: Boolean = false): String {
            val name = onMain { tracks.proposedName(only) }
            onMain { tracks.export(name, only) }
            waitFor("the export", limitMs) { !tracks.state.value.exporting }
            assertNull(state().problem)
            assertEquals(name, state().exportedAs)
            return name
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
                controllers.importer.cancel()
                tracks.pause()
            }
            // Nothing may still be reading an engine when it is destroyed: the poll loop and the work of the
            // controllers, then the audio-control thread, then the main thread, which the others post to.
            val work = scope.coroutineContext[Job]!!
            work.cancel()
            runBlocking { withTimeout(30_000) { work.join() } }
            engineThread.shutdown()
            assertTrue("the audio thread goes on", engineThread.awaitTermination(30, TimeUnit.SECONDS))
            main.shutdown()
            assertTrue("the main thread goes on", main.awaitTermination(30, TimeUnit.SECONDS))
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

    // One sound

    @Test
    fun aTakeOfTheTestToneIsEditedHeardAndExported() {
        Run(folder()).use { app ->
            app.start()
            app.onMain { app.record.record() }
            val end = System.nanoTime() + 2_500_000_000
            while (System.nanoTime() < end) {
                app.record.pollOnce(System.nanoTime())
                Thread.sleep(8)
            }
            app.stopTake()
            app.waitFor("the take in the list") { app.record.recordings.value?.size == 1 }
            val take = app.list().single()
            val originalBytes = take.file.readBytes()
            val original = samplesOf(take.file)

            val opened = app.open(take.name).current!!
            assertEquals(RATE, opened.sampleRate)
            assertEquals(original.size.toLong(), opened.numFrames)
            val second = RATE.toLong()
            app.edit(EditKind.Trim, FrameRange(second / 2, second * 3 / 2))
            app.edit(EditKind.FadeIn, FrameRange(0, second / 4))
            app.edit(EditKind.Cut, FrameRange(second / 2, second * 3 / 4))
            app.onMain { app.tracks.undo() }
            app.waitFor("the undo") { app.tracks.state.value.current?.edits?.size == 2 }
            assertEquals(second, app.state().current!!.numFrames)

            // A selection: only its sound is given to the player, and it ends where it started.
            val part = FrameRange(second / 4, second / 2)
            app.onMain { app.tracks.select(part) }
            // The trim left the kept part where it was on the time line.
            val start = app.state().current!!.start
            app.play()
            assertEquals(part.end - part.first, samplesOf(app.preview).size.toLong())
            assertEquals(250L, app.onMain { app.clips.durationMs(app.clips.played) })
            app.onMain { app.clips.seekMs(app.clips.played, 100) }
            app.waitFor("the cursor with the sound") { app.tracks.cursor.value == start + ms(350) }
            app.onMain { app.clips.seekMs(app.clips.played, 250) }
            app.waitFor("the end of the selection") { !app.tracks.state.value.playing }
            assertEquals(start + ms(250), app.cursor())
            assertNull(app.state().problem)

            // Without a selection: the whole edited sound, which is what is exported.
            app.onMain { app.tracks.removeSelection() }
            app.onMain { app.tracks.tap(0) }
            app.play()
            val heard = app.preview.readBytes()
            app.onMain { app.tracks.pause() }
            val name = app.export()

            val saved = app.recording(name)
            assertEquals(name, app.list().first().name)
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
        }
        assertTrue(lines.toString(), lines.none { "été" in it || temporary.root.path in it })
    }

    @Test
    fun withoutSpeakersItSaysSoAndStillEditsAndExports() {
        val folder = folder()
        silence(File(folder, "old.wav"), 2L * RATE)
        Run(folder).use { app ->
            app.clips.canPlay = false
            app.start()
            app.open("old")
            app.onMain {
                app.tracks.select(FrameRange(0, RATE.toLong()))
                app.tracks.play()
            }
            app.waitFor("the refusal") { app.tracks.state.value.problem == TracksProblem.CannotPlay }
            assertFalse(app.state().playing)

            app.edit(EditKind.Cut, FrameRange(0, RATE.toLong()))
            val name = app.export()

            assertEquals(listOf(name, "old"), app.list().map { it.name })
        }
    }

    @Test
    fun aTakeOf30MinutesIsOpenedEditedAndExported() {
        val folder = folder()
        val frames = 30L * 60 * RATE
        silence(File(folder, "long.wav"), frames)
        Run(folder).use { app ->
            app.start()
            assertEquals(frames, app.open("long", limitMs = 60_000).current!!.numFrames)
            app.edit(EditKind.Cut, FrameRange(0, RATE.toLong()), limitMs = 60_000)
            val name = app.export(limitMs = 60_000)

            assertEquals(44 + (frames - RATE) * 3, app.recording(name).file.length())
        }
    }

    // Several sounds

    @Test
    fun soundsAreAddedMovedHeardAndExportedAsNewRecordings() {
        val folder = twoRecordings()
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        Run(folder).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val sax = app.state().tracks[1].id
            app.onMain {
                app.tracks.moveTo(sax, ms(1_500))
                app.tracks.nudge(sax, ms(10), goesOn = false)
                app.tracks.setLevel(sax, -6)
                app.tracks.tap(0)
            }
            // With more than one track, the line has a quarter more than the sounds.
            assertEquals(ms(2_510) * 5 / 4, app.state().whole)

            app.play()
            assertEquals(2_510L, app.onMain { app.clips.durationMs(app.clips.played) })
            app.onMain { app.clips.seekMs(app.clips.played, 1_000) }
            app.waitFor("the cursor with the sound") { app.tracks.cursor.value == ms(1_000) }

            // Moved while playing: worked out again, and heard from the same position.
            val plays = app.clips.plays
            val before = app.preview.readBytes()
            app.onMain { app.tracks.nudge(sax, ms(1_000), goesOn = false) }
            app.waitFor("the sound again") { app.clips.plays == plays + 1 && app.record.playback.state.value.playing }
            assertTrue(app.state().playing)
            assertEquals(ms(1_000), app.cursor())
            assertEquals(3_510L, app.onMain { app.clips.durationMs(app.clips.played) })
            assertFalse("the same sound", before.contentEquals(app.preview.readBytes()))
            val heard = app.preview.readBytes()

            app.onMain { app.tracks.pause() }
            assertEquals("Mix", app.export())

            assertArrayEquals(heard, File(folder, "Mix.wav").readBytes())
            assertEquals("Mix", app.list().first().name)
            assertEquals(2, app.state().tracks.size)
            app.onMain { app.tracks.setMuted(sax, true) }
            assertEquals("Mix (2)", app.export())
            assertEquals("Mix (2)", app.list().first().name)

            // Nothing would be lost: the window closes at once, and the export opens as any recording.
            app.onMain { app.tracks.remove(sax) }
            app.onMain { app.tracks.leave() }
            app.onMain { app.tracks.answer(com.muffledduck.app.tracks.Answer.Close) }
            val mix = app.open("Mix").current!!
            assertEquals(RATE, mix.sampleRate)
            assertEquals(3_510L * RATE / 1000, mix.numFrames)
            assertTrue(app.files().toString(), app.files().all { it.endsWith(".wav") })
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertEquals(2, lines.count { it.startsWith("tracks: exported") })
        assertTrue(lines.toString(), lines.none { "été" in it || "sax" in it || temporary.root.path in it })
    }

    @Test
    fun threeTracksEditedMovedAndLeveledAreExportedAsHeardThenUndoneToTheFirstAsOpened() {
        val folder = twoRecordings()
        tone(File(folder, "drums.wav"), RATE, 3 * RATE / 2, 110.0)
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        Run(folder).use { app ->
            app.start()
            val opened = app.open("guitare été").tracks
            // The tracks before each step.
            val before = mutableListOf(opened)
            fun step(what: () -> Unit) {
                what()
                val tracks = app.state().tracks
                assertTrue("nothing changed", tracks != before.last())
                before.add(tracks)
            }
            step { app.add("sax", "drums") }
            val (guitar, sax, drums) = app.state().tracks.map { it.id }
            fun choose(id: Int) = app.onMain { app.tracks.choose(id) }
            step {
                choose(guitar)
                app.edit(EditKind.Trim, FrameRange(22_050, 66_150))
            }
            step { app.onMain { app.tracks.moveTo(sax, ms(1_250)) } }
            step { app.onMain { app.tracks.setLevel(drums, -9) } }
            step {
                choose(sax)
                app.edit(EditKind.FadeOut, FrameRange(RATE / 2L, RATE.toLong()))
            }
            step { app.onMain { app.tracks.setMuted(drums, true) } }
            step { app.onMain { app.tracks.remove(sax) } }
            assertEquals(listOf(guitar, drums), app.state().tracks.map { it.id })
            app.onMain { app.tracks.undo() }
            app.waitFor("the removed track, with its edit") {
                !app.tracks.state.value.busy && app.tracks.state.value.tracks == before[before.size - 2]
            }
            before.removeAt(before.lastIndex)

            app.onMain { app.tracks.tap(0) }
            app.play()
            val heard = app.preview.readBytes()
            app.onMain { app.tracks.pause() }
            assertArrayEquals(heard, File(folder, "${app.export()}.wav").readBytes())
            assertEquals("the edits add nothing", sources.size + 1, app.files().size)

            while (before.size > 1) {
                before.removeAt(before.lastIndex)
                app.onMain { app.tracks.undo() }
                app.waitFor("the undo to step ${before.size}") {
                    !app.tracks.state.value.busy && app.tracks.state.value.tracks == before.last()
                }
            }
            assertEquals(opened, app.state().tracks)
            assertFalse(app.state().canUndo)
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
    }

    @Test
    fun aTrackWhoseFileIsDeletedOutsideTheAppSaysSoAndCanBeRemoved() {
        val folder = twoRecordings()
        Run(folder).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val sax = app.state().tracks[1].id
            assertTrue(File(folder, "sax.wav").delete())

            app.onMain {
                app.tracks.tap(0)
                app.tracks.play()
            }
            app.waitFor("the message") { app.tracks.state.value.problem == TracksProblem.SoundGone("sax") }
            assertFalse(app.state().playing)
            app.onMain { app.tracks.export("Mix", only = false) }
            app.waitFor("the export refused") {
                !app.tracks.state.value.exporting && app.tracks.state.value.problem == TracksProblem.SoundGone("sax")
            }
            assertEquals(listOf("guitare été.wav"), app.files())

            app.onMain { app.tracks.remove(sax) }
            assertEquals(1, app.state().tracks.size)
            app.play()
            app.onMain { app.tracks.pause() }
            assertEquals("guitare été edited", app.export())
        }
        assertTrue(lines.toString(), lines.none { "été" in it || "sax" in it || temporary.root.path in it })
    }

    @Test
    fun aTakeAnImportAndAnExportLeaveTheTracksAndTheirUndoAsTheyWere() {
        val chosen = temporary.newFile("imported.wav")
        tone(chosen, RATE, RATE / 2, 220.0)
        Run(twoRecordings()).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val (guitar, sax) = app.state().tracks.map { it.id }
            app.onMain {
                app.tracks.moveTo(sax, ms(750))
                app.tracks.setLevel(guitar, -3)
                app.tracks.setMuted(sax, true)
                app.tracks.tap(ms(500))
            }
            val before = app.state()
            fun assertUnchanged() {
                assertEquals(before, app.state())
                assertEquals(ms(500), app.cursor())
            }

            app.onMain {
                app.record.record()
                // From the tap on, nothing works in the window.
                app.tracks.nudge(sax, ms(10), goesOn = false)
                app.tracks.setLevel(guitar, 6)
                app.tracks.setMuted(sax, false)
                app.tracks.remove(guitar)
                app.tracks.choose(guitar)
                app.tracks.openPicker()
                app.tracks.open(app.recording("sax"))
                app.tracks.tap(0)
                app.tracks.play()
                app.tracks.export("Mix", only = false)
                app.tracks.leave()
                assertEquals(before.copy(blocked = true), app.tracks.state.value)
            }
            app.takeStarted()
            assertEquals(before.copy(blocked = true), app.state())
            app.stopTake()
            assertUnchanged()
            val take = app.list().first().name
            assertEquals(3, app.list().size)

            // Without the picker, an import only adds to the recordings.
            app.onMain { app.controllers.importer.start(FileSound(chosen)) }
            app.waitFor("the import") {
                app.controllers.importer.state.value == ImportState() && app.record.recordings.value!!.size == 4
            }
            assertUnchanged()

            // Nor does an export: the same tracks, and the last step, the mute, is still there to undo.
            assertEquals("Mix", app.export())
            assertEquals(before.copy(exportedAs = "Mix"), app.state())
            app.onMain { app.tracks.undo() }
            app.waitFor("the mute undone") { app.tracks.state.value.tracks.none { it.muted } }
            app.onMain { app.tracks.setMuted(sax, true) }
            assertEquals(before.tracks, app.state().tracks)

            app.add(take, "imported")
            app.onMain { app.tracks.tap(0) }
            app.play()
            assertNull(app.state().problem)
            assertEquals(4, app.state().tracks.size)

            // With the picker open, what is imported is ticked, and added with the rest.
            app.onMain {
                app.tracks.openPicker()
                app.controllers.importer.start(FileSound(chosen))
            }
            app.waitFor("the import is ticked") { app.tracks.state.value.picked?.size == 1 }
            app.onMain { app.tracks.addPicked() }
            app.waitFor("the fifth track") { app.tracks.state.value.tracks.size == 5 }
        }
    }

    // Repeat

    @Test
    fun aPartIsRepeatedHeardWithItsCopiesExportedAndUndone() {
        val folder = twoRecordings()
        // No two parts of it are alike: a copy of another part than the one asked for is seen.
        chirp(File(folder, "sax.wav"), RATE)
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        Run(folder).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val (guitar, sax) = app.state().tracks
            app.onMain { app.tracks.choose(sax.id) }
            val original = samplesOf(app.recording(app.export(only = true)).file)
            val part = REPEATED
            val length = (part.end - part.first).toInt()

            app.onMain {
                app.tracks.select(part)
                app.tracks.openRepeat()
                app.tracks.setCopies(3)
                app.tracks.setOnly(true)
            }
            assertEquals(FrameRange(part.first, part.end + 3 * length), app.state().selection)
            // While the tool is open, the part and its three copies are what is heard.
            app.play()
            val heard = samplesOf(app.preview)
            app.onMain { app.tracks.pause() }
            assertEquals(4 * length, heard.size)
            assertArrayEquals(
                "the part that was selected",
                original.copyOfRange(part.first.toInt() + BLEND, part.end.toInt() - BLEND),
                heard.copyOfRange(BLEND, length - BLEND),
            )
            for (copy in 1..3) {
                assertCopy("heard, copy $copy", heard, 0, copy * length, length)
            }

            app.onMain { app.tracks.closeTool() }
            assertNull(app.state().selection)
            val repeated = app.state().current!!
            assertEquals(sax.numFrames + 3 * length, repeated.numFrames)
            assertEquals(sax.start, repeated.start)
            assertEquals("the other track", guitar, app.state().tracks[0])
            val exported = samplesOf(app.recording(app.export(only = true)).file)
            assertEquals(original.size + 3 * length, exported.size)
            val first = part.first.toInt()
            val end = part.end.toInt()
            // Up to the end of the part, and from the end of the last copy, it is the sound as it was.
            assertArrayEquals(original.copyOfRange(0, end - BLEND), exported.copyOfRange(0, end - BLEND))
            assertArrayEquals(
                original.copyOfRange(end + BLEND, original.size),
                exported.copyOfRange(end + 3 * length + BLEND, exported.size),
            )
            for (copy in 1..3) {
                assertCopy("exported, copy $copy", exported, first, first + copy * length, length)
            }

            app.onMain { app.tracks.undo() }
            app.waitFor("the undo") { app.tracks.state.value.current?.edits?.isEmpty() == true }
            assertEquals(part, app.state().selection)
            app.onMain { app.tracks.removeSelection() }
            assertArrayEquals(original, samplesOf(app.recording(app.export(only = true)).file))
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertTrue(lines.toString(), lines.none { "été" in it || "sax" in it || temporary.root.path in it })
    }

    @Test
    fun aProjectWithCopiesExportsTheSameFileWhenOpenedAgainAndAfterSaveThisSound() {
        val folder = twoRecordings()
        val data = temporary.newFolder("data")
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        lateinit var exported: ByteArray
        lateinit var edits: List<List<Edit>>
        Run(folder, data).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val (guitar, sax) = app.state().tracks.map { it.id }
            app.onMain { app.tracks.choose(guitar) }
            app.repeat(FrameRange(11_025, 33_075), copies = 2)
            app.onMain { app.tracks.choose(sax) }
            // With silence between the copies.
            app.onMain {
                app.tracks.select(REPEATED)
                app.tracks.openRepeat()
                app.tracks.setCopies(3)
                app.tracks.setEvery(ms(400))
                app.tracks.closeTool()
            }
            exported = app.recording(app.export()).file.readBytes()
            edits = app.state().tracks.map { it.edits }
            app.saveAsProject("Été")
        }
        Run(folder, data).use { app ->
            app.start()
            app.onMain { app.tracks.openProject("Été") }
            app.waitFor("the project") { app.tracks.state.value.project == "Été" }
            assertEquals(edits, app.state().tracks.map { it.edits })
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())

            // Save this sound builds the copies into the sound: what is heard is the same (AC17 of 006).
            val before = app.state().tracks
            app.onMain {
                app.tracks.choose(before[1].id)
                app.tracks.saveSound(replace = true, copyName = "")
            }
            app.waitFor("the sound saved") { !app.tracks.state.value.saving && app.tracks.state.value.savedAs == "Été" }
            assertNull(app.state().problem)
            val saved = app.state().tracks[1]
            assertEquals(emptyList<Edit>(), saved.edits)
            assertEquals(before[1].numFrames, saved.numFrames)
            val first = samplesOf(exported)
            val again = samplesOf(app.recording(app.export()).file)
            assertEquals(first.size, again.size)
            assertTrue("more than 4 steps apart", first.indices.all { abs(first[it] - again[it]) <= 4 })
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertTrue(lines.toString(), lines.none { "été" in it || "Été" in it || temporary.root.path in it })
    }

    @Test
    fun killedWithCopiesNotSavedContinueGivesTheSameTracks() {
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        val source = File(recordings, "private.wav")
        chirp(source, RATE)
        val original = source.readBytes()

        endDuringExport("repeat, kill", data, recordings, expectedStatus = KILLED)
        val exported = File(recordings, "Mix.wav").readBytes()
        val length = (REPEATED.end - REPEATED.first).toInt()
        val samples = samplesOf(exported)
        assertEquals(RATE + 3 * length, samples.size)
        val part = REPEATED.first.toInt()
        for (copy in 1..3) {
            val at = part + copy * length
            assertArrayEquals(
                "copy $copy",
                samplesOf(original).copyOfRange(part + BLEND, part + length - BLEND),
                samples.copyOfRange(at + BLEND, at + length - BLEND),
            )
        }

        Run(recordings, data).use { app ->
            app.start()
            app.waitFor("the work that waits") { app.controllers.projects.state.value.waiting != null }
            app.onMain { app.tracks.continueWork() }
            app.waitFor("the work back") { app.tracks.state.value.tracks.size == 1 }
            val repeat = Edit(EditKind.Repeat, REPEATED, 3, REPEATED.end - REPEATED.first)
            assertEquals(listOf(repeat), app.state().current!!.edits)
            assertEquals(-3, app.state().current!!.levelDb)
            // At the level it was exported at.
            app.onMain { app.tracks.setLevel(app.tracks.state.value.currentId!!, 0) }
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
        assertArrayEquals(original, source.readBytes())
        val logged = logged(data)
        assertTrue(logged, "private" !in logged && recordings.path !in logged)
    }

    /** AC10, with the notes of the real library. */
    @Test
    fun aNoteOfARepeatedPartIsCorrectedInEveryCopy() {
        val folder = folder()
        melody(File(folder, "mélodie.wav"), 1)
        Run(folder).use { app ->
            app.start()
            app.open("mélodie")
            app.onMain { app.tracks.openAutotune(440f) }
            app.waitFor("the autotune") { app.tracks.state.value.current?.autotune != null }
            app.onMain { app.tracks.closeAutotune() }
            // The second note twice more: the third and fourth places.
            app.repeat(noteAlone(1), copies = 2)
            app.onMain {
                app.tracks.openAutotune(440f)
                // The first copy.
                app.tracks.select(noteAlone(2))
                app.tracks.moveNotes(2)
            }
            assertEquals(1, app.state().current!!.autotune!!.fixes.size)
            val heard = samplesOf(app.recording(app.export()).file)
            assertEquals((PLAYED.size + 2) * NOTE_FRAMES, heard.size)
            for (place in 1..3) {
                assertEquals("note at place $place", 0.0, centsFrom(heard, place, 62.0), 5.0)
            }
        }
        assertTrue(lines.toString(), lines.none { "mélodie" in it || temporary.root.path in it })
    }

    // Volume

    @Test
    fun theSoundsAreFoundEvenedOutHeardExportedAndUndone() {
        val folder = folder()
        phrases(File(folder, "phrases.wav"))
        val source = File(folder, "phrases.wav").readBytes()
        Run(folder).use { app ->
            app.start()
            app.open("phrases")
            val original = samplesOf(app.recording(app.export()).file)

            val found = app.openVolume()
            assertEquals(found.sounds.toString(), SOUNDS.size, found.sounds.size)
            found.sounds.zip(SOUNDS).forEach { (sound, played) ->
                val start = frames(played.first).toDouble()
                assertEquals("$sound", start, sound.first.toDouble(), RATE / 20.0)
                assertEquals("$sound", start + frames(SOUND_MS), sound.end.toDouble(), RATE / 20.0)
            }
            // The median of four: the mean of the two middle ones.
            val shared = found.volumes.sorted().let { (it[1] + it[2]) / 2 }
            assertEquals(shared, found.shared!!, 0.01f)

            app.onMain { app.tracks.evenOutAll() }
            assertEquals(1, app.state().current!!.edits.size)
            val even = app.volume()
            even.volumes.forEach { assertEquals("$even", shared, it, 0.05f) }
            assertEquals("the shared volume stays", found.shared, even.shared)
            assertEquals(0, even.notAllTheWay)
            app.onMain { app.tracks.evenOutAll() }
            assertEquals("a second tap adds no step", 1, app.state().current!!.edits.size)

            app.play()
            val heard = app.preview.readBytes()
            app.onMain { app.tracks.pause() }
            val exported = app.recording(app.export())
            assertArrayEquals("what is heard is what is exported", heard, exported.file.readBytes())
            val samples = samplesOf(exported.file)
            assertEquals(original.size, samples.size)
            // Each sound up or down as one piece, by what its volume was from the shared one.
            SOUNDS.indices.forEach {
                assertLouder("sound $it", original, sound(it), samples, sound(it), shared - found.volumes[it])
            }
            // Away from the sounds, the noise of the pauses is as it was (AC19).
            val changed = found.sounds.map { it.first - RATE / 20 until it.end + RATE / 20 }
            val apart = original.indices.filter { at -> changed.none { at.toLong() in it } }
            assertTrue("${apart.size} frames", apart.size > RATE / 2)
            assertTrue(apart.all { original[it] == samples[it] })

            app.undo("Even out all") { it.edits.isEmpty() }
            assertEquals(found.volumes, app.volume().volumes)
            assertArrayEquals(original, samplesOf(app.recording(app.export()).file))

            // Measured again, in the file that was exported.
            app.open(exported.name)
            val measured = app.openVolume().volumes
            assertEquals(SOUNDS.size, measured.size)
            assertTrue("$measured", measured.max() - measured.min() <= 1f)
        }
        assertArrayEquals(source, File(folder, "phrases.wav").readBytes())
        assertTrue(lines.toString(), lines.none { "phrases" in it || temporary.root.path in it })
    }

    @Test
    fun aSoundMadeLouderStaysSoThroughTrimCutRepeatAutotuneAndASavedProject() {
        val folder = folder()
        val data = temporary.newFolder("data")
        phrases(File(folder, "phrases.wav"))
        val source = File(folder, "phrases.wav").readBytes()
        lateinit var exported: ByteArray
        lateinit var edits: List<Edit>
        var autotune: Autotune? = null
        Run(folder, data).use { app ->
            app.start()
            app.open("phrases")
            val original = samplesOf(app.recording(app.export()).file)

            app.openVolume()
            app.chooseSound(1)
            // Two taps of + on the same part are one change and one step.
            app.onMain {
                app.tracks.changeVolume(6)
                app.tracks.changeVolume(3)
                app.tracks.closeTool()
            }
            assertEquals(listOf(900), app.state().current!!.edits.single().gains.map { it.centibels })

            // The first sound goes, then the third: what is left is the second, made louder, and the fourth.
            app.edit(EditKind.Trim, FrameRange(frames(1_000).toLong(), PHRASES_FRAMES.toLong()))
            app.edit(EditKind.Cut, FrameRange(frames(1_000).toLong(), frames(1_800).toLong()))
            app.repeat(FrameRange(frames(100).toLong(), frames(800).toLong()), copies = 2)

            // Where the sounds are now, and which each was.
            val places = listOf(200L to 1, 900L to 1, 1_600L to 1, 2_600L to 3)
            val louder = listOf(9f, 9f, 9f, 0f)
            val cut = samplesOf(app.recording(app.export()).file)
            places.forEachIndexed { place, (at, was) ->
                assertLouder("place $place", original, sound(was), cut, part(at), louder[place])
            }

            app.onMain { app.tracks.openAutotune(440f) }
            app.waitFor("the autotune") { app.tracks.state.value.current?.autotune?.on == true }
            app.onMain { app.tracks.closeAutotune() }
            val tuned = app.recording(app.export())
            exported = tuned.file.readBytes()
            val corrected = samplesOf(tuned.file)
            assertFalse("no note was moved", corrected.contentEquals(cut))
            // The autotune moves the levels by less than 2 dB: the 9 dB stay on the sound they were made on.
            places.forEachIndexed { place, (at, was) ->
                val db = levelDb(corrected, part(at)) - levelDb(original, sound(was))
                assertEquals("place $place with the autotune", louder[place].toDouble(), db, 2.0)
            }
            edits = app.state().current!!.edits
            autotune = app.state().current!!.autotune
            app.saveAsProject("Été")

            // Each action was one step.
            app.undo("the autotune") { it.autotune == null && it.edits.size == 4 }
            app.undo("the repeat") { it.edits.size == 3 }
            app.undo("the cut") { it.edits.size == 2 }
            app.undo("the trim") { it.edits.size == 1 }
            app.undo("the volume") { it.edits.isEmpty() }
            assertArrayEquals(original, samplesOf(app.recording(app.export()).file))
        }
        Run(folder, data).use { app ->
            app.start()
            app.onMain { app.tracks.openProject("Été") }
            // Its notes are searched again, before it can be heard.
            app.waitFor("the project and its notes") {
                app.tracks.state.value.project == "Été" && app.tracks.state.value.canExport
            }
            assertEquals(edits, app.state().current!!.edits)
            assertEquals(autotune, app.state().current!!.autotune)
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
        assertArrayEquals(source, File(folder, "phrases.wav").readBytes())
        assertTrue(lines.toString(), lines.none { "phrases" in it || "Été" in it || temporary.root.path in it })
    }

    @Test
    fun aSoundRaisedAboveTheMaximumIsSavedTurnedDownAndSoundsAsBefore() {
        val folder = folder()
        val data = temporary.newFolder("data")
        phrases(File(folder, "phrases.wav"))
        Run(folder, data).use { app ->
            app.start()
            app.open("phrases")
            val original = samplesOf(app.recording(app.export()).file)
            app.openVolume()
            app.chooseSound(0)
            // Its highest sample is 8.5 dB under the maximum: 14 dB more are 5.5 dB above it.
            app.onMain {
                app.tracks.changeVolume(14)
                app.tracks.closeTool()
            }
            val loud = app.recording(app.export())
            assertEquals(6, app.state().turnedDownDb)
            val exported = samplesOf(loud.file)
            // All turned down, so without a flat top: the loud sound has its shape, and so has the next one, 14 dB
            // less high against it than as recorded.
            fun highest(samples: IntArray, range: IntRange) = range.maxOf { abs(samples[it]) }
            assertTrue("a flat top", highest(exported, sound(0)) < 8_388_607)
            val raised = 20 * log10(highest(exported, sound(0)).toDouble() / highest(original, sound(0)))
            // What is turned down leaves a tenth of a dB or so under the maximum.
            assertEquals(8.45, raised, 0.1)
            assertLouder("the loud sound", original, sound(0), exported, sound(0), raised.toFloat())
            assertLouder("the next one", original, sound(1), exported, sound(1), raised.toFloat() - 14)
            app.saveAsProject("Jam")

            app.onMain { app.tracks.saveSound(replace = true, copyName = "") }
            app.waitFor("the sound saved") {
                !app.tracks.state.value.saving && app.tracks.state.value.current?.edits?.isEmpty() == true
            }
            assertNull(app.state().problem)
            assertEquals(6, app.state().raisedByDb)
            assertEquals(6, app.state().current!!.levelDb)
            val saved = samplesOf(app.recording(app.export()).file)
            assertEquals(exported.size, saved.size)
            assertTrue("more than 4 steps apart", exported.indices.all { abs(exported[it] - saved[it]) <= 4 })

            app.undo("Save this sound") { it.edits.size == 1 }
            assertEquals(0, app.state().current!!.levelDb)
            assertArrayEquals(exported, samplesOf(app.recording(app.export()).file))

            // 9 and 6 pass the +12 dB of a level: nothing changes.
            app.onMain { app.tracks.setLevel(app.tracks.state.value.currentId!!, 9) }
            val before = app.state().current!!
            val projects = File(folder, "Projects/Jam").list()!!.sorted()
            app.onMain { app.tracks.saveSound(replace = true, copyName = "") }
            app.waitFor("the refusal") {
                !app.tracks.state.value.saving && app.tracks.state.value.problem == TracksProblem.TooLoud
            }
            assertEquals(before, app.state().current!!)
            assertEquals(projects, File(folder, "Projects/Jam").list()!!.sorted())
        }
    }

    @Test
    fun killedWithAVolumeNotSavedContinueGivesTheSameTracks() {
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        val source = File(recordings, "private.wav")
        phrases(source)
        val original = source.readBytes()

        endDuringExport("volume, kill", data, recordings, expectedStatus = KILLED)
        val exported = File(recordings, "Mix.wav").readBytes()
        SOUNDS.indices.forEach {
            val louder = if (it == 1) 9f else 0f
            assertLouder("sound $it", samplesOf(original), sound(it), samplesOf(exported), sound(it), louder)
        }

        Run(recordings, data).use { app ->
            app.start()
            app.waitFor("the work that waits") { app.controllers.projects.state.value.waiting != null }
            app.onMain { app.tracks.continueWork() }
            app.waitFor("the work back") { app.tracks.state.value.tracks.size == 1 }
            val volume = app.state().current!!.edits.single()
            assertEquals(EditKind.Volume, volume.kind)
            assertEquals(listOf(900), volume.gains.map { it.centibels })
            assertEquals(-3, app.state().current!!.levelDb)
            // At the level it was exported at.
            app.onMain { app.tracks.setLevel(app.tracks.state.value.currentId!!, 0) }
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
        assertArrayEquals(original, source.readBytes())
        val logged = logged(data)
        assertTrue(logged, "private" !in logged && recordings.path !in logged)
    }

    @Test
    fun withoutAPauseOrAnySoundAPartIsStillChangedByHand() {
        val folder = folder()
        chirp(File(folder, "siren.wav"), 2 * RATE)
        silence(File(folder, "nothing.wav"), 2L * RATE)
        Run(folder).use { app ->
            app.start()
            for ((name, sounds) in listOf("siren" to 1, "nothing" to 0)) {
                app.open(name)
                val original = samplesOf(app.recording(app.export(only = true)).file)
                assertEquals(name, sounds, app.openVolume().sounds.size)
                app.onMain { app.tracks.evenOutAll() }
                assertEquals(name, 0, app.state().current!!.edits.size)
                val part = FrameRange(RATE / 2L, RATE.toLong())
                app.onMain {
                    app.tracks.select(part)
                    app.tracks.changeVolume(-6)
                }
                assertEquals(name, 1, app.state().current!!.edits.size)
                val exported = samplesOf(app.recording(app.export(only = true)).file)
                // But for the 10 ms that the change takes at each end, inside the part.
                val inside = RATE / 2 + RATE / 100 until RATE - RATE / 100
                assertLouder(name, original, inside, exported, inside, -6f)
                assertArrayEquals(original.copyOfRange(0, RATE / 2), exported.copyOfRange(0, RATE / 2))
                assertArrayEquals(
                    original.copyOfRange(RATE, original.size),
                    exported.copyOfRange(RATE, exported.size),
                )
            }
        }
    }

    // Tempo

    @Test
    fun aTempoSetByThePanelIsHeardExportedSavedAndUndone() {
        val folder = folder()
        val data = temporary.newFolder("data")
        marked(File(folder, "private.wav"), BEATS_FRAMES, BEATS_HERTZ, MARKS)
        marked(File(folder, "other.wav"), OTHER_FRAMES, 660.0, listOf(700L, 1_700L))
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        lateinit var exported: ByteArray
        Run(folder, data).use { app ->
            app.start()
            app.open("private")
            app.add("other")
            app.onMain { app.tracks.moveTo(app.tracks.state.value.tracks[0].id, ms(1_000)) }
            val (beats, other) = app.state().tracks
            assertEquals(ms(1_000), beats.start)
            app.onMain { app.tracks.choose(beats.id) }
            val asRecorded = app.alone(beats.id)
            assertEquals(BEATS_FRAMES, asRecorded.size)
            val second = app.alone(other.id)
            app.onMain { app.tracks.openTempo() }
            assertEquals(Tool.Tempo, app.state().tool)

            // One use of the slider, one held button and one typed value.
            app.onMain { app.tracks.setTempo(9_000) }
            app.onMain { app.tracks.setTempo(9_300, goesOn = true) }
            assertEquals(9_300, app.state().current!!.tempo)
            app.onMain { app.tracks.changeTempo(10, goesOn = false) }
            app.onMain { app.tracks.changeTempo(10, goesOn = true) }
            assertEquals(9_320, app.state().current!!.tempo)
            app.onMain { app.tracks.setTempo(Tempos.parsed("125")!!) }
            assertEquals(12_500, app.state().current!!.tempo)
            assertEquals("the other track", other, app.state().tracks[1])
            assertEquals("the start has moved", beats.start, app.state().tracks[0].start)

            app.play()
            val heard = app.preview.readBytes()
            app.onMain { app.tracks.pause() }
            val mix = app.recording(app.export()).file.readBytes()
            assertArrayEquals("what is heard is what is exported", heard, mix)
            val alone = app.alone(beats.id)
            assertStretched(alone, 12_500)
            assertArrayEquals("the other track has moved", second, app.alone(other.id))
            val together = samplesOf(mix)
            // "beats" still begins at 1 s, whatever its tempo.
            assertEquals(maxOf(RATE + alone.size, second.size), together.size)
            assertTrue("the mix is not the two tracks", together.indices.all {
                abs(together[it] - alone.getOrElse(it - RATE) { 0 } - second.getOrElse(it) { 0 }) <= 2
            })

            // Each Undo goes back one use, and the tool stays.
            for (tempo in listOf(9_320, 9_300, 10_000)) {
                app.undo("the tempo before $tempo") { it.tempo == tempo }
                assertEquals(Tool.Tempo, app.state().tool)
                assertStretched(app.alone(beats.id), tempo)
            }
            assertArrayEquals(asRecorded, app.alone(beats.id))

            app.onMain { app.tracks.setTempo(9_500) }
            exported = app.recording(app.export()).file.readBytes()
            assertFalse("still the sound of before", exported.contentEquals(mix))
            app.saveAsProject("Été")
        }
        Run(folder, data).use { app ->
            app.start()
            app.onMain { app.tracks.openProject("Été") }
            app.waitFor("the project") { app.tracks.state.value.project == "Été" && app.tracks.state.value.canExport }
            assertEquals(listOf(9_500, 10_000), app.state().tracks.map { it.tempo })
            assertEquals(listOf(ms(1_000), 0L), app.state().tracks.map { it.start })
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertTrue(lines.toString(), lines.none { "private" in it || "Été" in it || temporary.root.path in it })
    }

    @Test
    fun killedWithATempoNotSavedContinueGivesTheSameTracks() {
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        val source = File(recordings, "private.wav")
        marked(source, BEATS_FRAMES, BEATS_HERTZ, MARKS)
        val original = source.readBytes()

        endDuringExport("tempo, kill", data, recordings, expectedStatus = KILLED)
        val exported = File(recordings, "Mix.wav").readBytes()
        assertStretched(samplesOf(exported), 8_000)

        Run(recordings, data).use { app ->
            app.start()
            app.waitFor("the work that waits") { app.controllers.projects.state.value.waiting != null }
            app.onMain { app.tracks.continueWork() }
            app.waitFor("the work back") { app.tracks.state.value.tracks.size == 1 }
            assertEquals(8_000, app.state().current!!.tempo)
            assertEquals(-3, app.state().current!!.levelDb)
            // At the level it was exported at.
            app.onMain { app.tracks.setLevel(app.tracks.state.value.currentId!!, 0) }
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
        assertArrayEquals(original, source.readBytes())
        val logged = logged(data)
        assertTrue(logged, "private" !in logged && recordings.path !in logged)
    }

    @Test
    fun saveThisSoundAtATempoBuildsItInAndUndoGivesItBack() {
        val folder = folder()
        val data = temporary.newFolder("data")
        marked(File(folder, "beats.wav"), BEATS_FRAMES, BEATS_HERTZ, MARKS)
        marked(File(folder, "other.wav"), OTHER_FRAMES, 660.0, listOf(700L, 1_700L))
        Run(folder, data).use { app ->
            app.start()
            app.open("beats")
            app.add("other")
            val (beats, other) = app.state().tracks
            app.onMain { app.tracks.choose(beats.id) }
            app.saveAsProject("Jam")
            val second = app.alone(other.id)
            app.onMain {
                app.tracks.openTempo()
                app.tracks.setTempo(8_000)
            }
            assertEquals(8_000, app.state().current!!.tempo)
            val before = app.alone(beats.id)
            assertStretched(before, 8_000)

            app.onMain { app.tracks.saveSound(replace = true, copyName = "") }
            app.waitFor("the sound saved") {
                !app.tracks.state.value.saving && app.tracks.state.value.current?.tempo == 10_000
            }
            assertNull(app.state().problem)
            val saved = app.state().current!!
            assertEquals(before.size.toLong(), saved.numFrames)
            // The new file itself has the tempo in it.
            assertStretched(samplesOf(saved.recording.file), 8_000)
            val after = app.alone(beats.id)
            assertEquals(before.size, after.size)
            assertTrue("more than 4 steps apart", before.indices.all { abs(before[it] - after[it]) <= 4 })
            assertArrayEquals(second, app.alone(other.id))

            app.undo("Save this sound") { it.tempo == 8_000 }
            assertArrayEquals(before, app.alone(beats.id))
        }
    }

    @Test
    fun aRepeatAndAVolumeGiveTheSameSoundBeforeAsAfterATempo() {
        val folder = folder()
        marked(File(folder, "beats.wav"), BEATS_FRAMES, BEATS_HERTZ, MARKS)
        Run(folder).use { app ->
            app.start()
            app.open("beats")
            // The second mark twice more; then the mark at 3 s, which was at 2 s, 6 dB softer.
            fun repeatAndSoften() {
                app.repeat(FrameRange(frames(1_000).toLong(), frames(1_500).toLong()), copies = 2)
                app.openVolume()
                app.onMain {
                    app.tracks.select(FrameRange(frames(2_900).toLong(), frames(3_200).toLong()))
                    app.tracks.changeVolume(-6)
                    app.tracks.closeTool()
                }
                assertEquals(2, app.state().current!!.edits.size)
            }

            fun stretch() {
                app.onMain {
                    app.tracks.openTempo()
                    app.tracks.setTempo(9_000)
                    app.tracks.closeTool()
                }
                assertEquals(9_000, app.state().current!!.tempo)
            }

            repeatAndSoften()
            stretch()
            val editedFirst = app.recording(app.export()).file.readBytes()
            app.undo("the tempo") { it.tempo == 10_000 && it.edits.size == 2 }
            app.undo("the volume") { it.edits.size == 1 }
            app.undo("the repeat") { it.edits.isEmpty() }
            stretch()
            repeatAndSoften()
            assertArrayEquals(editedFirst, app.recording(app.export()).file.readBytes())

            val samples = samplesOf(editedFirst)
            val places = listOf(400L, 1_100L, 1_600L, 2_100L, 3_000L, 4_300L)
            val marks = marksOf(samples)
            assertEquals(marks.toString(), places.size, marks.size)
            places.zip(marks).forEachIndexed { index, (at, mark) ->
                assertEquals("mark $index", frames(at) / 0.9, mark.toDouble(), RATE / 50.0)
                val height = (mark until mark + RATE / 100).maxOf { abs(samples[it]) } / 8_388_608.0
                // The tone adds its 0.1 to the 0.6 of a mark, or to half of it.
                assertEquals("mark $index", if (index == 4) 0.35 else 0.7, height, 0.07)
            }
        }
    }

    /**
     * The mix does not fit and is written again. The plans are kept from a first ▶, so that the second writes only:
     * a percentage that did not count the second writing would stand at 99 for half of the wait.
     */
    @Test
    fun thePercentageMovesUntilTheEndWhileAMixThatIsTurnedDownIsWritten() {
        val folder = folder()
        marked(File(folder, "long.wav"), 5 * 60 * RATE, BEATS_HERTZ, MARKS)
        Run(folder).use { app ->
            app.start()
            app.open("long", limitMs = 60_000)
            repeat(3) { app.add("long") }
            app.state().tracks.forEach {
                app.onMain {
                    app.tracks.choose(it.id)
                    app.tracks.openTempo()
                    app.tracks.setTempo(7_000)
                    app.tracks.closeTool()
                }
            }
            assertEquals(List(4) { 7_000 }, app.state().tracks.map { it.tempo })
            app.onMain { app.tracks.play() }
            app.waitFor("the first ▶", 120_000) { app.record.playback.state.value.playing }
            app.onMain { app.tracks.pause() }
            assertTrue("the mix fits", app.state().turnedDownDb > 0)
            // Another level: the mix is written again, and still does not fit.
            app.onMain { app.tracks.setLevel(app.tracks.state.value.currentId!!, -1) }

            val shown = mutableListOf<Int>()
            val start = System.nanoTime()
            var lastChange = start
            val plays = app.clips.plays
            app.onMain { app.tracks.play() }
            var started = false
            while (!started) {
                val (percent, playing) = app.onMain {
                    app.tracks.state.value.preparing to (app.clips.plays != plays)
                }
                if (percent != null && percent != shown.lastOrNull()) {
                    shown.add(percent)
                    lastChange = System.nanoTime()
                }
                started = playing
                assertTrue("no sound", System.nanoTime() - start < 120_000_000_000)
                Thread.sleep(5)
            }
            val end = System.nanoTime()
            assertTrue("the mix fits", app.state().turnedDownDb > 0)
            assertTrue("the wait is too short to say anything: $shown", shown.size >= 5)
            assertEquals(shown.sorted(), shown)
            val still = (end - lastChange).toDouble() / (end - start)
            assertTrue("$still of the wait without a change: $shown", still < 0.3)
        }
    }

    // The BPM (design 010, slice 4)

    @Test
    fun theBpmOfATrackAloneIsShownTypedHeardAndUndone() {
        val folder = folder()
        hits(File(folder, "one.wav"), BEAT, FIRST_BEAT, 9)
        Run(folder, temporary.newFolder("data")).use { app ->
            app.start()
            app.open("one")
            val before = app.recording(app.export()).file.readBytes()
            app.onMain { app.tracks.openTempo() }
            app.waitFor("the beats") { app.tracks.state.value.tempoBpm != null }
            assertEquals("as recorded", 60 / BEAT, app.state().tempoBpm!!.toDouble(), 0.5)

            app.onMain { app.tracks.setTempo(checkNotNull(app.tracks.state.value.tempoAt(9_000))) }
            assertEquals(90f, app.state().tempoBpm!!, 0.1f)
            // Heard so: in the written file, the beats and half beats are those of 90 to the minute.
            val heard = marksOf(samplesOf(app.recording(app.export()).file.readBytes()))
            assertTrue("too few hits: ${heard.size}", heard.size > 20)
            val half = 60.0 / 90 / 2
            for (hit in heard) {
                val halves = (hit - heard.first()).toDouble() / RATE / half
                assertEquals("the hit at $hit", round(halves), halves, 0.01 / half)
            }

            app.undo("the typed BPM") { it.tempo == 10_000 }
            assertArrayEquals(before, app.recording(app.export()).file.readBytes())
        }
    }

    // Match

    @Test
    fun anEvenedTrackIsHeardSoAfterItsProjectIsOpenedAgain() {
        val folder = folder()
        val data = temporary.newFolder("data")
        hits(File(folder, "one.wav"), BEAT, FIRST_BEAT, 9)
        // A held note: no beat.
        tone(File(folder, "two.wav"), RATE, 9 * RATE, 523.0)
        lateinit var exported: ByteArray
        lateinit var saved: List<Track>
        Run(folder, data).use { app ->
            app.start()
            app.open("one")
            app.add("two")
            app.onMain {
                val (one, two) = app.tracks.state.value.tracks
                app.tracks.moveTo(one.id, ms(REFERENCE_AT_MS))
                app.tracks.moveTo(two.id, ms(1_000L))
                app.tracks.choose(two.id)
                app.tracks.openTempo()
            }
            app.waitFor("the beats", 60_000) { app.tracks.state.value.match?.finding == null }
            // Two beats apart each, played unevenly.
            for (at in listOf(3_150L, 4_400L, 5_550L)) {
                app.onMain {
                    app.tracks.tap(ms(at))
                    app.tracks.markBeat(0)
                }
            }
            app.match()
            app.waitFor("the marks read") { app.tracks.state.value.canEvenBeats }
            app.onMain { app.tracks.evenBeats() }
            assertTrue(app.state().evened)
            saved = app.state().tracks
            exported = app.recording(app.export()).file.readBytes()
            app.saveAsProject("Jam")
        }
        Run(folder, data).use { app ->
            app.start()
            app.onMain { app.tracks.openProject("Jam") }
            app.waitFor("the project") { app.tracks.state.value.project == "Jam" && app.tracks.state.value.canExport }
            assertEquals(
                saved.map { listOf(it.evening, it.start, it.tempo) },
                app.state().tracks.map { listOf(it.evening, it.start, it.tempo) },
            )
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
        }
    }

    @Test
    fun matchInOneTapPutsTheBeatsOnTheReferenceAndCanBeUndoneCorrectedAndSaved() {
        val folder = folder()
        val data = temporary.newFolder("data")
        hits(File(folder, "one.wav"), BEAT, FIRST_BEAT, 9)
        hits(File(folder, "two.wav"), FASTER_BEAT, OTHER_FIRST_BEAT, 9)
        // A held note: no beat.
        marked(File(folder, "three.wav"), 10 * RATE, 523.0, emptyList())
        val sources = folder.listFiles()!!.associateWith { it.readBytes() }
        lateinit var exported: ByteArray
        lateinit var saved: List<Track>
        Run(folder, data).use { app ->
            app.start()
            app.open("one")
            app.add("two")
            app.add("three")
            app.onMain {
                val (one, two, three) = app.tracks.state.value.tracks
                app.tracks.moveTo(one.id, ms(REFERENCE_AT_MS))
                app.tracks.moveTo(two.id, ms(OTHER_AT_MS))
                app.tracks.moveTo(three.id, ms(1_000L))
                app.tracks.choose(two.id)
            }
            val before = app.state().tracks
            val (one, two, three) = before
            val unmatched = app.recording(app.export()).file.readBytes()

            app.match()
            val matched = app.state().tracks
            assertEquals("the reference", one, matched[0])
            assertEquals("without a beat", three, matched[2])
            assertEquals(BEAT, FASTER_BEAT * 10_000 / matched[1].tempo, 0.000_6)
            assertFalse("not moved", two.start == matched[1].start)
            val done = app.state().match!!.said as MatchSaid.Done
            assertEquals(listOf(two.id), done.matched)
            assertEquals(listOf(three.id), done.noBeat)
            assertNull(done.apart)
            assertTrue(app.state().beatsPerMinute!!.asReference)

            // In the written files, each beat and half beat of the track is on one of the reference.
            val mix = app.recording(app.export()).file.readBytes()
            assertOnTheGrid(app.alone(one.id), one.start)
            val alone = app.alone(two.id)
            assertOnTheGrid(alone, matched[1].start)
            // And the mix is the three tracks, each at its start.
            val placed = listOf(app.alone(one.id), alone, app.alone(three.id)).zip(matched.map {
                // The mix begins where the first track does.
                ((it.start - matched.minOf { track -> track.start }) * RATE.toDouble() / TICKS_PER_SECOND).roundToInt()
            })
            val together = samplesOf(mix)
            assertEquals(placed.maxOf { (samples, at) -> at + samples.size }, together.size)
            assertTrue("the mix is not the three tracks", together.indices.all { i ->
                abs(together[i] - placed.sumOf { (samples, at) -> samples.getOrElse(i - at) { 0 } }) <= 3
            })

            app.undo("the match, in one step") { it.tempo == 10_000 }
            assertEquals(before, app.state().tracks)
            assertArrayEquals(unmatched, app.recording(app.export()).file.readBytes())

            app.match()
            assertEquals(matched, app.state().tracks)

            // Corrected by hand, from the matched value; one Undo goes back to it.
            app.onMain { app.tracks.changeTempo(100, goesOn = false) }
            assertEquals(matched[1].tempo + 100, app.state().current!!.tempo)
            assertFalse(app.state().beatsPerMinute!!.asReference)
            app.undo("the correction") { it.tempo == matched[1].tempo }
            app.onMain { app.tracks.changeTempo(100, goesOn = false) }
            val corrected = app.state().tracks

            // Another track is the current one: Match leaves the corrected one alone, says so, and makes no step.
            app.onMain { app.tracks.choose(one.id) }
            app.match()
            val second = app.state().match!!.said as MatchSaid.Done
            assertEquals(listOf(two.id), second.byHand)
            assertEquals(emptyList<Int>(), second.matched)
            assertEquals(corrected, app.state().tracks)
            app.undo("the correction: the second Match has no step") { it.id == two.id && it.tempo == matched[1].tempo }
            assertEquals(matched, app.state().tracks)

            // The current track is matched also when it was set by hand, and then no longer counts as such.
            app.onMain { app.tracks.changeTempo(100, goesOn = false) }
            app.match()
            assertEquals(matched, app.state().tracks)
            app.onMain { app.tracks.choose(one.id) }
            app.match()
            val third = app.state().match!!.said as MatchSaid.Done
            assertEquals(emptyList<Int>(), third.byHand)
            assertEquals(listOf(two.id), third.matched)

            app.onMain {
                app.tracks.choose(two.id)
                app.tracks.changeTempo(20, goesOn = false)
                app.tracks.closeTool()
            }
            saved = app.state().tracks
            exported = app.recording(app.export()).file.readBytes()
            app.saveAsProject("Jam")
        }
        Run(folder, data).use { app ->
            app.start()
            app.onMain { app.tracks.openProject("Jam") }
            app.waitFor("the project") { app.tracks.state.value.project == "Jam" && app.tracks.state.value.canExport }
            assertEquals(saved.map { it.tempo to it.start }, app.state().tracks.map { it.tempo to it.start })
            assertArrayEquals(exported, app.recording(app.export()).file.readBytes())
            // After opening, a tempo other than 100 % counts as set by hand. The current track is the one without a
            // beat, so that the first is the reference.
            app.onMain { app.tracks.choose(app.tracks.state.value.tracks[2].id) }
            app.match()
            assertEquals(listOf(saved[1].id), (app.state().match!!.said as MatchSaid.Done).byHand)
            assertEquals(saved.map { it.tempo to it.start }, app.state().tracks.map { it.tempo to it.start })
        }
        sources.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
        assertTrue(lines.toString(), lines.none { "Jam" in it || temporary.root.path in it })
    }

    @Test
    fun aTakeDuringTheSearchForBeatsGivesItUpAndTheNextTapMatches() {
        val folder = folder()
        hits(File(folder, "one.wav"), BEAT, FIRST_BEAT, 9)
        hits(File(folder, "two.wav"), FASTER_BEAT, OTHER_FIRST_BEAT, 9)
        Run(folder).use { app ->
            app.start()
            app.open("one")
            app.add("two")
            app.onMain { app.tracks.moveTo(app.tracks.state.value.tracks[1].id, ms(280)) }
            val before = app.state().tracks
            val undoable = app.state().undoable
            app.onMain {
                app.tracks.openTempo()
                app.tracks.match()
                // In the same turn of the main thread: the search cannot have ended.
                assertNotNull(app.tracks.state.value.match!!.percent)
                app.record.record()
            }
            app.takeStarted()
            assertNull(app.state().match!!.percent)
            app.stopTake()
            assertEquals(before, app.state().tracks)
            assertNull(app.state().match!!.said)
            assertEquals(undoable, app.state().undoable)

            app.match()
            assertFalse("not matched", before == app.state().tracks)
        }
    }

    /** Mark and match, with the buttons of the screen of the PC app, which is wired as the app is. */
    @Test
    fun aSoundWithoutABeatIsMarkedAndMatched() {
        // Drawing needs Google's libraries, which -Pmd.noGoogle leaves out, as it does the screen tests.
        assumeTrue(runCatching { Class.forName("androidx.collection.MutableScatterSet") }.isSuccess)
        markAndMatch()
    }

    private fun markAndMatch() = runDesktopComposeUiTest(1000, 640) {
        val data = temporary.newFolder("data")
        val recordings = File(data, "recordings").apply { mkdirs() }
        hits(File(recordings, "one.wav"), BEAT, FIRST_BEAT, 9)
        // A held note: no beat.
        tone(File(recordings, "two.wav"), RATE, 9 * RATE, 523.0)
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val controllers = app.context.controllers
        val record = controllers.record
        val tracks = controllers.tracks
        fun state() = runOnUiThread { tracks.state.value }
        setContent { PcContent(app.context, "edit", onRetryMicrophone = {}) }
        runOnUiThread { controllers.start() }
        waitFor("the list") { record.recordings.value?.size == 2 }
        fun recording(name: String) = record.recordings.value!!.single { it.name == name }
        runOnUiThread { controllers.edit(recording("one")) }
        waitFor("the first track") { tracks.state.value.let { it.tracks.size == 1 && it.ready } }
        runOnUiThread {
            tracks.openPicker()
            tracks.toggle(recording("two"))
            tracks.addPicked()
        }
        waitFor("the second track") { tracks.state.value.let { it.tracks.size == 2 && !it.busy } }
        runOnUiThread {
            val (one, two) = tracks.state.value.tracks
            tracks.moveTo(one.id, ms(REFERENCE_AT_MS))
            tracks.moveTo(two.id, ms(1_000L))
            tracks.choose(two.id)
            tracks.openTempo()
        }
        waitFor("the beats", 60_000) { tracks.state.value.match?.finding == null }
        // Two beats of 1.25 s in all, where those of the reference are 1.2 s.
        for (at in listOf(3_150L, 4_400L)) {
            runOnUiThread { tracks.tap(ms(at)) }
            waitForIdle()
            onNodeWithTag("tempo_mark").performClick()
            waitForIdle()
        }
        onNodeWithTag("tempo_match").performClick()
        waitFor("matched", 60_000) { tracks.state.value.match?.said != null }
        val matched = state().current!!
        assertEquals(1.25 / (2 * BEAT) * 10_000, matched.tempo.toDouble(), 30.0)
        val first = REFERENCE_AT_MS / 1_000.0 + FIRST_BEAT
        val off = matched.heardMarks().map {
            val beats = (it.ticks.toDouble() / TICKS_PER_SECOND - first) / BEAT
            abs(beats - round(beats)) * BEAT
        }
        assertEquals(2, off.size)
        assertTrue("marks off by $off s", off.all { it < 0.02 })
        onNodeWithTag("tracks_undo").performClick()
        waitFor("one Undo takes the match back") { tracks.state.value.current?.tempo == 10_000 }
        assertEquals(2, state().current!!.marks.size)
        // The app is not closed: PcApp.close ends the Java process, and the tests after this one with it.
    }

    /** One tap on Match, with the Tempo tool, to what it says. */
    private fun Run.match() {
        onMain {
            tracks.openTempo()
            tracks.match()
        }
        waitFor("the match", 60_000) { tracks.state.value.match?.let { it.percent == null && it.said != null } == true }
        assertNull(state().problem)
    }

    /**
     * In [samples], of a track at [start], every loud hit is within 10 ms of a beat of the reference, and every soft
     * one of a half beat.
     */
    private fun assertOnTheGrid(samples: IntArray, start: Long) {
        val off = offTheGrid(samples, start)
        assertTrue("off by up to ${off.maxOf { abs(it) }} s", off.all { abs(it) < 0.01 })
    }

    /** By how many seconds each hit of [samples], of a track at [start], is beside the beat or half beat it is of. */
    private fun offTheGrid(samples: IntArray, start: Long): List<Double> {
        val first = REFERENCE_AT_MS / 1_000.0 + FIRST_BEAT
        val off = marksOf(samples).map { mark ->
            val heard = start.toDouble() / TICKS_PER_SECOND + mark.toDouble() / RATE
            val loud = (mark until mark + RATE / 100).maxOf { abs(samples[it]) } > 0.35 * 8_388_608
            val beats = (heard - first) / BEAT - if (loud) 0.0 else 0.5
            (beats - round(beats)) * BEAT
        }
        assertTrue("too few hits: ${off.size}", off.size > 20)
        return off
    }

    /** Hits of [seconds] of sound: a low one on each beat of [beat] s from [first] on, a soft high one halfway. */
    private fun hits(file: File, beat: Double, first: Double, seconds: Int) {
        val samples = DoubleArray(seconds * RATE)
        fun hit(at: Double, level: Double, hz: Double, dies: Double) {
            val from = (at * RATE).roundToInt()
            for (i in 0 until minOf((8 * dies * RATE).toInt(), samples.size - from)) {
                samples[from + i] += level * cos(2 * PI * hz * i / RATE) * exp(-i / (dies * RATE))
            }
        }
        var at = first
        while (at < seconds - 0.5) {
            hit(at, 0.42, 150.0, 0.02)
            hit(at + beat / 2, 0.27, 3_000.0, 0.008)
            at += beat
        }
        val bytes = ByteArray(samples.size * 3)
        samples.forEachIndexed { i, sample ->
            val value = (8_388_607 * sample).roundToInt()
            bytes[3 * i] = value.toByte()
            bytes[3 * i + 1] = (value shr 8).toByte()
            bytes[3 * i + 2] = (value shr 16).toByte()
        }
        file.writeBytes(header(RATE, samples.size.toLong()) + bytes)
        older(file)
    }

    /** The samples of the export of the track [id] alone. The current track stays. */
    private fun Run.alone(id: Int): IntArray {
        val current = state().currentId!!
        onMain {
            tracks.choose(id)
            tracks.setOnly(true)
        }
        val samples = samplesOf(recording(export(only = true)).file)
        onMain {
            tracks.setOnly(false)
            tracks.choose(current)
        }
        return samples
    }

    /** [samples] is the sound "beats" at [tempo]: its length, each mark at its moment, and its pitch. */
    private fun assertStretched(samples: IntArray, tempo: Int) {
        val speed = tempo / 10_000.0
        assertEquals("$tempo", (BEATS_FRAMES / speed).roundToInt(), samples.size)
        val marks = marksOf(samples)
        assertEquals("$tempo: $marks", MARKS.size, marks.size)
        MARKS.zip(marks).forEach { (at, mark) ->
            assertEquals("$tempo: $marks", frames(at) / speed, mark.toDouble(), RATE / 50.0)
        }
        // Between the first two marks, the tone alone.
        val tone = (frames(500) / speed).toInt() until (frames(1_000) / speed).toInt()
        assertEquals("$tempo: the pitch", 0.0, 1_200 * log2(hertzOf(samples, tone) / BEATS_HERTZ), 5.0)
    }

    /** Where each mark begins: the first sample above a quarter of the maximum, then none for a tenth of a second. */
    private fun marksOf(samples: IntArray): List<Int> {
        val marks = mutableListOf<Int>()
        var last = -RATE
        samples.forEachIndexed { at, sample ->
            if (abs(sample) > 8_388_608 / 5) {
                if (at - last > RATE / 10) {
                    marks.add(at)
                }
                last = at
            }
        }
        return marks
    }

    /** The pitch of a tone in [range], from where it crosses zero upwards. */
    private fun hertzOf(samples: IntArray, range: IntRange): Double {
        val crossings = range.drop(1).filter { samples[it - 1] < 0 && samples[it] >= 0 }
            .map { it - samples[it].toDouble() / (samples[it] - samples[it - 1]) }
        return (crossings.size - 1) * RATE / (crossings.last() - crossings.first())
    }

    /** A tone of [hertz] at a tenth of the maximum, with a mark of 10 ms at 0.6 of it at each of [marks], in ms. */
    private fun marked(file: File, frames: Int, hertz: Double, marks: List<Long>) {
        val bytes = ByteArray(frames * 3)
        val starts = marks.map { frames(it) }
        for (i in 0 until frames) {
            var sample = 0.1 * sin(2 * PI * hertz * i / RATE)
            if (starts.any { i >= it && i < it + RATE / 100 }) {
                // Highest at its first frame.
                sample += 0.6 * cos(2 * PI * 3_000 * i / RATE)
            }
            val value = (8_388_607 * sample).roundToInt()
            bytes[3 * i] = value.toByte()
            bytes[3 * i + 1] = (value shr 8).toByte()
            bytes[3 * i + 2] = (value shr 16).toByte()
        }
        file.writeBytes(header(RATE, frames.toLong()) + bytes)
        older(file)
    }

    /** The samples of the 500 ms from [ms]. */
    private fun part(ms: Long): IntRange = frames(ms) until frames(ms + SOUND_MS)

    /** The samples of the sound [index] of [SOUNDS]. */
    private fun sound(index: Int): IntRange = part(SOUNDS[index].first)

    /** The samples [to] of [after] are those [from] of [before], [db] louder, to 2 steps of 24 bits. */
    private fun assertLouder(what: String, before: IntArray, from: IntRange, after: IntArray, to: IntRange, db: Float) {
        val factor = 10.0.pow(db / 20.0)
        // The volumes of the window are floats: 0.01 dB of play for a sample near the maximum.
        val worst = (0 until from.count()).maxOf { abs(after[to.first + it] - factor * before[from.first + it]) }
        val largest = from.maxOf { abs(before[it]) }
        assertTrue("$what: not $db dB louder, off by $worst steps", worst <= 2 + factor * largest * 0.001)
    }

    /** The level of [range] of [samples], in dB under the maximum. */
    private fun levelDb(samples: IntArray, range: IntRange): Double =
        10 * log10(range.sumOf { samples[it].toDouble() * samples[it] } / (range.last - range.first + 1)) -
            20 * log10(8_388_608.0)

    /**
     * The sounds of [SOUNDS], each a note of [PLAYED] with two harmonics and a 10 ms attack and release, in a noise
     * 60 dB under the maximum.
     */
    private fun phrases(file: File) {
        val random = Random(8)
        val samples = DoubleArray(PHRASES_FRAMES) { 8_388.0 * (2 * random.nextDouble() - 1) }
        val length = frames(SOUND_MS)
        val ramp = RATE / 100
        SOUNDS.forEachIndexed { index, (start, peakDb) ->
            val step = 2 * PI * hertz(PLAYED[index]) / RATE
            val note = DoubleArray(length) {
                minOf(1.0, it.toDouble() / ramp, (length - it).toDouble() / ramp) *
                    (sin(step * it) + 0.5 * sin(2 * step * it) + 0.25 * sin(3 * step * it))
            }
            val scale = 8_388_607 * 10.0.pow(peakDb / 20) / note.maxOf { abs(it) }
            note.forEachIndexed { at, value -> samples[frames(start) + at] = scale * value }
        }
        val bytes = ByteArray(PHRASES_FRAMES * 3)
        samples.forEachIndexed { i, sample ->
            val value = sample.roundToInt()
            bytes[3 * i] = value.toByte()
            bytes[3 * i + 1] = (value shr 8).toByte()
            bytes[3 * i + 2] = (value shr 16).toByte()
        }
        file.writeBytes(header(RATE, PHRASES_FRAMES.toLong()) + bytes)
        older(file)
    }

    /** The [length] frames from [copy] are those from [part], but for 5 ms at each joint. */
    private fun assertCopy(what: String, samples: IntArray, part: Int, copy: Int, length: Int) {
        assertArrayEquals(
            what,
            samples.copyOfRange(part + BLEND, part + length - BLEND),
            samples.copyOfRange(copy + BLEND, copy + length - BLEND),
        )
        assertTrue("$what: silent", (copy until copy + length).any { samples[it] != 0 })
    }

    // Autotune

    @Test
    fun aMelodyIsOpenedTunedPlayedCutUndoneAndExported() {
        val folder = folder()
        val source = File(folder, "mélodie été.wav")
        melody(source, 1)
        val original = source.readBytes()
        Run(folder).use { app ->
            app.start()
            app.open("mélodie été")
            app.onMain { app.tracks.openAutotune(440f) }
            app.waitFor("the autotune") { app.tracks.state.value.current?.autotune != null }
            assertEquals(PLAYED.size, app.state().pitchMaps.values.single().notes.size)

            app.play()
            val heard = app.preview.readBytes()
            val tuned = samplesOf(app.preview)
            app.onMain { app.tracks.pause() }
            assertEquals(samplesOf(source).size, tuned.size)
            PLAYED.forEachIndexed { i, midi ->
                val played = centsFrom(samplesOf(source), i, midi)
                assertEquals("note $i as recorded", 0.0, played, 5.0)
                val off = centsFrom(tuned, i, midi.roundToInt().toDouble())
                assertEquals("note $i tuned", 0.0, off, 5.0)
            }

            // The second note is cut out: the others keep their correction.
            val cut = FrameRange(NOTE_FRAMES.toLong(), 2L * NOTE_FRAMES)
            app.onMain { app.tracks.closeAutotune() }
            app.edit(EditKind.Cut, cut)
            app.onMain {
                app.tracks.removeSelection()
                app.tracks.tap(0)
            }
            app.play()
            val shorter = samplesOf(app.preview)
            app.onMain { app.tracks.pause() }
            assertEquals(tuned.size - NOTE_FRAMES, shorter.size)
            assertArrayEquals(tuned.copyOfRange(0, NOTE_FRAMES - BLEND), shorter.copyOfRange(0, NOTE_FRAMES - BLEND))
            assertArrayEquals(
                tuned.copyOfRange(2 * NOTE_FRAMES + BLEND, tuned.size),
                shorter.copyOfRange(NOTE_FRAMES + BLEND, shorter.size),
            )

            app.onMain { app.tracks.undo() }
            app.waitFor("the undo") { app.tracks.state.value.current?.edits?.isEmpty() == true }
            val name = app.export()
            assertArrayEquals("what was heard is what is exported", heard, app.recording(name).file.readBytes())

            app.onMain { app.tracks.setAutotune(false, 440f) }
            val off = app.export()
            assertArrayEquals(samplesOf(source), samplesOf(app.recording(off).file))
        }
        assertArrayEquals(original, source.readBytes())
        assertEquals(lines.toString(), 1, lines.count { it.startsWith("tracks: notes found") })
        assertTrue(lines.toString(), lines.none { "été" in it || temporary.root.path in it })
    }

    /** Part 2: each command on a chosen note while the sound plays. */
    @Test
    fun aCommandOnNotesWhilePlayingIsHeardFromTheSamePosition() {
        val folder = folder()
        melody(File(folder, "mélodie.wav"), 1)
        Run(folder).use { app ->
            app.start()
            app.open("mélodie")
            app.onMain { app.tracks.openAutotune(440f) }
            app.waitFor("the autotune") { app.tracks.state.value.current?.autotune != null }
            // The second note alone, which is then all that is heard.
            app.onMain { app.tracks.select(noteAlone(1)) }
            app.play()
            app.onMain { app.clips.seekMs(app.clips.played, 200) }
            val position = app.state().current!!.start + ms(NOTE_FRAMES * 1000L / RATE + 200)
            app.waitFor("the cursor with the sound") { app.tracks.cursor.value == position }
            assertEquals(60.0, heardNote(app.preview, 60.0), 0.05)

            fun heardAfter(command: () -> Unit, midi: Double) {
                val plays = app.clips.plays
                app.onMain(command)
                app.waitFor("the sound again") {
                    app.clips.plays == plays + 1 && app.record.playback.state.value.playing
                }
                assertEquals("the line", position, app.cursor())
                assertEquals("the sound", 200L, app.onMain { app.clips.positionMs(app.clips.played) })
                assertTrue(app.state().playing)
                assertEquals(midi, heardNote(app.preview, midi), 0.05)
            }
            heardAfter({ app.tracks.moveNotes(2) }, 62.0)
            heardAfter({ app.tracks.originalNotes() }, PLAYED[1])
            heardAfter({ app.tracks.automaticNotes() }, 60.0)
        }
    }

    @Test
    fun notesCorrectedByHandStayThroughACutAndAreExportedUntilAutomatic() {
        val folder = folder()
        val source = File(folder, "mélodie.wav")
        melody(source, 1)
        val original = source.readBytes()
        Run(folder).use { app ->
            app.start()
            app.open("mélodie")
            app.onMain { app.tracks.openAutotune(440f) }
            app.waitFor("the autotune") { app.tracks.state.value.current?.autotune != null }
            val automatic = app.recording(app.export()).file.readBytes()

            // The second note two semitones up, the third left as played, the two others automatic.
            app.onMain {
                app.tracks.select(noteAlone(1))
                app.tracks.moveNotes(2)
                app.tracks.select(noteAlone(2))
                app.tracks.originalNotes()
                app.tracks.removeSelection()
                app.tracks.tap(0)
            }
            val places = listOf(57.0, 62.0, PLAYED[2], 64.0)
            app.play()
            val heard = app.preview.readBytes()
            val corrected = samplesOf(app.preview)
            app.onMain { app.tracks.pause() }
            places.forEachIndexed { i, midi -> assertEquals("note $i", 0.0, centsFrom(corrected, i, midi), 5.0) }
            assertArrayEquals(heard, app.recording(app.export()).file.readBytes())

            // The first note is cut away: what is left keeps its corrections.
            app.onMain { app.tracks.closeAutotune() }
            app.edit(EditKind.Cut, FrameRange(0, NOTE_FRAMES.toLong()))
            app.onMain {
                app.tracks.removeSelection()
                app.tracks.tap(app.tracks.state.value.current!!.start)
            }
            app.play()
            val shorter = samplesOf(app.preview)
            app.onMain { app.tracks.pause() }
            places.drop(1).forEachIndexed { i, midi ->
                assertEquals("note ${i + 1} after the cut", 0.0, centsFrom(shorter, i, midi), 5.0)
            }
            app.onMain { app.tracks.undo() }
            app.waitFor("the undo") { app.tracks.state.value.current?.edits?.isEmpty() == true }

            val both = FrameRange(NOTE_FRAMES.toLong(), 3L * NOTE_FRAMES)
            app.onMain {
                app.tracks.openAutotune(440f)
                app.tracks.select(both)
                app.tracks.automaticNotes()
            }
            assertEquals(emptyList<NoteFix>(), app.state().current!!.autotune!!.fixes)
            app.onMain { app.tracks.removeSelection() }
            assertArrayEquals(automatic, app.recording(app.export()).file.readBytes())

            // Undo brings the corrections back, and chooses their notes again.
            app.onMain { app.tracks.undo() }
            app.waitFor("the undo of Automatic") { app.tracks.state.value.current?.autotune?.fixes?.size == 2 }
            assertEquals(both, app.state().selection)
        }
        assertArrayEquals(original, source.readBytes())
        assertTrue(lines.toString(), lines.none { "mélodie" in it || temporary.root.path in it })
    }

    /** AC17, with a native search that is running. */
    @Test
    fun doneAndATakeGiveARunningSearchUpAndTheNextOneFindsTheNotes() {
        val folder = folder()
        val source = File(folder, "mélodie.wav")
        melody(source, LONG_MELODIES)
        val original = source.readBytes()
        Run(folder).use { app ->
            app.start()
            app.open("mélodie")
            val before = app.state().current
            fun duringASearch(what: () -> Unit) {
                app.onMain { app.tracks.openAutotune(440f) }
                app.waitFor("the search under way") {
                    // In the same turn of the main thread as the progress that was seen.
                    val running = (app.tracks.state.value.finding ?: 0) > 0
                    if (running) {
                        what()
                    }
                    running
                }
                val state = app.state()
                assertNull(state.finding)
                assertEquals(before, state.current)
                assertFalse(state.undoable)
            }

            duringASearch { app.tracks.closeAutotune() }
            duringASearch { app.record.record() }
            app.takeStarted()
            app.stopTake()
            assertEquals(before, app.state().current)
            assertTrue(app.state().pitchMaps.isEmpty())
            assertNull(app.state().problem)
            synchronized(lines) {
                assertEquals(2, lines.count { it == "tracks: the search for notes is given up" })
                assertTrue(lines.toString(), lines.none { it.startsWith("tracks: notes found") })
            }

            app.onMain { app.tracks.setAutotune(true, 440f) }
            // The whole search of minutes of sound takes as long as the machine does: what fails is one that stops.
            var percent: Int? = null
            while (app.state().current?.autotune == null) {
                app.waitFor("the autotune, after $percent %") {
                    val state = app.tracks.state.value
                    state.current?.autotune != null || state.finding != percent
                }
                percent = app.state().finding
            }
            assertEquals(PLAYED.size * LONG_MELODIES, app.state().pitchMaps.values.single().notes.size)
        }
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun closedDuringASearchTheAppEndsAndLeavesTheRecording() {
        // Plain names: the Windows launcher reads the command line in the ANSI code page.
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        val source = File(recordings, "private.wav")
        melody(source, LONG_MELODIES)
        val original = source.readBytes()

        endDuringExport("search", data, recordings, expectedStatus = 0, says = "searching")

        assertEquals(listOf("private.wav"), recordings.list()!!.sorted())
        assertArrayEquals(original, source.readBytes())
        val logged = logged(data)
        assertTrue(logged, "closed" in logged && "gave up after" !in logged)
        assertTrue(logged, "private" !in logged && recordings.path !in logged)
    }

    // Export cut short

    @Test
    fun recordDuringAnExportGivesBothTheExportAndTheTake() {
        val folder = folder()
        silence(File(folder, "old.wav"), TWO_MINUTES)
        Run(folder).use { app ->
            app.start()
            app.open("old")
            app.onMain {
                app.tracks.export("Mix", only = false)
                app.record.record()
                assertTrue(app.tracks.state.value.exporting)
                assertEquals(TakePhase.Starting, app.record.state.value.phase)
            }
            app.takeStarted()
            app.waitFor("the export written") { !app.tracks.state.value.exporting }
            assertEquals("Mix", app.state().exportedAs)
            app.stopTake()

            assertEquals(3, app.list().size)
            assertEquals(44 + TWO_MINUTES * 3, File(folder, "Mix.wav").length())
            assertTrue(app.files().toString(), app.files().all { it.endsWith(".wav") })
        }
    }

    @Test
    fun anExportThatFailsKeepsTheTracksAndExportWorksAfter() {
        val folder = twoRecordings()
        Run(folder).use { app ->
            app.start()
            app.open("guitare été")
            app.add("sax")
            val files = app.files()
            // Windows and root write all the same.
            val refused = folder.setWritable(false) && !canWriteIn(folder)
            try {
                assumeTrue("the folder cannot be made read-only", refused)
                val tracks = app.state().tracks

                app.onMain { app.tracks.export("Mix", only = false) }
                app.waitFor("the failure") { app.tracks.state.value.problem == TracksProblem.NotSaved }

                assertEquals(tracks, app.state().tracks)
                assertNull(app.state().exportedAs)
                assertTrue(app.state().canExport)
                assertEquals(files, app.files())
                assertEquals(2, app.list().size)
            } finally {
                folder.setWritable(true)
            }
            assertEquals("Mix", app.export())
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
    fun closedDuringAnExportTheRecordingIsComplete() {
        // Plain names: the Windows launcher reads the command line in the ANSI code page.
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        silence(File(recordings, "private.wav"), TWO_MINUTES)

        endDuringExport("close", data, recordings, expectedStatus = 0)

        assertEquals(listOf("Mix.wav", "private.wav"), recordings.list()!!.sorted())
        assertEquals(44 + TWO_MINUTES * 3, File(recordings, "Mix.wav").length())
        val logged = logged(data)
        assertTrue(logged, "closed" in logged && "tracks: exported" in logged)
        assertTrue(logged, "gave up" !in logged && "private" !in logged && recordings.path !in logged)
    }

    // AC20

    @Test
    fun killedDuringAnExportTheNextStartShowsNothingOfIt() {
        val data = temporary.newFolder("data")
        val recordings = temporary.newFolder("recordings")
        silence(File(recordings, "private.wav"), LONG_FRAMES)

        endDuringExport("kill", data, recordings, expectedStatus = KILLED)

        assertEquals(listOf("Mix.wav.saving", "private.wav"), recordings.list()!!.sorted())
        Run(recordings).use { app ->
            app.start()
            // Windows may free the files of an ended process a moment late: a later start is later still.
            val waitSeconds = if (System.getProperty("os.name").startsWith("Windows")) 10L else 0L
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds)
            while (app.files() != listOf("private.wav") && System.nanoTime() < deadline) {
                Thread.sleep(50)
                app.onMain { app.controllers.start() }
            }

            assertEquals(listOf("private.wav"), app.files())
            assertEquals(listOf("private"), app.list().map { it.name })
            assertNull(app.onMain { app.record.state.value.notice })
        }
    }

    /** Runs [EndedDuringExport] to its end. */
    private fun endDuringExport(
        how: String,
        data: File,
        recordings: File,
        expectedStatus: Int,
        says: String = "exporting",
    ) {
        val output = File(temporary.root, "child.txt")
        val child = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
            "-cp",
            System.getProperty("java.class.path"),
            EndedDuringExport::class.java.name,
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
        assertTrue(said, says in said)
    }

    /** The app's own wiring, not started: no window, no microphone and no sound. */
    @Test
    fun thePcAppEditsWithTheRealLibrary() {
        val data = temporary.newFolder("data")
        val recordings = File(data, "recordings").apply { mkdirs() }
        silence(File(recordings, "old.wav"), 2L * RATE)
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val controllers = app.context.controllers
        val record = controllers.record
        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 5_000_000_000
            var met = false
            while (!met) {
                assertTrue("not within 5 s: $what (${controllers.tracks.state.value})", System.nanoTime() < end)
                Thread.sleep(10)
                SwingUtilities.invokeAndWait { met = condition() }
            }
        }

        SwingUtilities.invokeAndWait { controllers.start() }
        waitFor("the list") { record.recordings.value != null }
        SwingUtilities.invokeAndWait { controllers.edit(record.recordings.value!!.single()) }
        waitFor("the track") { controllers.tracks.state.value.tracks.size == 1 }
        SwingUtilities.invokeAndWait {
            controllers.tracks.select(FrameRange(0, RATE.toLong()))
            controllers.tracks.apply(EditKind.Cut)
        }
        waitFor("the cut") { controllers.tracks.state.value.current?.edits?.size == 1 }
        SwingUtilities.invokeAndWait { controllers.tracks.export("cut", only = false) }
        waitFor("the export") { controllers.tracks.state.value.exportedAs == "cut" }

        assertEquals(44 + RATE * 3L, File(recordings, "cut.wav").length())
    }

    /** The app's own wiring, not started: its notes are found by the real library. */
    @Test
    fun thePcAppTunesWithTheRealLibrary() {
        val data = temporary.newFolder("data")
        val recordings = File(data, "recordings").apply { mkdirs() }
        melody(File(recordings, "old.wav"), 1)
        val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
        val controllers = app.context.controllers
        val record = controllers.record
        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 5_000_000_000
            var met = false
            while (!met) {
                assertTrue("not within 5 s: $what (${controllers.tracks.state.value})", System.nanoTime() < end)
                Thread.sleep(10)
                SwingUtilities.invokeAndWait { met = condition() }
            }
        }

        SwingUtilities.invokeAndWait { controllers.start() }
        waitFor("the list") { record.recordings.value != null }
        SwingUtilities.invokeAndWait { controllers.edit(record.recordings.value!!.single()) }
        waitFor("the track") { controllers.tracks.state.value.tracks.size == 1 }
        SwingUtilities.invokeAndWait { controllers.tracks.openAutotune(440f) }
        waitFor("the autotune") { controllers.tracks.state.value.current?.autotune != null }

        assertEquals(PLAYED.size, controllers.tracks.state.value.pitchMaps.values.single().notes.size)
    }

    /** The note [index] of [melody] with the silence that follows it: it alone is chosen. */
    private fun noteAlone(index: Int): FrameRange =
        FrameRange(index.toLong() * NOTE_FRAMES, (index + 1L) * NOTE_FRAMES)

    /** The MIDI number heard in [preview], which holds one note of [melody] and is near [midi]. */
    private fun heardNote(preview: File, midi: Double): Double = midi + centsFrom(samplesOf(preview), 0, midi) / 100

    /**
     * How far, in cents, the note [index] of [melody] is from [midi] in [samples]: by the lag at which the middle of
     * the note differs the least from itself, within a semitone of it.
     */
    private fun centsFrom(samples: IntArray, index: Int, midi: Double): Double {
        val from = index * NOTE_FRAMES + RATE / 10
        val window = RATE / 5
        val period = RATE / hertz(midi)
        fun difference(lag: Int): Double {
            var sum = 0.0
            for (i in from until from + window) {
                val d = (samples[i] - samples[i + lag]).toDouble()
                sum += d * d
            }
            return sum
        }
        val lags = (period / 2.0.pow(1.0 / 12)).toInt()..(period * 2.0.pow(1.0 / 12)).toInt() + 1
        val best = lags.minBy { difference(it) }
        val (before, at, after) = listOf(best - 1, best, best + 1).map { difference(it) }
        // The lowest point of the parabola through the three.
        val found = best + (before - after) / (2 * (before - 2 * at + after))
        val cents = 1200 * log2(period / found)
        assertTrue("$cents", abs(cents) < 100)
        return cents
    }

    /** The samples of a mono 24-bit file. */
    private fun samplesOf(file: File): IntArray = samplesOf(file.readBytes())

    private fun samplesOf(bytes: ByteArray): IntArray {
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

    /** A mono 24-bit recording at [RATE] whose pitch rises from 300 to 1200 Hz over its even number of [frames]. */
    private fun chirp(file: File, frames: Int) {
        val samples = ByteArray(frames * 3)
        var phase = 0.0
        for (i in 0 until frames) {
            val value = (2_000_000 * sin(phase)).roundToInt()
            samples[3 * i] = value.toByte()
            samples[3 * i + 1] = (value shr 8).toByte()
            samples[3 * i + 2] = (value shr 16).toByte()
            phase += 2 * PI * (300 + 900.0 * i / frames) / RATE
        }
        file.writeBytes(header(RATE, frames.toLong()) + samples)
        older(file)
    }

    /** [times] the four notes of [PLAYED], each of 0.5 s with two harmonics and a 10 ms attack and release. */
    private fun melody(file: File, times: Int) {
        val once = ByteArray(PLAYED.size * NOTE_FRAMES * 3)
        val length = RATE / 2
        val ramp = RATE / 100
        PLAYED.forEachIndexed { note, midi ->
            val step = 2 * PI * hertz(midi) / RATE
            for (i in 0 until length) {
                val level = minOf(1.0, i.toDouble() / ramp, (length - i).toDouble() / ramp)
                val sample = sin(step * i) + 0.5 * sin(2 * step * i) + 0.25 * sin(3 * step * i)
                val value = (1_500_000 * level * sample).roundToInt()
                val at = 3 * (note * NOTE_FRAMES + i)
                once[at] = value.toByte()
                once[at + 1] = (value shr 8).toByte()
                once[at + 2] = (value shr 16).toByte()
            }
        }
        file.outputStream().use { out ->
            out.write(header(RATE, times.toLong() * PLAYED.size * NOTE_FRAMES))
            repeat(times) { out.write(once) }
        }
        older(file)
    }

    /** Older than what is saved during the test: the list shows the newest first. */
    private fun older(file: File) {
        assertTrue(file.setLastModified(1_700_000_000_000L))
    }
}

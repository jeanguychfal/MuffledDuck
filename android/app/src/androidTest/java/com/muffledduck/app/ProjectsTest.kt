package com.muffledduck.app

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.ReadText
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.projects.TextKind
import com.muffledduck.app.record.AndroidCallMonitor
import com.muffledduck.app.record.AndroidFilePlayer
import com.muffledduck.app.record.AndroidRecordingSharer
import com.muffledduck.app.tracks.Answer
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val RATE = 48_000

/**
 * Projects on a device: the app's folders, the real library and Android's files (ADR 0015, "Tests"). The times of
 * `eightTracks...` are printed in the log.
 *
 * A test cannot kill its own process and go on. "The next start" is a second set of controllers over the same folders,
 * which knows only what is on the disk, as a new process would.
 */
@RunWith(AndroidJUnit4::class)
class ProjectsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val controllers get() = app.toolContext.controllers
    private val record get() = app.toolContext.record
    private val tracks get() = controllers.tracks
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val folder = File(app.filesDir, "recordings")
    private val projects = File(app.filesDir, "projects")
    private val safety = File(app.filesDir, "unsaved.muffledduck")

    private var filesBefore = emptySet<String>()
    private val others = mutableListOf<Other>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun onMainNow(condition: () -> Boolean): Boolean {
        var holds = false
        onMain { holds = condition() }
        return holds
    }

    /**
     * Milliseconds it took. [condition] is read on the main thread, between two pieces of the app's work: a window that
     * opens changes its state several times in one piece, and another thread can see it half done.
     */
    private fun poll(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean): Long {
        val begin = System.currentTimeMillis()
        while (!onMainNow(condition)) {
            check(System.currentTimeMillis() - begin < timeoutMs) {
                "timed out waiting for: $what (window ${tracks.state.value}, projects ${controllers.projects.state.value}, " +
                    "safety copy ${safety.length()} bytes, in front ${device.currentPackageName})"
            }
            Thread.sleep(5)
        }
        return System.currentTimeMillis() - begin
    }

    private fun state(): TracksState = tracks.state.value

    private fun closeTheWindow(controller: AppControllers) {
        val window = controller.tracks
        poll("the window at rest") {
            val s = window.state.value
            !s.exporting && !s.busy && !s.opening && !s.saving
        }
        onMain {
            window.closePicker()
            window.pause()
            window.leave()
            window.answer(Answer.Close)
        }
        poll("the window closed") { window.state.value.tracks.isEmpty() }
    }

    @Before
    fun setUp() {
        closeTheWindow(controllers)
        poll("no safety copy") { !safety.exists() }
        folder.mkdirs()
        filesBefore = folder.list().orEmpty().toSet()
    }

    @After
    fun tearDown() {
        others.forEach { it.close() }
        closeTheWindow(controllers)
        poll("no safety copy") { !safety.exists() }
        projects.deleteRecursively()
        folder.listFiles().orEmpty().filter { it.name !in filesBefore }.forEach { it.delete() }
        readTheListsAgain()
    }

    private fun readTheListsAgain() {
        onMain { controllers.start() }
        poll("the lists") {
            val names = record.recordings.value?.map { it.file.name }
            names != null && names.toSet() == folder.list().orEmpty().filter { it.endsWith(".wav") }.toSet() &&
                controllers.projects.state.value.projects?.map { it.name }?.toSet() == projects.list().orEmpty().toSet()
        }
    }

    /** A mono 24-bit recording of a square wave: not zeros, which a disk can keep without writing them. */
    private fun recording(name: String, frames: Int, inFolder: File = folder) {
        val dataSize = frames * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        val samples = ByteArray(dataSize)
        for (i in 0 until frames) {
            samples[3 * i + 2] = if (i / 120 % 2 == 0) 0x10 else 0xf0.toByte()
        }
        RandomAccessFile(File(inFolder, "$name.wav"), "rw").use {
            it.write(header.array())
            it.write(samples)
        }
    }

    private fun levelInSafetyCopy(): Int? {
        val bytes = runCatching { safety.readBytes() }.getOrNull() ?: return null
        val read = ProjectText.read(bytes, TextKind.Unsaved) as? ReadText.Read ?: return null
        return read.document.tracks.first().levelDb
    }

    private fun open(names: List<String>) {
        readTheListsAgain()
        onMain { controllers.edit(record.recordings.value!!.single { it.name == names.first() }) }
        poll("the track") { state().tracks.size == 1 }
        if (names.size > 1) {
            onMain {
                tracks.openPicker()
                names.drop(1).forEach { name -> tracks.toggle(record.recordings.value!!.single { it.name == name }) }
                tracks.addPicked()
            }
            poll("the tracks", timeoutMs = 60_000) { state().tracks.size == names.size && !state().busy }
        }
    }

    private fun askToSaveAs(name: String) {
        onMain { tracks.save() }
        poll("the dialog of the name") { state().naming != null }
        onMain { tracks.saveNamed(name) }
    }

    private fun setLevel(levelDb: Int) = onMain { tracks.setLevel(state().tracks.first().id, levelDb) }

    private fun comeBack() {
        device.executeShellCommand(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
        )
        poll("the app in front again") { device.currentPackageName == app.packageName }
    }

    /** The app's controllers, made again: what a new process has. */
    private inner class Other(recordings: File, projectsFolder: File, safetyFile: File) {
        private val thread: ExecutorService = Executors.newSingleThreadExecutor()
        private val scope = MainScope()
        lateinit var controllers: AppControllers
            private set

        init {
            val handler = Handler(Looper.getMainLooper())
            val engine = NativeTunerEngine()
            val dispatcher = thread.asCoroutineDispatcher()
            val log: (String) -> Unit = { Log.i("MuffledDuck", it) }
            onMain {
                val audio = AudioController(
                    engine, NativeAudioEngine(), scope, log = log, engineDispatcher = dispatcher,
                    postToMain = { handler.post(it) },
                )
                controllers = AppControllers(
                    audio, engine, recordings, AndroidCallMonitor(app), AndroidFilePlayer(app, log),
                    AndroidRecordingSharer(app), scope, dispatcher, { handler.post(it) }, log,
                    previewFile = File(app.cacheDir, "preview-next.wav"), trackEngine = NativeTrackEngine(),
                    projectsFolder = projectsFolder, safetyFile = safetyFile,
                )
                controllers.start()
            }
            poll("the next start") {
                controllers.record.recordings.value != null && controllers.projects.state.value.projects != null
            }
        }

        fun close() {
            onMain { controllers.tracks.pause() }
            scope.cancel()
            thread.shutdown()
        }
    }

    private fun nextStart(
        recordings: File = folder,
        projectsFolder: File = projects,
        safetyFile: File = safety,
    ): AppControllers = Other(recordings, projectsFolder, safetyFile).also { others.add(it) }.controllers

    @Test
    fun aFileIsReplacedInOneStepAndAFolderSynced() {
        val dir = File(app.filesDir, "disk-test")
        val disk = SystemDisk()
        try {
            disk.makeFolder(dir)
            val file = File(dir, "file")
            val other = File(dir, "file.saving")
            disk.write(file, "old".toByteArray())
            disk.write(other, "new".toByteArray())
            disk.sync(other)
            disk.replace(other, file)
            disk.sync(file)
            disk.syncFolder(dir)

            assertEquals("new", file.readText())
            assertEquals(listOf("file"), dir.list()!!.toList())

            val moved = File(app.filesDir, "disk-test-moved")
            disk.rename(dir, moved)
            disk.syncFolder(app.filesDir)
            assertEquals("new", File(moved, "file").readText())
            moved.deleteRecursively()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun anExistingInstallationKeepsItsRecordingsAndHasNoProject() {
        val root = File(app.cacheDir, "installed")
        try {
            val recordings = File(root, "recordings").apply { mkdirs() }
            recording("old take", RATE, recordings)
            val before = File(recordings, "old take.wav").readBytes()

            val next = nextStart(recordings, File(root, "projects"), File(root, "unsaved.muffledduck"))

            assertEquals(emptyList<Any>(), next.projects.state.value.projects)
            assertNull(next.projects.state.value.waiting)
            assertNull("the phone shows no folder", next.projects.showFolder)
            assertEquals(listOf("old take"), next.record.recordings.value!!.map { it.name })
            assertArrayEquals(before, File(recordings, "old take.wav").readBytes())
            assertEquals("nothing else is made", listOf("recordings"), root.list()!!.toList())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun aChangeThenTheEndOfTheProcessThenContinue() {
        recording("guitar", RATE)
        open(listOf("guitar"))
        askToSaveAs("Jam")
        poll("saved") { state().savedAs == "Jam" }
        assertTrue(File(projects, "Jam/project.muffledduck").isFile)

        setLevel(-6)
        // AC12 allows 2 s.
        val ms = poll("the safety copy", timeoutMs = 2_000) { levelInSafetyCopy() == -6 }
        Log.i("MuffledDuck", "projects: measured, safety copy $ms ms after a change")

        val next = nextStart()
        val waiting = next.projects.state.value.waiting
        assertNotNull("nothing offered", waiting)
        assertEquals("Jam", waiting!!.name)
        onMain { next.tracks.continueWork() }
        poll("the work back") { next.tracks.state.value.tracks.size == 1 }
        assertEquals(-6, next.tracks.state.value.tracks.single().levelDb)
        assertEquals("Jam", next.tracks.state.value.project)
        assertTrue(next.tracks.state.value.unsaved)
        closeTheWindow(next)
    }

    @Test
    fun eightTracksOfTwoMinutesAreSavedWhileTheAppIsLeftThenOpened() {
        val names = (1..8).map { "sound $it" }
        names.forEach { recording(it, 120 * RATE) }
        ActivityScenario.launch(MainActivity::class.java).use {
            open(names)

            onMain { tracks.save() }
            poll("the dialog of the name") { state().naming != null }
            val begin = System.currentTimeMillis()
            onMain { tracks.saveNamed("Measured") }
            device.pressHome()
            poll("saved, with the app left", timeoutMs = 120_000) { state().savedAs == "Measured" }
            val saveMs = System.currentTimeMillis() - begin
            assertNull(state().problem)
            assertEquals(9, File(projects, "Measured").list()!!.size)
            comeBack()

            closeTheWindow(controllers)
            val opening = System.currentTimeMillis()
            onMain { tracks.openProject("Measured") }
            poll("opened", timeoutMs = 120_000) { state().tracks.size == 8 }
            val openMs = System.currentTimeMillis() - opening

            // Changed, and the app put in the background at once.
            setLevel(-6)
            device.pressHome()
            val copyMs = poll("the safety copy", timeoutMs = 2_000) { levelInSafetyCopy() == -6 }
            comeBack()

            Log.i(
                "MuffledDuck",
                "projects: measured, 8 tracks of 2 minutes: first save $saveMs ms, open $openMs ms, " +
                    "safety copy $copyMs ms after a change and Home",
            )
        }
    }
}

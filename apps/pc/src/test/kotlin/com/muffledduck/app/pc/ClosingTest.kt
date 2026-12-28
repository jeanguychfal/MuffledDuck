package com.muffledduck.app.pc

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** With the fake engines, and a real audio-control thread. */
class ClosingTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engineThread = Executors.newSingleThreadExecutor()
    private val dispatcher = engineThread.asCoroutineDispatcher()
    private val mainScope = CoroutineScope(Dispatchers.Unconfined)
    private val tuner = FakeTunerEngine()
    private val recorder = FakeRecorderEngine()
    private val tracking = FakeTrackEngine()
    private val lines = mutableListOf<String>()
    private val audio = AudioController(
        tuner, FakeToneEngine(), mainScope, autoPoll = false, engineDispatcher = dispatcher,
    )
    private val folder by lazy { File(temporary.root, "recordings") }
    private val controllers by lazy {
        AppControllers(
            audio, recorder, folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), mainScope,
            engineDispatcher = dispatcher, postToMain = { it() }, log = ::log, trackEngine = tracking,
        )
    }
    private val record get() = controllers.record
    private val exits = AtomicInteger()
    private val ended = CountDownLatch(1)
    private var finished = false
    private val release = CountDownLatch(1)

    private fun log(line: String) {
        synchronized(lines) { lines.add(line) }
    }

    private fun closing(limitMs: Long = 4500, log: (String) -> Unit = ::log) = Closing(
        audio, controllers, engineThread,
        finish = { finished = true },
        limitMs = limitMs,
        log = log,
        exit = {
            exits.incrementAndGet()
            ended.countDown()
        },
    )

    @After
    fun stopTheThread() {
        release.countDown()
        engineThread.shutdown()
        assertTrue(engineThread.awaitTermination(10, TimeUnit.SECONDS))
    }

    /** Waits for all that was asked of the audio-control thread. */
    private fun settle() {
        engineThread.submit {}.get(5, TimeUnit.SECONDS)
    }

    private fun start() {
        audio.setForeground(true)
        audio.setMicPermission(true)
        controllers.start()
        settle()
    }

    private fun startTake() {
        record.record()
        settle()
        recorder.hear(3000)
        record.pollOnce(0)
        assertEquals(TakePhase.Recording, record.state.value.phase)
    }

    private fun closeAndWait(closing: Closing = closing()): Long {
        val begin = System.nanoTime()
        closing.close()
        assertTrue("the app did not end", ended.await(8, TimeUnit.SECONDS))
        return (System.nanoTime() - begin) / 1_000_000
    }

    private fun takes(): List<String> = folder.list().orEmpty().sorted()

    @Test
    fun aTakeIsSavedBeforeTheEnd() {
        start()
        startTake()
        closeAndWait()
        assertTrue(finished)
        assertFalse(tuner.running)
        assertEquals(1, recorder.finishes)
        assertEquals(1, takes().size)
        assertTrue(takes().single().endsWith(".wav"))
        assertTrue(lines.any { "take ended: left the app" in it })
        assertFalse(lines.any { "gave up" in it })
    }

    @Test
    fun withoutATakeItJustEnds() {
        start()
        closeAndWait()
        assertTrue(finished)
        assertFalse(tuner.running)
        assertEquals(0, recorder.finishes)
        assertTrue(takes().isEmpty())
    }

    @Test
    fun whileStartingThereIsNoTakeToSave() {
        start()
        val busy = CountDownLatch(1)
        engineThread.execute { busy.await(5, TimeUnit.SECONDS) }
        record.record()
        val closing = closing()
        closing.close()
        busy.countDown()
        assertTrue(ended.await(8, TimeUnit.SECONDS))
        assertTrue(finished)
        assertFalse(tuner.running)
        assertTrue(takes().toString(), takes().isEmpty())
    }

    @Test
    fun aBlockedEngineIsGivenUpAndTheTakeIsRecoveredLater() {
        start()
        startTake()
        engineThread.execute { release.await(30, TimeUnit.SECONDS) }
        val ms = closeAndWait()
        assertTrue("$ms ms", ms in 4500..5500)
        assertFalse(finished)
        assertEquals(listOf("closing: gave up after 4500 ms, take in progress: true"), lines.filter { "closing" in it })
        // What reached the disk is listed at the next start.
        val recovered = RecordingStore(folder, recorder::wavDurationMs).recover()
        assertEquals(1, recovered.size)
        assertEquals(3000L, recovered.single().durationMs)
        assertTrue(lines.none { recovered.single().name in it || folder.path in it })
    }

    @Test
    fun aBlockedEngineWithoutATakeSaysSo() {
        start()
        engineThread.execute { release.await(30, TimeUnit.SECONDS) }
        closeAndWait(closing(limitMs = 200))
        assertTrue(lines.any { it == "closing: gave up after 200 ms, take in progress: false" })
    }

    @Test
    fun aLogThatHangsTooDoesNotKeepTheAppOpen() {
        start()
        engineThread.execute { release.await(30, TimeUnit.SECONDS) }
        val ms = closeAndWait(closing(limitMs = 200, log = { release.await(30, TimeUnit.SECONDS) }))
        assertTrue("$ms ms", ms in 700..2000)
    }

    /** Opens a recording of 10 s and cuts 1 s of it off: what an export writes is 9 s. */
    private fun openAndCut() {
        folder.mkdirs()
        FakeRecorderEngine.writeWav(File(folder, "old.wav"), 10_000)
        start()
        controllers.tracks.open(record.recordings.value!!.single())
        settle()
        controllers.tracks.select(FrameRange(0, 48_000))
        controllers.tracks.apply(EditKind.Cut)
        settle()
        assertEquals(1, controllers.tracks.state.value.current!!.edits.size)
    }

    @Test
    fun closedDuringAnExportTheRecordingIsComplete() {
        openAndCut()
        val writing = CountDownLatch(1)
        tracking.onStep = {
            writing.countDown()
            Thread.sleep(500)
        }
        controllers.tracks.export("old edited", only = false)
        assertTrue(writing.await(5, TimeUnit.SECONDS))
        closeAndWait()
        assertTrue(finished)
        assertEquals(listOf("old edited.wav", "old.wav"), takes())
        assertEquals(9000L, recorder.wavDurationMs(File(folder, "old edited.wav")))
        assertFalse(lines.any { "gave up" in it })
    }

    /** What a killed app leaves too: the file being written, which the next start deletes without a word. */
    @Test
    fun anExportThatHangsIsGivenUpAndItsFileDeletedAtTheNextStart() {
        openAndCut()
        val writing = CountDownLatch(1)
        tracking.steps = 2
        tracking.onStep = { taken ->
            // The first step has written the file: the second hangs.
            if (taken == 1) {
                writing.countDown()
                release.await(30, TimeUnit.SECONDS)
            }
        }
        controllers.tracks.export("old edited", only = false)
        assertTrue(writing.await(5, TimeUnit.SECONDS))
        val ms = closeAndWait()
        assertTrue("$ms ms", ms in 4500..5500)
        assertEquals(listOf("old edited.wav.saving", "old.wav"), takes())
        assertEquals(emptyList<Any>(), RecordingStore(folder, recorder::wavDurationMs, ::log).recover())
        assertEquals(listOf("old.wav"), takes())
        assertTrue(lines.none { "old" in it })
    }

    @Test
    fun anExportThatFailsLeavesNothingAndTheNextOneWorks() {
        openAndCut()
        val before = controllers.tracks.state.value.tracks
        tracking.writeSucceeds = false
        controllers.tracks.export("old edited", only = false)
        settle()
        assertEquals(TracksProblem.NotSaved, controllers.tracks.state.value.problem)
        assertEquals(before, controllers.tracks.state.value.tracks)
        assertEquals(listOf("old.wav"), takes())

        tracking.writeSucceeds = true
        controllers.tracks.export("old edited", only = false)
        settle()
        assertEquals("old edited", controllers.tracks.state.value.exportedAs)
        assertEquals(listOf("old edited.wav", "old.wav"), takes())
        closeAndWait()
    }

    /** A disk that is slow to write: the app must not end before the safety copy is there. */
    @Test
    fun theSafetyCopyIsOnTheDiskBeforeTheEnd() {
        val copy = File(temporary.root, "unsaved.muffledduck")
        val real = SystemDisk()
        val slow = object : Disk by real {
            override fun write(file: File, bytes: ByteArray) {
                Thread.sleep(500)
                real.write(file, bytes)
            }
        }
        val controllers = AppControllers(
            audio, recorder, folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), mainScope,
            engineDispatcher = dispatcher, postToMain = { it() }, log = ::log, trackEngine = tracking,
            projectsFolder = File(folder, "Projects"), safetyFile = copy, disk = slow,
        )
        val record = controllers.record
        folder.mkdirs()
        FakeRecorderEngine.writeWav(File(folder, "old.wav"), 10_000)
        audio.setForeground(true)
        controllers.start()
        settle()
        controllers.tracks.open(record.recordings.value!!.single())
        settle()
        controllers.tracks.setLevel(controllers.tracks.state.value.currentId!!, -6)
        controllers.tracks.apply { select(FrameRange(0, 48_000)); apply(EditKind.Cut) }
        settle()
        var there = false
        val closing = Closing(
            audio, controllers, engineThread, finish = { there = copy.isFile }, log = ::log,
            exit = { ended.countDown() },
        )

        closing.close()

        assertTrue("the app did not end", ended.await(8, TimeUnit.SECONDS))
        assertTrue("the safety copy was not waited for", there)
    }

    @Test
    fun aSecondCallIsIgnored() {
        start()
        startTake()
        val closing = closing(limitMs = 300)
        closing.close()
        closing.close()
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        closing.close()
        Thread.sleep(1200) // past the limit: nothing more happens
        assertEquals(1, exits.get())
        assertEquals(1, recorder.finishes)
    }
}

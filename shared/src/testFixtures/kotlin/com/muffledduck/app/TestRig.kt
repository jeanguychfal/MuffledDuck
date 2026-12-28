package com.muffledduck.app

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.tracks.BeatEngine
import com.muffledduck.app.tracks.NoBeatEngine
import com.muffledduck.app.tracks.PitchEngine
import com.muffledduck.app.tracks.TrackEngine
import com.muffledduck.app.wiring.createRecordController
import java.io.File
import java.nio.file.Files
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** A thread that runs its work where it is asked: a safety copy that is written at once. */
class DirectExecutor : AbstractExecutorService() {
    override fun execute(command: Runnable) = command.run()

    override fun shutdown() {}

    override fun shutdownNow(): List<Runnable> = emptyList()

    override fun isShutdown() = false

    override fun isTerminated() = false

    override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
}

/**
 * The fake engines and the folders of one app, and [create] for the real controller on them: what the tests of the logic
 * and of the screens start from. A folder is made by [newFolder] when it is first asked for.
 */
class TestRig(
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    /** The audio-control thread of the [AudioController]. */
    audioThread: CoroutineDispatcher = Dispatchers.Unconfined,
    private val newFolder: (String) -> File = { name -> Files.createTempDirectory(name).toFile() },
) {
    val tuner = FakeTunerEngine()
    val tone = FakeToneEngine()
    val audio = AudioController(tuner, tone, scope, autoPoll = false, engineDispatcher = audioThread)
    val recorder = FakeRecorderEngine()
    val calls = FakeCallMonitor()
    val player = FakeFilePlayer()
    val sharer = FakeRecordingSharer()
    val tracking = FakeTrackEngine()
    val pitch = FakePitchEngine()
    val importing = FakeImportEngine()

    val folder: File by lazy { newFolder("recordings") }
    val preview: File by lazy { File(newFolder("cache"), "preview.wav") }
    val importCopies: File by lazy { newFolder("import") }
    val projects: File get() = File(folder, "Projects")
    val safety: File by lazy { File(newFolder("files"), "unsaved.muffledduck") }

    /** A controller, not started. [withProjects]: it has the folder of projects and the safety copy. */
    fun create(
        engineDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        importDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        postToMain: (() -> Unit) -> Unit = { it() },
        log: (String) -> Unit = {},
        withProjects: Boolean = false,
        trackEngine: TrackEngine = tracking,
        pitchEngine: PitchEngine = pitch,
        beatEngine: BeatEngine = NoBeatEngine,
        safetyThread: ExecutorService? = null,
        disk: Disk = SystemDisk(),
        showFolder: ((File) -> Unit)? = null,
    ): RecordController = createRecordController(
        audio, recorder, folder, calls, player, sharer, scope, engineDispatcher, postToMain,
        log = log, previewFile = preview,
        importEngine = importing, importCopies = importCopies, importDispatcher = importDispatcher,
        trackEngine = trackEngine, pitchEngine = pitchEngine, beatEngine = beatEngine,
        projectsFolder = projects.takeIf { withProjects },
        safetyFile = safety.takeIf { withProjects },
        safetyThread = safetyThread, disk = disk, showFolder = showFolder,
    )
}

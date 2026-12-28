package com.muffledduck.app.tracks

import com.muffledduck.app.DirectExecutor
import com.muffledduck.app.TestRig
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.SafetyCopy
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertTrue
import org.junit.rules.TemporaryFolder

/**
 * What a test of the tracks window has at hand. A test takes it by delegation, `class X : TrackWindow by window`, and
 * declares [temporary] as its rule.
 */
interface TrackWindow {
    val temporary: TemporaryFolder
    val scope: TestScope

    /** The audio-control thread. */
    val dispatcher: CoroutineDispatcher
    val audio: AudioController
    val engine: FakeTrackEngine
    val recorder: FakeRecorderEngine
    val player: FakeFilePlayer
    val pitch: FakePitchEngine
    val importing: FakeImportEngine

    /** What was logged. */
    val lines: MutableList<String>

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    val posted: MutableList<() -> Unit>
    var holdPosts: Boolean

    val folder: File
    val preview: File
    val projects: File
    val safety: File

    /** The files of the list of recordings, as last read. */
    val recordings: List<Recording>

    /** The window of the last [startApp]. */
    val tracks: TracksController
    val state: TracksState get() = tracks.state.value
    val cursor: Long get() = tracks.cursor.value
    val current: Track get() = checkNotNull(state.current) { "no track" }

    /** Sounds of 10 s in [folder], the first one the newest. */
    fun writeRecordings(vararg names: String)

    /** A start of the app on the files that are there: asked, and nothing of it has happened before [run]. */
    fun startApp(
        engineDispatcher: CoroutineDispatcher = dispatcher,
        importDispatcher: CoroutineDispatcher = dispatcher,
        withProjects: Boolean = false,
        pitchEngine: PitchEngine = pitch,
        beatEngine: BeatEngine? = null,
        disk: Disk = SystemDisk(),
        afterPost: () -> Unit = {},
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun run() = scope.runCurrent()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    fun deliverPosts() {
        holdPosts = false
        while (posted.isNotEmpty()) {
            posted.removeAt(0).invoke()
        }
        run()
    }

    fun recording(name: String): Recording = recordings.single { it.name == name }

    /** Opens [recording] as the only track, and gives its id. */
    fun openSound(recording: Recording): Int {
        tracks.open(recording)
        run()
        return current.id
    }

    /** Adds the [recordings] with the picker, and gives their ids. */
    fun addTracks(vararg recordings: Recording): List<Int> {
        tracks.openPicker()
        recordings.forEach { tracks.toggle(it) }
        tracks.addPicked()
        run()
        return state.tracks.takeLast(recordings.size).map { it.id }
    }

    fun track(id: Int): Track = state.tracks.single { it.id == id }

    fun undo() {
        tracks.undo()
        run()
    }

    fun play() {
        tracks.play()
        run()
    }
}

/** What a test of the window among the other controllers has too. */
interface AppWindow : TrackWindow {
    val controllers: AppControllers
    val record: RecordController get() = controllers.record
}

/**
 * The window alone, without a take, an import or the list of projects: the real controller with fake engines, and test
 * dispatchers for its threads. [ownAudioThread]: the audio-control thread is a dispatcher of its own, on the clock of
 * [scope]. [audioControllerOnIt]: the [AudioController] uses it too. Its start leaves out, of that of AppControllers,
 * the recovery of takes, the deletion of the preview and of the imports' copies, waitingFound, and onList and onAnswered.
 */
open class TestWindow(
    ownAudioThread: Boolean = false,
    audioControllerOnIt: Boolean = false,
) : TrackWindow {
    override val temporary = TemporaryFolder()
    override val scope = TestScope(StandardTestDispatcher())
    override val dispatcher: CoroutineDispatcher = if (ownAudioThread) {
        StandardTestDispatcher(scope.testScheduler)
    } else {
        scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    }
    protected val rig = TestRig(
        scope,
        if (audioControllerOnIt) dispatcher else Dispatchers.Unconfined,
    ) { name -> temporary.newFolder(name) }

    override val audio get() = rig.audio
    override val engine get() = rig.tracking
    override val recorder get() = rig.recorder
    override val player get() = rig.player
    override val pitch get() = rig.pitch
    override val importing get() = rig.importing
    override val folder get() = rig.folder
    override val preview get() = rig.preview
    override val projects get() = rig.projects
    override val safety get() = rig.safety

    override val lines = mutableListOf<String>()
    override val posted = mutableListOf<() -> Unit>()
    override var holdPosts = false

    /** The list at the start, and after each save. */
    private var listed = emptyList<Recording>()
    override val recordings: List<Recording> get() = listed
    override lateinit var tracks: TracksController
        protected set

    override fun writeRecordings(vararg names: String) {
        names.forEachIndexed { age, name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - age * 100_000L))
        }
    }

    override fun startApp(
        engineDispatcher: CoroutineDispatcher,
        importDispatcher: CoroutineDispatcher,
        withProjects: Boolean,
        pitchEngine: PitchEngine,
        beatEngine: BeatEngine?,
        disk: Disk,
        afterPost: () -> Unit,
    ) {
        val log: (String) -> Unit = { lines.add(it) }
        val store = RecordingStore(folder, recorder::wavDurationMs, log)
        val post = posting(afterPost)
        val files = if (withProjects) {
            ProjectFiles(
                projects,
                ProjectStore(projects, folder, true, recorder::wavDurationMs, disk, System::currentTimeMillis, log),
                SafetyCopy(safety, disk, scope, DirectExecutor(), log),
                log,
            )
        } else {
            null
        }
        tracks = TracksController(
            engine, store, preview, PlaybackController(player, audio, scope, engineDispatcher, post), scope,
            engineDispatcher, post, pitchEngine, importDispatcher, log,
            names = { listed.map { it.name } }, cancelImport = {}, onSaved = { listed = it },
            projects = files, beatEngine = beatEngine ?: NoBeatEngine,
        )
        player.durationMs = 60_000
        audio.setForeground(true)
        scope.launch(engineDispatcher) {
            val start = files?.readAtStart()
            val list = store.list()
            post {
                listed = list
                start?.let { files.started(it) }
            }
        }
    }

    protected fun posting(afterPost: () -> Unit): (() -> Unit) -> Unit = { work ->
        if (holdPosts) {
            posted.add(work)
        } else {
            work()
            afterPost()
        }
    }
}

/** The whole app around the window: all its controllers, wired as the apps have them. */
class TestAppWindow(
    ownAudioThread: Boolean = false,
    audioControllerOnIt: Boolean = false,
) : TestWindow(ownAudioThread, audioControllerOnIt), AppWindow {
    override lateinit var controllers: AppControllers
        private set
    override val recordings get() = record.recordings.value.orEmpty()

    override fun startApp(
        engineDispatcher: CoroutineDispatcher,
        importDispatcher: CoroutineDispatcher,
        withProjects: Boolean,
        pitchEngine: PitchEngine,
        beatEngine: BeatEngine?,
        disk: Disk,
        afterPost: () -> Unit,
    ) {
        controllers = rig.create(
            engineDispatcher = engineDispatcher,
            importDispatcher = importDispatcher,
            postToMain = posting(afterPost),
            log = { lines.add(it) },
            withProjects = withProjects,
            pitchEngine = pitchEngine,
            beatEngine = beatEngine ?: NoBeatEngine,
            safetyThread = DirectExecutor(),
            disk = disk,
        )
        tracks = controllers.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        controllers.start()
    }
}

/** A thread that runs on [behind]; while [held], its work waits, so that something can be done before it is. */
class Gate(private val behind: CoroutineDispatcher) : CoroutineDispatcher() {
    var held = false
    val waiting = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (held) {
            waiting.add(block)
        } else {
            behind.dispatch(context, block)
        }
    }
}

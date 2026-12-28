package com.muffledduck.app.wiring

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.RecorderEngine
import com.muffledduck.app.edit.ImportController
import com.muffledduck.app.edit.ImportEngine
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.ProjectsController
import com.muffledduck.app.projects.SafetyCopy
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.NoTrackEngine
import com.muffledduck.app.tracks.ProjectFiles
import com.muffledduck.app.tracks.BeatEngine
import com.muffledduck.app.tracks.NoBeatEngine
import com.muffledduck.app.tracks.NoPitchEngine
import com.muffledduck.app.tracks.PitchEngine
import com.muffledduck.app.tracks.TrackEngine
import com.muffledduck.app.tracks.TracksController
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The controllers of the app, created once, and what they need of each other: the features do not know this class, nor
 * each other but as docs/ARCHITECTURE.md says. The take and the playback are on the same [engineDispatcher] as [audio].
 * [engine] is the one behind the tuner: one stream, one owner. [folder] holds the recordings. [log] gets the errors of
 * the take, of the files and of the tracks. Without [importEngine] nothing can be imported; [importCopies] receives the
 * copies of the chosen files that are not local ones. Without [trackEngine] no track can be opened; [previewFile] holds
 * what the tracks play. Without [projectsFolder] there are no projects; [safetyFile] follows the work that is not saved,
 * written on [safetyThread] (one of its own if none is given). [showFolder] opens a project's folder; null on the phone,
 * whose folder of projects no one else writes in. Without [pitchEngine] no notes are found, and no track can be tuned.
 * Without [beatEngine] no beats are found, and **Match** finds no clear beat. Imports are decoded, and notes searched, on
 * [importDispatcher].
 */
class AppControllers internal constructor(
    audio: AudioController,
    engine: RecorderEngine,
    folder: File,
    calls: CallMonitor,
    player: FilePlayer,
    sharer: RecordingSharer,
    scope: CoroutineScope,
    engineDispatcher: CoroutineDispatcher,
    postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit = {},
    private val previewFile: File? = null,
    importEngine: ImportEngine = ImportEngine { _, _ -> null },
    importCopies: File? = null,
    importDispatcher: CoroutineDispatcher = Dispatchers.IO,
    trackEngine: TrackEngine = NoTrackEngine,
    projectsFolder: File? = null,
    safetyFile: File? = null,
    safetyThread: ExecutorService? = null,
    showFolder: ((File) -> Unit)? = null,
    disk: Disk = SystemDisk(),
    pitchEngine: PitchEngine = NoPitchEngine,
    beatEngine: BeatEngine = NoBeatEngine,
) {
    private val store = RecordingStore(folder, engine::wavDurationMs, log)

    private val projectFiles: ProjectFiles? = projectsFolder?.let { projects ->
        val store = ProjectStore(
            projects, folder, showFolder == null, engine::wavDurationMs, disk, System::currentTimeMillis, log,
        )
        val safety = safetyFile?.let { SafetyCopy(it, disk, scope, safetyThread ?: newSafetyThread(), log) }
        ProjectFiles(projects, store, safety, log)
    }

    val record: RecordController = RecordController(
        engine, store, calls, audio, scope, engineDispatcher, postToMain, DeviceClock(), log = log,
        playback = PlaybackController(player, audio, scope, engineDispatcher, postToMain),
        sharer = sharer,
        onTakeStarts = {
            // An import ends here, and says why.
            importer.stopForTake()
            // Its pause gives up its hold on the microphone, before the take takes its own.
            tracks.setBlocked(true)
        },
        onTakeEnds = { tracks.setBlocked(false) },
        // The recordings of the tracks keep their files.
        inUse = { it in tracks.used.value },
    )

    /** Blocked while a take runs. */
    val tracks: TracksController = TracksController(
        trackEngine, store, previewFile, record.playback, scope, engineDispatcher, postToMain, pitchEngine,
        importDispatcher, log,
        names = { record.recordings.value.orEmpty().map { it.name } },
        cancelImport = { importer.cancel() },
        onSaved = record::show,
        projects = projectFiles,
        beatEngine = beatEngine,
    )

    /** The list of projects; it does nothing without a folder of them. */
    val projects: ProjectsController = ProjectsController(
        projectFiles?.store, scope, engineDispatcher, postToMain, log,
        canChange = { canEdit() && tracks.state.value.tracks.isEmpty() },
        showFolder = showFolder,
    )

    /** Stopped by a take, and nothing is imported during one. */
    val importer: ImportController = ImportController(
        importEngine, store, importCopies, scope, engineDispatcher, importDispatcher, postToMain, log,
        blocked = { record.state.value.phase != TakePhase.Idle },
    ) { list, toOpen ->
        record.show(list)
        toOpen?.let { tracks.imported(it) }
    }

    init {
        projectFiles?.onList = { projects.changed(it) }
        projectFiles?.onAnswered = { projects.answered() }
    }

    /** Waits until the safety copy is written, [limitMs] at most. Not on the main thread. */
    fun awaitSafetyCopy(limitMs: Long): Boolean = projectFiles?.awaitWritten(limitMs) ?: true

    /**
     * At app start: deletes the previews and the imports' copies, recovers the takes, reads the safety copy, recovers
     * the projects, then shows both lists.
     */
    fun start() {
        record.start(
            first = {
                previewFile?.let {
                    if (!it.delete() && it.exists()) {
                        log("the preview cannot be deleted")
                    }
                }
                tracks.deletePreview()
                importer.deleteCopies()
            },
            then = {
                val atStart = projectFiles?.readAtStart()
                // Shown with the list of recordings, in the same post to the main thread.
                val show: () -> Unit = {
                    atStart?.let {
                        projectFiles?.started(it)
                        projects.started(it.projects, it.waiting)
                        tracks.waitingFound()
                    }
                }
                show
            },
        )
    }

    /**
     * False during a take, an import, an export or a save, while a sound is opened or an edit worked out, and while notes
     * are searched.
     */
    fun canEdit(): Boolean {
        val window = tracks.state.value
        return record.state.value.phase == TakePhase.Idle && importer.state.value.phase == ImportPhase.Idle &&
            !window.exporting && !window.saving && !window.opening && !window.busy && window.finding == null
    }

    /** Opens [recording] in the window of the tracks, which may ask first: see [TracksController.open]. Nothing if not [canEdit]. */
    fun edit(recording: Recording) {
        if (canEdit()) {
            importer.clearMessage()
            tracks.open(recording)
        }
    }

    /** False: ends the take and pauses playback, the tracks' too. Call it before [AudioController.setForeground]. */
    fun setForeground(value: Boolean) {
        if (value) {
            return
        }
        // First, as during a take the window is already paused.
        tracks.pause()
        record.setForeground(false)
        projectFiles?.flush()
    }
}

/** The one thread that writes the safety copy. It ends with the app. */
private fun newSafetyThread(): ExecutorService =
    Executors.newSingleThreadExecutor { Thread(it, "safety-copy").apply { isDaemon = true } }

/**
 * The time in the device's time zone of the moment. Clock.systemDefaultZone() would keep the zone of the app's
 * start, and name the takes in it after a change.
 */
private class DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
    override fun instant(): Instant = Instant.now()
}

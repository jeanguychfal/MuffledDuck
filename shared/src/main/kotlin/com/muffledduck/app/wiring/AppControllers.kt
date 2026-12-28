package com.muffledduck.app.wiring

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.RecorderEngine
import com.muffledduck.app.edit.ImportEngine
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.SafetyCopy
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.tracks.NoTrackEngine
import com.muffledduck.app.tracks.ProjectFiles
import com.muffledduck.app.tracks.BeatEngine
import com.muffledduck.app.tracks.NoBeatEngine
import com.muffledduck.app.tracks.NoPitchEngine
import com.muffledduck.app.tracks.PitchEngine
import com.muffledduck.app.tracks.TrackEngine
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
 * The take and the playback, on the same [engineDispatcher] as [audio]. [engine] is the one behind the tuner:
 * one stream, one owner. [folder] holds the recordings. [log] gets the errors of the take, of the files and of the
 * tracks. Without [importEngine] nothing can be imported; [importCopies] receives the copies of the chosen files that
 * are not local ones. Without [trackEngine] no track can be opened; [previewFile] holds what the tracks play.
 * Without [projectsFolder] there are no projects; [safetyFile] follows the work that is not saved, written on
 * [safetyThread] (one of its own if none is given). [showFolder] opens a project's folder; null on the phone, whose
 * folder of projects no one else writes in.
 * Without [pitchEngine] no notes are found, and no track can be tuned. Without [beatEngine] no beats are found, and
 * **Match** finds no clear beat.
 */
internal fun createRecordController(
    audio: AudioController,
    engine: RecorderEngine,
    folder: File,
    calls: CallMonitor,
    player: FilePlayer,
    sharer: RecordingSharer,
    scope: CoroutineScope,
    engineDispatcher: CoroutineDispatcher,
    postToMain: (() -> Unit) -> Unit,
    log: (String) -> Unit = {},
    previewFile: File? = null,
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
): RecordController = RecordController(
    engine,
    RecordingStore(folder, engine::wavDurationMs, log),
    calls,
    audio,
    scope,
    engineDispatcher,
    postToMain,
    DeviceClock(),
    log = log,
    playback = PlaybackController(player, audio, scope, engineDispatcher, postToMain),
    sharer = sharer,
    previewFile = previewFile,
    importEngine = importEngine,
    importCopies = importCopies,
    importDispatcher = importDispatcher,
    trackEngine = trackEngine,
    projectFiles = projectsFolder?.let { projects ->
        val store = ProjectStore(
            projects, folder, showFolder == null, engine::wavDurationMs, disk, System::currentTimeMillis, log,
        )
        val safety = safetyFile?.let { SafetyCopy(it, disk, scope, safetyThread ?: newSafetyThread(), log) }
        ProjectFiles(projects, store, safety, log)
    },
    showFolder = showFolder,
    pitchEngine = pitchEngine,
    beatEngine = beatEngine,
)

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

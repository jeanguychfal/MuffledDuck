package com.muffledduck.app

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.edit.ImportEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.NoTrackEngine
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecorderEngine
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.tracks.NoPitchEngine
import com.muffledduck.app.tracks.PitchEngine
import com.muffledduck.app.tracks.TrackEngine
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The take and the playback, on the same [engineDispatcher] as [audio]. [engine] is the one behind the tuner:
 * one stream, one owner. [folder] holds the recordings. [log] gets the errors of the take, of the files and of the
 * tracks. Without [importEngine] nothing can be imported; [importCopies] receives the copies of the chosen files that
 * are not local ones. Without [trackEngine] no track can be opened; [previewFile] holds what the tracks play.
 * Without [pitchEngine] no notes are found, and no track can be tuned.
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
    pitchEngine: PitchEngine = NoPitchEngine,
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
    pitchEngine = pitchEngine,
)

/**
 * The time in the device's time zone of the moment. Clock.systemDefaultZone() would keep the zone of the app's
 * start, and name the takes in it after a change.
 */
private class DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
    override fun instant(): Instant = Instant.now()
}

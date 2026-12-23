package com.muffledduck.app

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecorderEngine
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.RecordingStore
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/**
 * The take and the playback, on the same [engineDispatcher] as [audio]. [engine] is the one behind the tuner:
 * one stream, one owner. [folder] holds the recordings. [log] gets the errors of the take, of the files and of the
 * editor. Without [editEngine] nothing can be edited; [previewFile] holds what the editor plays.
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
    editEngine: EditEngine = EditEngine { null },
    previewFile: File? = null,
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
    editEngine = editEngine,
    previewFile = previewFile,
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

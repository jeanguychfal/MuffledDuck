package com.muffledduck.app.record

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputHold
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.edit.EditController
import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.ImportController
import com.muffledduck.app.edit.ImportEngine
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.mix.MixController
import com.muffledduck.app.mix.MixEngine
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.tracks.MixWriting
import com.muffledduck.app.tracks.Program
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.TrackEngine
import com.muffledduck.app.tracks.TracksController
import java.io.File
import java.time.Clock
import java.time.LocalDateTime
import kotlin.math.log10
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class TakePhase { Idle, Starting, Recording, Saving }

sealed interface RecordNotice {
    /** A take ended without the user; what it had is saved as [name]. */
    data class StoppedEarly(val name: String) : RecordNotice

    data object CouldNotStart : RecordNotice
}

data class RecordState(
    val phase: TakePhase = TakePhase.Idle,
    /** Whole seconds of sound kept so far. */
    val elapsedSeconds: Int = 0,
    val notice: RecordNotice? = null,
)

/** Apart from RecordState, so that 60 updates per second only redraw the meter. Null level = microphone off. */
data class LevelState(val levelDb: Float? = null, val tooLoud: Boolean = false)

/** No sound can be read or written: until the app gives a real engine. */
internal object NoTrackEngine : TrackEngine {
    override fun read(file: File, edits: List<Edit>): SoundShape? = null

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? = null
}

/**
 * The take, the level meter, the list of recordings, the notice, the [editor], the [mixer], the window of the
 * [tracks] that will replace them and the [importer]. Created once for the whole app, and given to the screens as `context.record`.
 *
 * Called on the main thread, except [pollOnce]. Every blocking call runs on [engineDispatcher] (the audio-control
 * thread, the same instance as [AudioController], so that its order replaces locks) and the outcome is posted back
 * with [postToMain]. [scope] is a main-thread scope. [clock] names the takes. Imports are decoded on
 * [importDispatcher].
 */
class RecordController(
    private val engine: RecorderEngine,
    private val store: RecordingStore,
    private val calls: CallMonitor,
    private val audio: AudioController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val clock: Clock,
    private val maxSeconds: Double = 1800.0,
    /** The wait after playback, so that the speaker is quiet. */
    private val playbackTailMs: Long = 500,
    /** One line for every take, saved or not. */
    private val log: (String) -> Unit = {},
    val playback: PlaybackController,
    val sharer: RecordingSharer,
    editEngine: EditEngine = EditEngine { null },
    /** What the editor plays when it is not the recording itself. Deleted at the start. The mix's is beside it. */
    private val previewFile: File? = null,
    importEngine: ImportEngine = ImportEngine { _, _ -> null },
    /** Where a chosen file that is not a local one is copied. Emptied at the start. */
    importCopies: File? = null,
    importDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mixEngine: MixEngine = MixEngine { _, _, _, _ -> null },
    trackEngine: TrackEngine = NoTrackEngine,
) {
    /** Why a take ends, or was never started. [words] is what its log line says. */
    private enum class End(val words: String) {
        Stop("stop"),
        LeftApp("left the app"),
        Call("call"),
        Engine("engine"),
        Slept("computer slept"),
        RefusedCall("refused: call"),
        RefusedFreeSpace("refused: free space"),
        RefusedEngine("refused: engine"),
    }

    /** One tap on Record, until it is saved or given up. */
    private class Take {
        /** Its end is decided. Written on the main thread. */
        @Volatile var ending = false

        /** The engine runs it. Written on the engine thread. */
        @Volatile var started = false

        /** Engine thread. */
        var file: RecordingStore.PendingTake? = null

        /** Poll thread. */
        var callCheckedAtNanos: Long? = null
    }

    private val _state = MutableStateFlow(RecordState())
    val state: StateFlow<RecordState> = _state.asStateFlow()

    private val _level = MutableStateFlow(LevelState())
    val level: StateFlow<LevelState> = _level.asStateFlow()

    private val _recordings = MutableStateFlow<List<Recording>?>(null)
    /** Newest first; null until read once. */
    val recordings: StateFlow<List<Recording>?> = _recordings.asStateFlow()

    /** Blocked while a take runs. */
    val editor: EditController = EditController(
        editEngine, store, previewFile, playback, scope, engineDispatcher, postToMain, log,
        onSaved = { _recordings.value = it },
    )

    /** Blocked while a take runs. */
    val mixer: MixController = MixController(
        editEngine, mixEngine, store, previewFile?.resolveSibling("mix.wav"), playback, scope, engineDispatcher,
        postToMain, log,
        onSaved = { _recordings.value = it },
    )

    /** Blocked while a take runs. No screen shows it yet. */
    val tracks: TracksController = TracksController(
        trackEngine, store, previewFile, playback, scope, engineDispatcher, postToMain, log,
        names = { _recordings.value.orEmpty().map { it.name } },
        cancelImport = { importer.cancel() },
        onSaved = { _recordings.value = it },
    )

    /** Stopped by a take; nothing is imported during one, or while a sound is open. */
    val importer: ImportController = ImportController(
        importEngine, store, importCopies, scope, engineDispatcher, importDispatcher, postToMain, log,
        blocked = { _state.value.phase != TakePhase.Idle || editor.recording.value != null },
    ) { list, toOpen ->
        _recordings.value = list
        toOpen?.let {
            mixer.hide()
            editor.open(it)
        }
    }

    /** The take in progress, if any. Written on the main thread. */
    @Volatile private var take: Take? = null
    private var tabVisible = false

    /** A notice of the recovery that came after a tap on Record, to show once the take is over. Main thread. */
    private var heldNotice: RecordNotice? = null

    // The meter, main thread.
    private var meterAtNanos = 0L
    private var loudInTake = false
    private var loudUntilNanos: Long? = null

    /** At app start: deletes the previews and the imports' copies, recovers the takes, then reads the list. */
    fun start() {
        scope.launch(engineDispatcher) {
            previewFile?.let {
                if (!it.delete() && it.exists()) {
                    log("editor: the preview cannot be deleted")
                }
            }
            mixer.deletePreview()
            tracks.deletePreview()
            importer.deleteCopies()
            val recovered = store.recover()
            val list = store.list()
            postToMain {
                _recordings.value = list
                // A take that cannot be read gets no notice.
                recovered.firstOrNull { it.durationMs != null }?.let {
                    val notice = RecordNotice.StoppedEarly(it.name)
                    if (_state.value.phase == TakePhase.Idle) {
                        _state.value = _state.value.copy(notice = notice)
                    } else {
                        heldNotice = notice
                    }
                }
            }
        }
    }

    fun record() {
        if (_state.value.phase != TakePhase.Idle) {
            return
        }
        // An import ends here, and says why.
        importer.stopForTake()
        // Before the hold too: its pause gives up its hold on the microphone, before the take takes its own.
        editor.setBlocked(true)
        mixer.setBlocked(true)
        tracks.setBlocked(true)
        val mine = Take()
        take = mine
        _state.value = RecordState(TakePhase.Starting)
        loudInTake = false
        loudUntilNanos = null
        _level.value = _level.value.copy(tooLoud = false)
        // Before the hold: closing the playback gives up a hold on the microphone.
        val wasPlaying = playback.close()
        audio.setInputHold(InputHold.KeepOpen)
        scope.launch(engineDispatcher) { startTake(mine, wasPlaying) }
    }

    fun stop() {
        val current = take ?: return
        if (_state.value.phase == TakePhase.Recording) {
            end(current, End.Stop)
        }
    }

    /** The computer slept: ends a take, saved with the notice. Nothing if there is none. The phone never calls it. */
    fun interrupt() {
        take?.let { end(it, End.Slept) }
    }

    fun dismissNotice() {
        _state.value = _state.value.copy(notice = heldNotice)
        heldNotice = null
    }

    /** False during a take, an import or a save of the editor or of the mix: nothing can then be opened in it. */
    fun canEdit(): Boolean =
        _state.value.phase == TakePhase.Idle && importer.state.value.phase == ImportPhase.Idle &&
            editor.state.value?.phase != EditPhase.Saving && !mixer.state.value.saving

    /** Opens [recording] in the editor, which may ask first: see [EditController.open]. Nothing if not [canEdit]. */
    fun edit(recording: Recording) {
        if (canEdit()) {
            mixer.hide()
            importer.clearMessage()
            editor.open(recording)
        }
    }

    fun rename(recording: Recording, newName: String) {
        changeFile(recording) { store.rename(recording, newName) }
    }

    fun delete(recording: Recording) {
        changeFile(recording) { store.delete(recording) }
    }

    /** From the shell. A rotation repeats the same value and changes nothing. */
    fun setTabVisible(visible: Boolean) {
        if (visible == tabVisible) {
            return
        }
        tabVisible = visible
        if (visible) {
            audio.setInput(InputSource.Microphone)
        } else {
            editor.pause()
            playback.pause()
        }
    }

    /** False: ends the take and pauses playback, the editor's, the mix's and the tracks' too. Call it before [AudioController.setForeground]. */
    fun setForeground(value: Boolean) {
        if (value) {
            return
        }
        // A take that is already ending keeps its notice: the user did not leave first.
        take?.takeUnless { it.ending }?.let { end(it, End.LeftApp) }
        editor.pause()
        mixer.pause()
        tracks.pause()
        playback.pause()
    }

    /** Once per display frame, off the UI thread. [nowNanos] is a monotonic time. */
    fun pollOnce(nowNanos: Long) {
        val peak = engine.takePeak()
        val current = take?.takeUnless { it.ending }
        var inCall = false
        var endedByItself = false
        var elapsedMs = 0L
        if (current != null) {
            val checked = current.callCheckedAtNanos
            if (checked == null || nowNanos - checked >= CALL_CHECK_NANOS) {
                current.callCheckedAtNanos = nowNanos
                inCall = calls.inCall()
            }
            // Before the engine runs the take, it has no time to give.
            if (current.started) {
                val elapsed = engine.takeElapsedMs()
                endedByItself = elapsed == null
                elapsedMs = elapsed ?: 0
            }
        }
        postToMain {
            updateMeter(peak, nowNanos)
            // A take that is not the current one any more has ended too.
            if (current != null && !current.ending) {
                if (inCall || endedByItself) {
                    end(current, if (inCall) End.Call else End.Engine)
                } else if (elapsedMs > 0) {
                    _state.value = _state.value.copy(
                        phase = TakePhase.Recording,
                        elapsedSeconds = (elapsedMs / 1000).toInt(),
                    )
                }
            }
        }
    }

    /** Engine thread. */
    private suspend fun startTake(mine: Take, wasPlaying: Boolean) {
        if (calls.inCall()) {
            refuse(mine, End.RefusedCall)
            return
        }
        if (store.freeBytes() < MIN_FREE_BYTES) {
            refuse(mine, End.RefusedFreeSpace)
            return
        }
        if (wasPlaying) {
            delay(playbackTailMs)
        }
        // The take may have been given up during the wait.
        if (mine.ending) {
            return
        }
        val file = store.newTake(LocalDateTime.now(clock))
        mine.file = file
        if (engine.startTake(file.partFile, maxSeconds)) {
            mine.started = true
        } else {
            refuse(mine, End.RefusedEngine)
        }
    }

    private fun refuse(mine: Take, reason: End) {
        postToMain { end(mine, reason) }
    }

    /** Main thread. The first [reason] wins. */
    private fun end(ended: Take, reason: End) {
        if (ended.ending) {
            return
        }
        ended.ending = true
        if (_state.value.phase == TakePhase.Recording) {
            _state.value = _state.value.copy(phase = TakePhase.Saving)
        }
        // Queued now, so that the take is finished before a microphone close that is asked after this.
        scope.launch(engineDispatcher) { save(ended, reason) }
    }

    /** Engine thread. */
    private fun save(ended: Take, reason: End) {
        val result = engine.finishTake()
        var saved: Recording? = null
        ended.file?.let {
            if (result == TakeResult.NoSound) {
                store.discard(it)
            } else {
                saved = store.commit(it)
            }
        }
        val freeMb = store.freeBytes() / 1_000_000
        log("take ended: ${reason.words}, result $result, saved: ${saved != null}, free: $freeMb MB")
        val list = store.list()
        postToMain {
            var notice = notice(reason, result, saved)
            if (notice == null) {
                notice = heldNotice
                heldNotice = null
            }
            _recordings.value = list
            take = null
            _state.value = RecordState(notice = notice)
            editor.setBlocked(false)
            mixer.setBlocked(false)
            tracks.setBlocked(false)
            audio.setInputHold(InputHold.None)
        }
    }

    private fun notice(reason: End, result: TakeResult, saved: Recording?): RecordNotice? = when {
        // The user left first: silence, whatever happened after. The log has it.
        reason == End.LeftApp -> null
        result == TakeResult.NoSound -> RecordNotice.CouldNotStart
        // Not renamed (recovered at the next start), or it cannot be read.
        saved?.durationMs == null -> null
        reason != End.Stop || result == TakeResult.EndedEarly -> RecordNotice.StoppedEarly(saved.name)
        else -> null
    }

    private fun changeFile(recording: Recording, change: () -> Unit) {
        // The recording open in the editor keeps its file, and so do those of the mix and of the tracks.
        val inUse = editor.recording.value?.file == recording.file || recording.file in mixer.used.value ||
            recording.file in tracks.used.value
        if (_state.value.phase != TakePhase.Idle || inUse) {
            return
        }
        if (playback.state.value.recording?.file == recording.file) {
            playback.close()
        }
        scope.launch(engineDispatcher) {
            change()
            val list = store.list()
            postToMain { _recordings.value = list }
        }
    }

    /** Main thread. */
    private fun updateMeter(peak: Float, nowNanos: Long) {
        if (peak >= TOO_LOUD_PEAK) {
            if (take?.started == true) {
                loudInTake = true
            } else {
                loudUntilNanos = nowNanos + TOO_LOUD_NANOS
            }
        }
        var levelDb: Float? = null
        if (audio.status.value.inputRunning) {
            var floorDb = MIN_DB
            _level.value.levelDb?.let {
                floorDb = it - FALL_DB_PER_SECOND * ((nowNanos - meterAtNanos) / NANOS_PER_SECOND)
            }
            levelDb = maxOf(20 * log10(peak), floorDb).coerceIn(MIN_DB, 0f)
        }
        meterAtNanos = nowNanos
        val until = loudUntilNanos
        _level.value = LevelState(levelDb, loudInTake || (until != null && nowNanos < until))
    }

    private companion object {
        const val MIN_FREE_BYTES = 50_000_000L
        const val CALL_CHECK_NANOS = 250_000_000L
        const val TOO_LOUD_PEAK = 0.999f
        const val TOO_LOUD_NANOS = 3_000_000_000L
        const val MIN_DB = -60f
        const val FALL_DB_PER_SECOND = 20f
        const val NANOS_PER_SECOND = 1e9f
    }
}

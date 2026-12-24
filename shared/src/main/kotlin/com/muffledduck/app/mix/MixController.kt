package com.muffledduck.app.mix

import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val LARGEST_SCALE = 20f
private const val LOWEST_DB = -30
private const val HIGHEST_DB = 12

/** The line across the lanes follows the sound about 30 times a second, as the editor's cursor. */
private const val LINE_PERIOD_MS = 33L

/** After a change while playing: quick taps are applied together. */
private const val RESTART_DELAY_MS = 300L

/**
 * The mix: up to [MAX_MIX_SOUNDS] recordings, their placing and levels, playback and save (ADR 0011). Created by
 * RecordController, once for the app. The recordings are never changed.
 *
 * Called on the main thread. The sounds and the files are handled on [engineDispatcher] (the audio-control thread,
 * the same instance as [playback], so that its order replaces locks) and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. A take blocks the mix ([setBlocked]): it keeps everything, and no command but
 * [pause] changes it. [previewFile] holds what is heard; null: nothing can be played. [log] takes one line for each
 * failure, never with a name or a path. [onSaved] gets the list with the new recording.
 */
class MixController(
    private val editEngine: EditEngine,
    private val engine: MixEngine,
    private val store: RecordingStore,
    private val previewFile: File?,
    private val playback: PlaybackController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val onSaved: (List<Recording>) -> Unit,
) {
    /** What is to be written: the sounds that are heard, as they were after [version] changes. */
    private class Snapshot(val version: Int, val sampleRate: Int, val parts: List<MixPart>, val names: List<String>)

    private sealed interface Outcome {
        class Done(val turnedDownDb: Int) : Outcome

        class Gone(val name: String) : Outcome

        data object NotWritten : Outcome

        data object Abandoned : Outcome
    }

    /** What the preview holds, and the sizes of its files and its own when it was written. */
    private class Preview(val version: Int, val sizes: List<Long>, val size: Long, val turnedDownDb: Int)

    private val _state = MutableStateFlow(MixState())
    val state: StateFlow<MixState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)

    /** In the mix. Apart from [state]: it changes 30 times a second, and must not redraw the lanes. */
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _shown = MutableStateFlow(false)

    /** The Edit tab shows the mix. */
    val shown: StateFlow<Boolean> = _shown.asStateFlow()

    private val _used = MutableStateFlow<Set<File>>(emptySet())

    /** The files of the mix, the one being added included. Apart from [state], for the menu of the Record tab. */
    val used: StateFlow<Set<File>> = _used.asStateFlow()

    private var lastId = 0

    /** Counts the changes. */
    private var version = 0

    /** Counts the preparations and their cancellations. */
    @Volatile private var wish = 0

    /** The player holds the preview, and is followed by [followJob]. */
    private var following = false
    private var followJob: Job? = null
    private var restartJob: Job? = null

    /** Engine thread. */
    private var preview: Preview? = null

    fun show() {
        val s = ready() ?: return
        _shown.value = true
        _state.value = s.copy(choosing = s.sounds.isEmpty(), cannotAdd = null)
    }

    /** From the list back to the mix, or from the mix to the first screen. The mix stays. */
    fun back() {
        val s = ready() ?: return
        if (s.choosing && s.sounds.isNotEmpty()) {
            _state.value = s.copy(choosing = false, cannotAdd = null)
        } else {
            _state.value = s.copy(cannotAdd = null)
            hide()
        }
    }

    /** To the list, to add a sound. */
    fun choose() {
        if (ready()?.canAdd != true) {
            return
        }
        pause()
        _state.value = _state.value.copy(choosing = true)
    }

    fun add(recording: Recording) {
        if (ready()?.canAdd != true) {
            return
        }
        pause()
        _state.value = _state.value.copy(adding = true, cannotAdd = null)
        // At once: it keeps its file while it is being read.
        _used.value = _used.value + recording.file
        scope.launch(engineDispatcher) { open(recording) }
    }

    fun remove(id: Int) {
        val index = ready()?.sounds?.indexOfFirst { it.id == id } ?: return
        if (index < 0) {
            return
        }
        pause()
        val s = _state.value
        val sounds = s.sounds.filter { it.id != id }
        change(s.copy(sounds = sounds, selectedId = sounds.getOrNull(maxOf(0, index - 1))?.id))
        if (sounds.isEmpty()) {
            _state.value = _state.value.copy(choosing = true)
            _positionMs.value = 0
            closePlayer()
            scope.launch(engineDispatcher) { deletePreview() }
        }
    }

    fun select(id: Int) {
        val s = ready() ?: return
        if (s.sounds.any { it.id == id }) {
            _state.value = s.copy(selectedId = id)
        }
    }

    /** When the finger is lifted. */
    fun moveTo(id: Int, startCs: Long) {
        alter(id) { it.copy(startCs = MixTime.placed(it, startCs)) }
    }

    fun nudge(id: Int, byCs: Long) {
        alter(id) { it.copy(startCs = MixTime.placed(it, it.startCs + byCs)) }
    }

    /** When the finger is lifted. */
    fun setLevel(id: Int, db: Int) {
        alter(id) { it.copy(levelDb = db.coerceIn(LOWEST_DB, HIGHEST_DB)) }
    }

    fun setMuted(id: Int, muted: Boolean) {
        alter(id) { it.copy(muted = muted) }
    }

    /** From the position. */
    fun play() {
        val s = ready() ?: return
        if (s.playing || !s.canPlay) {
            return
        }
        _state.value = s.copy(playing = true, problem = null)
        startPreparation()
    }

    /** Also gives up a preparation and a restart. Nothing during a save, which pauses before it starts. */
    fun pause() {
        if (!_state.value.playing) {
            return
        }
        wish++
        restartJob?.cancel()
        if (following) {
            unfollow()
            if (holdsPreview()) {
                playback.pause()
                val player = playback.state.value
                if (!player.failed) {
                    _positionMs.value = player.positionMs
                }
            }
        }
        _state.value = _state.value.copy(playing = false)
    }

    fun seekTo(positionMs: Long) {
        val s = ready() ?: return
        _positionMs.value = positionMs.coerceIn(0, s.lengthMs)
        if (following && holdsPreview()) {
            playback.seekTo(_positionMs.value)
        }
    }

    /** Writes a new recording. The mix stays. */
    fun save() {
        if (ready()?.canSave != true) {
            return
        }
        pause()
        closePlayer()
        val snapshot = snapshot()
        _state.value = _state.value.copy(saving = true, problem = null)
        scope.launch(engineDispatcher) { writeRecording(snapshot) }
    }

    /** Pauses and leaves the screen, whatever is on it. */
    internal fun hide() {
        pause()
        _shown.value = false
    }

    /** While blocked, playback is paused and no other command works. Set by RecordController. */
    internal fun setBlocked(value: Boolean) {
        if (value) {
            pause()
        }
        _state.value = _state.value.copy(blocked = value)
    }

    /** audio-control thread. */
    internal fun deletePreview() {
        preview = null
        previewFile?.let { delete(it) }
    }

    private fun ready(): MixState? = _state.value.takeIf { it.ready }

    private fun filesOf(sounds: List<MixSound>): Set<File> = sounds.map { it.recording.file }.toSet()

    private fun alter(id: Int, alteration: (MixSound) -> MixSound) {
        val s = ready() ?: return
        val sound = s.sounds.find { it.id == id } ?: return
        val altered = alteration(sound)
        if (altered == sound) {
            return
        }
        change(s.copy(sounds = s.sounds.map { if (it.id == id) altered else it }))
    }

    /** [changed] is what is heard and saved from now on. While playing, it is heard after a short silence. */
    private fun change(changed: MixState) {
        version++
        _state.value = changed.copy(unsaved = true, savedAs = null, turnedDownDb = 0, problem = null)
        _used.value = filesOf(changed.sounds)
        if (changed.lengthMs == 0L) {
            pause()
        }
        forgetPositionPastTheEnd()
        if (_state.value.playing) {
            // A preparation under way is of the sounds as they were.
            wish++
            restartJob?.cancel()
            restartJob = scope.launch {
                delay(RESTART_DELAY_MS)
                restart()
            }
        }
    }

    private fun restart() {
        // The old sound may have ended or been stopped, and not been noticed yet.
        follow()
        if (!_state.value.playing) {
            return
        }
        if (following) {
            unfollow()
            playback.pause()
            _positionMs.value = playback.state.value.positionMs
        }
        forgetPositionPastTheEnd()
        startPreparation()
    }

    private fun forgetPositionPastTheEnd() {
        if (_positionMs.value > _state.value.lengthMs) {
            _positionMs.value = 0
        }
    }

    /** Engine thread. */
    private fun open(recording: Recording) {
        val session = editEngine.open(recording.file)
        val peaks = session?.peaks()
        val sampleRate = session?.sampleRate ?: 0
        val numFrames = session?.numFrames ?: 0
        session?.close()
        if (peaks == null) {
            log("mix: a recording cannot be added")
            postToMain {
                // The same recording may be in the mix already.
                _used.value = filesOf(_state.value.sounds)
                _state.value = _state.value.copy(adding = false, cannotAdd = recording)
            }
            return
        }
        var loudest = 0f
        for (peak in peaks) {
            loudest = maxOf(loudest, peak)
        }
        val scale = minOf(LARGEST_SCALE, 1f / loudest)
        postToMain {
            val sound = MixSound(++lastId, recording, sampleRate, numFrames, peaks, scale)
            val s = _state.value
            change(s.copy(sounds = s.sounds + sound, selectedId = sound.id, adding = false, choosing = false))
        }
    }

    private fun snapshot(): Snapshot {
        val s = _state.value
        val rate = s.sampleRate
        val heard = s.sounds.filterNot { it.muted }
        val parts = heard.map {
            MixPart(it.recording.file, it.sampleRate, it.numFrames, MixTime.frames(it.startCs, rate), it.levelDb)
        }
        return Snapshot(version, rate, parts, heard.map { it.recording.name })
    }

    /** Writes the preview if it is not there yet, then plays it. The state already says "playing". */
    private fun startPreparation() {
        val snapshot = snapshot()
        closePlayer()
        val target = previewFile
        if (target == null) {
            cannotPlay()
            return
        }
        val mine = ++wish
        scope.launch(engineDispatcher) {
            val outcome = prepare(snapshot, target) { mine == wish }
            val size = if (outcome is Outcome.Done) target.length() else 0
            postToMain {
                if (mine == wish) {
                    when (outcome) {
                        is Outcome.Done -> {
                            _state.value = _state.value.copy(turnedDownDb = outcome.turnedDownDb)
                            startPlayer(Recording("Mix", target, size, _state.value.lengthMs))
                        }
                        is Outcome.Gone -> stopWith(MixProblem.SoundGone(outcome.name))
                        Outcome.NotWritten -> cannotPlay()
                        Outcome.Abandoned -> {}
                    }
                }
            }
        }
    }

    /** Engine thread. A preview that is not complete is deleted. */
    private fun prepare(snapshot: Snapshot, target: File, wanted: () -> Boolean): Outcome {
        if (!wanted()) {
            return Outcome.Abandoned
        }
        val sizes = snapshot.parts.map { it.file.length() }
        val there = preview
        // A missing file has a length of 0, which no file of a sound has.
        if (there != null && there.version == snapshot.version && there.sizes == sizes && target.length() == there.size) {
            return Outcome.Done(there.turnedDownDb)
        }
        preview = null
        val outcome = write(snapshot, target, durable = false, wanted)
        when (outcome) {
            is Outcome.Done -> preview = Preview(snapshot.version, sizes, target.length(), outcome.turnedDownDb)
            else -> {}
        }
        if (outcome !is Outcome.Done) {
            delete(target)
        }
        return outcome
    }

    /** Engine thread. By steps, as long as [wanted]. */
    private fun write(snapshot: Snapshot, target: File, durable: Boolean, wanted: () -> Boolean): Outcome {
        val writing = engine.open(snapshot.parts, snapshot.sampleRate, target, durable) ?: return Outcome.NotWritten
        // Closed whatever happens: the target is deleted or renamed next.
        try {
            var step = MixStep.More
            while (step == MixStep.More && wanted()) {
                step = writing.step()
            }
            return when (step) {
                MixStep.More -> Outcome.Abandoned
                MixStep.Done -> Outcome.Done(ceil(writing.turnedDownDb).toInt())
                MixStep.SoundGone -> {
                    log("mix: a sound cannot be read")
                    Outcome.Gone(snapshot.names[writing.goneIndex])
                }
                MixStep.NotWritten -> Outcome.NotWritten
            }
        } finally {
            writing.close()
        }
    }

    /** Engine thread. Never abandoned. The partial file is removed if it fails. */
    private fun writeRecording(snapshot: Snapshot) {
        val startedAtNanos = System.nanoTime()
        val take = store.newMix()
        val outcome = write(snapshot, take.partFile, durable = true) { true }
        val saved = if (outcome is Outcome.Done) store.commit(take) else null
        val turnedDownDb = (outcome as? Outcome.Done)?.turnedDownDb ?: 0
        if (saved == null) {
            store.discard(take)
            log("mix: not saved, free: ${store.freeBytes() / 1_000_000} MB")
        } else {
            val ms = (System.nanoTime() - startedAtNanos) / 1_000_000
            log("mix: saved in $ms ms, sounds: ${snapshot.parts.size}, turned down: $turnedDownDb dB")
        }
        val list = store.list()
        postToMain {
            val s = _state.value
            if (saved != null) {
                onSaved(list)
                _state.value = s.copy(saving = false, unsaved = false, savedAs = saved.name, turnedDownDb = turnedDownDb)
            } else {
                val problem = if (outcome is Outcome.Gone) MixProblem.SoundGone(outcome.name) else MixProblem.NotSaved
                _state.value = s.copy(saving = false, problem = problem)
            }
        }
    }

    private fun startPlayer(recording: Recording) {
        playback.play(recording, LINE_PERIOD_MS)
        playback.seekTo(_positionMs.value)
        // Only now: until here, the player's position is not yet the one asked for.
        following = true
        followJob?.cancel()
        followJob = scope.launch { playback.state.collect { follow() } }
    }

    private fun unfollow() {
        following = false
        followJob?.cancel()
        followJob = null
    }

    /** Keeps the position and the button with the player. */
    private fun follow() {
        if (!following) {
            return
        }
        val player = playback.state.value
        if (!holdsPreview()) {
            stop()
        } else if (player.failed) {
            cannotPlay()
        } else {
            _positionMs.value = player.positionMs
            if (!player.playing) {
                stop()
            }
        }
    }

    /** The sound has ended or was stopped by something else. */
    private fun stop() {
        unfollow()
        restartJob?.cancel()
        _state.value = _state.value.copy(playing = false)
    }

    private fun stopWith(problem: MixProblem) {
        stop()
        _state.value = _state.value.copy(problem = problem)
    }

    private fun cannotPlay() {
        log("mix: cannot be played")
        stopWith(MixProblem.CannotPlay)
    }

    private fun holdsPreview(): Boolean = previewFile != null && playback.state.value.recording?.file == previewFile

    /** Closes the playback if the player holds the preview; never what something else plays. */
    private fun closePlayer() {
        if (holdsPreview()) {
            playback.close()
        }
    }

    private fun delete(file: File) {
        if (!file.delete() && file.exists()) {
            log("mix: a temporary file cannot be deleted")
        }
    }
}

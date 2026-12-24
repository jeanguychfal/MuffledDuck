package com.muffledduck.app.edit

import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val LARGEST_SCALE = 20f

/** The cursor follows the sound about 30 times a second: the list's 10 would make it jump when zoomed in. */
private const val CURSOR_PERIOD_MS = 33L

/**
 * The editor of one recording at a time: cursor, selection, playback, undo, save and leaving (ADR 0009). Created by
 * RecordController, once for the app.
 *
 * Called on the main thread. The sound and the files are handled on [engineDispatcher] (the audio-control thread, the
 * same instance as [playback], so that its order replaces locks) and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. Outcomes of an editor closed meanwhile are recognized by a number and ignored.
 * A take blocks the editor ([setBlocked]): it keeps everything, and no command changes it (ADR 0010).
 * [previewFile] holds what is heard when it is not the recording itself; null: that cannot be played. [log] takes one
 * line for each failure, never with a name or a path. [onSaved] gets the list with the new recording.
 */
class EditController(
    private val engine: EditEngine,
    private val store: RecordingStore,
    private val previewFile: File?,
    private val playback: PlaybackController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val onSaved: (List<Recording>) -> Unit,
) {
    /** One opened recording. */
    private class Opened(val number: Int, val recording: Recording) {
        /** Engine thread. */
        var session: EditSession? = null
    }

    /** What is given to the player: [range] of the sound as it was after [version] changes, at position 0 of [file]. */
    private data class Part(val version: Int, val range: FrameRange, val file: File)

    private val _state = MutableStateFlow<EditState?>(null)

    /** Null: the list is shown. */
    val state: StateFlow<EditState?> = _state.asStateFlow()

    private val _isOpen = MutableStateFlow(false)

    /** Apart from [state], so that the shell is not redrawn with the cursor. */
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    private val _recording = MutableStateFlow<Recording?>(null)

    /** The open recording, or null. */
    val recording: StateFlow<Recording?> = _recording.asStateFlow()

    /** A take runs. Apart from [state], which may be null. */
    private var blocked = false

    /** Asked for while the open one had edits: opened if they are discarded. */
    private var requested: Recording? = null

    private var number = 0
    private var current: Opened? = null
    private var playbackJob: Job? = null

    /** The selection of each edit, the last one on top. */
    private val selections = ArrayDeque<FrameRange?>()

    /** Counts the edits and undos. */
    private var version = 0

    // Playback: a part is being written, or is in the player and followed.
    private var preparing: Part? = null
    private var opened: Part? = null
    private var following = false

    /** Counts the preparations and their cancellations. */
    private var wish = 0

    /** While blocked, playback is paused, the question is closed, and no command works. Set by RecordController. */
    internal fun setBlocked(value: Boolean) {
        blocked = value
        if (value) {
            pause()
            requested = null
        }
        val s = _state.value ?: return
        _state.value = s.copy(blocked = value, askingToDiscard = s.askingToDiscard && !value)
    }

    /**
     * Opens [recording] in place of the open one, if there is one. If that one has edits, or one being worked out, it
     * asks first and opens [recording] once they are discarded. Nothing if [recording] is open already, during a take
     * or during a save. The playback of the list goes on.
     */
    fun open(recording: Recording) {
        if (blocked) {
            return
        }
        val s = _state.value
        if (s != null) {
            if (current?.recording?.file == recording.file || s.phase == EditPhase.Saving) {
                return
            }
            if (s.edits > 0 || s.busy) {
                requested = recording
                _state.value = s.copy(askingToDiscard = true)
                return
            }
            close()
        }
        val mine = Opened(++number, recording)
        current = mine
        selections.clear()
        version = 0
        _state.value = EditState(
            name = recording.name,
            sampleRate = 0,
            numFrames = 0,
            minFrames = 0,
            peaks = FloatArray(0),
            scale = 1f,
            cursor = 0,
            selection = null,
            view = FrameRange(0, 0),
            edits = 0,
            busy = false,
            playing = false,
            problem = null,
            askingToDiscard = false,
        )
        _isOpen.value = true
        _recording.value = recording
        playbackJob = scope.launch { playback.state.collect { followPlayback() } }
        scope.launch(engineDispatcher) { load(mine) }
    }

    /** Asks first if there are edits, or one is being worked out; does nothing while saving. */
    fun leave() {
        val s = _state.value ?: return
        if (blocked || s.phase == EditPhase.Saving) {
            return
        }
        requested = null
        if (s.edits > 0 || s.busy) {
            _state.value = s.copy(askingToDiscard = true)
        } else {
            close()
        }
    }

    fun cancelLeaving() {
        val s = _state.value ?: return
        requested = null
        _state.value = s.copy(askingToDiscard = false)
    }

    /** Closes the editor, then opens the recording that was asked for, if any. */
    fun discard() {
        val s = _state.value ?: return
        if (blocked || s.phase == EditPhase.Saving) {
            return
        }
        val next = requested
        close()
        next?.let(::open)
    }

    /** Moves the cursor; outside the selection, it also removes it. Playback goes on from there. */
    fun tap(frame: Long) {
        val s = ready() ?: return
        val cursor = frame.coerceIn(0, s.numFrames)
        val kept = s.selection?.takeIf { cursor >= it.first && cursor < it.end }
        val removed = s.selection != null && kept == null
        _state.value = s.copy(cursor = cursor, selection = kept)
        if (!s.playing) {
            return
        }
        val part = preparing ?: opened ?: return
        if (!removed && cursor >= part.range.first && cursor <= part.range.end) {
            // While preparing, the cursor is read when the sound is ready.
            if (preparing == null) {
                playback.seekTo(millis(cursor - part.range.first, s.sampleRate))
                _state.value = _state.value?.copy(cursor = cursor)
            }
        } else {
            startPlayback()
        }
    }

    /** [range] is already within the rules of [Selections]. */
    fun select(range: FrameRange) {
        val s = ready() ?: return
        if (range.first < 0 || range.end > s.numFrames || range.end - range.first < s.minFrames) {
            return
        }
        pause()
        _state.value = _state.value?.copy(selection = range, cursor = range.first, problem = null)
    }

    fun removeSelection() {
        if (ready()?.selection == null) {
            return
        }
        pause()
        _state.value = _state.value?.copy(selection = null)
    }

    fun show(view: FrameRange) {
        val s = ready() ?: return
        val shortest = minOf(s.sampleRate.toLong(), s.numFrames)
        val length = (view.end - view.first).coerceIn(shortest, s.numFrames)
        _state.value = s.copy(view = Viewport.moveTo(FrameRange(0, length), view.first, s.numFrames))
    }

    /** The selection, or from the cursor to the end. */
    fun play() {
        val s = ready() ?: return
        if (s.playing) {
            return
        }
        // From the cursor, or the selection's start if the cursor is not in it; the view shows where that is.
        val cursor = startIn(s.selection ?: FrameRange(0, s.numFrames), s.cursor)
        val view = Viewport.showing(s.view, cursor, s.numFrames)
        _state.value = s.copy(playing = true, problem = null, cursor = cursor, view = view)
        startPlayback()
    }

    /** Also cancels a playback being prepared. */
    fun pause() {
        val s = _state.value ?: return
        if (!s.playing) {
            return
        }
        cancelPreparation()
        var cursor = s.cursor
        val part = opened
        if (following && part != null) {
            following = false
            playback.pause()
            val player = playback.state.value
            if (player.recording?.file == part.file && !player.failed) {
                cursor = frameAt(part, player.positionMs, s.sampleRate)
            }
        }
        _state.value = s.copy(playing = false, cursor = cursor)
    }

    fun apply(kind: EditKind) {
        val s = ready() ?: return
        val selection = s.selection ?: return
        val allowed = when (kind) {
            EditKind.Trim -> s.canTrim
            EditKind.Cut -> s.canCut
            EditKind.FadeIn, EditKind.FadeOut -> s.canFade
        }
        if (!allowed) {
            return
        }
        change({ it.apply(kind, selection) }) { before, peaks, numFrames ->
            selections.addLast(selection)
            val cursor = when (kind) {
                EditKind.Trim -> 0L
                // 1 s before the joint, so that play lets the user hear it.
                EditKind.Cut -> maxOf(0L, selection.first - before.sampleRate)
                EditKind.FadeIn, EditKind.FadeOut -> selection.first
            }
            before.copy(
                peaks = peaks,
                numFrames = numFrames,
                cursor = cursor,
                selection = selection.takeIf { kind == EditKind.FadeIn || kind == EditKind.FadeOut },
                view = if (kind == EditKind.Trim) FrameRange(0, numFrames) else viewAfter(before, cursor, numFrames),
            )
        }
    }

    /** Takes back the last edit, and gives back the selection it used. */
    fun undo() {
        val s = ready() ?: return
        if (!s.canUndo) {
            return
        }
        change({ it.undo() }) { before, peaks, numFrames ->
            val selection = selections.removeLast()
            val cursor = selection?.first ?: 0
            before.copy(
                peaks = peaks,
                numFrames = numFrames,
                cursor = cursor,
                selection = selection,
                view = viewAfter(before, cursor, numFrames),
            )
        }
    }

    /** Writes a new recording and closes the editor. */
    fun save() {
        val mine = current ?: return
        if (_state.value?.canSave != true) {
            return
        }
        pause()
        // Forgotten here: what the list plays during the save is not the editor's to close when it ends.
        releasePlayback()
        val s = _state.value ?: return
        _state.value = s.copy(phase = EditPhase.Saving, busy = true, problem = null)
        scope.launch(engineDispatcher) { writeRecording(mine, s.edits) }
    }

    private fun ready(): EditState? = _state.value?.takeIf { it.phase == EditPhase.Ready && !it.busy && !it.blocked }

    /** Closes the playback if the player holds what the editor opened, and not something the list plays. */
    private fun releasePlayback() {
        val part = opened ?: return
        opened = null
        if (playback.state.value.recording?.file == part.file) {
            playback.close()
        }
    }

    /** Engine thread. */
    private fun load(mine: Opened) {
        val session = engine.open(mine.recording.file)
        val peaks = session?.peaks()
        if (session == null || peaks == null) {
            session?.close()
            log("editor: a recording cannot be opened")
            postToMain {
                if (mine.number == number) {
                    _state.value = _state.value?.copy(phase = EditPhase.Unavailable)
                }
            }
            return
        }
        mine.session = session
        val sampleRate = session.sampleRate
        val numFrames = session.numFrames
        val minFrames = session.minFrames
        var loudest = 0f
        for (peak in peaks) {
            loudest = maxOf(loudest, peak)
        }
        postToMain {
            if (mine.number == number) {
                _state.value = _state.value?.copy(
                    phase = EditPhase.Ready,
                    sampleRate = sampleRate,
                    numFrames = numFrames,
                    minFrames = minFrames,
                    peaks = peaks,
                    scale = minOf(LARGEST_SCALE, 1f / loudest),
                    view = FrameRange(0, numFrames),
                )
            }
        }
    }

    private fun close() {
        val mine = current ?: return
        cancelPreparation()
        following = false
        releasePlayback()
        current = null
        requested = null
        number++
        playbackJob?.cancel()
        playbackJob = null
        _state.value = null
        _isOpen.value = false
        _recording.value = null
        // After whatever was asked of the audio-control thread for this recording.
        scope.launch(engineDispatcher) {
            mine.session?.close()
            mine.session = null
            previewFile?.let {
                if (!it.delete() && it.exists()) {
                    log("editor: the preview cannot be deleted")
                }
            }
        }
    }

    /** An edit or an undo: [work] on the engine thread, then [result] makes the new state from the one before. */
    private fun change(
        work: (EditSession) -> FloatArray?,
        result: (before: EditState, peaks: FloatArray, numFrames: Long) -> EditState,
    ) {
        val mine = current ?: return
        pause()
        val s = _state.value ?: return
        _state.value = s.copy(busy = true, problem = s.problem.takeIf { it != EditProblem.NotSaved })
        scope.launch(engineDispatcher) {
            val session = mine.session ?: return@launch
            val peaks = work(session)
            val numFrames = session.numFrames
            postToMain {
                val before = _state.value
                if (mine.number == number && before != null) {
                    if (peaks == null) {
                        log("editor: an edit or an undo failed")
                        _state.value = before.copy(busy = false)
                    } else {
                        version++
                        val after = result(before, peaks, numFrames)
                        _state.value = after.copy(busy = false, edits = selections.size)
                    }
                }
            }
        }
    }

    /** A whole view stays whole; another keeps its start and length, then moves to the cursor if it is outside. */
    private fun viewAfter(before: EditState, cursor: Long, numFrames: Long): FrameRange {
        if (before.view == FrameRange(0, before.numFrames)) {
            return FrameRange(0, numFrames)
        }
        val shortest = minOf(before.sampleRate.toLong(), numFrames)
        val length = (before.view.end - before.view.first).coerceIn(shortest, numFrames)
        val view = Viewport.moveTo(FrameRange(0, length), before.view.first, numFrames)
        return Viewport.showing(view, cursor, numFrames)
    }

    /** Engine thread. The partial file is removed if a step fails. */
    private fun writeRecording(mine: Opened, edits: Int) {
        val startedAtNanos = System.nanoTime()
        val session = mine.session ?: return
        val take = store.newEdit(mine.recording.name)
        var saved: Recording? = null
        if (session.write(FrameRange(0, session.numFrames), take.partFile, durable = true)) {
            saved = store.commit(take)
        }
        if (saved == null) {
            store.discard(take)
            log("editor: not saved, free: ${store.freeBytes() / 1_000_000} MB")
        } else {
            log("editor: saved in ${(System.nanoTime() - startedAtNanos) / 1_000_000} ms, edits: $edits")
        }
        val list = store.list()
        val done = saved != null
        postToMain {
            if (done) {
                onSaved(list)
            }
            // Still the same editor: it cannot be closed while saving.
            if (done) {
                close()
            } else {
                _state.value = _state.value?.copy(
                    phase = EditPhase.Ready, busy = false, problem = EditProblem.NotSaved,
                )
            }
        }
    }

    private fun cancelPreparation() {
        wish++
        preparing = null
    }

    /** Plays what the cursor and the selection ask for now. The state already says "playing". */
    private fun startPlayback() {
        val mine = current ?: return
        val s = _state.value ?: return
        cancelPreparation()
        following = false
        val range = s.selection ?: FrameRange(0, s.numFrames)
        _state.value = s.copy(cursor = startIn(range, s.cursor))
        // Neither edited nor cut to a selection: the recording itself, at once.
        val original = s.selection == null && s.edits == 0
        val file = if (original) mine.recording.file else previewFile
        if (file == null) {
            cannotPlay()
            return
        }
        val part = Part(version, range, file)
        val player = playback.state.value
        val open = player.recording
        if (part == opened && open != null && open.file == file && !player.failed) {
            startPlayer(open, part)
            return
        }
        opened = null
        playback.close()
        if (original) {
            startPlayer(mine.recording, part)
            return
        }
        preparing = part
        val myWish = wish
        scope.launch(engineDispatcher) {
            val written = mine.session?.write(range, part.file, durable = false) == true
            val size = if (written) part.file.length() else 0
            postToMain {
                if (myWish == wish) {
                    preparing = null
                    if (written) {
                        val ms = millis(range.end - range.first, s.sampleRate)
                        startPlayer(Recording(s.name, part.file, size, ms), part)
                    } else {
                        cannotPlay()
                    }
                }
            }
        }
    }

    /** Where playing [range] starts: at the [cursor] if it is inside, otherwise at its start. */
    private fun startIn(range: FrameRange, cursor: Long): Long =
        if (cursor >= range.first && cursor < range.end) cursor else range.first

    private fun startPlayer(recording: Recording, part: Part) {
        val s = _state.value ?: return
        opened = part
        val positionMs = millis(startIn(part.range, s.cursor) - part.range.first, s.sampleRate)
        if (playback.state.value.recording?.file == part.file) {
            playback.seekTo(positionMs)
            playback.play(recording, CURSOR_PERIOD_MS)
        } else {
            playback.play(recording, CURSOR_PERIOD_MS)
            playback.seekTo(positionMs)
        }
        // Only now: until here, the player's position is not yet the one asked for.
        following = true
        followPlayback()
    }

    /** Keeps the cursor and the button with the player. */
    private fun followPlayback() {
        val part = opened ?: return
        val s = _state.value ?: return
        if (!following) {
            return
        }
        val player = playback.state.value
        if (player.recording?.file != part.file) {
            following = false
            _state.value = s.copy(playing = false)
            return
        }
        if (player.failed) {
            cannotPlay()
            return
        }
        val cursor = frameAt(part, player.positionMs, s.sampleRate)
        // The view moves on when the cursor leaves it, not when the user has scrolled away from it.
        val leaves = player.playing && s.cursor in s.view.first..s.view.end
        val view = if (leaves) Viewport.following(s.view, cursor, s.numFrames) else s.view
        following = player.playing
        _state.value = s.copy(cursor = cursor, playing = player.playing, view = view)
    }

    private fun cannotPlay() {
        // [opened] stays: a player that failed is still the editor's to close.
        following = false
        log("editor: cannot be played")
        _state.value = _state.value?.copy(playing = false, problem = EditProblem.CannotPlay)
    }

    private fun millis(frames: Long, sampleRate: Int): Long = frames * 1000 / sampleRate

    private fun frameAt(part: Part, positionMs: Long, sampleRate: Int): Long =
        (part.range.first + positionMs * sampleRate / 1000).coerceIn(part.range.first, part.range.end)
}

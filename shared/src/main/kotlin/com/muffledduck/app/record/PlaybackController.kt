package com.muffledduck.app.record

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputHold
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The recording being played or paused, if any. */
data class PlaybackState(
    val recording: Recording? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** It cannot be played now: damaged file, or audio focus refused (a call). */
    val failed: Boolean = false,
)

/**
 * Plays one recording at a time, with the microphone closed while it plays. It never resumes by itself.
 *
 * Called on the main thread. Opening a file runs on [engineDispatcher] (the audio-control thread, the same
 * instance as [AudioController], so the microphone is closed first) and the outcome is posted back with
 * [postToMain]. [scope] is a main-thread scope.
 */
class PlaybackController(
    private val player: FilePlayer,
    private val audio: AudioController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
) {
    private val _state = MutableStateFlow(PlaybackState())

    /** While playing, the position is updated as often as the last [play] asked. */
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    /** Counts the files asked for and the closes, so that what arrives for an earlier one is recognized. */
    private var request = 0
    private var opening = false
    private var micClosed = false
    private var positionJob: Job? = null
    private var positionPeriodMs = LIST_PERIOD_MS

    /**
     * Plays [recording] from where it was paused, or from the start if it was not the open one. Its position is then
     * updated every [positionPeriodMs]: 10 times a second by default, enough for the slider of the list.
     */
    fun play(recording: Recording, positionPeriodMs: Long = LIST_PERIOD_MS) {
        this.positionPeriodMs = positionPeriodMs
        val current = _state.value
        if (current.recording?.file == recording.file && !current.failed) {
            if (current.playing) {
                return
            }
            closeMic()
            _state.value = current.copy(playing = true)
            if (!opening) {
                startPlayer()
            }
        } else {
            openAndPlay(recording)
        }
    }

    fun pause() {
        val current = _state.value
        if (!current.playing) {
            return
        }
        stopPositionUpdates()
        var positionMs = current.positionMs
        if (!opening) {
            player.pause()
            positionMs = player.positionMs
        }
        _state.value = current.copy(playing = false, positionMs = positionMs)
        releaseMic()
    }

    /** The file asked for is not open yet: nothing is heard, though [PlaybackState.playing] is set. */
    val isOpening: Boolean get() = opening

    /** Where the sound is at this instant: asks the player, not the last update. */
    fun positionNowMs(): Long {
        val current = _state.value
        return if (current.playing && !opening) player.positionMs else current.positionMs
    }

    fun seekTo(positionMs: Long) {
        val current = _state.value
        if (current.recording == null || current.failed) {
            return
        }
        val target = positionMs.coerceIn(0, current.durationMs)
        if (!opening) {
            player.seekTo(target)
        }
        _state.value = current.copy(positionMs = target)
    }

    /**
     * Stops and forgets the recording. True if one was open. False for a recording that failed, although its row
     * was still shown: it is not playing, so nothing needs to wait for the speaker.
     */
    fun close(): Boolean {
        val current = _state.value
        forget()
        releaseMic()
        return current.recording != null && !current.failed
    }

    /** [close] without giving up the microphone, which stays closed when another file is opened right away. */
    private fun forget() {
        request++
        opening = false
        stopPositionUpdates()
        player.close()
        _state.value = PlaybackState()
    }

    private fun openAndPlay(recording: Recording) {
        forget()
        val mine = request
        opening = true
        _state.value = PlaybackState(recording, playing = true, durationMs = recording.durationMs ?: 0)
        closeMic()
        scope.launch(engineDispatcher) {
            val opened = player.open(recording.file) { failed ->
                if (mine == request) {
                    onStopped(failed)
                }
            }
            postToMain { onOpened(mine, opened) }
        }
    }

    private fun onOpened(mine: Int, opened: Boolean) {
        if (mine != request) {
            // open() cannot be cancelled: what was closed meanwhile is loaded now. If another recording was chosen
            // instead, its own open() replaces this file, and may already have done so.
            if (_state.value.recording == null) {
                player.close()
            }
            return
        }
        opening = false
        if (!opened) {
            fail()
            return
        }
        val current = _state.value
        val durationMs = player.durationMs
        val positionMs = current.positionMs.coerceIn(0, durationMs)
        if (positionMs > 0) {
            player.seekTo(positionMs) // moved while opening
        }
        _state.value = current.copy(positionMs = positionMs, durationMs = durationMs)
        if (current.playing) {
            startPlayer()
        }
    }

    private fun startPlayer() {
        if (!player.play()) {
            fail()
            return
        }
        stopPositionUpdates()
        positionJob = scope.launch {
            while (true) {
                delay(positionPeriodMs)
                _state.value = _state.value.copy(positionMs = player.positionMs)
            }
        }
    }

    /** The player paused by itself, or failed. */
    private fun onStopped(failed: Boolean) {
        if (failed) {
            fail()
            return
        }
        stopPositionUpdates()
        _state.value = _state.value.copy(playing = false, positionMs = player.positionMs)
        releaseMic()
    }

    /** The row stays, marked as failed; playing it again opens the file anew. */
    private fun fail() {
        stopPositionUpdates()
        player.close()
        _state.value = _state.value.copy(playing = false, positionMs = 0, failed = true)
        releaseMic()
    }

    private fun stopPositionUpdates() {
        positionJob?.cancel()
        positionJob = null
    }

    private fun closeMic() {
        micClosed = true
        audio.setInputHold(InputHold.Closed)
    }

    /** Only gives up its own hold: pausing during a take must not release the take's. */
    private fun releaseMic() {
        if (micClosed) {
            micClosed = false
            audio.setInputHold(InputHold.None)
        }
    }

    private companion object {
        const val LIST_PERIOD_MS = 100L
    }
}

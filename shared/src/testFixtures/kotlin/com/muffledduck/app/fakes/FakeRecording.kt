package com.muffledduck.app.fakes

import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.RecorderEngine
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.TakeResult
import java.io.File

/**
 * A RecorderEngine without native code. A fake WAV file holds its length in milliseconds as text, so the length
 * follows the file when it is renamed. The test makes the sound arrive with [hear].
 */
class FakeRecorderEngine : RecorderEngine {
    var startSucceeds = true
    var failLastWrite = false
    var peak = 0f
    var onStartTake: () -> Unit = {}
    var onFinishTake: () -> Unit = {}

    /** The file of the last take that started. */
    var file: File? = null
        private set
    var maxSeconds = 0.0
        private set
    var starts = 0
        private set
    var finishes = 0
        private set

    /** From a successful [startTake] to [finishTake], even if the take ended by itself. */
    var taking = false
        private set

    private var soundMs = 0L
    private var endedByItself = false

    override fun startTake(file: File, maxSeconds: Double): Boolean {
        onStartTake()
        // Like the real recorder, not before the previous take is collected.
        if (!startSucceeds || taking) {
            return false
        }
        writeWav(file, 0)
        this.file = file
        this.maxSeconds = maxSeconds
        soundMs = 0
        endedByItself = false
        taking = true
        starts++
        return true
    }

    /** [totalMs] of sound are now in the take. */
    fun hear(totalMs: Long) {
        check(taking && !endedByItself) { "no take is running" }
        soundMs = totalMs
        writeWav(checkNotNull(file), totalMs)
    }

    /** As when the microphone or the file fails, or at the longest length. */
    fun endByItself() {
        check(taking) { "no take is running" }
        endedByItself = true
    }

    override fun finishTake(): TakeResult {
        onFinishTake()
        val result = when {
            !taking || soundMs == 0L -> TakeResult.NoSound
            endedByItself || failLastWrite -> TakeResult.EndedEarly
            else -> TakeResult.Saved
        }
        taking = false
        finishes++
        return result
    }

    override fun takeElapsedMs(): Long? = if (taking && !endedByItself) soundMs else null

    override fun takePeak(): Float = peak.also { peak = 0f }

    override fun wavDurationMs(file: File): Long? =
        if (file.isFile) file.readText().toLongOrNull() else null

    companion object {
        /** A fake WAV of [durationMs], or one that cannot be read if null. */
        fun writeWav(file: File, durationMs: Long?) {
            file.writeText(durationMs?.toString() ?: "damaged")
        }
    }
}

class FakeCallMonitor(var active: Boolean = false) : CallMonitor {
    var reads = 0
        private set

    override fun inCall(): Boolean {
        reads++
        return active
    }
}

/** A FilePlayer that plays nothing. The test moves [positionMs] and triggers what Android would. */
class FakeFilePlayer : FilePlayer {
    var canOpen = true
    var focusGranted = true

    /** The open file, or null. */
    var file: File? = null
        private set
    var playing = false
        private set
    var opens = 0
        private set
    var closes = 0
        private set
    var seeks = 0
        private set

    /** The callback of every file opened, so that a test can send one late, after the file was closed. */
    val callbacks = mutableListOf<(Boolean) -> Unit>()
    private var onStopped: ((Boolean) -> Unit)? = null

    override var positionMs: Long = 0
    override var durationMs: Long = 3000

    override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean {
        close()
        if (!canOpen) {
            return false
        }
        this.file = file
        this.onStopped = onStopped
        callbacks.add(onStopped)
        opens++
        return true
    }

    override fun play(): Boolean {
        playing = file != null && focusGranted
        return playing
    }

    override fun pause() {
        playing = false
    }

    override fun seekTo(positionMs: Long) {
        seeks++
        this.positionMs = positionMs.coerceIn(0, durationMs)
    }

    override fun close() {
        if (file != null) {
            closes++
        }
        file = null
        onStopped = null
        playing = false
        positionMs = 0
    }

    /** Reaches the end: paused, back at 0. */
    fun finish() {
        positionMs = 0
        stopByItself(failed = false)
    }

    /** Focus lost or headphones unplugged, or an error if [failed]. */
    fun stopByItself(failed: Boolean = false) {
        playing = false
        onStopped?.invoke(failed)
    }
}

class FakeRecordingSharer : RecordingSharer {
    val shared = mutableListOf<Recording>()

    override fun share(recording: Recording) {
        shared.add(recording)
    }
}

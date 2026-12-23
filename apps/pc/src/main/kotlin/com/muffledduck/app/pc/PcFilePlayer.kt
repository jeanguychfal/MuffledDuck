package com.muffledduck.app.pc

import com.muffledduck.app.record.FilePlayer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

private const val POLL_MS = 100L

/** A paused clip is closed after this long: its open output keeps the computer awake. */
private const val PAUSE_LIMIT_MS = 30_000L

// What PcNative.clipState returns.
private const val PLAYING = 1
private const val ENDED = 2
private const val DEVICE_LOST = 3

/** The clip functions of [PcNative], so that tests can play without speakers. */
internal interface Clips {
    fun open(path: ByteArray): Long
    fun play(clip: Long): Boolean
    fun pause(clip: Long)
    fun seekMs(clip: Long, ms: Long)
    fun positionMs(clip: Long): Long
    fun durationMs(clip: Long): Long
    fun state(clip: Long): Int
    fun close(clip: Long)
}

internal object NativeClips : Clips {
    override fun open(path: ByteArray): Long = PcNative.clipOpen(path)
    override fun play(clip: Long): Boolean = PcNative.clipPlay(clip)
    override fun pause(clip: Long) = PcNative.clipPause(clip)
    override fun seekMs(clip: Long, ms: Long) = PcNative.clipSeekMs(clip, ms)
    override fun positionMs(clip: Long): Long = PcNative.clipPositionMs(clip)
    override fun durationMs(clip: Long): Long = PcNative.clipDurationMs(clip)
    override fun state(clip: Long): Int = PcNative.clipState(clip)
    override fun close(clip: Long) = PcNative.clipClose(clip)
}

/**
 * Plays with miniaudio. Looks at the clip's state 10 times a second while playing, on [scope] (the main thread). At the
 * end it goes back to 0, a lost output leaves it paused; both call onStopped(false).
 *
 * The clip, and with it the output, is closed at the end and after a long pause; playing again opens the file anew.
 * [open] comes from the audio-control thread: the lock keeps the calls on one clip from overlapping, and it is not held
 * while a file that is not yet the clip is loaded.
 */
internal class PcFilePlayer(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    private val clips: Clips = NativeClips,
) : FilePlayer {
    private val lock = Any()

    // All guarded by lock.
    private var file: File? = null
    private var onStopped: ((Boolean) -> Unit)? = null
    /** 0: none open. */
    private var clip = 0L
    /** Where it is while no clip is open. */
    private var keptPositionMs = 0L
    private var keptDurationMs = 0L
    private var pollJob: Job? = null
    private var pauseJob: Job? = null

    override val positionMs: Long
        get() = synchronized(lock) { if (clip != 0L) clips.positionMs(clip) else keptPositionMs }

    override val durationMs: Long
        get() = synchronized(lock) { keptDurationMs }

    override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean {
        close()
        val opened = clips.open(bytesOf(file))
        if (opened == 0L) {
            return false
        }
        synchronized(lock) {
            forget()
            this.file = file
            this.onStopped = onStopped
            clip = opened
            keptDurationMs = clips.durationMs(opened)
        }
        return true
    }

    override fun play(): Boolean = synchronized(lock) {
        val file = file ?: return false
        pauseJob?.cancel()
        if (clip == 0L) {
            clip = clips.open(bytesOf(file))
            if (clip == 0L) {
                log("playback: the file cannot be opened again")
                return false
            }
            keptDurationMs = clips.durationMs(clip)
            clips.seekMs(clip, keptPositionMs)
        }
        if (clips.state(clip) == ENDED) {
            clips.seekMs(clip, 0)
        }
        if (!clips.play(clip)) {
            return false
        }
        pollJob?.cancel()
        pollJob = scope.launch { poll() }
        true
    }

    override fun pause() {
        synchronized(lock) {
            pollJob?.cancel()
            if (clip != 0L) {
                clips.pause(clip)
                closeAfterPause()
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        synchronized(lock) {
            if (clip != 0L) {
                clips.seekMs(clip, positionMs)
            } else {
                keptPositionMs = positionMs.coerceIn(0, keptDurationMs)
            }
        }
    }

    override fun close() {
        synchronized(lock) { forget() }
    }

    private suspend fun poll() {
        val watch = currentCoroutineContext().job
        while (true) {
            delay(POLL_MS)
            val stopped: ((Boolean) -> Unit)?
            synchronized(lock) {
                // open(), on its own thread, may have replaced the clip while this waited for the lock.
                watch.ensureActive()
                if (clip == 0L) {
                    return
                }
                when (clips.state(clip)) {
                    PLAYING -> stopped = null
                    ENDED -> {
                        closeClip()
                        keptPositionMs = 0
                        stopped = onStopped
                    }
                    DEVICE_LOST -> {
                        closeAfterPause()
                        stopped = onStopped
                    }
                    // Paused by the native side, not by pause(): moved to the end and back before this looked.
                    else -> if (clips.play(clip)) {
                        stopped = null
                    } else {
                        closeAfterPause()
                        stopped = onStopped
                    }
                }
            }
            if (stopped != null) {
                stopped(false)
                return
            }
        }
    }

    private fun closeAfterPause() {
        pauseJob?.cancel()
        pauseJob = scope.launch {
            delay(PAUSE_LIMIT_MS)
            synchronized(lock) {
                if (clip != 0L && clips.state(clip) != PLAYING) {
                    keptPositionMs = clips.positionMs(clip)
                    closeClip()
                }
            }
        }
    }

    private fun closeClip() {
        if (clip != 0L) {
            clips.close(clip)
            clip = 0
        }
    }

    private fun forget() {
        pollJob?.cancel()
        pauseJob?.cancel()
        closeClip()
        file = null
        onStopped = null
        keptPositionMs = 0
        keptDurationMs = 0
    }

    private fun bytesOf(file: File): ByteArray = file.absolutePath.toByteArray(Charsets.UTF_8)
}

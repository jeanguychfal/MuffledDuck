package com.muffledduck.app.record

import java.io.File

/** Android: AndroidFilePlayer. Main thread, except [open]. */
interface FilePlayer {
    /**
     * audio-control thread; replaces the open file, paused at 0. False if it cannot be played.
     * [onStopped], main thread: it paused by itself (at the end, back at 0; focus lost; headphones unplugged), or failed.
     */
    fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean

    /** False if Android refuses audio focus. */
    fun play(): Boolean
    fun pause()
    fun seekTo(positionMs: Long)
    val positionMs: Long
    val durationMs: Long
    fun close()
}

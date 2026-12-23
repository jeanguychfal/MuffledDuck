package com.muffledduck.app.pc

import com.muffledduck.app.loadNativeLibrary

/**
 * Functions of the native library that only the PC has (ADR 0007). Paths are UTF-8 bytes. A handle is 0 if it failed,
 * and is then not passed to the other functions. The calls on one clip do not overlap.
 */
internal object PcNative {
    init {
        loadNativeLibrary()
    }

    /** The native log lines since the last call, as UTF-8, or null. */
    external fun drainLog(): ByteArray?

    /** The user's Music folder. Null on Linux: use ~/Music. */
    external fun musicFolder(): ByteArray?

    /** Opens the file manager with the file selected. False if it could not. Blocks. */
    external fun showInFolder(path: ByteArray): Boolean

    /** Keeps the computer and its screen from going to sleep by themselves. Any thread. */
    external fun keepAwake(on: Boolean)

    /** Time this computer has slept since it started. Any thread. */
    external fun sleptMs(): Long

    /**
     * Loads the file, paused at 0. On the audio-control thread; on the main thread when [PcFilePlayer] plays again a
     * clip that it had closed.
     */
    external fun clipOpen(path: ByteArray): Long

    /** False if there is no output. Opens a lost device again. */
    external fun clipPlay(clip: Long): Boolean
    external fun clipPause(clip: Long)
    external fun clipSeekMs(clip: Long, ms: Long)
    external fun clipPositionMs(clip: Long): Long
    external fun clipDurationMs(clip: Long): Long

    /** 0 paused, 1 playing, 2 at the end, 3 device lost. After 2 or 3 the clip is paused. */
    external fun clipState(clip: Long): Int
    external fun clipClose(clip: Long)
}

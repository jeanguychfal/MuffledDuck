package com.muffledduck.app.record

import java.io.File

/** Implemented by NativeTunerEngine, on the same native object as TunerEngine: one stream, one owner. */
interface RecorderEngine {
    /** audio-control thread. False: the file could not be created, or there is no input. */
    fun startTake(file: File, maxSeconds: Double): Boolean

    /** audio-control thread. Blocks until everything is in the file. */
    fun finishTake(): TakeResult

    /** Any thread. Sound kept so far, rounded up; 0 = none yet; null = no take, or it ended by itself. */
    fun takeElapsedMs(): Long?

    /** Largest |sample| since the last call. One caller: the poll loop. */
    fun takePeak(): Float

    /** audio-control thread. Null if the file cannot be read. */
    fun wavDurationMs(file: File): Long?
}

/** EndedEarly: there is sound, but the take ended by itself or its last write failed. */
enum class TakeResult { NoSound, Saved, EndedEarly }

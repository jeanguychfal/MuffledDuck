package com.muffledduck.app.tracks

import java.io.File

/** Finds the notes of recordings. Worker thread. */
interface PitchEngine {
    /** The rate and the length are the track's. Null: refused, and the reason is logged. */
    fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch?
}

/** A search for the notes of a recording. Worker thread. */
interface PitchSearch {
    /** How far it is, per mille; 1000: done. Null: failed, and the reason is logged. */
    fun step(): Int?

    /** After [step] gave 1000. */
    fun result(): PitchMap

    /** Always called. */
    fun close()
}

/** For an app that has no search yet: every recording is refused. */
internal object NoPitchEngine : PitchEngine {
    override fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch? = null
}

package com.muffledduck.app.tracks

import java.io.File

/** A sound with its edits. [peaks] is the loudest sample of every 64 of the edited sound. */
class SoundShape(
    val sampleRate: Int,
    val recordedFrames: Long,
    val numFrames: Long,
    val minFrames: Long,
    val peaks: FloatArray,
)

/**
 * A sound to write. [sampleRate] and [recordedFrames] are the file's own; [startFrame] is at the rate of what is
 * written.
 */
data class MixPart(
    val file: File,
    val sampleRate: Int,
    val recordedFrames: Long,
    val edits: List<Edit>,
    val startFrame: Long,
    val levelDb: Int,
    /** The shown name, for [TracksProblem.SoundGone]. */
    val name: String = file.name.removeSuffix(".wav"),
    /** Null: the sound as recorded. */
    val tuning: Tuning? = null,
)

enum class MixStep { More, Done, SoundGone, NotWritten }

/** NativeTrackEngine, through JNI. audio-control thread only. No file stays open after a call but a writing's. */
interface TrackEngine {
    /** Null: cannot be read, or an edit is refused; the reason is logged. */
    fun read(file: File, edits: List<Edit>): SoundShape?

    /**
     * How loud each 10 ms of the sound with its [edits] is. Null: cannot be read, or an edit is refused; the reason
     * is logged. The default goes with the JNI of this call (task 008-10).
     */
    fun loudness(file: File, edits: List<Edit>): Loudness? = null

    /** Null: refused, which counts as "not written". */
    fun write(program: Program, target: File, durable: Boolean): MixWriting?
}

/** A sound being written. audio-control thread only. */
interface MixWriting {
    fun step(): MixStep

    /** After [MixStep.SoundGone]: which of the parts. */
    val goneIndex: Int

    /** After [MixStep.Done]. */
    val turnedDownDb: Float

    /** Always called, before the target is deleted or renamed. */
    fun close()
}

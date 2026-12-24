package com.muffledduck.app.mix

import java.io.File

/** A sound to mix. [startFrame] is at the mix's rate; [sampleRate] and [numFrames] are the file's own. */
class MixPart(val file: File, val sampleRate: Int, val numFrames: Long, val startFrame: Long, val levelDb: Int)

enum class MixStep { More, Done, SoundGone, NotWritten }

/** NativeMixEngine, through JNI. audio-control thread. Null: refused, which counts as "not written". */
fun interface MixEngine {
    fun open(parts: List<MixPart>, sampleRate: Int, target: File, durable: Boolean): MixWriting?
}

/** A mix being written. audio-control thread only. */
interface MixWriting {
    fun step(): MixStep

    /** After [MixStep.SoundGone]: which of the parts. */
    val goneIndex: Int

    /** After [MixStep.Done]. */
    val turnedDownDb: Float

    /** Always called, before the target is deleted or renamed. */
    fun close()
}

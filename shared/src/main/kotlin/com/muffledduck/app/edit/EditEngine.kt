package com.muffledduck.app.edit

import java.io.File

/** Frames of the edited sound, from [first] up to [end], without [end]. */
data class FrameRange(val first: Long, val end: Long)

/** The same order as edit::EditKind (C++). */
enum class EditKind { Trim, Cut, FadeIn, FadeOut }

/** NativeEditEngine, through JNI. audio-control thread. Null: cannot be edited; the reason is logged. */
fun interface EditEngine {
    fun open(file: File): EditSession?
}

/** audio-control thread only. Null or false: it failed, and nothing has changed. */
interface EditSession {
    val sampleRate: Int

    /** The shortest selection. */
    val minFrames: Long

    /** Of the edited sound. */
    val numFrames: Long

    /** The loudest sample of every 64 of the edited sound. */
    fun peaks(): FloatArray?

    /** The new peaks. */
    fun apply(kind: EditKind, range: FrameRange): FloatArray?

    /** The new peaks. */
    fun undo(): FloatArray?

    /** Writes [range] of the edited sound as a WAV. [durable]: synced to the disk at the end. */
    fun write(range: FrameRange, file: File, durable: Boolean): Boolean

    fun close()
}

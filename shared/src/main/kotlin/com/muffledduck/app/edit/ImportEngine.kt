package com.muffledduck.app.edit

import java.io.File

/** The same order as SoundImport::Step (C++). */
enum class ImportStep { More, Done, NotASound, TooLong, NotSaved }

/** NativeImportEngine, through JNI. IO thread. Null: not a sound; the reason is logged. */
fun interface ImportEngine {
    /** Decodes [source] into the new file [target]. */
    fun open(source: File, target: File): ImportSession?
}

/** IO thread only. */
interface ImportSession {
    /** Decodes and writes 1 s of sound. After [ImportStep.Done], the target is complete and synced. */
    fun step(): ImportStep

    /** 0 to 1. Null: the length is not known. */
    val progress: Float?

    /** After [ImportStep.Done]: null if the sound is complete, or if its length is not stated. */
    val partlyRead: PartlyRead?

    /** Closes the target. */
    fun close()
}

/** A part of the sound is missing: both lengths, shown with editTime(). */
data class PartlyRead(val framesRead: Long, val framesStated: Long, val sampleRate: Int)

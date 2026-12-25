package com.muffledduck.app.tracks

import com.muffledduck.app.loadNativeLibrary
import java.io.File

/** What a step gives once the search is done, as PitchJni.cpp; below 0, it failed. */
private const val DONE = 1000

/** PitchEngine backed by the C++ PitchFinder, through JNI. The native side logs why something failed. */
class NativePitchEngine : PitchEngine {
    override fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch? {
        // As UTF-8 bytes: JNI strings would break names with an emoji.
        val handle = nativeOpen(file.absolutePath.toByteArray(Charsets.UTF_8), sampleRate, recordedFrames)
        return if (handle != 0L) Search(handle, sampleRate, recordedFrames) else null
    }

    /** Once closed, it does nothing. */
    private class Search(private var handle: Long, private val sampleRate: Int, private val recordedFrames: Long) :
        PitchSearch {
        override fun step(): Int? {
            if (handle == 0L) {
                return null
            }
            return nativeStep(handle).takeIf { it in 0..DONE }
        }

        override fun result(): PitchMap {
            check(handle != 0L) { "the search is closed" }
            // Null: no memory, and the JVM throws its own error.
            val numbers = checkNotNull(nativeNotes(handle))
            val seconds = checkNotNull(nativeSeconds(handle))
            val notes = List(numbers.size / 4) {
                FoundNote(
                    numbers[4 * it].toInt(),
                    numbers[4 * it + 1].toInt(),
                    numbers[4 * it + 2],
                    numbers[4 * it + 3] != 0.0,
                )
            }
            val marks = checkNotNull(nativeMarks(handle))
            val pitches = checkNotNull(nativePitches(handle))
            return PitchMap(sampleRate, recordedFrames, marks, pitches, notes, seconds[0], seconds[1])
        }

        override fun close() {
            if (handle != 0L) {
                nativeClose(handle)
                handle = 0L
            }
        }
    }

    private companion object {
        init {
            loadNativeLibrary()
        }

        @JvmStatic external fun nativeOpen(path: ByteArray, sampleRate: Int, recordedFrames: Long): Long
        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeMarks(handle: Long): DoubleArray?
        @JvmStatic external fun nativePitches(handle: Long): FloatArray?
        @JvmStatic external fun nativeNotes(handle: Long): DoubleArray?
        @JvmStatic external fun nativeSeconds(handle: Long): DoubleArray?
        @JvmStatic external fun nativeClose(handle: Long)
    }
}

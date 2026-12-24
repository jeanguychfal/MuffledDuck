package com.muffledduck.app.tracks

import com.muffledduck.app.loadNativeLibrary
import java.io.File

/** The codes of a step, as TrackJni.cpp: from SOUND_GONE on, a sound cannot be read, and the code says which. */
private const val MORE = 0
private const val DONE = 1
private const val NOT_WRITTEN = 2
private const val SOUND_GONE = 3

/** TrackEngine backed by the C++ readTrack and MixWriter, through JNI. The native side logs why something failed. */
class NativeTrackEngine : TrackEngine {
    override fun read(file: File, edits: List<Edit>): SoundShape? {
        val facts = LongArray(4) // rate, recordedFrames, numFrames, minFrames
        val peaks = nativeRead(file.utf8Path(), numbersOf(edits), facts) ?: return null
        return SoundShape(facts[0].toInt(), facts[1], facts[2], facts[3], peaks)
    }

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? {
        val parts = program.parts
        val handle = nativeOpen(
            Array(parts.size) { parts[it].file.utf8Path() },
            IntArray(parts.size) { parts[it].sampleRate },
            LongArray(parts.size) { parts[it].recordedFrames },
            Array(parts.size) { numbersOf(parts[it].edits) },
            LongArray(parts.size) { parts[it].startFrame },
            FloatArray(parts.size) { parts[it].levelDb.toFloat() },
            program.sampleRate,
            program.first,
            program.end,
            target.utf8Path(),
            durable,
        )
        return if (handle != 0L) Writing(handle) else null
    }

    /** Once closed, it does nothing. */
    private class Writing(private var handle: Long) : MixWriting {
        override var goneIndex = 0
            private set

        override val turnedDownDb: Float
            get() = if (handle != 0L) nativeTurnedDownDb(handle) else 0f

        override fun step(): MixStep {
            if (handle == 0L) {
                return MixStep.NotWritten
            }
            return when (val code = nativeStep(handle)) {
                MORE -> MixStep.More
                DONE -> MixStep.Done
                NOT_WRITTEN -> MixStep.NotWritten
                else -> {
                    goneIndex = code - SOUND_GONE
                    MixStep.SoundGone
                }
            }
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

        /** The native side takes paths as UTF-8 bytes (JNI strings would break names with an emoji). */
        fun File.utf8Path(): ByteArray = absolutePath.toByteArray(Charsets.UTF_8)

        /** Three for each edit: kind, first, end. */
        fun numbersOf(edits: List<Edit>): LongArray {
            val numbers = LongArray(edits.size * 3)
            edits.forEachIndexed { i, edit ->
                numbers[3 * i] = edit.kind.ordinal.toLong()
                numbers[3 * i + 1] = edit.range.first
                numbers[3 * i + 2] = edit.range.end
            }
            return numbers
        }

        @JvmStatic external fun nativeRead(path: ByteArray, edits: LongArray, facts: LongArray): FloatArray?

        @JvmStatic
        external fun nativeOpen(
            paths: Array<ByteArray>,
            sampleRates: IntArray,
            recordedFrames: LongArray,
            edits: Array<LongArray>,
            starts: LongArray,
            levelsDb: FloatArray,
            sampleRate: Int,
            first: Long,
            end: Long,
            target: ByteArray,
            durable: Boolean,
        ): Long

        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeTurnedDownDb(handle: Long): Float
        @JvmStatic external fun nativeClose(handle: Long)
    }
}

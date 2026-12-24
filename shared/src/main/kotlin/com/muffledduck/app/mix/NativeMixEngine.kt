package com.muffledduck.app.mix

import com.muffledduck.app.loadNativeLibrary
import java.io.File

/** The codes of a step, as MixJni.cpp: from SOUND_GONE on, a sound cannot be read, and the code says which. */
private const val MORE = 0
private const val DONE = 1
private const val NOT_WRITTEN = 2
private const val SOUND_GONE = 3

/** MixEngine backed by the C++ MixWriter, through JNI. The reason of a failure is logged by the native side. */
class NativeMixEngine : MixEngine {
    override fun open(parts: List<MixPart>, sampleRate: Int, target: File, durable: Boolean): MixWriting? {
        val handle = nativeOpen(
            Array(parts.size) { parts[it].file.utf8Path() },
            IntArray(parts.size) { parts[it].sampleRate },
            LongArray(parts.size) { parts[it].numFrames },
            LongArray(parts.size) { parts[it].startFrame },
            FloatArray(parts.size) { parts[it].levelDb.toFloat() },
            sampleRate,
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

        @JvmStatic
        external fun nativeOpen(
            paths: Array<ByteArray>,
            sampleRates: IntArray,
            numFrames: LongArray,
            starts: LongArray,
            levelsDb: FloatArray,
            sampleRate: Int,
            target: ByteArray,
            durable: Boolean,
        ): Long

        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeTurnedDownDb(handle: Long): Float
        @JvmStatic external fun nativeClose(handle: Long)
    }
}

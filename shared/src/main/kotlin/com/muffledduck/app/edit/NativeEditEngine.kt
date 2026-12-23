package com.muffledduck.app.edit

import com.muffledduck.app.loadNativeLibrary
import java.io.File

/** EditEngine backed by the C++ edit library, through JNI. The reason of a failure is logged by the native side. */
class NativeEditEngine : EditEngine {
    override fun open(file: File): EditSession? {
        val handle = nativeOpen(file.utf8Path())
        return if (handle != 0L) Session(handle) else null
    }

    private class Session(private var handle: Long) : EditSession {
        override val sampleRate: Int = nativeSampleRate(handle)
        override val minFrames: Long = nativeMinFrames(handle)

        override val numFrames: Long
            get() = if (handle != 0L) nativeNumFrames(handle) else 0

        override fun peaks(): FloatArray? = if (handle != 0L) nativePeaks(handle) else null

        override fun apply(kind: EditKind, range: FrameRange): FloatArray? =
            if (handle != 0L) nativeApply(handle, kind.ordinal, range.first, range.end) else null

        override fun undo(): FloatArray? = if (handle != 0L) nativeUndo(handle) else null

        override fun write(range: FrameRange, file: File, durable: Boolean): Boolean =
            handle != 0L && nativeWrite(handle, range.first, range.end, file.utf8Path(), durable)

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

        @JvmStatic external fun nativeOpen(path: ByteArray): Long
        @JvmStatic external fun nativeClose(handle: Long)
        @JvmStatic external fun nativeSampleRate(handle: Long): Int
        @JvmStatic external fun nativeMinFrames(handle: Long): Long
        @JvmStatic external fun nativeNumFrames(handle: Long): Long
        @JvmStatic external fun nativePeaks(handle: Long): FloatArray?
        @JvmStatic external fun nativeApply(handle: Long, kind: Int, first: Long, end: Long): FloatArray?
        @JvmStatic external fun nativeUndo(handle: Long): FloatArray?
        @JvmStatic
        external fun nativeWrite(handle: Long, first: Long, end: Long, path: ByteArray, durable: Boolean): Boolean
    }
}

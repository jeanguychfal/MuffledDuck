package com.muffledduck.app.edit

import com.muffledduck.app.loadNativeLibrary
import java.io.File

/**
 * ImportEngine backed by the C++ SoundImport, through JNI. The native side logs the reason of a failure, and the rate
 * and channels of a decoded sound.
 */
class NativeImportEngine : ImportEngine {
    override fun open(source: File, target: File): ImportSession? {
        val handle = nativeOpen(source.utf8Path(), target.utf8Path())
        return if (handle != 0L) Session(handle) else null
    }

    /** A closed session does nothing. */
    private class Session(private var handle: Long) : ImportSession {
        override fun step(): ImportStep =
            if (handle != 0L) ImportStep.entries[nativeStep(handle)] else ImportStep.NotSaved

        override val progress: Float?
            get() = if (handle != 0L) nativeProgress(handle).takeIf { it >= 0 } else null

        override val partlyRead: PartlyRead?
            get() = if (handle != 0L) {
                nativePartlyRead(handle)?.let { (read, stated, rate) -> PartlyRead(read, stated, rate.toInt()) }
            } else {
                null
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

        @JvmStatic external fun nativeOpen(source: ByteArray, target: ByteArray): Long
        @JvmStatic external fun nativeClose(handle: Long)
        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeProgress(handle: Long): Float
        @JvmStatic external fun nativePartlyRead(handle: Long): LongArray?
    }
}

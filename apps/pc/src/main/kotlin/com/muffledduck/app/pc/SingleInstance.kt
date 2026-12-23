package com.muffledduck.app.pc

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException

/**
 * One copy of the app for each data folder: a FileLock, which the system frees if the app is killed. Hold on to it for
 * as long as the app runs.
 */
internal class SingleInstance private constructor(private val channel: FileChannel?) : AutoCloseable {
    /** False: the folder cannot hold the lock. The app starts all the same, and could not record there. */
    val locked: Boolean get() = channel != null

    override fun close() {
        channel?.close() // frees the lock
    }

    companion object {
        /** Null: another copy has it. */
        fun acquire(folder: File): SingleInstance? {
            var channel: FileChannel? = null
            return try {
                folder.mkdirs()
                channel = RandomAccessFile(File(folder, "muffledduck.lock"), "rw").channel
                if (channel.tryLock() != null) {
                    SingleInstance(channel)
                } else {
                    channel.close()
                    null
                }
            } catch (_: OverlappingFileLockException) {
                channel?.close()
                null
            } catch (_: IOException) {
                channel?.close()
                SingleInstance(null)
            }
        }
    }
}

package com.muffledduck.app.projects

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.WritableByteChannel
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** A copy failed because of its source: missing, not a file, or failing while it is read. */
class SourceUnreadable(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * What a save does to the disk (ADR 0015). Blocking. Each function throws IOException and nothing else, and is one step
 * for the tests that stop the app. A project folder can come from elsewhere: no function writes through a link.
 */
interface Disk {
    /** Nothing happens if it is there. */
    fun makeFolder(folder: File)

    /**
     * [to] must not exist. [onBytes] gets the size of each piece once it is copied. [SourceUnreadable] if [from] is at
     * fault. A copy that fails can leave a part of [to].
     */
    fun copy(from: File, to: File, onBytes: (Long) -> Unit)

    /** Not synced. Refuses a link. */
    fun write(file: File, bytes: ByteArray)

    /** Refuses a link. */
    fun sync(file: File)

    /** Nothing on Windows, which cannot. */
    fun syncFolder(folder: File)

    /**
     * [to] is a file, which may exist: it is replaced in one operation. Tries again on Windows. A link at [to] is
     * replaced, not what it leads to; [from] must not be one.
     */
    fun replace(from: File, to: File)

    /** A file or a folder, not a link. Refuses an existing [to], unless it is [from] in another case. */
    fun rename(from: File, to: File)

    /** A file, or an empty folder. */
    fun delete(file: File)
}

/** The real disk. [move] and [pause] are replaced by the tests of [replace]. */
class SystemDisk internal constructor(
    private val windows: Boolean,
    private val move: (File, File) -> Unit,
    private val pause: (Long) -> Unit,
) : Disk {
    constructor() : this(System.getProperty("os.name").startsWith("Windows"), ::atomicMove, Thread::sleep)

    override fun makeFolder(folder: File) {
        Files.createDirectories(folder.path())
    }

    override fun copy(from: File, to: File, onBytes: (Long) -> Unit) {
        val source = try {
            if (!from.isFile) {
                throw SourceUnreadable("not a file")
            }
            FileChannel.open(from.path(), StandardOpenOption.READ)
        } catch (e: SourceUnreadable) {
            throw e
        } catch (e: IOException) {
            throw SourceUnreadable("not opened", e)
        }
        source.use {
            FileChannel.open(to.path(), StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW).use { target ->
                transfer(source, target, PIECE, onBytes)
            }
        }
    }

    override fun write(file: File, bytes: ByteArray) {
        val options = setOf(
            StandardOpenOption.WRITE,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            LinkOption.NOFOLLOW_LINKS,
        )
        FileChannel.open(file.path(), options).use { target ->
            val left = ByteBuffer.wrap(bytes)
            while (left.hasRemaining()) {
                target.write(left)
            }
        }
    }

    override fun sync(file: File) {
        // Windows flushes only what is open for writing.
        FileChannel.open(file.path(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { it.force(true) }
    }

    override fun syncFolder(folder: File) {
        if (!windows) {
            FileChannel.open(folder.path(), StandardOpenOption.READ).use { it.force(true) }
        }
    }

    override fun replace(from: File, to: File) {
        checkNotALink(from.path())
        var tries = 1
        while (true) {
            try {
                move(from, to)
                return
            } catch (e: NoSuchFileException) {
                throw e
            } catch (e: FileSystemException) {
                // Windows refuses while another program, an antivirus or OneDrive, holds the file.
                if (!windows || tries == TRIES) {
                    throw e
                }
            }
            tries++
            pause(PAUSE_MS)
        }
    }

    override fun rename(from: File, to: File) {
        val source = from.path()
        val target = to.path()
        checkNotALink(source)
        val otherCase = from.parentFile == to.parentFile && from.name.equals(to.name, ignoreCase = true) &&
            Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSameFile(source, target)
        if (otherCase) {
            // Without this option, Windows takes the two for one file and does nothing.
            atomicMove(from, to)
        } else {
            Files.move(source, target)
        }
    }

    override fun delete(file: File) {
        Files.delete(file.path())
    }

    /** A move takes a link itself, and would put it where a file of the app is. */
    private fun checkNotALink(path: Path) {
        if (Files.isSymbolicLink(path)) {
            throw IOException("a link")
        }
    }

    internal companion object {
        private const val PIECE = 8L * 1024 * 1024
        private const val TRIES = 5
        private const val PAUSE_MS = 100L

        /** File.toPath() throws what is no IOException, with the name in its message. */
        private fun File.path(): Path =
            try {
                toPath()
            } catch (e: InvalidPathException) {
                throw IOException("not a path: ${e.reason}")
            }

        fun atomicMove(from: File, to: File) {
            Files.move(from.path(), to.path(), StandardCopyOption.ATOMIC_MOVE)
        }

        /** Copies the whole of [source], in pieces of [piece] bytes at most, and tells which side failed. */
        fun transfer(source: FileChannel, target: WritableByteChannel, piece: Long, onBytes: (Long) -> Unit) {
            val size = sizeOf(source)
            var position = 0L
            while (position < size) {
                val copied = try {
                    source.transferTo(position, minOf(piece, size - position), target)
                } catch (e: IOException) {
                    checkReadable(source, position)
                    throw e
                }
                if (copied <= 0) {
                    checkReadable(source, position)
                    throw IOException("nothing was copied")
                }
                position += copied
                onBytes(copied)
            }
            if (sizeOf(source) != size) {
                throw SourceUnreadable("its size changed")
            }
        }

        private fun sizeOf(source: FileChannel): Long =
            try {
                source.size()
            } catch (e: IOException) {
                throw SourceUnreadable("size not read", e)
            }

        /** After a failure, which gives no side: reads the byte where it stopped. */
        private fun checkReadable(source: FileChannel, position: Long) {
            val read = try {
                source.read(ByteBuffer.allocate(1), position)
            } catch (e: IOException) {
                throw SourceUnreadable("not read", e)
            }
            if (read < 1) {
                throw SourceUnreadable("shorter than it was")
            }
        }
    }
}

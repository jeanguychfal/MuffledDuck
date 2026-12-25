package com.muffledduck.app.projects

import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** From the first change that is not written to its writing: 2 s are allowed for both (AC12). */
private const val DELAY_MS = 1000L

/**
 * The file that follows work not saved yet, offered back at the next start (ADR 0015, "The safety copy"). One for the
 * app. Every function is for the main thread, [scope]'s, but [readAtStart] and [awaitWritten]. Writing is done on
 * [thread], one thread that does nothing else, and never waits for the audio-control thread.
 *
 * The file is replaced in one operation: what is read is a whole copy, the newest or the one before. A writing that
 * fails is logged, and tried again at the next change, [flush] or [awaitWritten].
 */
class SafetyCopy(
    private val file: File,
    private val disk: Disk,
    private val scope: CoroutineScope,
    private val thread: ExecutorService,
    private val log: (String) -> Unit,
) {
    private val temporary = File(file.path + ".saving")
    private val folder = file.absoluteFile.parentFile

    private val lock = Any()

    // Guarded by lock. A change is a call of [changed], counted from 1.
    private var latest: ProjectDocument? = null
    private var changes = 0L

    /** The last change that the disk has. */
    private var onDisk = 0L

    /** The last change with nothing to lose. */
    private var givenUp = 0L

    /**
     * Up to this change, the file holds nothing that was given up. Ahead of [onDisk] when the file was replaced and
     * then not synced.
     */
    private var cleared = 0L

    /**
     * The start left a file that it could not offer, of a newer version or not readable: nothing deletes or empties it
     * before a writing of this run has taken its place.
     */
    private var left = false

    /** Main thread. The second that runs before a writing. */
    private var waiting: Job? = null

    /**
     * The work that waits, or null. On the audio-control thread, before the first [changed]. A damaged copy is deleted;
     * one of a newer version of the app is left.
     */
    fun readAtStart(): ProjectDocument? {
        // What a writing that was cut left.
        remove(temporary)
        if (!file.isFile) {
            return null
        }
        val read = try {
            if (file.length() > ProjectText.MAX_BYTES) {
                ReadText.Damaged("more than ${ProjectText.MAX_BYTES} bytes")
            } else {
                ProjectText.read(file.readBytes(), TextKind.Unsaved)
            }
        } catch (e: IOException) {
            log("safety copy not read: ${described(e)}")
            leave()
            return null
        }
        return when (read) {
            is ReadText.Read -> {
                if (read.ignored > 0) {
                    log("safety copy: ${read.ignored} unknown lines and sections ignored")
                }
                read.document
            }
            ReadText.Newer -> {
                log("safety copy of a newer version: left")
                leave()
                null
            }
            is ReadText.Damaged -> {
                log("safety copy damaged, deleted: ${read.why}")
                remove(file)
                null
            }
        }
    }

    /**
     * [document] is what would be lost now. It is written 1 s after the first change not written yet, as it is then.
     * Null: nothing would be lost, and the copy is deleted at once.
     */
    fun changed(document: ProjectDocument?) {
        synchronized(lock) {
            latest = document
            changes++
            if (document == null) {
                givenUp = changes
            }
        }
        if (document == null) {
            flush()
        } else if (waiting == null) {
            waiting = scope.launch {
                delay(DELAY_MS)
                waiting = null
                submit()
            }
        }
    }

    /** Writes now what is not written, and does not wait. */
    fun flush() {
        waiting?.cancel()
        waiting = null
        submit()
    }

    /**
     * Writes what is not written and waits for it, [limitMs] at most. True: the disk has every change made before the
     * call. Not on the main thread.
     */
    fun awaitWritten(limitMs: Long): Boolean {
        val asked = synchronized(lock) { changes }
        return try {
            thread.submit(
                Callable {
                    bringUpToDate()
                    synchronized(lock) { onDisk >= asked }
                },
            ).get(limitMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            false
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (e: ExecutionException) {
            log("safety copy not written: ${e.cause?.javaClass?.simpleName}")
            false
        } catch (e: RejectedExecutionException) {
            false
        }
    }

    private fun submit() {
        thread.execute(::bringUpToDate)
    }

    /** On [thread]. Takes the latest state as it is now, so a task that waited has nothing old to write. */
    private fun bringUpToDate() {
        val document: ProjectDocument?
        val change: Long
        val discard: Boolean
        synchronized(lock) {
            if (changes == onDisk) {
                return
            }
            document = latest
            change = changes
            discard = givenUp > cleared && !left
        }
        // First, so that what was given up goes even if the work that came after cannot be written.
        var done = !discard || delete().also { if (it) clearedUpTo(change) }
        if (document != null) {
            done = write(document, change)
        }
        if (done) {
            synchronized(lock) { onDisk = change }
        }
    }

    private fun leave() {
        synchronized(lock) { left = true }
    }

    private fun clearedUpTo(change: Long) {
        synchronized(lock) { cleared = change }
    }

    /**
     * Beside the file, renamed over it, then synced: what is renamed survives the end of the app at once, also while
     * the sync waits for a large copy.
     */
    private fun write(document: ProjectDocument, change: Long): Boolean {
        val bytes = ProjectText.write(shown(document), TextKind.Unsaved)
        // The former copy is worth more than one that would be taken for damaged.
        val read = ProjectText.read(bytes, TextKind.Unsaved)
        if (read is ReadText.Damaged) {
            log("safety copy not written, it could not be read: ${read.why}")
            return false
        }
        return try {
            disk.makeFolder(folder)
            disk.write(temporary, bytes)
            disk.replace(temporary, file)
            synchronized(lock) { left = false }
            clearedUpTo(change)
            disk.sync(file)
            disk.syncFolder(folder)
            true
        } catch (e: IOException) {
            log("safety copy not written: ${described(e)}")
            false
        }
    }

    /**
     * A shown name with a control character gets "-" in its place, and the empty one of a file ".wav" is "sound".
     * The sounds are made again from these three values: a safety copy holds nothing else of a sound.
     */
    private fun shown(document: ProjectDocument): ProjectDocument =
        document.copy(
            sounds = document.sounds.map { sound ->
                val kept = sound.name.map { if (it.isISOControl()) '-' else it }.joinToString("")
                SoundRef(kept.ifEmpty { "sound" }, sound.file, sound.place)
            },
        )

    /** A copy that cannot be deleted is emptied: it is then not offered. */
    private fun delete(): Boolean =
        try {
            disk.delete(file)
            syncFolder()
            true
        } catch (e: NoSuchFileException) {
            true
        } catch (e: IOException) {
            log("safety copy not deleted: ${described(e)}")
            try {
                disk.write(file, ByteArray(0))
                true
            } catch (again: IOException) {
                false
            }
        }

    /** So that a power cut does not bring the copy back. It is deleted whether this works or not. */
    private fun syncFolder() {
        try {
            disk.syncFolder(folder)
        } catch (e: IOException) {
            log("safety copy folder not synced: ${described(e)}")
        }
    }

    private fun remove(target: File) {
        try {
            disk.delete(target)
        } catch (e: NoSuchFileException) {
            // As wanted.
        } catch (e: IOException) {
            log("safety copy not deleted: ${described(e)}")
        }
    }

    /** Without the message of most: it can have a path. */
    private fun described(e: IOException): String {
        val cause = when {
            e is FileSystemException -> e.reason
            e.javaClass == IOException::class.java -> e.message
            else -> null
        }
        return if (cause == null) e.javaClass.simpleName else "${e.javaClass.simpleName}: $cause"
    }
}

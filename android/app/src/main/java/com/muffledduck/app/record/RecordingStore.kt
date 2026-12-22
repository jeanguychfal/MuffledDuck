package com.muffledduck.app.record

import java.io.File
import java.time.LocalDateTime

private const val WAV = ".wav"
private const val PART = ".wav.part"

/**
 * The folder of recordings. Blocking: audio-control thread only. Portable. Never throws.
 *
 * A take is written as "name.wav.part" and renamed "name.wav" when it ends. No rename overwrites a file.
 * [durationMs] gives the length of a WAV file, or null if it cannot be read.
 */
class RecordingStore(private val folder: File, private val durationMs: (File) -> Long?) {
    class PendingTake(val name: String, val partFile: File)

    /**
     * Call once, before anything else: the interrupted takes, now in the list. Those without sound are deleted.
     * One that cannot be read is returned too, with a null length: it gets no notice.
     */
    fun recover(): List<Recording> {
        val recovered = mutableListOf<Recording>()
        for (part in files(PART)) {
            if (readDurationMs(part) == 0L) {
                part.delete()
            } else {
                keep(part, part.name.removeSuffix(PART))?.let { recovered.add(it) }
            }
        }
        return newestFirst(recovered)
    }

    /** Newest first, by modification time. */
    fun list(): List<Recording> = newestFirst(files(WAV).map { recording(it) })

    /** A free name for a take that starts at [start]. The file is not created. */
    fun newTake(start: LocalDateTime): PendingTake {
        folder.mkdirs()
        val name = RecordingNames.defaultName(start, takenNames())
        return PendingTake(name, File(folder, name + PART))
    }

    /** Null: the file stays ".part" and is recovered at the next start. */
    fun commit(take: PendingTake): Recording? = keep(take.partFile, take.name)

    fun discard(take: PendingTake) {
        take.partFile.delete()
    }

    /** Nothing happens if the name is in use, or is not allowed. */
    fun rename(recording: Recording, newName: String) {
        if (RecordingNames.problem(newName, takenNames(except = recording.file)) != null) {
            return
        }
        recording.file.renameTo(File(folder, RecordingNames.clean(newName) + WAV))
    }

    fun delete(recording: Recording) {
        recording.file.delete()
    }

    fun freeBytes(): Long {
        folder.mkdirs() // A folder that does not exist yet has no usable space.
        return folder.usableSpace
    }

    private fun keep(part: File, wantedName: String): Recording? {
        val name = RecordingNames.firstFree(wantedName, takenNames(except = part))
        val target = File(folder, name + WAV)
        return if (part.renameTo(target)) recording(target) else null
    }

    private fun recording(file: File): Recording =
        Recording(file.name.removeSuffix(WAV), file, file.length(), readDurationMs(file))

    private fun readDurationMs(file: File): Long? =
        try {
            durationMs(file)
        } catch (e: Exception) {
            null
        }

    private fun files(suffix: String): List<File> =
        folder.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(suffix) }.sortedBy { it.name }

    /** Names of the recordings and of the unfinished takes. */
    private fun takenNames(except: File? = null): List<String> =
        folder.list().orEmpty()
            .filter { it != except?.name }
            .mapNotNull {
                when {
                    it.endsWith(PART) -> it.removeSuffix(PART)
                    it.endsWith(WAV) -> it.removeSuffix(WAV)
                    else -> null
                }
            }

    private fun newestFirst(recordings: List<Recording>): List<Recording> =
        recordings.sortedWith(
            compareByDescending<Recording> { it.file.lastModified() }.thenByDescending { it.name },
        )
}

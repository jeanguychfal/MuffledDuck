package com.muffledduck.app.record

import java.io.File
import java.time.LocalDateTime

private const val WAV = ".wav"
private const val PART = ".wav.part"
private const val SAVING = ".wav.saving"

/** For a log line: an exception's message can hold a path, and so a name that the user typed. */
internal fun Exception.describedWithout(file: File): String =
    toString().replace(file.absolutePath, "<file>").replace(file.path, "<file>")

/**
 * The folder of recordings. Blocking: audio-control thread only. Portable. Never throws.
 *
 * A take is written as "name.wav.part" and renamed "name.wav" when it ends. No rename overwrites a file. An edited
 * copy, a mix or an export is written as "name.wav.saving" and an import as "import-N.wav.saving"; none is ever recovered.
 * [durationMs] gives the length of a WAV file, or null if it cannot be read. [log] takes one line for each
 * failure, never with a name or a path.
 */
class RecordingStore(
    private val folder: File,
    private val durationMs: (File) -> Long?,
    private val log: (String) -> Unit = {},
) {
    class PendingTake(val name: String, val partFile: File)

    /** Imports started since the app's start: each has a partial file of its own. */
    private var imports = 0

    /**
     * Call once, before anything else: the interrupted takes, now in the list. Those without sound are deleted.
     * One that cannot be read is returned too, with a null length: it gets no notice. Unfinished saves of the editor
     * and imports are deleted first.
     */
    fun recover(): List<Recording> {
        val saves = files(SAVING)
        saves.forEach { remove(it, "delete of an unfinished save") }
        if (saves.isNotEmpty()) {
            log("recovery: ${saves.size} unfinished saves")
        }
        val recovered = mutableListOf<Recording>()
        var silent = 0
        val parts = files(PART)
        for (part in parts) {
            if (readDurationMs(part) == 0L) {
                silent++
                remove(part, "delete of an interrupted take without sound")
            } else {
                keep(part, part.name.removeSuffix(PART))?.let { recovered.add(it) }
            }
        }
        if (parts.isNotEmpty()) {
            log("recovery: ${recovered.size} kept, $silent without sound")
        }
        return newestFirst(recovered)
    }

    /** Newest first, by modification time. */
    fun list(): List<Recording> = newestFirst(files(WAV).map { recording(it) })

    /** A free name for a take that starts at [start]. The file is not created. */
    fun newTake(start: LocalDateTime): PendingTake {
        makeFolder()
        val name = RecordingNames.defaultName(start, takenNames())
        return PendingTake(name, File(folder, name + PART))
    }

    /** A free name for an edited copy of [name], written as "name.wav.saving". [commit] and [discard] end it. */
    fun newEdit(name: String): PendingTake {
        makeFolder()
        val edited = RecordingNames.edited(name, takenNames())
        return PendingTake(edited, File(folder, edited + SAVING))
    }

    /** A free name for a saved mix, "Mix" or "Mix (2)"..., written as "name.wav.saving". */
    fun newMix(): PendingTake {
        makeFolder()
        val name = RecordingNames.firstFree("Mix", takenNames())
        return PendingTake(name, File(folder, name + SAVING))
    }

    /** The export wanted as [name], or the first free name from it, written as "name.wav.saving". */
    fun newExport(name: String): PendingTake {
        makeFolder()
        val free = RecordingNames.firstFree(name, takenNames())
        return PendingTake(free, File(folder, free + SAVING))
    }

    /**
     * An import wanted as [name], written as "import-N.wav.saving": no other has this file, not even a cancelled one
     * of the same name that is still writing. [commit] finds the free name; it or [discard] ends the import.
     */
    fun newImport(name: String): PendingTake {
        makeFolder()
        imports++
        return PendingTake(name, File(folder, "import-$imports$SAVING"))
    }

    /** Null: the file stays ".part" and is recovered at the next start. */
    fun commit(take: PendingTake): Recording? = keep(take.partFile, take.name)

    fun discard(take: PendingTake) {
        remove(take.partFile, "discard of a take")
    }

    /** Nothing happens if the name is in use, or is not allowed. */
    fun rename(recording: Recording, newName: String) {
        val problem = RecordingNames.problem(newName, takenNames(except = recording.file))
        if (problem != null) {
            log("rename refused: $problem")
            return
        }
        if (!recording.file.renameTo(File(folder, RecordingNames.clean(newName) + WAV))) {
            log("rename failed: ${stateOf(recording.file)}")
        }
    }

    fun delete(recording: Recording) {
        remove(recording.file, "delete")
    }

    fun freeBytes(): Long {
        makeFolder() // A folder that does not exist yet has no usable space.
        return folder.usableSpace
    }

    private fun keep(part: File, wantedName: String): Recording? {
        val name = RecordingNames.firstFree(wantedName, takenNames(except = part))
        val target = File(folder, name + WAV)
        if (!part.renameTo(target)) {
            log("rename of a finished take failed: ${stateOf(part)}")
            return null
        }
        return recording(target)
    }

    private fun makeFolder() {
        if (!folder.mkdirs() && !folder.isDirectory) {
            log(
                "recordings folder cannot be created: something else is there: ${folder.exists()}, " +
                    "parent writable: ${folder.parentFile?.canWrite()}",
            )
        }
    }

    private fun remove(file: File, what: String) {
        if (!file.delete() && file.exists()) {
            log("$what failed: ${stateOf(file)}")
        }
    }

    /** File's rename and delete give no reason: what can be seen of it. */
    private fun stateOf(file: File): String = "file exists: ${file.exists()}, folder writable: ${folder.canWrite()}"

    private fun recording(file: File): Recording =
        Recording(file.name.removeSuffix(WAV), file, file.length(), readDurationMs(file))

    private fun readDurationMs(file: File): Long? =
        try {
            durationMs(file)
        } catch (e: Exception) {
            log("length not read: ${e.describedWithout(file)}")
            null
        }

    private fun files(suffix: String): List<File> =
        content().filter { it.isFile && it.name.endsWith(suffix) }.sortedBy { it.name }

    /** Everything in the folder; nothing if it does not exist yet. */
    private fun content(): List<File> {
        val found = folder.listFiles()
        if (found == null && folder.exists()) {
            log("recordings folder cannot be read: directory: ${folder.isDirectory}, readable: ${folder.canRead()}")
        }
        return found.orEmpty().toList()
    }

    /** Names of the recordings, of the unfinished takes and of the unfinished saves. */
    private fun takenNames(except: File? = null): List<String> =
        content().map { it.name }
            .filter { it != except?.name }
            .mapNotNull {
                when {
                    it.endsWith(PART) -> it.removeSuffix(PART)
                    it.endsWith(SAVING) -> it.removeSuffix(SAVING)
                    it.endsWith(WAV) -> it.removeSuffix(WAV)
                    else -> null
                }
            }

    private fun newestFirst(recordings: List<Recording>): List<Recording> =
        recordings.sortedWith(
            compareByDescending<Recording> { it.file.lastModified() }.thenByDescending { it.name },
        )
}

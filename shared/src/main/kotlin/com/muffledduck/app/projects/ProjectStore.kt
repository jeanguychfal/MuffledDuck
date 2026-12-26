package com.muffledduck.app.projects

import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** The level of a track that is the longest in a project file. */
private const val LONGEST_LEVEL_DB = -30
private const val PROJECT = "project.muffledduck"
private const val PROJECT_SAVING = "project.muffledduck.saving"
private const val DELETING = "project.muffledduck.deleting"
private const val JOURNAL = "save.muffledduck"
private const val JOURNAL_SAVING = "save.muffledduck.saving"
private const val WAV = ".wav"
private const val UNNAMED = "sound"
private const val LONGEST_NAME = 255
private const val MOST_SOUNDS = 1000
private const val SPARE_BYTES = 1_000_000L
private const val PERCENT_ABOVE = 300_000_000L

/** At least as long as any size or time: the limits of a project file are checked before the files are there. */
private const val MOST = 999_999_999_999_999_999L

/** The temporary files that a save makes: no other file is taken for one. */
private val temporary = Regex("""new-\d+\.wav\.saving|project\.muffledduck\.saving|save\.muffledduck\.saving""")

/** A project of the list. [tracks] is null if it is damaged or newer. [sounds] are shown names. */
data class ProjectEntry(
    val name: String,
    val folder: File,
    val sizeBytes: Long,
    val savedAtMs: Long,
    val tracks: Int?,
    val sounds: List<String>,
    val unused: List<Recording>,
    val canDelete: Boolean,
)

sealed interface OpenedProject {
    class Read(val document: ProjectDocument, val sounds: List<Recording>) : OpenedProject
    class Damaged(val sounds: List<Recording>, val unreadable: List<String>) : OpenedProject
    data object Newer : OpenedProject
    data object Gone : OpenedProject
}

/**
 * The folder of projects (ADR 0015). Blocking: audio-control thread only. Never throws what [Disk] throws.
 *
 * A project folder can come from elsewhere: what it holds is untrusted. A file is deleted only if a project file or a
 * journal says that the app made it, and only if it is an ordinary file; a link is not followed and nothing is written
 * through one. [privateFolder]: no one but the app puts files there, as on the phone. [log] never gets a name or a path.
 */
class ProjectStore(
    private val folder: File,
    private val recordings: File,
    private val privateFolder: Boolean,
    private val durationMs: (File) -> Long?,
    private val disk: Disk,
    private val now: () -> Long,
    private val log: (String) -> Unit,
) {
    /** Why a save stops, for the log, with what it answers. */
    private class Refused(val why: String, val outcome: SaveOutcome = SaveOutcome.NotSaved) : Exception(why)

    /** A sound of a save: the file that it will have, and the one that it is written in first. */
    private class Planned(val sound: ProjectSound, val name: String, val file: String) {
        var made: OwnedFile? = null
        var temporary: File? = null
        var missing = false
    }

    /**
     * Once, before anything else: undoes the saves and finishes the deletes that were stopped, then deletes the
     * leftovers of the projects that [waiting], the safety copy, does not name.
     */
    fun recover(waiting: ProjectDocument?) {
        val named = waiting?.namedProjects().orEmpty().map(::folded).toSet()
        var undone = 0
        var deleted = 0
        var tidied = 0
        // A link can lead anywhere, to another project too: nothing is deleted through one.
        for (project in folders().filter { isFolder(it) }) {
            try {
                if (!exists(File(project, PROJECT)) && exists(File(project, DELETING))) {
                    finishDelete(project, asked = false)
                    deleted++
                    continue
                }
                if (exists(File(project, JOURNAL))) {
                    undoSave(project)
                    undone++
                } else if (read(File(project, PROJECT)) is ReadText.Read) {
                    removeTemporaries(project)
                }
                if (folded(project.name) !in named && tidyFolder(project)) {
                    tidied++
                }
            } catch (e: IOException) {
                log("recovery failed: ${described(e)}")
            }
        }
        if (undone + deleted + tidied > 0) {
            log("recovery: $undone saves, $deleted deletes, $tidied tidied")
        }
    }

    /** Last saved first. Reads no sound. */
    fun list(): List<ProjectEntry> =
        folders().filter { exists(File(it, PROJECT)) }
            .map { entry(it) }
            .sortedWith(compareByDescending<ProjectEntry> { it.savedAtMs }.thenBy { it.name })

    fun open(name: String): OpenedProject {
        val project = projectFolder(name) ?: return OpenedProject.Gone
        return when (val read = read(File(project, PROJECT))) {
            null -> OpenedProject.Gone
            ReadText.Newer -> OpenedProject.Newer
            is ReadText.Damaged -> soundsOf(project)
            is ReadText.Read -> OpenedProject.Read(
                read.document,
                read.document.sounds.map { recording(it.name, find(project, it.file)) },
            )
        }
    }

    /** As the table "Saving" of ADR 0015: the numbers are its steps. */
    fun save(request: SaveRequest, onPercent: (Int) -> Unit): SaveOutcome {
        val started = now()
        val project = File(folder, request.name)
        var step = 0
        var written = false
        var replaced = false
        var sound = ""
        var saved: SaveOutcome.Saved? = null

        fun failed(why: String, outcome: SaveOutcome): SaveOutcome {
            log("not saved at step $step: $why, free ${freeBytes()} bytes")
            if (written) {
                try {
                    undoSave(project)
                } catch (e: IOException) {
                    log("a failed save not undone: ${described(e)}")
                }
            }
            return outcome
        }

        try {
            // 0
            val former = former(request, project)
            val planned = plan(request, project, former)
            val bytes = planned.sumOf { bytesOf(it) }
            if (freeBytes() < bytes + SPARE_BYTES) {
                throw Refused("no space for $bytes bytes")
            }
            val refs = planned.map { SoundRef(it.name, it.file) }
            var document = request.document(refs).copy(
                savedAtMs = now().coerceAtLeast(0),
                leftovers = leftovers(project, former, refs),
                project = null,
            )
            // With the longest that a new file can be recorded as: none is there yet.
            val longest = planned.map {
                val isNew = it.sound.make != Make.Keep && !it.missing
                SoundRef(it.name, it.file, made = if (isNew) OwnedFile(it.file, MOST, MOST) else it.made)
            }
            // And with the longest level: *Save this sound* can raise that of its track once the sound is written.
            val levelled = if (planned.any { it.sound.make is Make.Write }) {
                document.tracks.map { it.copy(levelDb = LONGEST_LEVEL_DB) }
            } else {
                document.tracks
            }
            if (!holds(document.copy(sounds = longest, tracks = levelled))) {
                throw Refused("past a limit of the project file")
            }
            // 1
            step = 1
            written = true
            if (request.isNew) {
                makeProjectFolder(request.name)
                disk.syncFolder(folder)
            }
            disk.write(File(project, JOURNAL), ProjectText.writeJournal(emptyList()))
            // 2
            step = 2
            var done = 0L
            var percent = -1
            fun progress(more: Long) {
                done += more
                if (bytes > PERCENT_ABOVE) {
                    val next = (done.coerceAtMost(bytes) * 100.0 / bytes).toInt()
                    if (next != percent) {
                        percent = next
                        onPercent(next)
                    }
                }
            }
            progress(0)
            var number = 0
            for (item in planned) {
                if (item.missing || item.sound.make == Make.Keep) {
                    continue
                }
                sound = item.name
                var temp: File
                do {
                    number++
                    temp = File(project, "new-$number.wav.saving")
                } while (exists(temp))
                item.temporary = temp
                when (val make = item.sound.make) {
                    Make.Copy -> disk.copy(item.sound.recording.file, temp, ::progress)
                    is Make.Write -> {
                        when (make.to(temp)) {
                            Made.Done -> progress(make.bytes)
                            Made.SoundGone -> throw Refused("a sound is gone", SaveOutcome.SoundGone(item.name))
                            Made.NotWritten -> throw Refused("a sound was not written")
                            Made.TooLoud -> throw Refused("a sound is too loud", SaveOutcome.TooLoud)
                        }
                    }
                    Make.Keep -> {}
                }
                disk.sync(temp)
            }
            // 3
            step = 3
            for (item in planned) {
                item.temporary?.let { item.made = owned(it, item.file) }
            }
            val made = planned.filter { it.temporary != null }.mapNotNull { it.made }
            replaceSynced(File(project, JOURNAL_SAVING), File(project, JOURNAL), ProjectText.writeJournal(made))
            disk.syncFolder(project)
            // 4
            step = 4
            for (item in planned) {
                item.temporary?.let { disk.rename(it, File(project, item.file)) }
            }
            disk.syncFolder(project)
            val sounds = planned.map { savedSound(project, it) }
            // 5
            step = 5
            // The tracks are asked for again: the level of one is known only once its sound is written.
            document = document.copy(
                sounds = planned.map { SoundRef(it.name, it.file, made = it.made) },
                tracks = request.document(refs).tracks,
            )
            val temp = writeProjectTemporary(project, document)
            // 6
            step = 6
            disk.replace(temp, File(project, PROJECT))
            replaced = true
            saved = SaveOutcome.Saved(sounds, planned.filter { it.missing }.map { it.name }, document.savedAtMs)
            disk.syncFolder(project)
            // 7
            step = 7
            disk.delete(File(project, JOURNAL))
            log(
                "saved: ${now() - started} ms, ${sounds.size} sounds, $bytes bytes, ${document.tracks.size} tracks",
            )
        } catch (e: Refused) {
            return failed(e.why, e.outcome)
        } catch (e: SourceUnreadable) {
            return failed(described(e), SaveOutcome.SoundGone(sound))
        } catch (e: IOException) {
            // Once the project file is replaced, the save is there: the next start deletes the journal.
            if (!replaced) {
                return failed(described(e), SaveOutcome.NotSaved)
            }
            log("saved, but step $step failed: ${described(e)}")
        }
        return checkNotNull(saved)
    }

    /**
     * Deletes the leftovers of [name] that are as the list says, then replaces the project file without them. Not to be
     * called while a safety copy that names the project waits.
     */
    fun tidy(name: String) {
        val project = projectFolder(name) ?: return
        try {
            tidyFolder(project)
        } catch (e: IOException) {
            log("not tidied: ${described(e)}")
        }
    }

    /** False: nothing changed. */
    fun rename(name: String, to: String): Boolean {
        val project = projectFolder(name) ?: return false
        if (!exists(File(project, PROJECT))) {
            return false
        }
        val target = RecordingNames.clean(to)
        if (target == name) {
            return true
        }
        val others = entries(folder).filter { it != name }
        val empty = others.filter { isEmptyFolder(File(folder, it)) }
        if (FileNames.problem(target, others - empty.toSet()) != null || !FileNames.isSegment(target)) {
            return false
        }
        val removed = mutableListOf<File>()
        return try {
            for (other in empty.filter { folded(it) == folded(target) }) {
                disk.delete(File(folder, other))
                removed.add(File(folder, other))
            }
            disk.rename(project, File(folder, target))
            syncProjects()
            true
        } catch (e: IOException) {
            log("not renamed: ${described(e)}")
            try {
                removed.forEach { disk.makeFolder(it) }
            } catch (again: IOException) {
                log("an empty folder not made again: ${described(again)}")
            }
            false
        }
    }

    /**
     * Deletes what the project made, and its folder if nothing else is in it. A damaged or newer project is deleted only
     * in a private folder, with all that it holds. True once the project has left the list.
     */
    fun delete(name: String): Boolean {
        val project = projectFolder(name) ?: return false
        val file = File(project, PROJECT)
        val read = read(file) ?: return false
        if (read !is ReadText.Read && !privateFolder) {
            return false
        }
        var gone = false
        return try {
            if (read !is ReadText.Read && !isFolder(project)) {
                disk.delete(project) // A link: what it leads to stays.
                syncProjects()
                return true
            }
            if (read is ReadText.Read) {
                undoSave(project)
            }
            // One that is there already, beside the project file, was not left by this delete.
            val old = read(File(project, DELETING))
            if (old is ReadText.Read || old == ReadText.Newer) {
                remove(File(project, DELETING))
            }
            disk.rename(file, File(project, DELETING))
            gone = true
            disk.syncFolder(project)
            finishDelete(project, asked = true)
            true
        } catch (e: IOException) {
            // What is left is deleted at the next start.
            log("delete stopped: ${described(e)}")
            gone
        }
    }

    /** Deletes the sounds that no track uses. False: nothing changed. */
    fun removeUnused(name: String): Boolean {
        val project = projectFolder(name) ?: return false
        val document = (read(File(project, PROJECT)) as? ReadText.Read)?.document ?: return false
        if (hasForeignJournal(project)) {
            return false
        }
        val used = document.tracks.map { it.sound }.toSortedSet().toList()
        if (used.size == document.sounds.size) {
            return true
        }
        val unused = document.sounds.filterIndexed { index, _ -> index !in used }
        val kept = document.copy(
            sounds = used.map { document.sounds[it] },
            tracks = document.tracks.map { it.copy(sound = used.indexOf(it.sound)) },
            leftovers = document.leftovers + unused.mapNotNull { it.made },
        )
        return try {
            if (!holds(kept)) {
                log("unused sounds not removed: past a limit of the project file")
                return false
            }
            removeTemporaries(project)
            replaceProject(project, kept)
            try {
                unused.forEach { deleteSound(project, it, asked = true) }
            } catch (e: IOException) {
                log("an unused sound not deleted: ${described(e)}")
            }
            tidy(name)
            true
        } catch (e: IOException) {
            log("unused sounds not removed: ${described(e)}")
            false
        }
    }

    /** The files of the sounds of [document], a safety copy, in its order. */
    fun files(document: ProjectDocument): List<File> =
        document.sounds.map { sound ->
            val place = when (val place = sound.place) {
                Place.Recordings -> recordings
                is Place.Project -> File(folder, place.name)
                Place.Own -> File(folder, document.project.orEmpty())
            }
            find(place, sound.file)
        }

    /** True if a project has the work of [waiting], at its revision or a later one: nothing of it is unsaved. */
    fun isOutdated(waiting: ProjectDocument): Boolean =
        folders().any { project ->
            val document = (read(File(project, PROJECT)) as? ReadText.Read)?.document
            document != null && document.work == waiting.work && document.revision >= waiting.revision
        }

    // The save

    /** The project as it is, after what a stopped save left is removed. Null for a new one. */
    private fun former(request: SaveRequest, project: File): ProjectDocument? {
        val name = request.name
        if (!FileNames.isSegment(name)) {
            throw Refused("not a name")
        }
        if (request.isNew) {
            val allowed = name == RecordingNames.clean(name) && FileNames.problem(name, emptyList()) == null
            val taken = entries(folder).filter { folded(it) == folded(name) }
            if (!allowed || taken.size > 1 || taken.any { !isEmptyFolder(File(folder, it)) }) {
                throw Refused("the name is not free")
            }
            return null
        }
        val found = read(File(project, PROJECT)) as? ReadText.Read
            ?: throw Refused("no project file that can be read")
        // Asked before anything is touched: the folder may hold another project of this name by now.
        if (request.savedAtMs != null && request.savedAtMs != found.document.savedAtMs) {
            throw Refused("not the project as the window has it")
        }
        undoSave(project)
        if (exists(File(project, JOURNAL))) {
            throw Refused("a journal that the app did not write")
        }
        return (read(File(project, PROJECT)) as? ReadText.Read)?.document
            ?: throw Refused("no project file that can be read")
    }

    /** The names and files of the sounds. A new one is free among all that is in the folder, and all that is listed. */
    private fun plan(request: SaveRequest, project: File, former: ProjectDocument?): List<Planned> {
        val listed = former?.let { document -> document.sounds.map { it.file } + document.leftovers.map { it.file } }
            .orEmpty()
        val kept = request.sounds.filter { it.make == Make.Keep }.map { it.recording }
        val names = kept.map { it.name }.toMutableList()
        val files = (entries(project) + listed + kept.map { it.file.name }).toMutableList()
        val listedNames = listed.associateBy(::folded)
        // What was recorded of each file when the app made it: never what is there now.
        val recorded = former?.let { document ->
            document.leftovers.filter(::isRecord) + document.sounds.mapNotNull { it.made }
        }.orEmpty().associateBy { folded(it.file) }
        return request.sounds.map { sound ->
            val recording = sound.recording
            val planned = if (sound.make == Make.Keep) {
                // A file of the folder that the project does not list is the user's: it is not taken over.
                val ours = recording.file.parentFile == project &&
                    (folded(recording.file.name) in listedNames || !exists(recording.file))
                if (former == null || !ours) {
                    throw Refused("a sound to keep is not the project's")
                }
                // The name under which the project has it, unless the file found under another case is ours.
                val record = recorded[folded(recording.file.name)]
                val name = listedNames[folded(recording.file.name)]
                val ourName = record != null && isAsListed(recording.file, record)
                val file = if (name == null || ourName) recording.file.name else name
                Planned(sound, recording.name, file).apply {
                    made = record?.copy(file = file)
                    missing = !isOrdinary(recording.file)
                }
            } else {
                val name = RecordingNames.firstFree(shown(recording.name), names)
                names.add(name)
                val file = FileNames.forSound(name, files)
                files.add(file)
                Planned(sound, name, file)
                    .apply { missing = sound.make == Make.Copy && isGone(recording.file) }
            }
            planned
        }
    }

    /** A source that is not there, or a link in a project folder, which is no sound of it. */
    private fun isGone(source: File): Boolean =
        isAbsent(source) ||
            (source.parentFile?.parentFile == folder && attributes(source)?.isSymbolicLink == true)

    /** A shown name that the project file takes: 1 to 255 characters, with "-" for a control character. */
    private fun shown(name: String): String {
        val kept = name.map { if (it.isISOControl()) '-' else it }.joinToString("")
        // Room for " (1000)".
        return RecordingNames.shortened(kept, LONGEST_NAME - 7).ifEmpty { UNNAMED }
    }

    private fun bytesOf(item: Planned): Long =
        when (val make = item.sound.make) {
            Make.Keep -> 0
            Make.Copy -> if (item.missing) 0 else item.sound.recording.file.length()
            is Make.Write -> make.bytes
        }

    /**
     * The files that the project made and that are not among the sounds to save, with what was recorded of them. A sound
     * that the app never made, at whose name there is now a file, stays listed with no record, so that Undo finds it;
     * that file matches nothing, and is never deleted as a leftover.
     */
    private fun leftovers(project: File, former: ProjectDocument?, sounds: List<SoundRef>): List<OwnedFile> {
        if (former == null) {
            return emptyList()
        }
        val kept = sounds.map { folded(it.file) }.toSet()
        val dropped = former.sounds.filter { folded(it.file) !in kept }.mapNotNull {
            it.made ?: noRecord(it.file).takeIf { _ -> exists(find(project, it.file)) }
        }
        return former.leftovers.filter { folded(it.file) !in kept } + dropped
    }

    private fun noRecord(file: String) = OwnedFile(file, 0, 0)

    private fun isRecord(file: OwnedFile): Boolean = file != noRecord(file.file)

    private fun makeProjectFolder(name: String) {
        val project = File(folder, name)
        val empty = entries(folder).firstOrNull { folded(it) == folded(name) }
        if (empty != null && empty != name) {
            disk.rename(File(folder, empty), project)
        }
        disk.makeFolder(project)
    }

    private fun savedSound(project: File, item: Planned): Recording {
        val file = if (item.sound.make == Make.Keep) item.sound.recording.file else File(project, item.file)
        val size = if (item.missing) 0 else file.length()
        val duration = when {
            item.missing -> null
            item.sound.make is Make.Write -> readDurationMs(file)
            else -> item.sound.recording.durationMs
        }
        return Recording(item.name, file, size, duration)
    }

    /** True if a project file of [document] is read as it. */
    private fun holds(document: ProjectDocument): Boolean =
        (ProjectText.read(ProjectText.write(document, TextKind.Project), TextKind.Project) as? ReadText.Read)
            ?.document == document

    /** [to] is replaced by a file of [bytes], written and synced as [temp]. */
    private fun replaceSynced(temp: File, to: File, bytes: ByteArray) {
        remove(temp)
        disk.write(temp, bytes)
        disk.sync(temp)
        disk.replace(temp, to)
    }

    /** The new project file, written, synced and read back: it must be [document]. */
    private fun writeProjectTemporary(project: File, document: ProjectDocument): File {
        val temp = File(project, PROJECT_SAVING)
        remove(temp)
        disk.write(temp, ProjectText.write(document, TextKind.Project))
        disk.sync(temp)
        if ((read(temp) as? ReadText.Read)?.document != document) {
            throw IOException("the project file is not as written")
        }
        return temp
    }

    private fun replaceProject(project: File, document: ProjectDocument) {
        disk.replace(writeProjectTemporary(project, document), File(project, PROJECT))
        disk.syncFolder(project)
    }

    // Clean-up

    /**
     * Removes what a save that did not end left (and one code does it at once and at the next start). Nothing is touched
     * if the project file is damaged or newer, or if the journal is not the app's.
     */
    private fun undoSave(project: File) {
        val read = read(File(project, PROJECT))
        if (read != null && read !is ReadText.Read) {
            return
        }
        val journal = File(project, JOURNAL)
        if (exists(journal)) {
            val made = journalFiles(journal) ?: return
            val document = (read as? ReadText.Read)?.document
            val listed = document?.let { it.sounds.map { sound -> sound.file } + it.leftovers.map { file -> file.file } }
                .orEmpty().map(::folded).toSet()
            for (file in made) {
                val found = find(project, file.file)
                if (folded(file.file) !in listed && isAsListed(found, file)) {
                    disk.delete(found)
                }
            }
            removeTemporaries(project)
            disk.delete(journal)
        } else if (read != null) {
            removeTemporaries(project)
        }
        if (read == null && isEmptyFolder(project)) {
            disk.delete(project)
        }
    }

    /** A journal that the app did not write: nothing in its folder is cleaned. */
    private fun hasForeignJournal(project: File): Boolean {
        val journal = File(project, JOURNAL)
        return exists(journal) && journalFiles(journal) == null
    }

    /**
     * The files of the journal. Empty for one whose first writing was stopped, or lost by a power cut. Null: not a
     * journal of the app.
     */
    private fun journalFiles(journal: File): List<OwnedFile>? {
        val bytes = bytesOf(journal) ?: return null
        ProjectText.readJournal(bytes)?.let { return it }
        val first = ProjectText.writeJournal(emptyList())
        val stopped = bytes.size < first.size && bytes.indices.all { bytes[it] == first[it] }
        return if (stopped || bytes.all { it == 0.toByte() }) emptyList() else null
    }

    private fun tidyFolder(project: File): Boolean {
        if (!isFolder(project) || hasForeignJournal(project)) {
            return false
        }
        val document = (read(File(project, PROJECT)) as? ReadText.Read)?.document ?: return false
        if (document.leftovers.isEmpty()) {
            return false
        }
        var deleted = 0
        // A file that differs is the user's now, and one that is gone needs nothing: both leave the list.
        val left = document.leftovers.filter { leftover ->
            val file = find(project, leftover.file)
            if (!isAsListed(file, leftover)) {
                false
            } else {
                try {
                    disk.delete(file)
                    deleted++
                    false
                } catch (e: IOException) {
                    log("a leftover not deleted: ${described(e)}")
                    true
                }
            }
        }
        if (left.size == document.leftovers.size) {
            return false
        }
        val tidied = document.copy(leftovers = left)
        removeTemporaries(project)
        replaceProject(project, tidied)
        log("tidied: $deleted deleted, ${left.size} left")
        return true
    }

    /** From the renamed project file on: the files that it lists, itself, then the folder. */
    private fun finishDelete(project: File, asked: Boolean) {
        val deleting = File(project, DELETING)
        val read = read(deleting) ?: return
        if (read is ReadText.Read) {
            for (sound in read.document.sounds) {
                deleteSound(project, sound, asked)
            }
            for (leftover in read.document.leftovers) {
                val file = find(project, leftover.file)
                if (isAsListed(file, leftover)) {
                    disk.delete(file)
                }
            }
            if (!hasForeignJournal(project)) {
                removeTemporaries(project)
                remove(File(project, JOURNAL))
            }
        } else if (privateFolder) {
            for (name in entries(project) - DELETING) {
                deleteWhole(File(project, name))
            }
        } else {
            return
        }
        disk.delete(deleting)
        if (isEmptyFolder(project)) {
            disk.delete(project)
            syncProjects()
        }
    }

    /**
     * The file of a sound that a question names, if the app made one. Under its exact name it goes changed or not, when
     * the user has just said yes ([asked]). Else, at a start or under another case, only as it is recorded.
     */
    private fun deleteSound(project: File, sound: SoundRef, asked: Boolean) {
        val made = sound.made ?: return
        if (asked && sound.file in entries(project)) {
            remove(File(project, sound.file))
            return
        }
        val found = find(project, sound.file)
        if (isAsListed(found, made)) {
            disk.delete(found)
        }
    }

    /** After a rename or a delete, which is done: a failure is only logged. */
    private fun syncProjects() {
        try {
            disk.syncFolder(folder)
        } catch (e: IOException) {
            log("the folder of projects not synced: ${described(e)}")
        }
    }

    /** A link is deleted, never followed. */
    private fun deleteWhole(file: File) {
        if (isFolder(file)) {
            for (name in entries(file)) {
                deleteWhole(File(file, name))
            }
        }
        disk.delete(file)
    }

    private fun removeTemporaries(project: File) {
        for (name in entries(project).filter { temporary.matches(it) }) {
            remove(File(project, name))
        }
    }

    /** Only an ordinary file: a link or a folder was not made by the app. */
    private fun remove(file: File) {
        if (isOrdinary(file)) {
            disk.delete(file)
        }
    }

    // Reading. No link is followed.

    private fun entry(project: File): ProjectEntry {
        val file = File(project, PROJECT)
        val document = (read(file) as? ReadText.Read)?.document
        if (document == null) {
            val size = entries(project).map { File(project, it) }.filter { isOrdinary(it) }.sumOf { it.length() }
            return ProjectEntry(
                project.name, project, size, file.lastModified(), null, emptyList(), emptyList(), privateFolder,
            )
        }
        val sounds = document.sounds.map { it.name to find(project, it.file) }
        val own = sounds.map { it.second } +
            document.leftovers.map { find(project, it.file) to it }.filter { isAsListed(it.first, it.second) }
                .map { it.first }
        val size = (own + file).filter { isOrdinary(it) }.sumOf { it.length() }
        val used = document.tracks.map { it.sound }.toSet()
        val unused = sounds.filterIndexed { index, _ -> index !in used }.map { (name, sound) ->
            Recording(name, sound, if (isOrdinary(sound)) sound.length() else 0, null)
        }
        return ProjectEntry(
            project.name,
            project,
            size,
            document.savedAtMs,
            document.tracks.size,
            document.sounds.map { it.name },
            unused,
            true,
        )
    }

    /** The ordinary ".wav" files of a damaged project, by name. */
    private fun soundsOf(project: File): OpenedProject.Damaged {
        val sounds = mutableListOf<Recording>()
        val unreadable = mutableListOf<String>()
        val files = entries(project)
            .filter { it.endsWith(WAV, ignoreCase = true) && !it.startsWith('.') }
            .sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })
        for (file in files.map { File(project, it) }.filter { isOrdinary(it) }) {
            val name = file.name.dropLast(WAV.length)
            // A safety copy must be able to name the file.
            val duration = if (FileNames.isSegment(file.name)) readDurationMs(file) else null
            if (duration == null || duration == 0L) {
                unreadable.add(name)
            } else if (sounds.size < MOST_SOUNDS) {
                sounds.add(Recording(shown(name), file, file.length(), duration))
            }
        }
        return OpenedProject.Damaged(sounds, unreadable)
    }

    private fun recording(name: String, file: File): Recording =
        if (isOrdinary(file)) {
            Recording(name, file, file.length(), readDurationMs(file))
        } else {
            Recording(name, file, 0, null)
        }

    private fun readDurationMs(file: File): Long? =
        try {
            durationMs(file)
        } catch (e: Exception) {
            log("length not read: ${e.javaClass.simpleName}")
            null
        }

    /** Null: nothing has this name. */
    private fun read(file: File): ReadText? {
        if (!exists(file)) {
            return null
        }
        val bytes = bytesOf(file)
        val read = if (bytes == null) {
            ReadText.Damaged("not a file that can be read, or too large")
        } else {
            ProjectText.read(bytes, TextKind.Project)
        }
        if (read is ReadText.Damaged) {
            log("project file damaged: ${read.why}")
        } else if (read is ReadText.Read && read.ignored > 0) {
            log("project file: ${read.ignored} unknown keys and sections ignored")
        }
        return read
    }

    /** Null if it is not an ordinary file of a size that the app writes, or cannot be read. */
    private fun bytesOf(file: File): ByteArray? {
        val attributes = attributes(file)
        if (attributes == null || !attributes.isRegularFile || attributes.size() > ProjectText.MAX_BYTES) {
            return null
        }
        return try {
            file.readBytes()
        } catch (e: IOException) {
            log("not read: ${described(e)}")
            null
        }
    }

    // The folders

    /** The folders that can be projects: a safety copy could not name another. */
    private fun folders(): List<File> =
        entries(folder).filter { FileNames.isSegment(it) }.sorted().map { File(folder, it) }.filter { it.isDirectory }

    private fun projectFolder(name: String): File? =
        File(folder, name).takeIf { FileNames.isSegment(name) && it.isDirectory }

    private fun entries(of: File): List<String> = of.list()?.toList().orEmpty()

    /** The entry [name] of [parent], or else the only one that differs from it by case. */
    private fun find(parent: File, name: String): File {
        val exact = File(parent, name)
        if (exists(exact)) {
            return exact
        }
        val other = entries(parent).singleOrNull { folded(it) == folded(name) }
        return if (other == null) exact else File(parent, other)
    }

    /** As the project file compares names. */
    private fun folded(name: String): String =
        String(CharArray(name.length) { name[it].uppercaseChar().lowercaseChar() })

    private fun attributes(file: File): BasicFileAttributes? =
        try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (e: IOException) {
            null
        } catch (e: InvalidPathException) {
            null
        }

    /** False only if it is surely not there. */
    private fun exists(file: File): Boolean = !isAbsent(file, LinkOption.NOFOLLOW_LINKS)

    private fun isAbsent(file: File, vararg options: LinkOption): Boolean =
        try {
            Files.notExists(file.toPath(), *options)
        } catch (e: InvalidPathException) {
            true
        }

    private fun isOrdinary(file: File): Boolean = attributes(file)?.isRegularFile == true

    /** A folder itself, not a link to one. */
    private fun isFolder(file: File): Boolean = attributes(file)?.let { it.isDirectory && !it.isOther } == true

    private fun isEmptyFolder(file: File): Boolean = isFolder(file) && file.list()?.isEmpty() == true

    private fun owned(file: File, name: String): OwnedFile =
        OwnedFile(name, file.length(), file.lastModified().coerceAtLeast(0))

    /** True if [file] is the one that the app made: an ordinary file with the size and time of [listed]. */
    private fun isAsListed(file: File, listed: OwnedFile): Boolean =
        isRecord(listed) && isOrdinary(file) && owned(file, listed.file) == listed

    private fun freeBytes(): Long {
        var at: File? = folder.absoluteFile
        while (at != null && !at.exists()) {
            at = at.parentFile
        }
        return at?.usableSpace ?: 0
    }

    /** The cause of a failure, for the log. Most messages of the file system hold a path, and so a name. */
    private fun described(e: IOException): String {
        val cause = when {
            e is FileSystemException -> e.reason
            e.javaClass == IOException::class.java -> e.message
            else -> null
        }
        return if (cause == null) e.javaClass.simpleName else "${e.javaClass.simpleName}: $cause"
    }
}

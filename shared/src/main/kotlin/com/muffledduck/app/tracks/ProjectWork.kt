package com.muffledduck.app.tracks

import com.muffledduck.app.projects.Make
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectSound
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.projects.SavedTrack
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/** The limits of a project file (ADR 0015). */
private const val LONGEST_NAME = 255
private const val LARGEST_SCALE = 20_000

/**
 * The project of the window (ADR 0015): what is saved, what a save writes, and where the copies are. One for each
 * window. Main thread, no file is read or written. [projects] is the folder of projects; null: there are none.
 */
internal class ProjectWork(private val projects: File?) {
    /** What Save writes of a track. Files are compared ignoring case, as the project file does. */
    private data class Written(
        val file: String,
        val edits: List<Edit>,
        val start: Long,
        val levelDb: Int,
        val muted: Boolean,
    )

    /** Which window saves, and how many changes it had: for the safety copy. */
    private var work = UUID.randomUUID().toString()
    private var revision = 0L

    /** The tracks of the last save; null: none is known. */
    private var savedTracks: List<Written>? = null

    private val tidy = mutableSetOf<String>()

    /** The project; null: the work has none. */
    var name: String? = null
        private set

    /** The project's sounds, used or not; without a project, those of a damaged or lost one. */
    var sounds: List<Recording> = emptyList()
        private set

    /** The copies that the last save made of sounds that were not the project's: for [TrackHistory.moved]. */
    var added: List<Recording> = emptyList()
        private set

    /** The projects to tidy at closing. */
    val touched: Set<String> get() = tidy

    /**
     * The window opens the project [name] with its [sounds], in the order of [saved], its project file. Without a
     * name: the [sounds] of a damaged project.
     */
    fun opened(name: String?, sounds: List<Recording>, saved: ProjectDocument? = null) {
        this.name = name
        this.sounds = sounds
        savedTracks = saved?.tracks?.map { written(sounds[it.sound].file, it.edits, it.start, it.levelDb, it.muted) }
    }

    /**
     * Continue: the window is that of [waiting] again, a safety copy whose files [all] are, in its order. After
     * [opened] if its project can still be read; the tracks are then compared with that.
     */
    fun resumed(waiting: ProjectDocument, all: List<Recording>) {
        work = waiting.work
        revision = waiting.revision
        // A recording that is in no project folder is not a sound of the project yet.
        sounds = all.filter { projectOf(it.file) != null }
        name?.let { tidy.add(it) }
    }

    /** Undo: the sounds as the step has them. */
    fun restore(sounds: List<Recording>) {
        this.sounds = sounds
    }

    /** True if Save would write other tracks than those of the last save. */
    fun isUnsaved(tracks: List<Track>): Boolean =
        savedTracks != tracks.map { written(it.recording.file, it.edits, it.start, it.levelDb, it.muted) }

    /**
     * For the first save and Save as: the first track's name, or without a project that of the one whose folder has
     * all the sounds. Free among [taken]. [tracks] is not empty.
     */
    fun proposedName(tracks: List<Track>, taken: Collection<String>): String {
        val all = sounds + tracks.map { it.recording }
        val folder = all.map { projectOf(it.file) }.toSet().singleOrNull()
        val wanted = folder.takeIf { name == null } ?: tracks.first().recording.name
        return RecordingNames.firstFree(RecordingNames.clean(wanted), taken)
    }

    /** One more change: a safety copy made before is out of date after the next save. */
    fun changed() {
        revision++
    }

    /** The safety copy: the sounds of the project, used or not, and the others of the tracks, where they are. */
    fun unsavedDocument(tracks: List<Track>): ProjectDocument {
        val all = (sounds + tracks.map { it.recording }).distinctBy { it.file }
        val indexes = all.withIndex().associate { it.value.file to it.index }
        val refs = all.map { sound ->
            val place = projectOf(sound.file)?.let { Place.Project(it) } ?: Place.Recordings
            SoundRef(shownName(sound.name), sound.file.name, place)
        }
        val saved = tracks.map { saved(it, indexes.getValue(it.recording.file)) }
        return ProjectDocument(work, revision, 0, refs, saved, project = name)
    }

    /**
     * The save of [tracks], as they are now, into [name], or the project of the window. [isNew]: a first save or
     * Save as, which copies every sound.
     *
     * *Save this sound*: [written] is the sound worked out from the edits of the track [of], under its own shown name
     * for a copy. With [replace] it takes the place of the track's sound, which no other track may use.
     */
    fun request(
        name: String?,
        isNew: Boolean,
        tracks: List<Track>,
        written: ProjectSound? = null,
        of: Int? = null,
        replace: Boolean = false,
    ): SaveRequest {
        val target = requireNotNull(name ?: this.name) { "no project to save into" }
        require((written == null) == (of == null)) { "a written sound and its track go together" }
        require(written != null || !replace) { "nothing to replace with" }
        val changed = of?.let { id -> requireNotNull(tracks.find { it.id == id }) { "no such track" } }
        val replaced = changed?.recording?.file?.takeIf { replace }
        require(tracks.none { it.id != of && it.recording.file == replaced }) { "another track uses the sound" }

        // A sound that is replaced and was not yet the project's is not copied at all.
        val others = tracks.filterNot { replaced != null && it.id == of }.map { it.recording }
        val all = (sounds + others).distinctBy { it.file }
        val entries = all.map { sound ->
            val kept = !isNew && sound.file.parentFile == projects?.let { File(it, target) }
            if (written != null && sound.file == replaced) {
                written
            } else {
                ProjectSound(sound, if (kept) Make.Keep else Make.Copy)
            }
        }.toMutableList()
        if (written != null && written !in entries) {
            entries.add(written)
        }

        val indexes = entries.withIndex()
            .filter { it.value !== written }
            .associate { it.value.recording.file to it.index }
        val saved = tracks.map { track ->
            if (written != null && track.id == of) {
                val frames = requireNotNull(lengthAfter(track.recordedFrames, track.edits)) { "an edit is out" }
                saved(track, entries.indexOf(written)).copy(recordedFrames = frames, edits = emptyList())
            } else {
                saved(track, indexes.getValue(track.recording.file))
            }
        }
        val work = work
        val revision = revision
        val project = this.name
        return SaveRequest(target, isNew, entries) { refs ->
            ProjectDocument(work, revision, 0, refs, saved, project = project)
        }
    }

    /**
     * After the save of [request], made of [tracks]. The work is now that project's. Gives the copies by the files that
     * they are copies of: what the tracks, the steps of Undo and the preview are to use from now on. A sound that the
     * save worked out is no copy: it is in [SaveOutcome.Saved.sounds], at its place in the request.
     */
    fun saved(request: SaveRequest, outcome: SaveOutcome.Saved, tracks: List<Track>): Map<File, Recording> {
        val former = sounds.map { it.file }.toSet()
        val copies = request.sounds.zip(outcome.sounds)
            .filter { (sent, _) -> sent.make == Make.Copy }
            .associate { (sent, got) -> sent.recording.file to got }
        added = tracks.map { it.recording.file }.distinct().filterNot { it in former }.mapNotNull { copies[it] }
        val document = request.document(outcome.sounds.map { SoundRef(it.name, it.file.name) })
        savedTracks = document.tracks.map {
            written(outcome.sounds[it.sound].file, it.edits, it.start, it.levelDb, it.muted)
        }
        name = request.name
        tidy.add(request.name)
        sounds = outcome.sounds
        return copies
    }

    private fun written(file: File, edits: List<Edit>, start: Long, levelDb: Int, muted: Boolean): Written =
        Written(file.path.lowercase(Locale.ROOT), edits, start, levelDb, muted)

    private fun saved(track: Track, sound: Int): SavedTrack =
        SavedTrack(
            sound, track.sampleRate, track.recordedFrames,
            (track.scale * 1000).roundToInt().coerceIn(1, LARGEST_SCALE),
            track.edits, track.start, track.levelDb, track.muted,
        )

    /** The name of the project whose folder has [file]; null: it is in none. */
    private fun projectOf(file: File): String? =
        file.parentFile?.takeIf { projects != null && it.parentFile == projects }?.name

    /** A shown name that the safety copy takes. */
    private fun shownName(name: String): String =
        name.map { if (it.isISOControl()) '-' else it }.joinToString("").take(LONGEST_NAME)
}

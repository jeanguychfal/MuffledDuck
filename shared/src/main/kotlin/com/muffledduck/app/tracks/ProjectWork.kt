package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.projects.Make
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectSound
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.projects.SavedPoint
import com.muffledduck.app.projects.SavedSection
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
        val autotune: Autotune?,
        val tempo: Int,
        val marks: List<Long>,
        val evening: List<SavedPoint>,
        val count: Int?,
        val sections: List<SavedSection>,
    )

    /** What the last [request] was made of, until [afterSave]. */
    private class Pending(val request: SaveRequest, val tracks: List<Track>, val of: Int?, val written: ProjectSound?)

    /** What the tracks and the preview are after a save. [files]: the copies, by the files that they are copies of. */
    class Moved(val tracks: List<Track>, val files: Map<File, Recording>)

    /** Which window saves, and how many changes it had: for the safety copy. */
    private var work = UUID.randomUUID().toString()
    private var revision = 0L

    /** What the last safety copy or save holds, without its revision. */
    private var written: ProjectDocument? = null

    private var pending: Pending? = null
    private var continued = false

    /** The tracks of the last save; null: none is known. */
    private var savedTracks: List<Written>? = null

    /** The time of the last save of the project, by which its folder is known to hold it still; 0: no project. */
    private var savedAtMs = 0L

    private val tidy = mutableSetOf<String>()

    /** The project; null: the work has none. */
    var name: String? = null
        private set

    /** The project's sounds, used or not; without a project, those of a damaged or lost one. */
    var sounds: List<Recording> = emptyList()
        private set

    /** Without a project, the one whose folder has all the [sounds]; else null. */
    val soundsFrom: String?
        get() = if (name != null) null else sounds.map { projectOf(it.file) }.distinct().singleOrNull()

    /** The projects to tidy at closing. */
    val touched: Set<String> get() = tidy

    /**
     * The window opens the project [name] with its [sounds], in the order of [saved], its project file. Without a
     * name: the [sounds] of a damaged project.
     */
    fun opened(name: String?, sounds: List<Recording>, saved: ProjectDocument? = null) {
        check(!continued) { "opened comes before resumed" }
        this.name = name
        this.sounds = sounds
        savedTracks = saved?.tracks?.map { written(sounds[it.sound].file, it) }
        savedAtMs = saved?.savedAtMs ?: 0
    }

    /**
     * Continue: the window is that of [waiting] again, a safety copy whose files [all] are, in its order. After
     * [opened] if its project can still be read; the tracks are then compared with that.
     */
    fun resumed(waiting: ProjectDocument, all: List<Recording>) {
        continued = true
        work = waiting.work
        revision = waiting.revision
        written = waiting.copy(revision = 0)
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
        savedTracks != tracks.map { written(it.recording.file, saved(it, 0)) }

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

    /**
     * The safety copy: the sounds of the project, used or not, and the others of the tracks, where they are. Its
     * revision is one more if it holds something else than the last one, or than the last save: so what differs from
     * a save is never taken for saved.
     */
    fun unsavedDocument(tracks: List<Track>): ProjectDocument {
        val content = content(tracks)
        if (content != written) {
            revision++
            written = content
        }
        return content.copy(revision = revision)
    }

    private fun content(tracks: List<Track>): ProjectDocument {
        val all = (sounds + tracks.map { it.recording }).distinctBy { it.file }
        val indexes = all.withIndex().associate { it.value.file to it.index }
        val refs = all.map { sound ->
            val place = projectOf(sound.file)?.let { Place.Project(it) } ?: Place.Recordings
            SoundRef(shownName(sound.name), sound.file.name, place)
        }
        val saved = tracks.map { saved(it, indexes.getValue(it.recording.file)) }
        return ProjectDocument(work, 0, savedAtMs, refs, saved, project = name)
    }

    /**
     * The save of [tracks], as they are now, into [name], or the project of the window. [isNew]: a first save or
     * Save as, which copies every sound.
     *
     * *Save this sound*: [written] is the sound worked out from the edits of the track [of], under its own shown name
     * for a copy. With [replace] it takes the place of the track's sound, which no other track may use. That track
     * then has the autotune [kept], and its level is up by [raisedByDb], asked each time the document is made: that
     * is known once the sound is written.
     */
    fun request(
        name: String?,
        isNew: Boolean,
        tracks: List<Track>,
        written: ProjectSound? = null,
        of: Int? = null,
        replace: Boolean = false,
        kept: Autotune? = null,
        raisedByDb: () -> Int = { 0 },
    ): SaveRequest {
        val target = requireNotNull(name ?: this.name) { "no project to save into" }
        require((written == null) == (of == null)) { "a written sound and its track go together" }
        require(written != null || !replace) { "nothing to replace with" }
        val changed = of?.let { id -> requireNotNull(tracks.find { it.id == id }) { "no such track" } }
        val replaced = changed?.recording?.file?.takeIf { replace }
        require(tracks.none { it.id != of && it.recording.file == replaced }) { "another track uses the sound" }

        // A sound that is replaced gives way to the written one, and is not copied if it was not the project's.
        val all = (sounds + tracks.map { it.recording }).distinctBy { it.file }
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
                val heard = track.heardFrames
                // Its tempos and evening are written too. What of its autotune is not: see NoteRules.kept.
                saved(
                    track.copy(autotune = kept, tempo = SAME_TEMPO, evening = emptyList()), entries.indexOf(written),
                ).copy(
                    recordedFrames = heard, edits = emptyList(), marks = writtenMarks(track, heard),
                    sections = writtenSections(track, heard),
                )
            } else {
                saved(track, indexes.getValue(track.recording.file))
            }
        }
        val work = work
        val revision = revision
        val project = this.name
        val request = SaveRequest(target, isNew, entries, savedAtMs.takeUnless { isNew }) { refs ->
            val up = raisedByDb()
            val levelled = saved.mapIndexed { index, track ->
                if (written != null && tracks[index].id == of) track.copy(levelDb = track.levelDb + up) else track
            }
            ProjectDocument(work, revision, 0, refs, levelled, project = project)
        }
        pending = Pending(request, tracks, of, written)
        return request
    }

    /**
     * All that follows the save of [request], the last one made, in one call. The work is now that project's. [step] is
     * the step of *Save this sound*, with the tracks and [sounds] as they were, and null for another save: it is
     * pushed, and then every step of [history] is moved to the copies. Gives the tracks as they are now, the
     * worked-out sound given to its track, and the copies for the preview.
     */
    fun afterSave(
        request: SaveRequest,
        outcome: SaveOutcome.Saved,
        history: TrackHistory,
        step: Step? = null,
    ): Moved {
        val made = pending
        require(made != null && made.request === request) { "not the request that was saved" }
        require((step == null) == (made.written == null)) { "a step for Save this sound, and only for it" }
        require(step == null || step.tracks == made.tracks && step.sounds == sounds) { "a step as it was before" }
        pending = null

        val former = sounds.map { it.file }.toSet()
        val files = request.sounds.zip(outcome.sounds)
            .filter { (sent, _) -> sent.make == Make.Copy }
            .associate { (sent, got) -> sent.recording.file to got }
        // Only what was not a sound of the project: a step keeps its own of the others.
        val added = made.tracks.map { it.recording.file }.distinct().filterNot { it in former }.mapNotNull { files[it] }
        step?.let { history.push(it) }
        history.moved(files, added)

        val document = request.document(outcome.sounds.map { SoundRef(it.name, it.file.name) })
        savedTracks = document.tracks.map { written(outcome.sounds[it.sound].file, it) }
        name = request.name
        savedAtMs = outcome.savedAtMs
        tidy.add(request.name)
        sounds = outcome.sounds
        val tracks = made.tracks.map { track ->
            if (made.written != null && track.id == made.of) {
                val new = outcome.sounds[request.sounds.indexOf(made.written)]
                val saved = document.tracks[made.tracks.indexOf(track)]
                track.copy(
                    recording = new, recordedFrames = saved.recordedFrames, edits = emptyList(),
                    numFrames = saved.recordedFrames, autotune = saved.autotune, tempo = saved.tempo,
                    levelDb = saved.levelDb, marks = saved.marks, count = saved.count,
                    evening = saved.evening.map { EvenPoint(it.frame, it.evened) },
                    sections = saved.sections.map { Section(it.start, it.tempo) },
                )
            } else {
                files[track.recording.file]?.let { track.copy(recording = it) } ?: track
            }
        }
        written = content(tracks)
        return Moved(tracks, files)
    }

    private fun written(file: File, track: SavedTrack): Written =
        Written(
            file.path.lowercase(Locale.ROOT), track.edits, track.start, track.levelDb, track.muted, track.autotune,
            track.tempo, track.marks, track.evening, track.count, track.sections,
        )

    private fun saved(track: Track, sound: Int): SavedTrack =
        SavedTrack(
            sound, track.sampleRate, track.recordedFrames,
            (track.scale * 1000).roundToInt().coerceIn(1, LARGEST_SCALE),
            track.edits, track.start, track.levelDb, track.muted, track.autotune?.let(ProjectText::held),
            track.tempo, track.marks, track.evening.map { SavedPoint(it.frame, it.evened) }, track.count,
            track.sections.map { SavedSection(it.start, it.tempo) },
        )

    /**
     * The marks of the sound of [length] frames that *Save this sound* writes of [track]: where each is heard, so once
     * in each copy of a repeated part and none where the sound is cut away. At most [MAX_MARKS], the earliest.
     */
    private fun writtenMarks(track: Track, length: Long): List<Long> =
        track.heardMarks()
            .map { TimeLine.frames(it.ticks - track.start, track.sampleRate).coerceAtMost(length - 1) }
            .distinct()
            .take(MAX_MARKS)

    /**
     * The sections of the sound of [length] frames that *Save this sound* writes of [track]: one starts where each was
     * heard, at 100% as the tempos are now in the sound (ADR 0023). So one that was heard twice is two, and one that
     * was cut away is gone. At most [MAX_SECTIONS], the earliest.
     */
    private fun writtenSections(track: Track, length: Long): List<SavedSection> =
        track.heardSections()
            .drop(1)
            .map { TimeLine.frames(track.speedMap.heard(it.first), track.sampleRate) }
            .filter { it in 1 until length }
            .distinct()
            .take(MAX_SECTIONS)
            .map { SavedSection(it, SAME_TEMPO) }

    /** The name of the project whose folder has [file]; null: it is in none. */
    private fun projectOf(file: File): String? =
        file.parentFile?.takeIf { projects != null && it.parentFile == projects }?.name

    /** A shown name that the safety copy takes. */
    private fun shownName(name: String): String =
        name.map { if (it.isISOControl()) '-' else it }.joinToString("").take(LONGEST_NAME)
}

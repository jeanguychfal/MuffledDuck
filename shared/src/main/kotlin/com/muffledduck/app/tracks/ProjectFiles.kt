package com.muffledduck.app.tracks

import com.muffledduck.app.projects.OpenedProject
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectEntry
import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.SafetyCopy
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.projects.Waiting
import com.muffledduck.app.projects.SavedTrack
import com.muffledduck.app.record.Recording
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Locale

/** How long a closing waits for the safety copy to be gone before it tidies. */
private const val COPY_WAIT_MS = 5_000L
private const val LARGEST_SCALE = 20f

/** What the peaks of a sound that no project file gives a scale are drawn times. */
internal fun scaleOf(peaks: FloatArray): Float {
    var loudest = 0f
    for (peak in peaks) {
        loudest = maxOf(loudest, peak)
    }
    return minOf(LARGEST_SCALE, 1f / loudest)
}

/**
 * At the app's start: the list of projects, and the work that waits. [outdated]: a project has it already. [locked]:
 * the files of the sounds that the waiting work names.
 */
internal class ProjectsAtStart(
    val projects: List<ProjectEntry>,
    val waiting: Waiting?,
    val outdated: Boolean,
    val locked: Set<File>,
)

/** For the dialog of the name: what no new project can be called, and what would be copied. */
internal class NameFacts(val taken: List<String>, val soundCount: Int, val bytes: Long)

internal sealed interface ProjectOpening {
    /**
     * A window to show. [tracks] are numbered from 1; [shapes] are by their numbers. [unopened]: the files that are
     * never opened, as their tracks are flat. [cannotOpen] are their shown names.
     *
     * [name] is its project, [sounds] the project's and [saved] its project file. Without a [name], [sounds] are those
     * of a damaged project, or none. [waiting] is the safety copy that is continued and [waitingSounds] its files.
     */
    class Ready(
        val name: String?,
        val sounds: List<Recording>,
        val saved: ProjectDocument?,
        val tracks: List<Track>,
        val shapes: Map<Int, FloatArray>,
        val unopened: Set<File>,
        val cannotOpen: List<String>,
        val waiting: ProjectDocument? = null,
        val waitingSounds: List<Recording> = emptyList(),
    ) : ProjectOpening

    data object Newer : ProjectOpening

    /** The project file cannot be read: the sounds of the folder can be opened. */
    data object Damaged : ProjectOpening

    /** Gone, or it cannot be read at all. [names]: of the sounds that cannot be read, if that is why. */
    class Failed(val names: List<String> = emptyList()) : ProjectOpening
}

internal class SaveResult(val outcome: SaveOutcome, val projects: List<ProjectEntry>?)

/**
 * What the window of the tracks does with the files of projects (ADR 0015), and nothing of what the window holds: the
 * folder of projects and the safety copy. One for the app. The functions are for the audio-control thread, but those
 * that say "main thread".
 */
class ProjectFiles internal constructor(
    internal val folder: File,
    internal val store: ProjectStore,
    private val safety: SafetyCopy?,
    private val log: (String) -> Unit,
) {
    /** The work that the start found, until it is answered. Written on the main thread. */
    @Volatile
    internal var waiting: Waiting? = null
        private set

    /** Main thread. The files of the sounds of the waiting work: they are not renamed or deleted. */
    internal var locked: Set<File> = emptySet()
        private set

    /** Main thread. The copy of the start is read. */
    private var known = false

    /**
     * Main thread. [document] is what would be lost, null: nothing. Nothing is written or deleted before the copy of
     * the start is read, nor while its work waits: it would take its place.
     */
    internal fun follow(document: ProjectDocument?) {
        if (known && waiting == null) {
            safety?.changed(document)
        }
    }

    /** Main thread. Gets each list read after a save or a tidy. Set by AppControllers. */
    internal var onList: (List<ProjectEntry>) -> Unit = {}

    /** Main thread. The waiting work is continued or discarded. Set by AppControllers. */
    internal var onAnswered: () -> Unit = {}

    /**
     * Main thread. The window has the waiting work: from now on [follow] writes the copy again, over the one that was
     * continued. Nothing is deleted here.
     */
    internal fun continued() {
        waiting = null
        locked = emptySet()
        onAnswered()
    }

    /** Main thread. The user gave up the waiting work: its copy is deleted. */
    internal fun discard() {
        waiting = null
        locked = emptySet()
        follow(null)
        onAnswered()
    }

    /**
     * Main thread for the names of a dialog, audio-control for [tidy]; [waiting] is volatile for it. The projects that
     * the waiting work names, as its own or for a sound.
     */
    internal fun neededNames(): List<String> = waiting?.document?.namedProjects().orEmpty()

    /** Main thread. Writes now what waits to be written. */
    internal fun flush() {
        safety?.flush()
    }

    /** Not on the main thread. */
    internal fun awaitWritten(limitMs: Long): Boolean = safety?.awaitWritten(limitMs) ?: true

    /** At the app's start, once: reads the safety copy, recovers the projects, lists them. */
    internal fun readAtStart(): ProjectsAtStart? = attempt("start", null) {
        val copy = safety?.readAtStart()
        val outdated = copy != null && store.isOutdated(copy)
        val document = copy.takeUnless { outdated }
        store.recover(document)
        val found = document?.let { work ->
            val name = work.project ?: work.sounds[work.tracks[0].sound].name
            Waiting(name, work.tracks.size, work)
        }
        val locked = document?.let { store.files(it).toSet() }.orEmpty()
        ProjectsAtStart(store.list(), found, outdated, locked)
    }

    /** Main thread, with what [readAtStart] found. */
    internal fun started(start: ProjectsAtStart) {
        waiting = start.waiting
        locked = start.locked
        known = true
        if (start.outdated) {
            safety?.changed(null)
        }
    }

    /** The facts of a save that would copy [recordings]. */
    internal fun nameFacts(recordings: List<Recording>): NameFacts {
        // What is not there will not be copied.
        val files = recordings.map { it.file }.distinct().filter { it.isFile }
        // Every entry but an empty folder, which a save uses.
        val taken = folder.list().orEmpty().filter { name ->
            val entry = File(folder, name)
            !entry.isDirectory || entry.list()?.isEmpty() != true
        }
        return NameFacts(taken, files.size, files.sumOf { it.length() })
    }

    /**
     * Opens the project [name] and reads its sounds with [engine]. A sound that is missing, a link, not a sound, or of
     * another rate or length than in the project file is never opened: its track is flat. With [damagedSounds], a
     * project whose file cannot be read gives the sounds of its folder as work without a project. Null: [wanted] said
     * no between two tracks.
     */
    internal fun open(
        name: String,
        engine: TrackEngine,
        damagedSounds: Boolean = false,
        wanted: () -> Boolean,
    ): ProjectOpening? =
        attempt("open", ProjectOpening.Failed()) { opened(name, engine, damagedSounds, wanted) }

    private fun opened(name: String, engine: TrackEngine, damaged: Boolean, wanted: () -> Boolean): ProjectOpening? =
        when (val opened = store.open(name)) {
            is OpenedProject.Read -> {
                val document = opened.document
                shown(document, opened.sounds, engine, wanted)?.let {
                    ProjectOpening.Ready(
                        name, opened.sounds, document, it.tracks, it.shapes, it.unopened, it.cannotOpen,
                    )
                }
            }
            OpenedProject.Newer -> ProjectOpening.Newer
            is OpenedProject.Damaged ->
                if (damaged) soundsOf(opened, engine, wanted) else ProjectOpening.Damaged
            OpenedProject.Gone -> ProjectOpening.Failed()
        }

    /**
     * The window of [work], the safety copy, with its sounds read where they are. In its project if that can still be
     * read, else without one. Null: [wanted] said no.
     */
    internal fun resume(work: ProjectDocument, engine: TrackEngine, wanted: () -> Boolean): ProjectOpening? =
        attempt("continue", ProjectOpening.Failed()) { resumed(work, engine, wanted) }

    private fun resumed(work: ProjectDocument, engine: TrackEngine, wanted: () -> Boolean): ProjectOpening? {
        // Its folder may hold another project of the same name by now: the time of the last save tells.
        val project = (work.project?.let { store.open(it) } as? OpenedProject.Read)
            ?.takeIf { it.document.savedAtMs == work.savedAtMs }
        val known = project?.sounds.orEmpty().associateBy { it.file }
        val files = store.files(work)
        val sounds = work.sounds.mapIndexed { index, ref ->
            if (!wanted()) {
                return null
            }
            val file = files[index]
            known[file]?.copy(name = ref.name) ?: found(ref, file, work.tracks.find { it.sound == index }, engine)
        }
        val shown = shown(work, sounds, engine, wanted) ?: return null
        return ProjectOpening.Ready(
            work.project.takeIf { project != null }, project?.sounds.orEmpty(), project?.document,
            shown.tracks, shown.shapes, shown.unopened, shown.cannotOpen, work, sounds,
        )
    }

    /**
     * A sound of the safety copy that no project file gives. A link in a project is no sound of it. [track]: one
     * that uses it, which has its length; a sound of no track is read for it.
     */
    private fun found(ref: SoundRef, file: File, track: SavedTrack?, engine: TrackEngine): Recording {
        val there = if (ref.place is Place.Project) {
            Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
        } else {
            file.isFile
        }
        if (!there) {
            return Recording(ref.name, file, 0, null)
        }
        val duration = if (track != null) {
            track.recordedFrames * 1000 / track.sampleRate
        } else {
            engine.read(file, emptyList())?.let { it.recordedFrames * 1000 / it.sampleRate }
        }
        return Recording(ref.name, file, file.length(), duration)
    }

    /** What a window shows of tracks. */
    private class Shown(
        val tracks: List<Track>,
        val shapes: Map<Int, FloatArray>,
        val unopened: Set<File>,
        val cannotOpen: List<String>,
    )

    /** The tracks of [document], whose sounds are [sounds] in its order. */
    private fun shown(
        document: ProjectDocument,
        sounds: List<Recording>,
        engine: TrackEngine,
        wanted: () -> Boolean,
    ): Shown? {
        val shapes = mutableMapOf<Int, FloatArray>()
        // Those that no track uses too: they are in the picker.
        val unopened = sounds.filter { it.durationMs == null }.mapTo(mutableSetOf()) { it.file }
        val cannotOpen = mutableListOf<String>()
        val tracks = document.tracks.mapIndexed { index, saved ->
            if (!wanted()) {
                return null
            }
            val sound = sounds[saved.sound]
            val shape = sound.durationMs?.let { engine.read(sound.file, saved.edits) }
                ?.takeIf { it.sampleRate == saved.sampleRate && it.recordedFrames == saved.recordedFrames }
            val frames = shape?.numFrames ?: lengthAfter(saved.recordedFrames, saved.edits) ?: saved.recordedFrames
            val id = index + 1
            if (shape == null) {
                log("tracks: a sound of a project cannot be opened")
                unopened.add(sound.file)
                cannotOpen.add(sound.name)
            }
            shapes[id] = shape?.peaks ?: FloatArray(((frames + 63) / 64).toInt())
            Track(
                id, sound, saved.sampleRate, saved.recordedFrames,
                shape?.minFrames ?: ((saved.sampleRate + 10) / 20L),
                saved.scale / 1000f, saved.edits, numFrames = frames, start = saved.start, levelDb = saved.levelDb,
                muted = saved.muted, autotune = saved.autotune, tempo = saved.tempo, marks = saved.marks,
                evening = saved.evening.map { EvenPoint(it.frame, it.evened) },
                count = saved.count,
                sections = saved.sections.map { Section(it.start, it.tempo) },
            )
        }
        return Shown(tracks, shapes, unopened, cannotOpen.distinct())
    }

    /** The first [MAX_TRACKS] sounds of a damaged project that can be read, as tracks at 0:00 and 0 dB. */
    private fun soundsOf(damaged: OpenedProject.Damaged, engine: TrackEngine, wanted: () -> Boolean): ProjectOpening? {
        val tracks = mutableListOf<Track>()
        val shapes = mutableMapOf<Int, FloatArray>()
        val unopened = mutableSetOf<File>()
        val cannotOpen = damaged.unreadable.toMutableList()
        for (sound in damaged.sounds) {
            if (tracks.size == MAX_TRACKS) {
                break
            }
            if (!wanted()) {
                return null
            }
            val shape = engine.read(sound.file, emptyList())
            if (shape == null) {
                log("tracks: a sound of a project cannot be opened")
                unopened.add(sound.file)
                cannotOpen.add(sound.name)
                continue
            }
            val id = tracks.size + 1
            shapes[id] = shape.peaks
            tracks.add(
                Track(
                    id, sound, shape.sampleRate, shape.recordedFrames, shape.minFrames, scaleOf(shape.peaks),
                    numFrames = shape.numFrames,
                ),
            )
        }
        if (tracks.isEmpty()) {
            return ProjectOpening.Failed(cannotOpen)
        }
        return ProjectOpening.Ready(null, damaged.sounds, null, tracks, shapes, unopened, cannotOpen)
    }

    internal fun save(request: SaveRequest, onPercent: (Int) -> Unit): SaveResult {
        val outcome = attempt("save", SaveOutcome.NotSaved) { store.save(request, onPercent) }
        return SaveResult(outcome, list())
    }

    /** Null: it cannot be read. */
    internal fun list(): List<ProjectEntry>? = attempt("list", null) { store.list() }

    /**
     * After a window has closed: deletes the leftovers of the projects [names] that it saved or continued. Only once
     * the safety copy is gone, and not a project that waiting work names. Null: nothing was tidied.
     */
    internal fun tidy(names: Set<String>): List<ProjectEntry>? {
        val needed = neededNames().map { it.lowercase(Locale.ROOT) }.toSet()
        val free = names.filter { it.lowercase(Locale.ROOT) !in needed }
        if (free.isEmpty()) {
            return null
        }
        if (!awaitWritten(COPY_WAIT_MS)) {
            log("tracks: not tidied, the safety copy is not written")
            return null
        }
        free.forEach { name -> attempt("tidy", Unit) { store.tidy(name) } }
        return list()
    }

    /** [otherwise], with a log line, if [block] throws what it should not: the window must not stay as it is. */
    private fun <T> attempt(what: String, otherwise: T, block: () -> T): T =
        try {
            block()
        } catch (e: Exception) {
            // Only the class: the message can hold a path.
            log("tracks: $what failed: ${e.javaClass.simpleName}")
            otherwise
        }
}

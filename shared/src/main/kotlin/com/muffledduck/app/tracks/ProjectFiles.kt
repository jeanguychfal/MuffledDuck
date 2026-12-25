package com.muffledduck.app.tracks

import com.muffledduck.app.projects.OpenedProject
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectEntry
import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.SafetyCopy
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.projects.Waiting
import com.muffledduck.app.record.Recording
import java.io.File
import java.util.Locale

/** How long a closing waits for the safety copy to be gone before it tidies. */
private const val COPY_WAIT_MS = 5_000L

/** At the app's start: the list of projects, and the work that waits. [outdated]: a project has it already. */
internal class ProjectsAtStart(val projects: List<ProjectEntry>, val waiting: Waiting?, val outdated: Boolean)

/** For the dialog of the name: what no new project can be called, and what would be copied. */
internal class NameFacts(val taken: List<String>, val soundCount: Int, val bytes: Long)

internal sealed interface ProjectOpening {
    /**
     * [tracks] are numbered from 1; [shapes] are by their numbers. [unopened]: the files that are never opened, as
     * their tracks are flat. [cannotOpen] are their shown names.
     */
    class Ready(
        val document: ProjectDocument,
        val sounds: List<Recording>,
        val tracks: List<Track>,
        val shapes: Map<Int, FloatArray>,
        val unopened: Set<File>,
        val cannotOpen: List<String>,
    ) : ProjectOpening

    data object Newer : ProjectOpening

    /** Gone, or damaged. */
    data object Failed : ProjectOpening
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
    @Volatile private var waiting: ProjectDocument? = null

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

    /** Main thread. Gets each list read after a save or a tidy. Set by RecordController. */
    internal var onList: (List<ProjectEntry>) -> Unit = {}

    /** Main thread. The names that the waiting work needs, as its project or for a sound. */
    internal fun neededNames(): List<String> {
        val document = waiting ?: return emptyList()
        return document.sounds.mapNotNull { (it.place as? Place.Project)?.name } + listOfNotNull(document.project)
    }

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
        ProjectsAtStart(store.list(), found, outdated)
    }

    /** Main thread, with what [readAtStart] found. */
    internal fun started(start: ProjectsAtStart) {
        waiting = start.waiting?.document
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
     * another rate or length than in the project file is never opened: its track is flat. Null: [wanted] said no
     * between two tracks.
     */
    internal fun open(name: String, engine: TrackEngine, wanted: () -> Boolean): ProjectOpening? =
        attempt("open", ProjectOpening.Failed) { opened(name, engine, wanted) }

    private fun opened(name: String, engine: TrackEngine, wanted: () -> Boolean): ProjectOpening? {
        val read = when (val opened = store.open(name)) {
            is OpenedProject.Read -> opened
            OpenedProject.Newer -> return ProjectOpening.Newer
            is OpenedProject.Damaged, OpenedProject.Gone -> return ProjectOpening.Failed
        }
        val shapes = mutableMapOf<Int, FloatArray>()
        // Those that no track uses too: they are in the picker.
        val unopened = read.sounds.filter { it.durationMs == null }.mapTo(mutableSetOf()) { it.file }
        val cannotOpen = mutableListOf<String>()
        val tracks = read.document.tracks.mapIndexed { index, saved ->
            if (!wanted()) {
                return null
            }
            val sound = read.sounds[saved.sound]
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
                muted = saved.muted,
            )
        }
        return ProjectOpening.Ready(read.document, read.sounds, tracks, shapes, unopened, cannotOpen.distinct())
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

package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.projects.FileNames
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The project of the window of the tracks (ADR 0015): what would be lost and the safety copy, opening a project, save,
 * Save as, the dialog of the name and what follows a save. [TracksController] is its [Window] and calls it for all
 * that. Threads as there: called on the main thread; [files] are used on [engineDispatcher] and answer with
 * [postToMain]. Null [files]: there are no projects.
 */
internal class ProjectSession(
    private val files: ProjectFiles?,
    private val window: Window,
    private val engine: TrackEngine,
    /** The window's Undo: its steps are moved to the copies of a save. */
    private val history: TrackHistory,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    /** What this needs of the window of the tracks. */
    interface Window {
        var state: TracksState

        /** Counts the closes, to drop late answers. Also read on the audio-control thread. */
        var number: Int

        /** True if closing a window without a project loses nothing. */
        val disposable: Boolean

        fun pause()

        /** [state] without what a step, a selection or an export says. */
        fun cleared(state: TracksState): TracksState

        fun closeAndGoOn(then: Target)

        /** The window after a save, [next]: the preview and the locks follow the [copies]. */
        fun saved(next: TracksState, copies: Map<File, Recording>)

        /** Replaces the window by [next], a project that was read; [unopened] has the sounds that are never opened. */
        fun show(next: TracksState, unopened: Set<File>)
    }

    /** A new one for each window. */
    private var work = ProjectWork(files?.folder)

    /** What a question asked to do once the save that runs has succeeded. */
    private var after: Target? = null

    /** The sounds of the project that could not be opened: they are never opened. */
    var unopened: Set<File> = emptySet()
        private set

    /** The window's project; null: it has none. */
    val name: String? get() = work.name

    /** The sounds of the project, used or not: for a step of Undo. */
    val sounds: List<Recording> get() = work.sounds

    /** Undo: the sounds as the step has them. */
    fun restore(sounds: List<Recording>) = work.restore(sounds)

    fun nothingToLose(): Boolean =
        if (work.name != null) !work.isUnsaved(window.state.tracks) else window.disposable

    /** Says what is not saved, and lets the safety copy follow it. After each change of what Save would write. */
    fun protect() {
        val files = files ?: return
        val tracks = window.state.tracks
        if (tracks.isEmpty()) {
            files.follow(null)
            return
        }
        window.state = window.state.copy(unsaved = work.isUnsaved(tracks))
        files.follow(if (nothingToLose()) null else work.unsavedDocument(tracks))
    }

    /** Reads the project [name] and shows it in place of the window. The caller has checked that nothing is lost. */
    fun open(name: String) {
        val files = files ?: return
        if (window.state.tracks.isNotEmpty() && !nothingToLose()) {
            window.pause()
            window.state = window.state.copy(question = Question.Leave(work.name, Target.Project(name)), naming = null)
            return
        }
        window.pause()
        window.state = window.cleared(window.state).copy(opening = true, question = null, naming = null)
        val mine = ++window.number
        scope.launch(engineDispatcher) {
            val opened = files.open(name, engine) { mine == window.number } ?: return@launch
            // A project that does not open may have left the list.
            val list = if (opened is ProjectOpening.Ready) null else files.list()
            postToMain {
                list?.let(files.onList)
                if (mine == window.number) {
                    opened(name, opened)
                }
            }
        }
    }

    /** Writes the project; before the first save it asks its name. */
    fun save() {
        val s = ready()?.takeIf { it.canSave } ?: return
        val name = s.project
        if (name == null) {
            askName(then = null)
        } else {
            write(name, isNew = false, then = null)
        }
    }

    fun saveAs() {
        if (ready()?.canSaveAs == true) {
            askName(then = null)
        }
    }

    fun saveNamed(name: String) {
        val s = window.state
        val naming = s.naming ?: return
        if (s.blocked || s.saving || s.busy || s.opening || FileNames.problem(name, naming.taken) != null) {
            return
        }
        write(RecordingNames.clean(name), isNew = true, naming.then)
    }

    fun cancelNaming() {
        window.state = window.state.copy(naming = null)
    }

    /** [Answer.Save]: saves, and only if that succeeds does [then]. */
    fun saveThen(then: Target) {
        val s = window.state
        if (files == null || s.busy || s.opening) {
            return
        }
        window.state = s.copy(question = null)
        val name = work.name
        if (name == null) {
            askName(then)
        } else if (!work.isUnsaved(s.tracks)) {
            window.closeAndGoOn(then)
        } else {
            write(name, isNew = false, then)
        }
    }

    /** A take came: what was to follow a save does not. */
    fun dropNext() {
        after = null
    }

    /**
     * True, and said, if [program] has a sound that could not be opened with its project: it is not to be opened by
     * the player or an export either.
     */
    fun refused(program: Program): Boolean {
        val part = program.parts.find { it.file in unopened } ?: return false
        log("tracks: a sound cannot be read")
        window.state = window.state.copy(problem = TracksProblem.SoundGone(part.name))
        return true
    }

    /** The window closes: gives the projects to [tidy] once the safety copy has followed. */
    fun reset(): Set<String> {
        val touched = work.touched.toSet()
        work = ProjectWork(files?.folder)
        unopened = emptySet()
        after = null
        return touched
    }

    /** audio-control thread. */
    fun tidy(touched: Set<String>) {
        val files = files ?: return
        files.tidy(touched)?.let { list -> postToMain { files.onList(list) } }
    }

    private fun ready(): TracksState? = window.state.takeIf { it.ready }

    /** Opens the dialog of the name, with what is taken now. */
    private fun askName(then: Target?) {
        val files = files ?: return
        window.pause()
        val s = window.cleared(window.state).copy(busy = true)
        window.state = s
        val recordings = work.sounds + s.tracks.map { it.recording }
        val mine = window.number
        scope.launch(engineDispatcher) {
            val facts = files.nameFacts(recordings)
            postToMain {
                if (mine == window.number) {
                    named(facts, files.neededNames(), then)
                }
            }
        }
    }

    private fun named(facts: NameFacts, needed: List<String>, then: Target?) {
        val s = window.state.copy(busy = false)
        // A take or a question came meanwhile: the window stays as it is.
        window.state = if (s.blocked || s.question != null) {
            s
        } else {
            val taken = (facts.taken + needed).distinctBy { it.lowercase(Locale.ROOT) }
            val proposed = work.proposedName(s.tracks, taken)
            s.copy(naming = Naming(proposed, facts.soundCount, facts.bytes, then, taken))
        }
    }

    /** Saves the window into [name], a new project if [isNew], then does [then] if that succeeds. */
    private fun write(name: String, isNew: Boolean, then: Target?) {
        val files = files ?: return
        window.pause()
        // The copy has what is saved before the save begins: the app can end during it.
        protect()
        files.flush()
        val request = work.request(name, isNew, window.state.tracks)
        after = then
        window.state = window.cleared(window.state).copy(saving = true, naming = null, question = null)
        val mine = window.number
        scope.launch(engineDispatcher) {
            val result = files.save(request) { percent ->
                postToMain {
                    if (mine == window.number && window.state.saving) {
                        window.state = window.state.copy(savingPercent = percent)
                    }
                }
            }
            postToMain {
                result.projects?.let(files.onList)
                if (mine == window.number) {
                    saved(request, result.outcome)
                }
            }
        }
    }

    private fun saved(request: SaveRequest, outcome: SaveOutcome) {
        val then = after
        after = null
        val s = window.state.copy(saving = false, savingPercent = null)
        if (outcome !is SaveOutcome.Saved) {
            val problem = when (outcome) {
                is SaveOutcome.SoundGone -> TracksProblem.SoundGone(outcome.name)
                SaveOutcome.TooLoud -> TracksProblem.TooLoud
                else -> TracksProblem.NotSaved
            }
            window.state = s.copy(problem = problem)
            return
        }
        val moved = work.afterSave(request, outcome, history)
        unopened = unopened + unopened.mapNotNull { moved.files[it]?.file }
        val next = s.copy(
            tracks = moved.tracks,
            project = work.name,
            projectSounds = work.sounds,
            savedAs = work.name,
            problem = outcome.missing.takeIf { it.isNotEmpty() }
                ?.let { TracksProblem.SoundGone(it.joinToString(", ")) },
        )
        window.saved(next, moved.files)
        protect()
        then?.let(window::closeAndGoOn)
    }

    private fun opened(name: String, opened: ProjectOpening) {
        if (opened !is ProjectOpening.Ready) {
            log("tracks: a project cannot be opened")
            val s = window.state.copy(opening = false)
            window.state = if (opened == ProjectOpening.Newer) {
                s.copy(problem = TracksProblem.ProjectNewer(name))
            } else {
                s.copy(cannotOpen = listOf(name))
            }
            return
        }
        val next = TracksState(
            tracks = opened.tracks,
            currentId = opened.tracks.first().id,
            shapes = opened.shapes,
            view = FrameRange(0, Placing.whole(opened.tracks)),
            blocked = window.state.blocked,
            cannotOpen = opened.cannotOpen,
            hasProjects = true,
            project = name,
            projectSounds = opened.sounds,
        )
        // Closes the window that there was, and with it its work: what follows is the new one's.
        window.show(next, opened.unopened)
        work.opened(name, opened.sounds, opened.document)
        unopened = opened.unopened
        protect()
    }
}

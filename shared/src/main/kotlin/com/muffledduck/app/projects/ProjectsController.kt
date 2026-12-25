package com.muffledduck.app.projects

import com.muffledduck.app.record.RecordingNames
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The work of the safety copy that was found at the start, not answered yet. [name] is its project's, or a track's. */
data class Waiting(val name: String, val tracks: Int, val document: ProjectDocument)

/** An action of the list did not do what was asked. */
enum class ProjectsProblem { NotChanged }

data class ProjectsState(
    /** Last saved first; null until read once. */
    val projects: List<ProjectEntry>? = null,
    val waiting: Waiting? = null,
    val problem: ProjectsProblem? = null,
    /** An action runs, and its list is not shown yet: nothing else is accepted. */
    val changing: Boolean = false,
)

/**
 * The list of projects of the first screen of the Edit tab, its menus and the waiting work (ADR 0015). Created by
 * RecordController, once for the app.
 *
 * Called on the main thread. [store] is used on [engineDispatcher] only (the audio-control thread, the same instance
 * as the takes and the saves, so that its order replaces locks), and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. [canChange] is true only if there is no take, import, export or save, nothing is
 * opening or being worked out, and no window of tracks is open. One action at a time: what is asked during one does
 * nothing. [showFolder] is null on the phone. Without a [store] there are no projects.
 */
class ProjectsController(
    private val store: ProjectStore?,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val canChange: () -> Boolean,
    val showFolder: ((File) -> Unit)?,
) {
    private val _state = MutableStateFlow(ProjectsState())
    val state: StateFlow<ProjectsState> = _state.asStateFlow()

    /** Nothing if the waiting work needs the new name: its project may be gone, and it would take this one for it. */
    fun rename(entry: ProjectEntry, to: String) {
        change("rename", entry, RecordingNames.clean(to)) { it.rename(entry.name, to) }
    }

    fun delete(entry: ProjectEntry) {
        change("delete", entry) { it.delete(entry.name) }
    }

    /** Deletes the sounds of [entry] that no track uses. */
    fun removeUnused(entry: ProjectEntry) {
        change("remove unused", entry) { it.removeUnused(entry.name) }
    }

    /** True if the waiting work names [entry], as its project or for a sound: nothing of it may change. */
    fun isLocked(entry: ProjectEntry): Boolean = isNeeded(entry.name)

    /**
     * The names that no project can be given: those of the list, and those that the waiting work needs. For the check
     * of a rename, without the name of the renamed project.
     */
    fun takenNames(): List<String> = (_state.value.projects.orEmpty().map { it.name } + neededNames()).distinct()

    /** At the app's start, once the projects are recovered and the safety copy is read. */
    internal fun started(projects: List<ProjectEntry>, waiting: Waiting?) {
        _state.value = ProjectsState(projects, waiting)
    }

    /** The list was read again, after a save or the closing of a window. */
    internal fun changed(projects: List<ProjectEntry>) {
        _state.value = _state.value.copy(projects = projects, problem = null)
    }

    /** The waiting work is continued or discarded. */
    internal fun answered() {
        _state.value = _state.value.copy(waiting = null)
    }

    /** The projects that the waiting work names, as its own or for a sound. */
    private fun neededNames(): List<String> {
        val document = _state.value.waiting?.document ?: return emptyList()
        return document.sounds.mapNotNull { (it.place as? Place.Project)?.name } + listOfNotNull(document.project)
    }

    /** Ignoring case, as the store does. */
    private fun isNeeded(name: String): Boolean = neededNames().any { it.equals(name, ignoreCase = true) }

    /**
     * [action] answers false if it did not do what [what] says. The list is read again in both cases. [newName] is the
     * name that the action gives.
     */
    private fun change(what: String, entry: ProjectEntry, newName: String? = null, action: (ProjectStore) -> Boolean) {
        val store = store ?: return
        // The menu disables these; the state may have changed since it was opened.
        val refusal = when {
            _state.value.changing -> "another action is running"
            isLocked(entry) -> "unsaved work needs it"
            newName != null && isNeeded(newName) -> "unsaved work needs the name"
            !canChange() -> "not now"
            else -> null
        }
        if (refusal != null) {
            log("projects: $what refused: $refusal")
            return
        }
        _state.value = _state.value.copy(problem = null, changing = true)
        scope.launch(engineDispatcher) {
            val done = attempt(what) {
                action(store).also {
                    if (!it) {
                        log("projects: $what: not done")
                    }
                }
            } == true
            val list = attempt("$what: list") { store.list() }
            postToMain {
                _state.value = _state.value.copy(
                    projects = list ?: _state.value.projects,
                    problem = ProjectsProblem.NotChanged.takeUnless { done && list != null },
                    changing = false,
                )
            }
        }
    }

    /** Null, with a log line, if [block] throws what the store should not: the action must still end. */
    private fun <T> attempt(what: String, block: () -> T): T? =
        try {
            block()
        } catch (e: Exception) {
            // Only the class: the message can hold a path.
            log("projects: $what failed: ${e.javaClass.simpleName}")
            null
        }
}

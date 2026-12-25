package com.muffledduck.app.projects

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
)

/**
 * The list of projects of the first screen of the Edit tab, its menus and the waiting work (ADR 0015). Created by
 * RecordController, once for the app.
 *
 * Called on the main thread. [store] is used on [engineDispatcher] only (the audio-control thread, the same instance
 * as the takes and the saves, so that its order replaces locks), and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. [canChange]: no take runs, nothing is being saved and no project is open or opening.
 * One action at a time: what is asked during one does nothing. [showFolder] is null on the phone. Without a [store]
 * there are no projects.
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

    /** An action is queued or running, and its list not yet shown. Main thread. */
    private var changing = false

    fun rename(entry: ProjectEntry, to: String) {
        change("rename", entry) { it.rename(entry.name, to) }
    }

    fun delete(entry: ProjectEntry) {
        change("delete", entry) { it.delete(entry.name) }
    }

    /** Deletes the sounds of [entry] that no track uses. */
    fun removeUnused(entry: ProjectEntry) {
        change("remove unused", entry) { it.removeUnused(entry.name) }
    }

    /** True if the waiting work names [entry], as its project or for a sound: nothing of it may change. */
    fun isLocked(entry: ProjectEntry): Boolean {
        val document = _state.value.waiting?.document ?: return false
        val named = document.sounds.mapNotNull { (it.place as? Place.Project)?.name } + listOfNotNull(document.project)
        // Ignoring case, as the store does.
        return named.any { it.equals(entry.name, ignoreCase = true) }
    }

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

    /** [action] answers false if it did not do what [what] says. The list is read again in both cases. */
    private fun change(what: String, entry: ProjectEntry, action: (ProjectStore) -> Boolean) {
        val store = store ?: return
        if (changing) {
            return
        }
        // The menu disables these; the state may have changed since it was opened.
        val refusal = when {
            isLocked(entry) -> "unsaved work needs it"
            !canChange() -> "not now"
            else -> null
        }
        if (refusal != null) {
            log("projects: $what refused: $refusal")
            return
        }
        changing = true
        _state.value = _state.value.copy(problem = null)
        scope.launch(engineDispatcher) {
            val done = action(store)
            val list = store.list()
            postToMain {
                changing = false
                if (!done) {
                    log("projects: $what: not done")
                }
                _state.value = _state.value.copy(
                    projects = list,
                    problem = ProjectsProblem.NotChanged.takeUnless { done },
                )
            }
        }
    }
}

package com.muffledduck.app.ui.edit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.muffledduck.app.projects.FileNames
import com.muffledduck.app.projects.ProjectEntry
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.ConfirmDialog
import com.muffledduck.app.ui.record.RenameDialog

/** What the first screen asks to confirm or to type: the menu of a project, and Discard. */
internal enum class ProjectAsking { Rename, Delete, RemoveUnused, Discard }

/**
 * The dialog of [asking], about the project [about]; Discard is about the unsaved work. It closes when a take starts,
 * and when what it is about is gone.
 */
@Composable
internal fun ProjectDialogs(context: ToolContext, asking: ProjectAsking?, about: String?, close: () -> Unit) {
    if (asking == null) {
        return
    }
    val record = context.record
    val take by record.state.collectAsState()
    val state by context.projects.state.collectAsState()
    // Null: not read yet, as after Android ended the app. The dialog waits for it.
    val list = state.projects ?: return
    val entry = list.firstOrNull { it.name == about }
    val gone = if (asking == ProjectAsking.Discard) state.waiting == null else entry == null
    if (gone || take.phase != TakePhase.Idle) {
        LaunchedEffect(Unit) { close() }
        return
    }
    if (asking == ProjectAsking.Discard) {
        ConfirmDialog(
            "discard",
            phrase(Phrases.unsavedDiscardQuestion),
            Phrases.unsavedDiscard,
            onConfirm = {
                context.tracks.discardWork()
                close()
            },
            onDismiss = close,
        )
        return
    }
    val project = entry ?: return
    when (asking) {
        ProjectAsking.Rename -> RenameDialog(
            project.name,
            others = context.projects.takenNames() - project.name,
            onSave = {
                context.tracks.clearMessage()
                context.projects.rename(project, it)
                close()
            },
            onDismiss = close,
            problemOf = FileNames::problem,
            used = Phrases.projectNameUsed,
            stateKey = "project_rename_text",
        )
        ProjectAsking.Delete -> ConfirmDialog(
            "project_delete",
            deleteQuestion(project, onPc = context.projects.showFolder != null),
            Phrases.recordingDelete,
            onConfirm = {
                context.tracks.clearMessage()
                context.projects.delete(project)
                close()
            },
            onDismiss = close,
        )
        ProjectAsking.RemoveUnused -> ConfirmDialog(
            "remove_unused",
            removeQuestion(project),
            Phrases.projectRemove,
            onConfirm = {
                context.tracks.clearMessage()
                context.projects.removeUnused(project)
                close()
            },
            onDismiss = close,
        )
        ProjectAsking.Discard -> Unit
    }
}

/** Names what is deleted. Of a damaged or newer project, on the phone only, that is everything in its folder. */
private fun deleteQuestion(project: ProjectEntry, onPc: Boolean): String {
    val size = megabytes(project.sizeBytes)
    if (project.tracks == null) {
        return phrase(Phrases.projectDeleteAllQuestion, project.name, size)
    }
    val sounds = project.sounds.joinToString(", ")
    val question = if (project.sounds.size == 1) {
        phrase(Phrases.projectDeleteOneQuestion, project.name, sounds, size)
    } else {
        phrase(Phrases.projectDeleteQuestion, project.name, project.sounds.size, sounds, size)
    }
    return if (onPc) "$question ${phrase(Phrases.projectDeleteOtherFiles)}" else question
}

private fun removeQuestion(project: ProjectEntry): String {
    val names = project.unused.joinToString(", ") { it.name }
    val freed = megabytes(project.unused.sumOf { it.sizeBytes })
    return if (project.unused.size == 1) {
        phrase(Phrases.projectRemoveOneQuestion, names, freed)
    } else {
        phrase(Phrases.projectRemoveQuestion, project.unused.size, names, freed)
    }
}

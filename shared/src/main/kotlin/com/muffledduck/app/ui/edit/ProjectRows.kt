package com.muffledduck.app.ui.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.projects.ProjectEntry
import com.muffledduck.app.projects.Waiting
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.MenuButton
import com.muffledduck.app.ui.tuner.dimColor

private const val BYTES_PER_MB = 1_000_000f
private const val DIMMED_ALPHA = 0.38f

/** A size as the lists show it. */
internal fun megabytes(bytes: Long): String = phrase(Phrases.recordingSize, bytes / BYTES_PER_MB)

/** What a row says under or beside the name of a project: a damaged or newer one has only its size. */
internal fun projectDetails(entry: ProjectEntry): String {
    val size = megabytes(entry.sizeBytes)
    val count = entry.tracks ?: return size
    val tracks = if (count == 1) phrase(Phrases.projectTrack) else phrase(Phrases.projectTracks, count)
    return phrase(Phrases.recordingDetails, tracks, size)
}

/** The work that was not saved, with what gives it up and what goes on with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UnsavedCard(waiting: Waiting, enabled: Boolean, onContinue: () -> Unit, onDiscard: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("unsaved_card")) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            val text = if (waiting.tracks == 1) {
                phrase(Phrases.unsavedWorkOneTrack, waiting.name)
            } else {
                phrase(Phrases.unsavedWork, waiting.name, waiting.tracks)
            }
            Text(text, Modifier.alpha(if (enabled) 1f else DIMMED_ALPHA).testTag("unsaved_text"))
            // One below the other where the two do not fit, as with large text.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(onClick = onDiscard, enabled = enabled, modifier = Modifier.testTag("unsaved_discard")) {
                    Text(phrase(Phrases.unsavedDiscard))
                }
                Button(onClick = onContinue, enabled = enabled, modifier = Modifier.testTag("unsaved_continue")) {
                    Text(phrase(Phrases.unsavedContinue))
                }
            }
        }
    }
}

/**
 * A project: a tap opens it, ⋮ has the rest. [oneLine]: the short rows of landscape. [ask] opens a dialog of the menu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectRow(
    context: ToolContext,
    entry: ProjectEntry,
    oneLine: Boolean,
    ask: (ProjectAsking, String) -> Unit,
) {
    val record = context.record
    val take by record.state.collectAsState()
    val importing by record.importer.state.collectAsState()
    val projects by record.projects.state.collectAsState()
    val idle = take.phase == TakePhase.Idle && importing.phase == ImportPhase.Idle
    val tracks = entry.tracks
    // A damaged or newer project has no count: its texts are read as they are.
    val label = when (tracks) {
        null -> null
        1 -> phrase(Phrases.projectOpenOne, entry.name)
        else -> phrase(Phrases.projectOpen, entry.name, tracks)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f)
                .testTag("project_${entry.name}")
                .clickable(enabled = idle && !projects.changing) {
                    record.importer.clearMessage()
                    record.tracks.openProject(entry.name)
                }
                .semantics { if (label != null) contentDescription = label }
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val content = Modifier.fillMaxWidth().alpha(if (idle) 1f else DIMMED_ALPHA).padding(vertical = 4.dp)
            // The row's label says it all: the texts would be read a second time. Without one, they are read.
            val part = { tag: String ->
                if (label == null) Modifier.testTag(tag) else Modifier.clearAndSetSemantics { testTag = tag }
            }
            val name = part("project_name_${entry.name}")
            val detailsPart = part("project_details_${entry.name}")
            val details = projectDetails(entry)
            if (oneLine) {
                // Beside the name where both fit on one line, under it where they do not.
                FlowRow(content, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(entry.name, name.padding(end = 8.dp).align(Alignment.CenterVertically))
                    Text(
                        details,
                        detailsPart.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.bodySmall,
                        color = dimColor(),
                    )
                }
            } else {
                Column(content) {
                    Text(entry.name, name)
                    Text(details, detailsPart, style = MaterialTheme.typography.bodySmall, color = dimColor())
                }
            }
        }
        ProjectMenu(context, entry, idle && !projects.changing, ask)
    }
}

/** Rename, Remove unused sounds, Show in folder (PC) and Delete. An item that cannot be used has its reason above. */
@Composable
private fun ProjectMenu(context: ToolContext, entry: ProjectEntry, enabled: Boolean, ask: (ProjectAsking, String) -> Unit) {
    val controller = context.record.projects
    var open by remember { mutableStateOf(false) }
    Box {
        MenuButton(entry.name, enabled, "project_menu_${entry.name}") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Read here, so that the items follow a take or an import that starts while the menu is open.
            val take by context.record.state.collectAsState()
            val importing by context.record.importer.state.collectAsState()
            val projects by controller.state.collectAsState()
            val now = take.phase == TakePhase.Idle && importing.phase == ImportPhase.Idle && !projects.changing
            // Its value follows `projects`, read above.
            val locked = projects.waiting != null && controller.isLocked(entry)
            val free = now && !locked
            val choose = { asking: ProjectAsking ->
                open = false
                ask(asking, entry.name)
            }
            if (locked) {
                MenuNote(phrase(Phrases.projectNeeded), "project_menu_note")
            }
            DropdownMenuItem(
                text = { Text(phrase(Phrases.recordingRename)) },
                onClick = { choose(ProjectAsking.Rename) },
                modifier = Modifier.testTag("project_rename"),
                enabled = free,
            )
            DropdownMenuItem(
                text = { Text(phrase(Phrases.projectRemoveUnused)) },
                onClick = { choose(ProjectAsking.RemoveUnused) },
                modifier = Modifier.testTag("project_remove_unused"),
                enabled = free && entry.tracks != null && entry.unused.isNotEmpty(),
            )
            val show = controller.showFolder
            if (show != null) {
                DropdownMenuItem(
                    text = { Text(phrase(Phrases.projectShowInFolder)) },
                    onClick = {
                        open = false
                        show(entry.folder)
                    },
                    modifier = Modifier.testTag("project_show_folder"),
                    enabled = now,
                )
            }
            if (!entry.canDelete && !locked) {
                MenuNote(phrase(Phrases.projectDeleteInWindows), "project_delete_note")
            }
            DropdownMenuItem(
                text = { Text(phrase(Phrases.recordingDelete)) },
                onClick = { choose(ProjectAsking.Delete) },
                modifier = Modifier.testTag("project_delete"),
                enabled = free && entry.canDelete,
            )
        }
    }
}

/** Why an item of a menu is disabled. */
@Composable
private fun MenuNote(text: String, tag: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag(tag),
        style = MaterialTheme.typography.labelMedium,
        color = dimColor(),
    )
}

package com.muffledduck.app.ui.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportProblem
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.ShowNewTake
import com.muffledduck.app.ui.record.takeTime
import com.muffledduck.app.ui.tracks.Questions
import com.muffledduck.app.ui.tuner.dimColor
import java.io.File

private const val BYTES_PER_MB = 1_000_000f
private const val DIMMED_ALPHA = 0.38f
private const val PROJECTS_SHOWN = 3

/**
 * Opens the system's file picker; what is chosen is given to the importer. Given by each platform: a picker that is
 * open must not be lost when the layout changes, so it lives above [com.muffledduck.app.ui.AppShell].
 */
internal val LocalPickSound = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The first screen of the Edit tab: Browse… above the recordings, or beside them in landscape.
 * The list scrolls; the import's column does only where it does not fit: in a low landscape window, or in portrait when
 * it would take more than half of the height. During a take, all of it waits.
 *
 * With projects or unsaved work, they are in the same list, above the recordings (006).
 */
@Composable
internal fun EditHome(context: ToolContext, landscape: Boolean) {
    val take by context.record.state.collectAsState()
    if (take.phase != TakePhase.Idle) {
        // Leaving the app would end the take.
        SystemBack {}
    }
    // Keys of their own, so that an open dialog survives a rotation that changes the layout.
    var asking by rememberSaveable(key = "project_asking") { mutableStateOf<ProjectAsking?>(null) }
    var askingAbout by rememberSaveable(key = "project_asking_about") { mutableStateOf<String?>(null) }
    val ask = { what: ProjectAsking, about: String? ->
        askingAbout = about
        asking = what
    }
    val padding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    if (landscape) {
        Row(Modifier.fillMaxSize().testTag("edit_home")) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                ImportArea(context, Modifier.verticalScroll(rememberScrollState()).then(padding))
            }
            VerticalDivider()
            Lists(context, oneLine = true, ask, Modifier.weight(1.2f).fillMaxHeight())
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("edit_home")) {
            // With very large text the import would leave the list nothing.
            val half = maxHeight / 2
            Column(Modifier.fillMaxSize()) {
                ImportArea(context, Modifier.heightIn(max = half).verticalScroll(rememberScrollState()).then(padding))
                HorizontalDivider()
                Lists(context, oneLine = false, ask, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
    ProjectDialogs(context, asking, askingAbout) { asking = null }
    // Unsaved work waits, or a project is damaged: asked here while there is no window.
    val window by context.record.tracks.state.collectAsState()
    Questions(context.record.tracks, window)
}

/**
 * Browse… and what the import takes, or the import in progress; under them, why nothing was added or opened, and what
 * waits.
 */
@Composable
private fun ImportArea(context: ToolContext, modifier: Modifier) {
    val take by context.record.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val window by context.record.tracks.state.collectAsState()
    val idle = take.phase == TakePhase.Idle
    val pick = LocalPickSound.current
    val style = MaterialTheme.typography.bodyMedium
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (importing.phase == ImportPhase.Idle) {
            Button(onClick = pick, enabled = idle, modifier = Modifier.testTag("import_button")) {
                Text(phrase(Phrases.tracksBrowse))
            }
            Text(
                phrase(Phrases.importHint),
                modifier = Modifier.alpha(if (idle) 1f else DIMMED_ALPHA).testTag("import_hint"),
                style = style,
                color = dimColor(),
                textAlign = TextAlign.Center,
            )
        } else {
            Importing(importing, context.record.importer::cancel)
        }
        val error = importError(importing)
        if (error != null) {
            Text(
                error,
                modifier = Modifier.testTag("import_error"),
                style = style,
                color = TunerColors.Off,
                textAlign = TextAlign.Center,
            )
        }
        val cannotOpen = window.cannotOpen
        if (cannotOpen.isNotEmpty()) {
            Text(
                phrase(Phrases.tracksCannotOpen, cannotOpen.joinToString(", ")),
                modifier = Modifier.testTag("edit_cannot_open"),
                style = style,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        // What a save said before the window closed.
        val saved = window.savedAs
        if (saved != null) {
            Text(
                phrase(Phrases.saveDone, saved),
                modifier = Modifier.testTag("edit_saved"),
                style = style,
                textAlign = TextAlign.Center,
            )
        }
        val problem = window.problem
        if (problem != null) {
            Text(
                problemText(problem),
                modifier = Modifier.testTag("edit_problem"),
                style = style,
                color = TunerColors.Off,
                textAlign = TextAlign.Center,
            )
        }
        if (!idle) {
            Text(
                phrase(Phrases.stopToEdit),
                modifier = Modifier.testTag("edit_blocked"),
                style = style,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Why the last import added nothing, or what is missing from what it added. */
internal fun importError(importing: ImportState): String? {
    val partly = importing.partlyRead
    if (partly != null) {
        return phrase(
            Phrases.importPartlyRead,
            editTime(partly.framesRead, partly.sampleRate),
            editTime(partly.framesStated, partly.sampleRate),
        )
    }
    val problem: Phrase = when (importing.problem) {
        ImportProblem.NotASound -> Phrases.importNotASound
        ImportProblem.TooLong -> Phrases.importTooLong
        ImportProblem.NotSaved -> Phrases.editorNotSaved
        ImportProblem.RecordingStarted -> Phrases.importStopped
        null -> return null
    }
    return phrase(problem)
}

@Composable
internal fun Importing(importing: ImportState, onCancel: () -> Unit) {
    val name = importing.name
    val progress = importing.progress
    Text(
        if (name == null) phrase(Phrases.importingUnnamed) else phrase(Phrases.importingNamed, name),
        modifier = Modifier.testTag("import_name"),
        textAlign = TextAlign.Center,
    )
    val what = if (name == null) phrase(Phrases.importBarUnnamed) else phrase(Phrases.importBarNamed, name)
    val label = if (progress == null) what else phrase(Phrases.importBarPercent, what, (progress * 100).toInt())
    val bar = Modifier.fillMaxWidth().testTag("import_progress").semantics { contentDescription = label }
    if (progress == null) {
        LinearProgressIndicator(bar)
    } else {
        LinearProgressIndicator(progress = { progress }, modifier = bar)
    }
    OutlinedButton(
        onClick = onCancel,
        enabled = importing.phase == ImportPhase.Importing,
        modifier = Modifier.testTag("import_cancel"),
    ) {
        Text(phrase(Phrases.dialogCancel))
    }
}

private fun problemText(problem: TracksProblem): String = when (problem) {
    TracksProblem.CannotPlay -> phrase(Phrases.playbackFailed)
    TracksProblem.NotSaved -> phrase(Phrases.editorNotSaved)
    is TracksProblem.SoundGone -> phrase(Phrases.tracksSoundGone, problem.name)
    TracksProblem.TooLoud -> phrase(Phrases.soundTooLoud)
    is TracksProblem.ProjectNewer -> phrase(Phrases.projectNewer, problem.name)
}

/**
 * One list that scrolls: the unsaved work, the projects saved last, then the recordings, newest first. A tap opens
 * one. The rows are dimmed during an import and a take. [oneLine]: the short rows of landscape.
 */
@Composable
private fun Lists(context: ToolContext, oneLine: Boolean, ask: (ProjectAsking, String?) -> Unit, modifier: Modifier) {
    val take by context.record.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val recordings by context.record.recordings.collectAsState()
    val projects by context.record.projects.state.collectAsState()
    val enabled = take.phase == TakePhase.Idle && importing.phase == ImportPhase.Idle
    val listState = rememberLazyListState()
    val all = projects.projects.orEmpty()
    val waiting = projects.waiting
    // Without any of these, the screen is as it was before there were projects.
    val above = waiting != null || all.isNotEmpty()
    var showAll by rememberSaveable(key = "projects_show_all") { mutableStateOf(false) }
    val shown = if (showAll) all else all.take(PROJECTS_SHOWN)
    val more = all.size > shown.size
    // The title of the recordings comes after the item of the top, the projects and "Show all".
    val recordingsAt = if (above) 1 + shown.size + (if (more) 1 else 0) else 0
    ShowNewTake(recordings, listState, recordingsAt)
    val title = @Composable { padding: Modifier ->
        Text(phrase(Phrases.editListTitle), padding.testTag("edit_title"), style = MaterialTheme.typography.titleSmall)
    }
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (!above) {
            title(Modifier)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("edit_list"), state = listState) {
            // Always there, also empty: a list at its top stays there when the projects come.
            item(key = "/top") {
                Column {
                    if (waiting != null) {
                        UnsavedCard(
                            waiting,
                            enabled,
                            onContinue = {
                                context.record.importer.clearMessage()
                                context.record.tracks.continueWork()
                            },
                            onDiscard = { ask(ProjectAsking.Discard, null) },
                        )
                    }
                    if (all.isNotEmpty()) {
                        Text(
                            phrase(Phrases.projectsTitle),
                            Modifier.padding(top = 4.dp).testTag("projects_title"),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
            items(shown, key = { "project/${it.name}" }) { entry ->
                ProjectRow(context, entry, oneLine) { what, name -> ask(what, name) }
            }
            if (more) {
                item(key = "/all") {
                    TextButton(onClick = { showAll = true }, modifier = Modifier.testTag("projects_show_all")) {
                        Text(phrase(Phrases.projectsShowAll, all.size))
                    }
                }
            }
            if (above) {
                item(key = "/title") { title(Modifier.padding(top = 8.dp)) }
            }
            // Null until the folder has been read: nothing is known to be empty yet.
            val list = recordings ?: return@LazyColumn
            if (list.isEmpty()) {
                item {
                    Text(phrase(Phrases.recordingsEmpty), modifier = Modifier.padding(vertical = 16.dp))
                }
            }
            items(list, key = { it.name }) { recording ->
                val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
                val label = if (duration == null) {
                    phrase(Phrases.editRow, recording.name)
                } else {
                    phrase(Phrases.editRowWithLength, recording.name, duration)
                }
                RecordingChoice(recording, label, "edit_row_${recording.name}", enabled, oneLine) {
                    context.record.edit(recording)
                }
            }
            // With projects, at the end of the list: kept in sight, they would leave a low screen no list.
            val project = all.firstOrNull()
            if (project != null) {
                item(key = "/notes") { Column { Notes(context, project.folder.parentFile) } }
            }
        }
        if (projects.problem != null) {
            Text(
                phrase(Phrases.projectNotChanged),
                modifier = Modifier.padding(top = 4.dp).testTag("projects_problem"),
                style = MaterialTheme.typography.bodySmall,
                color = TunerColors.Off,
            )
        }
        if (all.isEmpty()) {
            Notes(context, folder = null)
        }
    }
}

/**
 * Under the recordings, where they are handled and, with a project, what becomes of them all. [folder]: that of the
 * projects, null without one.
 */
@Composable
private fun Notes(context: ToolContext, folder: File?) {
    val style = MaterialTheme.typography.bodySmall
    Text(phrase(Phrases.editListKept), Modifier.padding(top = 4.dp).testTag("edit_footer"), dimColor(), style = style)
    if (folder != null) {
        // Only the PC has a folder that the user can reach.
        val text = if (context.record.projects.showFolder == null) {
            phrase(Phrases.projectsUninstall)
        } else {
            phrase(Phrases.projectsFolder, folder.path)
        }
        Text(text, Modifier.testTag("projects_footer"), dimColor(), style = style)
    }
}

/** A recording to tap. [label] says what a tap does. */
@Composable
private fun RecordingChoice(
    recording: Recording,
    label: String,
    tag: String,
    enabled: Boolean,
    oneLine: Boolean,
    onClick: () -> Unit,
) {
    val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
    Box(
        Modifier.fillMaxWidth()
            .testTag(tag)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label }
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The row's label says it all: the texts would be read a second time.
        val content = Modifier.fillMaxWidth().alpha(if (enabled) 1f else DIMMED_ALPHA).padding(vertical = 4.dp)
            .clearAndSetSemantics {}
        if (oneLine) {
            Row(content, verticalAlignment = Alignment.CenterVertically) {
                Text(recording.name, modifier = Modifier.weight(1f))
                if (duration != null) {
                    Text(duration, modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Column(content) {
                Text(recording.name)
                val size = phrase(Phrases.recordingSize, recording.sizeBytes / BYTES_PER_MB)
                Text(
                    if (duration != null) phrase(Phrases.recordingDetails, duration, size) else size,
                    style = MaterialTheme.typography.bodySmall,
                    color = dimColor(),
                )
            }
        }
    }
}

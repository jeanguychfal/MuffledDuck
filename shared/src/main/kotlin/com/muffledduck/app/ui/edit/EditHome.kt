package com.muffledduck.app.ui.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.ShowNewTake
import com.muffledduck.app.ui.record.takeTime
import com.muffledduck.app.ui.tuner.dimColor

private const val BYTES_PER_MB = 1_000_000f
private const val DIMMED_ALPHA = 0.38f

/**
 * Opens the system's file picker; what is chosen is given to the importer. Given by each platform: a picker that is
 * open must not be lost when the layout changes, so it lives above [com.muffledduck.app.ui.AppShell].
 */
internal val LocalPickSound = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The first screen of the Edit tab: Import a sound and Mix sounds above the recordings, or beside them in landscape.
 * The list scrolls; the import's column does only where it does not fit: in a low landscape window, or in portrait when
 * it would take more than half of the height. During a take, all of it waits.
 */
@Composable
internal fun EditHome(context: ToolContext, landscape: Boolean) {
    val take by context.record.state.collectAsState()
    if (take.phase != TakePhase.Idle) {
        // Leaving the app would end the take.
        SystemBack {}
    }
    val padding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    if (landscape) {
        Row(Modifier.fillMaxSize().testTag("edit_home")) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                ImportArea(context, Modifier.verticalScroll(rememberScrollState()).then(padding))
            }
            VerticalDivider()
            Recordings(context, oneLine = true, Modifier.weight(1.2f).fillMaxHeight())
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("edit_home")) {
            // With very large text the import would leave the list nothing.
            val half = maxHeight / 2
            Column(Modifier.fillMaxSize()) {
                ImportArea(context, Modifier.heightIn(max = half).verticalScroll(rememberScrollState()).then(padding))
                HorizontalDivider()
                Recordings(context, oneLine = false, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/** The two buttons and what the import takes, or the import in progress; under them, why nothing was added, or what waits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportArea(context: ToolContext, modifier: Modifier) {
    val take by context.record.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val idle = take.phase == TakePhase.Idle
    val pick = LocalPickSound.current
    val style = MaterialTheme.typography.bodyMedium
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (importing.phase == ImportPhase.Idle) {
            // One below the other where the two do not fit side by side.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(onClick = pick, enabled = idle, modifier = Modifier.testTag("import_button")) {
                    Text(phrase(Phrases.importSound))
                }
                Button(
                    onClick = context.record.mixer::show,
                    enabled = idle,
                    modifier = Modifier.testTag("mix_sounds"),
                ) {
                    Text(phrase(Phrases.mixSounds))
                }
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

/**
 * The recordings, newest first: a tap opens one. The rows are dimmed during an import and a take. [oneLine]: the short
 * rows of landscape.
 */
@Composable
private fun Recordings(context: ToolContext, oneLine: Boolean, modifier: Modifier) {
    val take by context.record.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val recordings by context.record.recordings.collectAsState()
    val enabled = take.phase == TakePhase.Idle && importing.phase == ImportPhase.Idle
    val listState = rememberLazyListState()
    ShowNewTake(recordings, listState)
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(phrase(Phrases.editListTitle), style = MaterialTheme.typography.titleSmall)
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("edit_list"), state = listState) {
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
        }
        Text(
            phrase(Phrases.editListKept),
            modifier = Modifier.padding(top = 4.dp).testTag("edit_footer"),
            style = MaterialTheme.typography.bodySmall,
            color = dimColor(),
        )
    }
}

/** A recording to tap: here, and in the list of the mix. [label] says what a tap does. */
@Composable
internal fun RecordingChoice(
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

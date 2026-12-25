package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.MAX_TRACKS
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.edit.Importing
import com.muffledduck.app.ui.edit.LocalPickSound
import com.muffledduck.app.ui.edit.importError
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.ShowNewTake
import com.muffledduck.app.ui.record.takeTime
import com.muffledduck.app.ui.tuner.dimColor

private val PICKER_WIDTH = 480.dp

/** From this width of the tab, the window is a wide one: a phone, also lying on its side, is filled. */
private val WIDE = 600.dp
private val EDGE = 16.dp
private const val DIMMED_ALPHA = 0.38f
private const val SCRIM_ALPHA = 0.6f

/**
 * Add a track: the recordings to tick, and Browse… to import one. It lies over the window: it fills a phone's tab, and
 * is 480 dp wide in the middle of a wide one.
 */
@Composable
internal fun TrackPicker(context: ToolContext) {
    val close = {
        context.record.importer.clearMessage()
        context.record.tracks.closePicker()
    }
    SystemBack(close)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
            // What is under it gets no touch.
            .pointerInput(Unit) { detectTapGestures {} },
        contentAlignment = Alignment.Center,
    ) {
        val size = if (maxWidth >= WIDE) Modifier.width(PICKER_WIDTH).fillMaxHeight() else Modifier.fillMaxSize()
        Surface(size.testTag("picker")) {
            Choices(context, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(context: ToolContext, onCancel: () -> Unit) {
    val tracks = context.record.tracks
    val state by tracks.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val recordings by context.record.recordings.collectAsState()
    val pick = LocalPickSound.current
    val picked = state.picked ?: return
    val full = state.tracks.size + picked.size >= MAX_TRACKS
    val idle = importing.phase == ImportPhase.Idle
    val listState = rememberLazyListState()
    // In a project, or with the sounds of a damaged one, those are above the recordings, under a heading each (006).
    val heading = if (state.project != null) {
        phrase(Phrases.pickerInProject)
    } else {
        state.soundsFrom?.let { phrase(Phrases.pickerInDamaged, it) }
    }
    val kept = if (heading == null) emptyList() else state.projectSounds
    // What was just imported is first of the recordings, and is shown: the title of them comes after the item of the
    // top, the heading of the project and its sounds.
    ShowNewTake(recordings, listState, if (kept.isEmpty()) 0 else kept.size + 2)
    Column(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = 8.dp)) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("picker_list"), state = listState) {
            item(key = "picker top") {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            phrase(Phrases.tracksPickerTitle),
                            modifier = Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (idle) {
                            OutlinedButton(
                                onClick = pick,
                                enabled = !state.blocked,
                                modifier = Modifier.testTag("picker_browse"),
                            ) {
                                Text(phrase(Phrases.tracksBrowse))
                            }
                        }
                    }
                    if (!idle) {
                        Importing(importing, context.record.importer::cancel)
                    }
                    val error = importError(importing)
                    if (error != null) {
                        Text(
                            error,
                            modifier = Modifier.testTag("import_error"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TunerColors.Off,
                        )
                    }
                    if (state.blocked) {
                        Text(
                            phrase(Phrases.stopToEdit),
                            modifier = Modifier.testTag("picker_blocked"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (heading != null && kept.isNotEmpty()) {
                item(key = "/project") { Heading(heading, "picker_in_project") }
                items(kept, key = { "project/${it.file.path}" }) { sound ->
                    val ticked = picked.any { it.file == sound.file }
                    // A sound whose length is not known cannot be read.
                    val readable = sound.durationMs != null
                    Choice(
                        sound, ticked,
                        enabled = !state.blocked && readable && (ticked || !full),
                        tag = "pick_project_${sound.name}",
                        note = if (readable) null else phrase(Phrases.tracksCannotOpen, sound.name),
                        noteTag = "pick_note_${sound.name}",
                        from = heading,
                    ) { tracks.toggle(sound) }
                }
                item(key = "/recordings") { Heading(phrase(Phrases.recordingsTitle), "picker_recordings") }
            }
            // Null until the folder has been read: nothing is known to be empty yet.
            val list = recordings ?: return@LazyColumn
            if (list.isEmpty()) {
                item {
                    Text(phrase(Phrases.recordingsEmpty), modifier = Modifier.padding(vertical = 16.dp))
                }
            }
            items(list, key = { it.name }) { recording ->
                val ticked = picked.any { it.file == recording.file }
                Choice(recording, ticked, enabled = !state.blocked && (ticked || !full)) { tracks.toggle(recording) }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("picker_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
            Button(
                onClick = {
                    context.record.importer.clearMessage()
                    tracks.addPicked()
                },
                // An import would go on unseen, and what it says be cleared by the next opening.
                enabled = state.ready && idle && picked.isNotEmpty(),
                modifier = Modifier.testTag("picker_add"),
            ) {
                Text(phrase(Phrases.tracksAddPicked, picked.size))
            }
        }
    }
}

/** Over the sounds of one origin. */
@Composable
private fun Heading(text: String, tag: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { heading() }.testTag(tag),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** A sound with its box; [note] says under it why it cannot be ticked. */
@Composable
private fun Choice(
    recording: Recording,
    ticked: Boolean,
    enabled: Boolean,
    tag: String = "pick_${recording.name}",
    note: String? = null,
    noteTag: String = "",
    from: String? = null,
    onToggle: () -> Unit,
) {
    val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
    val spoken = if (duration == null) recording.name else phrase(Phrases.tracksPickerRow, recording.name, duration)
    // A sound of a project and a recording may have the same name: [from], the heading over it, tells them apart.
    val label = if (from == null) spoken else "$spoken. $from"
    Row(
        Modifier.fillMaxWidth()
            .testTag(tag)
            .toggleable(value = ticked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = label }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled)
        // The row's label says it all.
        Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 4.dp).clearAndSetSemantics {}) {
            Text(recording.name, modifier = Modifier.alpha(if (enabled) 1f else DIMMED_ALPHA))
        }
        if (duration != null) {
            Text(
                duration,
                modifier = Modifier.alpha(if (enabled) 1f else DIMMED_ALPHA).clearAndSetSemantics {},
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    if (note != null) {
        Text(
            note,
            modifier = Modifier.padding(start = 36.dp, bottom = 4.dp).testTag(noteTag),
            style = MaterialTheme.typography.bodySmall,
            color = dimColor(),
        )
    }
}

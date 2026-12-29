package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.muffledduck.app.projects.FileNames
import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.tracks.Naming
import com.muffledduck.app.tracks.NoteRules
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.of
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.edit.megabytes
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.limited
import com.muffledduck.app.ui.tuner.dimColor

/**
 * ⋮ of the window where there are projects: Export…, Save this sound… and Save as…. An item that waits for the first
 * save says so above it. It closes when the window stops being ready, as when a take starts.
 */
@Composable
internal fun MoreMenu(state: TracksState, onExport: () -> Unit, onSaveSound: () -> Unit, onSaveAs: () -> Unit) {
    var open by rememberSaveable(key = "tracks_more") { mutableStateOf(false) }
    val enabled = state.ready && state.picked == null
    if (!enabled) {
        LaunchedEffect(Unit) { open = false }
    }
    val label = phrase(Phrases.tracksMore)
    Box {
        IconAction(label, "tracks_more", enabled, { open = true }) { color ->
            for (dot in 0..2) {
                val at = Offset(size.width / 2f, size.height * (1 + 3 * dot) / 8f)
                drawCircle(color, radius = size.width / 9f, center = at)
            }
        }
        DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            val choose = { action: () -> Unit ->
                open = false
                action()
            }
            MenuItem(Phrases.saveExport, "more_export", state.canExport) { choose(onExport) }
            // Once, over the two items that wait for it.
            if (state.project == null) {
                MenuNote(phrase(Phrases.soundSaveFirst), "more_save_note")
            }
            MenuItem(Phrases.soundSave, "more_save_sound", state.canSaveSound) { choose(onSaveSound) }
            MenuItem(Phrases.saveAs, "more_save_as", state.canSaveAs) { choose(onSaveAs) }
        }
    }
}

@Composable
private fun MenuItem(label: Phrase, tag: String, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(phrase(label)) },
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        enabled = enabled,
    )
}

/** Why the items under it are disabled. */
@Composable
private fun MenuNote(text: String, tag: String) {
    Text(
        text,
        modifier = Modifier.widthIn(max = 280.dp).padding(start = 12.dp, end = 12.dp, top = 4.dp).testTag(tag),
        style = MaterialTheme.typography.labelMedium,
        color = dimColor(),
    )
}

/** The name of a new project, at the first save and at Save as. It is part of the controller's state. */
@Composable
internal fun NameDialog(tracks: TracksController, state: TracksState, naming: Naming) {
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver, key = "tracks_save_name_${runOf(tracks)}") {
        mutableStateOf(TextFieldValue(naming.proposed, TextRange(0, naming.proposed.length)))
    }
    val problem = FileNames.problem(typed.text, naming.taken)
    val allowed = problem == null && !state.busy && !state.opening
    val confirm = {
        if (allowed) {
            tracks.saveNamed(typed.text)
        }
    }
    val focus = remember { FocusRequester() }
    val size = megabytes(naming.bytes)
    AlertDialog(
        onDismissRequest = tracks::cancelNaming,
        modifier = Modifier.testTag("save_dialog"),
        text = {
            // Scrolls where the dialog has too little height for it, its title included.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Title(phrase(Phrases.saveAsTitle))
                NameField(typed, { typed = limited(typed, it) }, problem, "save_name", focus, confirm)
                NameProblemText(problem, Phrases.projectNameUsed, "save_problem")
                Text(
                    if (naming.soundCount == 1) {
                        phrase(Phrases.saveAsNoteOne, size)
                    } else {
                        phrase(Phrases.saveAsNote, naming.soundCount, size)
                    },
                    modifier = Modifier.padding(top = 8.dp).testTag("save_note"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = confirm, enabled = allowed, modifier = Modifier.testTag("save_confirm")) {
                Text(phrase(Phrases.renameSave))
            }
        },
        dismissButton = {
            TextButton(onClick = tracks::cancelNaming, modifier = Modifier.testTag("save_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

/**
 * *Save this sound* of the track [id]: a copy, chosen first, or in place of the project's sound. It closes when that
 * track can no longer be saved, as when a take starts.
 */
@Composable
internal fun SoundDialog(tracks: TracksController, state: TracksState, id: Int, onDismiss: () -> Unit) {
    val track = state.current
    if (track == null || track.id != id || !state.canSaveSound) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val run = runOf(tracks)
    var replaceChosen by rememberSaveable(key = "tracks_sound_replace_$run") { mutableStateOf(false) }
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver, key = "tracks_sound_name_$run") {
        val name = tracks.proposedCopyName()
        mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
    }
    val replace = replaceChosen && !state.soundShared
    val names = (state.projectSounds + state.tracks.map { it.recording }).map { it.name }
    val problem = if (replace) null else RecordingNames.problem(typed.text, names)
    val allowed = problem == null && !state.soundTooLong
    val confirm = {
        if (allowed) {
            tracks.saveSound(replace, typed.text)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sound_dialog"),
        text = {
            // The title scrolls too: with large text on a low screen it left the choices no height.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Title(phrase(Phrases.soundSaveTitle, track.recording.name))
                Choice(phrase(Phrases.soundSaveCopy), !replace, "sound_copy") { replaceChosen = false }
                NameField(
                    typed, { typed = limited(typed, it) }, problem, "sound_name", focus = null, confirm,
                    enabled = !replace,
                )
                // The rules of a sound's name are those of a recording.
                NameProblemText(problem, Phrases.soundNameUsed, "sound_problem")
                Choice(phrase(Phrases.soundReplace), replace, "sound_replace", enabled = !state.soundShared) {
                    replaceChosen = true
                }
                if (state.soundShared) {
                    Text(
                        phrase(Phrases.soundShared),
                        modifier = Modifier.padding(start = 28.dp).testTag("sound_shared"),
                        style = MaterialTheme.typography.bodySmall,
                        color = dimColor(),
                    )
                }
                val autotune = track.autotune
                // Lost unless it is in the written sound.
                if (autotune != null && autotune.fixes.isNotEmpty() &&
                    NoteRules.tuning(autotune, state.pitchMaps.of(track)) == null
                ) {
                    Text(
                        phrase(if (autotune.on) Phrases.soundFixesRemoved else Phrases.soundFixesRemovedOff),
                        modifier = Modifier.padding(top = 8.dp).testTag("sound_fixes"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    phrase(Phrases.soundSaveNote),
                    modifier = Modifier.padding(top = 8.dp).testTag("sound_note"),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (state.soundTooLong) {
                    Problem(phrase(Phrases.importTooLong), "sound_too_long")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = confirm, enabled = allowed, modifier = Modifier.testTag("sound_confirm")) {
                Text(phrase(Phrases.renameSave))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("sound_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        modifier = Modifier.padding(bottom = 16.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** The field "Name" of the two dialogs. Done on the keyboard is Save. */
@Composable
private fun NameField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    problem: NameProblem?,
    tag: String,
    focus: FocusRequester?,
    onDone: () -> Unit,
    enabled: Boolean = true,
) {
    val focused = if (focus == null) Modifier else Modifier.focusRequester(focus)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(phrase(Phrases.tracksExportName)) },
        singleLine = true,
        enabled = enabled,
        isError = problem != null && problem != NameProblem.Empty,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().then(focused).testTag(tag),
    )
}

@Composable
private fun NameProblemText(problem: NameProblem?, used: Phrase, tag: String) {
    val message = when (problem) {
        NameProblem.Forbidden -> Phrases.nameForbidden
        NameProblem.AlreadyUsed -> used
        NameProblem.Reserved -> Phrases.nameReserved
        NameProblem.Empty, null -> return
    }
    Problem(phrase(message), tag)
}

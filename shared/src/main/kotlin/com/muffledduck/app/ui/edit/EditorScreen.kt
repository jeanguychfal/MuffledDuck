package com.muffledduck.app.ui.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.EditController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditProblem
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.Viewport
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.PlayButton
import com.muffledduck.app.ui.tuner.dimColor

private val EDGE = 16.dp
private val ICON = 16.dp

/** Narrower than usual, so that the four edits stay on one line of a 360 dp screen. */
private val EDIT_PADDING = PaddingValues(horizontal = 12.dp)

/**
 * The editor of the open recording, in the Edit tab (design 003). Portrait and [landscape] hold the same controls;
 * only the waveform takes the height that the other rows leave. During a take, the controls are disabled.
 */
@Composable
internal fun EditorScreen(editor: EditController, landscape: Boolean) {
    val shown by editor.state.collectAsState()
    val state = shown ?: return
    SystemBack(editor::leave)
    Column(Modifier.fillMaxSize().testTag("editor")) {
        TopBar(editor, state)
        when (state.phase) {
            EditPhase.Opening -> Message(Phrases.editorOpening, "editor_opening", state.blocked, Modifier.weight(1f))
            EditPhase.Unavailable -> Message(
                Phrases.editorUnavailable, "editor_unavailable", state.blocked, Modifier.weight(1f),
            )
            EditPhase.Ready, EditPhase.Saving -> {
                Texts(state, landscape)
                Waveform(
                    state, editor::tap, editor::select, editor::removeSelection, editor::show,
                    Modifier.fillMaxWidth().weight(1f),
                )
                ZoomRow(editor, state)
                Controls(editor, state, landscape)
            }
        }
    }
    if (state.askingToDiscard) {
        DiscardDialog(state.name, onDiscard = editor::discard, onCancel = editor::cancelLeaving)
    }
}

/** Back, the name and Save. While the sound is opened, or if it cannot be edited, there is only back. */
@Composable
private fun TopBar(editor: EditController, state: EditState) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = EDGE, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val back = state.phase != EditPhase.Saving && !state.blocked
        IconAction(Phrases.editorBack, "editor_back", back, editor::leave) { color ->
            val line = 2.dp.toPx()
            val tip = Offset(0f, size.height / 2)
            drawLine(color, tip, Offset(size.width, size.height / 2), line)
            drawLine(color, tip, Offset(size.width / 2, 0f), line)
            drawLine(color, tip, Offset(size.width / 2, size.height), line)
        }
        Text(
            state.name,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).testTag("editor_name"),
            // Small, so that a long name leaves the waveform its height in the smallest window.
            style = MaterialTheme.typography.titleSmall,
        )
        if (state.phase == EditPhase.Ready || state.phase == EditPhase.Saving) {
            Button(onClick = editor::save, enabled = state.canSave, modifier = Modifier.testTag("editor_save")) {
                Text(phrase(if (state.phase == EditPhase.Saving) Phrases.editorSaving else Phrases.renameSave))
            }
        }
    }
}

@Composable
private fun Message(text: Phrase, tag: String, blocked: Boolean, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(EDGE), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(phrase(text), modifier = Modifier.testTag(tag), textAlign = TextAlign.Center)
            if (blocked) {
                val info = Modifier.testTag("editor_info")
                Text(phrase(Phrases.stopToEdit), modifier = info, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * The cursor and the length, then what is selected, why something failed, or that a take must be stopped first: two
 * lines, one in landscape.
 */
@Composable
private fun Texts(state: EditState, landscape: Boolean) {
    val time = "${editTime(state.cursor, state.sampleRate)} / ${editTime(state.numFrames, state.sampleRate)}"
    val selection = state.selection
    // A take says more than an earlier failure.
    val problem = state.problem.takeUnless { state.blocked }
    val second = if (state.blocked) {
        phrase(Phrases.stopToEdit)
    } else when (problem) {
        EditProblem.NotSaved -> phrase(Phrases.editorNotSaved)
        EditProblem.CannotPlay -> phrase(Phrases.playbackFailed)
        null -> if (selection == null) {
            phrase(Phrases.editorHint)
        } else {
            val first = editTime(selection.first, state.sampleRate)
            phrase(Phrases.editorSelected, first, editTime(selection.end, state.sampleRate))
        }
    }
    val color = when (problem) {
        EditProblem.NotSaved -> TunerColors.Off
        EditProblem.CannotPlay -> MaterialTheme.colorScheme.error
        null -> dimColor()
    }
    val style = MaterialTheme.typography.bodyMedium
    val first = @Composable { Text(time, modifier = Modifier.testTag("editor_time"), style = style) }
    val then = @Composable { modifier: Modifier ->
        Text(second, modifier = modifier.testTag("editor_info"), style = style, color = color)
    }
    val padding = Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE, bottom = 4.dp)
    if (landscape) {
        Row(padding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            first()
            Text("·", style = style)
            then(Modifier.weight(1f))
        }
    } else {
        Column(padding) {
            first()
            then(Modifier)
        }
    }
}

/** The small waveform between the two zoom buttons. */
@Composable
private fun ZoomRow(editor: EditController, state: EditState) {
    val touchable = state.touchable
    val view = state.view
    val length = view.end - view.first
    // From the latest state: two taps may come before the screen is redrawn.
    fun zoom(factor: Double) {
        val now = editor.state.value ?: return
        val middle = (now.view.first + now.view.end) / 2
        val anchor = if (now.cursor in now.view.first..now.view.end) now.cursor else middle
        editor.show(Viewport.zoom(now.view, factor, anchor, now.numFrames, now.sampleRate))
    }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val wider = touchable && length < state.numFrames
        IconAction(Phrases.zoomOut, "zoom_out", wider, { zoom(0.5) }) { color -> drawSign(color, plus = false) }
        Overview(state, editor::show, Modifier.weight(1f))
        val closer = touchable && length > minOf(state.sampleRate.toLong(), state.numFrames)
        IconAction(Phrases.zoomIn, "zoom_in", closer, { zoom(2.0) }) { color -> drawSign(color, plus = true) }
    }
}

private fun DrawScope.drawSign(color: Color, plus: Boolean) {
    val line = 2.dp.toPx()
    drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), line)
    if (plus) {
        drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), line)
    }
}

@Composable
private fun IconAction(
    label: Phrase,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    draw: DrawScope.(Color) -> Unit,
) {
    val description = phrase(label)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(ICON).semantics { contentDescription = description }) { draw(color) }
    }
}

/** Play, the four edits and Undo: in one row in landscape, the edits below the two others in portrait. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(editor: EditController, state: EditState, landscape: Boolean) {
    val play = @Composable {
        PlayButton(
            state.name,
            playing = state.playing,
            enabled = state.touchable,
            onPlay = editor::play,
            onPause = editor::pause,
        )
    }
    val undo = @Composable { EditButton(Phrases.editUndo, "edit_undo", state.canUndo, editor::undo) }
    val edits = @Composable { modifier: Modifier, arrangement: Arrangement.Horizontal ->
        // With a large font, on two lines.
        FlowRow(modifier, horizontalArrangement = arrangement) {
            EditButton(Phrases.editTrim, "edit_trim", state.canTrim) { editor.apply(EditKind.Trim) }
            EditButton(Phrases.editCut, "edit_cut", state.canCut) { editor.apply(EditKind.Cut) }
            EditButton(Phrases.editFadeIn, "edit_fade_in", state.canFade) { editor.apply(EditKind.FadeIn) }
            EditButton(Phrases.editFadeOut, "edit_fade_out", state.canFade) { editor.apply(EditKind.FadeOut) }
        }
    }
    val padding = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, bottom = 4.dp)
    if (landscape) {
        Row(padding, verticalAlignment = Alignment.CenterVertically) {
            play()
            edits(Modifier.weight(1f).padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp))
            undo()
        }
    } else {
        Column(padding) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                play()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { undo() }
            }
            edits(Modifier.fillMaxWidth().padding(start = 4.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun EditButton(label: Phrase, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = EDIT_PADDING, modifier = Modifier.testTag(tag)) {
        Text(phrase(label))
    }
}

/** Asks before the edits of the recording [name] are lost. */
@Composable
private fun DiscardDialog(name: String, onDiscard: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("discard_dialog"),
        text = { Text(phrase(Phrases.discardQuestion, name)) },
        confirmButton = {
            TextButton(onClick = onDiscard, modifier = Modifier.testTag("discard_confirm")) {
                Text(phrase(Phrases.discardConfirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("discard_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

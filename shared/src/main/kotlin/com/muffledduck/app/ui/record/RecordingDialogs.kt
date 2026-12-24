package com.muffledduck.app.ui.record

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

/**
 * Asks for another name for the recording [name]. [others] are the names of the other recordings. The typed text is
 * kept across a rotation, also when it changes the layout.
 */
@Composable
internal fun RenameDialog(name: String, others: List<String>, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    // A key of its own: portrait and landscape call the list from different places.
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver, key = "rename_text") {
        mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
    }
    val problem = RecordingNames.problem(typed.text, others)
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("rename_dialog"),
        title = { Text(phrase(Phrases.recordingRename)) },
        text = {
            // Scrolls where the dialog has too little height for it. With the keyboard open on a very low screen, the
            // buttons can be behind the keyboard until its Done key closes it.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = limited(typed, it) },
                    singleLine = true,
                    isError = problem == NameProblem.Forbidden || problem == NameProblem.AlreadyUsed ||
                        problem == NameProblem.Reserved,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("rename_field"),
                )
                val message = when (problem) {
                    NameProblem.Forbidden -> Phrases.nameForbidden
                    NameProblem.AlreadyUsed -> Phrases.nameUsed
                    NameProblem.Reserved -> Phrases.nameReserved
                    NameProblem.Empty, null -> null
                }
                if (message != null) {
                    Text(
                        phrase(message),
                        modifier = Modifier.padding(top = 4.dp).testTag("rename_problem"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = { onSave(typed.text) }, enabled = problem == null, modifier = Modifier.testTag("rename_save")) {
                Text(phrase(Phrases.renameSave))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("rename_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

/** A field of a name stops at the longest one. A name that is longer already can still be shortened. */
internal fun limited(before: TextFieldValue, after: TextFieldValue): TextFieldValue {
    val max = RecordingNames.MAX_LENGTH
    return when {
        after.text.length <= max || after.text.length <= before.text.length -> after
        // Typing into a full field changes nothing. Pasting over a selection is cut, as into a field with room.
        before.text.length >= max && before.selection.collapsed -> before
        else -> {
            var text = after.text.take(max)
            // Not half of a character that takes two places, such as an emoji.
            if (text.last().isHighSurrogate()) {
                text = text.dropLast(1)
            }
            after.copy(text = text)
        }
    }
}

/** Asks before the recording [name] is deleted: there is no way back. */
@Composable
internal fun DeleteDialog(name: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("delete_dialog"),
        text = { Text(phrase(Phrases.deleteQuestion, name)) },
        confirmButton = {
            TextButton(onClick = onDelete, modifier = Modifier.testTag("delete_confirm")) {
                Text(phrase(Phrases.recordingDelete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("delete_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

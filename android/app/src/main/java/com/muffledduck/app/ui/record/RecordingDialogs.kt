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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames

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
        title = { Text(stringResource(R.string.recording_rename)) },
        text = {
            // Scrolls where the dialog has too little height for it. With the keyboard open on a very low screen, the
            // buttons can be behind the keyboard until its Done key closes it.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = limited(typed, it) },
                    singleLine = true,
                    isError = problem == NameProblem.Forbidden || problem == NameProblem.AlreadyUsed,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("rename_field"),
                )
                val message = when (problem) {
                    NameProblem.Forbidden -> R.string.name_forbidden
                    NameProblem.AlreadyUsed -> R.string.name_used
                    NameProblem.Empty, null -> null
                }
                if (message != null) {
                    Text(
                        stringResource(message),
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
                Text(stringResource(R.string.rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("rename_cancel")) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

/** The field stops at the longest name. A name that is longer already can still be shortened. */
private fun limited(before: TextFieldValue, after: TextFieldValue): TextFieldValue {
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
        text = { Text(stringResource(R.string.delete_question, name)) },
        confirmButton = {
            TextButton(onClick = onDelete, modifier = Modifier.testTag("delete_confirm")) {
                Text(stringResource(R.string.recording_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("delete_cancel")) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

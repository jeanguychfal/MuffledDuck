package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.tracks.Answer
import com.muffledduck.app.tracks.Question
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.bpmLimits
import com.muffledduck.app.tracks.tempoAt
import com.muffledduck.app.tracks.tempoBpm
import com.muffledduck.app.tracks.ticks
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.limited
import java.util.WeakHashMap

/**
 * Part of the key of what is typed in a dialog, one for each run of the app. Android gives what was saved to the next
 * run too, where the tracks are gone: a text of that run must not come back for another sound.
 */
private val runs = WeakHashMap<TracksController, Long>()

internal fun runOf(tracks: TracksController): Long = runs.getOrPut(tracks) { System.nanoTime() }

/** The two questions of the window, which are part of its state: a rotation keeps them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Questions(tracks: TracksController, state: TracksState) {
    val question = state.question ?: return
    val cancel = { tracks.answer(Answer.Cancel) }
    val button = @Composable { label: String, tag: String, enabled: Boolean, answer: Answer ->
        TextButton(onClick = { tracks.answer(answer) }, enabled = enabled, modifier = Modifier.testTag(tag)) {
            Text(label)
        }
    }
    AlertDialog(
        onDismissRequest = cancel,
        modifier = Modifier.testTag(if (question is Question.Leave) "question_leave" else "question_open"),
        text = {
            Text(
                when (question) {
                    is Question.Leave -> leaveQuestion(question, state.hasProjects)
                    is Question.OpenAnother -> phrase(
                        if (state.hasProjects) Phrases.saveOpenQuestion else Phrases.tracksOpenQuestion,
                        question.recording.name,
                    )
                    is Question.WorkWaits -> phrase(Phrases.unsavedWaitsQuestion, question.name)
                    is Question.Damaged -> phrase(Phrases.projectDamaged, question.name)
                },
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                when (question) {
                    is Question.Leave -> if (state.hasProjects) {
                        // Nothing is saved while something else is being worked out.
                        val save = !state.busy && !state.opening
                        button(phrase(Phrases.renameSave), "question_save", save, Answer.Save)
                        button(phrase(Phrases.saveDont), "question_dont_save", true, Answer.DontSave)
                        button(phrase(Phrases.dialogCancel), "question_cancel", true, Answer.Cancel)
                    } else {
                        button(phrase(Phrases.dialogCancel), "question_cancel", true, Answer.Cancel)
                        button(phrase(Phrases.tracksQuestionClose), "question_close", true, Answer.Close)
                    }
                    is Question.OpenAnother -> {
                        val add = question.canAdd && !state.busy
                        button(phrase(Phrases.tracksQuestionAdd), "question_add", add, Answer.Add)
                        button(phrase(Phrases.tracksQuestionCloseThem), "question_close", true, Answer.Close)
                        button(phrase(Phrases.dialogCancel), "question_cancel", true, Answer.Cancel)
                    }
                    is Question.WorkWaits -> {
                        button(phrase(Phrases.unsavedContinue), "question_continue", true, Answer.Continue)
                        button(phrase(Phrases.unsavedDiscard), "question_discard", true, Answer.Discard)
                        button(phrase(Phrases.dialogCancel), "question_cancel", true, Answer.Cancel)
                    }
                    is Question.Damaged -> {
                        button(phrase(Phrases.dialogCancel), "question_cancel", true, Answer.Cancel)
                        button(phrase(Phrases.projectOpenSounds), "question_sounds", true, Answer.OpenSounds)
                    }
                }
            }
        },
    )
}

/** Where there are projects, the question is about saving, and names the project that has changes. */
private fun leaveQuestion(question: Question.Leave, hasProjects: Boolean): String {
    val project = question.project
    return when {
        !hasProjects -> phrase(Phrases.tracksLeaveQuestion)
        project == null -> phrase(Phrases.saveFirstQuestion)
        else -> phrase(Phrases.saveLeaveQuestion, project)
    }
}

/** Where the track [id] starts, typed. */
@Composable
internal fun TypedTimeDialog(tracks: TracksController, state: TracksState, id: Int, onDismiss: () -> Unit) {
    val track = state.tracks.find { it.id == id }
    if (track == null || state.blocked) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    TypedTime(Phrases.mixStart, runOf(tracks), "time", track.start, { tracks.moveTo(id, it) }, onDismiss)
}

/** One every of the Repeat tool, typed. */
@Composable
internal fun TypedEveryDialog(tracks: TracksController, state: TracksState, onDismiss: () -> Unit) {
    val track = state.current
    val repeat = state.repeat
    if (track == null || repeat == null || state.blocked) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    TypedTime(Phrases.repeatEvery, runOf(tracks), "every", track.ticks(repeat.every), tracks::setEvery, onDismiss)
}

/** The BPM of the current track, typed. */
@Composable
internal fun TypedTempoDialog(tracks: TracksController, state: TracksState, onDismiss: () -> Unit) {
    val bpm = state.tempoBpm
    val limits = state.bpmLimits
    if (bpm == null || limits == null || state.blocked) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    Typed(
        Phrases.toolsTempo, "tracks", runOf(tracks), "tempo", { Tempos.shown(bpm) },
        { typed -> Tempos.parsed(typed)?.let(state::tempoAt) },
        phrase(Phrases.tempoType, limits.first, limits.last), { tracks.setTempo(it) }, onDismiss, KeyboardType.Decimal,
    )
}

/** A time, typed. */
@Composable
private fun TypedTime(
    title: Phrase,
    run: Long,
    kind: String,
    ticks: Long,
    onTyped: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    Typed(
        title, kind, run, "time", { TimeLine.text(ticks) }, TimeLine::parsed, phrase(Phrases.tracksTypeTime), onTyped,
        onDismiss,
    )
}

/**
 * A value, typed. It closes when one is understood; until then nothing changes, and [problem] is said. Confirmed as it
 * was shown, it only closes: what is shown is rounded. [kind] keeps apart what is saved of each dialog in one [run],
 * and [tag] begins the tags of its parts.
 */
@Composable
private fun <T : Any> Typed(
    title: Phrase,
    kind: String,
    run: Long,
    tag: String,
    initial: () -> String,
    parse: (String) -> T?,
    problem: String,
    onTyped: (T) -> Unit,
    onDismiss: () -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    val shown = rememberSaveable(key = "tracks_shown_${kind}_${tag}_$run") { initial() }
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver, key = "tracks_typed_${kind}_${tag}_$run") {
        val value = shown
        mutableStateOf(TextFieldValue(value, TextRange(0, value.length)))
    }
    var unreadable by rememberSaveable(key = "tracks_unreadable_${kind}_${tag}_$run") { mutableStateOf(false) }
    val confirm = {
        val read = parse(typed.text)
        if (typed.text == shown) {
            onDismiss()
        } else if (read == null) {
            unreadable = true
        } else {
            onTyped(read)
            onDismiss()
        }
    }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("${tag}_dialog"),
        title = { Text(phrase(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        if (it.text != typed.text) {
                            unreadable = false
                        }
                        typed = it
                    },
                    singleLine = true,
                    isError = unreadable,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("${tag}_field"),
                )
                if (unreadable) {
                    Problem(problem, "${tag}_problem")
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = confirm, modifier = Modifier.testTag("${tag}_ok")) {
                Text(phrase(Phrases.noticeOk))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("${tag}_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

/**
 * The name of the exported recording, and with several tracks what goes into it. The name proposed follows that choice
 * until one is typed. It closes on Export: the window then shows that it works.
 */
@Composable
internal fun ExportDialog(context: ToolContext, state: TracksState, onDismiss: () -> Unit) {
    val tracks = context.tracks
    val recordings by context.record.recordings.collectAsState()
    val run = runOf(tracks)
    var only by rememberSaveable(key = "tracks_export_only_$run") { mutableStateOf(false) }
    var changed by rememberSaveable(key = "tracks_export_changed_$run") { mutableStateOf(false) }
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver, key = "tracks_export_name_$run") {
        val name = tracks.proposedName(false)
        mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
    }
    val several = state.tracks.size > 1
    val problem = RecordingNames.problem(typed.text, recordings.orEmpty().map { it.name })
    fun choose(alone: Boolean) {
        only = alone
        if (!changed) {
            val name = tracks.proposedName(alone)
            typed = TextFieldValue(name, TextRange(0, name.length))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("export_dialog"),
        title = { Text(phrase(Phrases.tracksExport)) },
        text = {
            // Scrolls where the dialog has too little height for it, as that of Rename.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        val next = limited(typed, it)
                        if (next.text != typed.text) {
                            changed = true
                        }
                        typed = next
                    },
                    label = { Text(phrase(Phrases.tracksExportName)) },
                    singleLine = true,
                    isError = problem == NameProblem.Forbidden || problem == NameProblem.AlreadyUsed ||
                        problem == NameProblem.Reserved,
                    modifier = Modifier.fillMaxWidth().testTag("export_name"),
                )
                when (problem) {
                    NameProblem.Forbidden -> Problem(phrase(Phrases.nameForbidden), "export_problem")
                    NameProblem.AlreadyUsed -> Problem(phrase(Phrases.nameUsed), "export_problem")
                    NameProblem.Reserved -> Problem(phrase(Phrases.nameReserved), "export_problem")
                    NameProblem.Empty, null -> {}
                }
                if (several) {
                    Choice(phrase(Phrases.tracksExportEverything), !only, "export_everything") { choose(false) }
                    Choice(phrase(Phrases.tracksOnly), only, "export_only") { choose(true) }
                }
                Text(
                    phrase(if (state.hasProjects) Phrases.saveExportNote else Phrases.tracksExportNote),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    tracks.export(typed.text, only && several)
                    onDismiss()
                },
                enabled = problem == null && state.canExport,
                modifier = Modifier.testTag("export_confirm"),
            ) {
                Text(phrase(Phrases.tracksExport))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("export_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

@Composable
internal fun Problem(message: String, tag: String) {
    Text(
        message,
        modifier = Modifier.padding(top = 4.dp).testTag(tag),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
internal fun Choice(
    label: String,
    chosen: Boolean,
    tag: String,
    enabled: Boolean = true,
    onChoose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .testTag(tag)
            .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = chosen, onClick = null, enabled = enabled)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}

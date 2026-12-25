package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.Note
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

private const val DIMMED_ALPHA = 0.38f
private const val NOTES_IN_AN_OCTAVE = 12

/** The note [tonic], 0 for C to 11 for B; a black key has both its names. */
private fun tonicName(tonic: Int): String {
    val note = Note.entries[tonic]
    return if (note.flatName == null) note.sharpName else "${note.sharpName}/${note.flatName}"
}

/** "All 12 notes" without a key, otherwise "C major" or "C♯/D♭ minor". */
internal fun keyName(key: MusicalKey?): String = when {
    key == null -> phrase(Phrases.autotuneAllNotes)
    key.minor -> phrase(Phrases.autotuneMinorKey, tonicName(key.tonic))
    else -> phrase(Phrases.autotuneMajorKey, tonicName(key.tonic))
}

/**
 * The choice of the key of an autotune, in concert pitch: all 12 notes, or a note with Major or Minor. A transposing
 * [instrument] also reads the key as it is written for it. [a4Hz] is the tuning that OK applies.
 *
 * OK calls [onOk] with the choice (null: all 12 notes), then [onDismiss]; Cancel calls [onDismiss] alone.
 *
 * What is chosen is saved under [saveKey], one for each time the dialog is asked for: it is found again in the other
 * layout, and never by a later dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyDialog(
    key: MusicalKey?,
    a4Hz: Float,
    instrument: Instrument,
    onOk: (MusicalKey?) -> Unit,
    onDismiss: () -> Unit,
    saveKey: String = "key_dialog",
) {
    // With all 12 notes, the note and the mode are kept: they are shown disabled.
    var all by rememberSaveable(key = "${saveKey}_all") { mutableStateOf(key == null) }
    var tonic by rememberSaveable(key = "${saveKey}_tonic") { mutableStateOf(key?.tonic ?: 0) }
    var minor by rememberSaveable(key = "${saveKey}_minor") { mutableStateOf(key?.minor ?: false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("key_dialog"),
        title = { Text(phrase(Phrases.autotuneKey)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(phrase(Phrases.autotuneAllNotes), all, "key_all") { all = true }
                    Chip(phrase(Phrases.autotuneMajor), !all && !minor, "key_major") {
                        all = false
                        minor = false
                    }
                    Chip(phrase(Phrases.autotuneMinor), !all && minor, "key_minor") {
                        all = false
                        minor = true
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (note in 0 until NOTES_IN_AN_OCTAVE) {
                        Chip(tonicName(note), tonic == note, "key_note_$note", enabled = !all) { tonic = note }
                    }
                }
                if (instrument.transposes) {
                    val written = (tonic + instrument.transpositionSemitones).mod(NOTES_IN_AN_OCTAVE)
                    Text(
                        phrase(Phrases.concertHint, keyName(MusicalKey(written, minor))),
                        modifier = Modifier.padding(top = 8.dp)
                            .alpha(if (all) DIMMED_ALPHA else 1f)
                            .testTag("key_written")
                            .semantics {
                                if (all) {
                                    disabled()
                                }
                            },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    phrase(Phrases.a4Value, a4Hz),
                    modifier = Modifier.padding(top = 8.dp).testTag("key_a4"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onOk(if (all) null else MusicalKey(tonic, minor))
                    onDismiss()
                },
                modifier = Modifier.testTag("key_ok"),
            ) {
                Text(phrase(Phrases.noticeOk))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("key_cancel")) {
                Text(phrase(Phrases.dialogCancel))
            }
        },
    )
}

/** One of the choices, as the chips of Settings. */
@Composable
private fun Chip(label: String, chosen: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = chosen,
        onClick = onClick,
        label = { Text(label) },
        enabled = enabled,
        modifier = Modifier.testTag(tag),
    )
}

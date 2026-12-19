package com.muffledduck.app.ui.piano

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.muffledduck.app.Note
import com.muffledduck.app.PianoView
import com.muffledduck.app.R
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext

/** The one-octave piano (C4–B4): plays a reference tone through the output stream. */
val PianoTool = Tool(
    id = "piano",
    title = R.string.tool_piano,
    icon = R.drawable.ic_tool_piano,
    needs = setOf(AudioNeed.ToneOutput),
    hasSettingsSheet = false,
    portrait = { PianoPortrait(it) },
    landscape = { PianoKeyboard(it, Modifier.fillMaxSize().padding(8.dp)) },
)

@Composable
private fun PianoPortrait(context: ToolContext) {
    var playing by remember { mutableStateOf<Note?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.piano_intro), style = MaterialTheme.typography.bodyLarge)
        Text(
            playing?.let { stringResource(R.string.note_label, it.label, it.frequencyHz) } ?: " ",
            style = MaterialTheme.typography.titleLarge,
        )
        PianoKeyboard(context, Modifier.fillMaxWidth().height(220.dp)) { playing = it }
    }
}

@Composable
private fun PianoKeyboard(context: ToolContext, modifier: Modifier, onNote: (Note?) -> Unit = {}) {
    // Silence when the tool leaves the screen with a key still held.
    DisposableEffect(Unit) { onDispose { context.audio.playNote(null) } }
    AndroidView(
        factory = { viewContext ->
            PianoView(viewContext).apply {
                onNoteChanged = { note ->
                    context.audio.playNote(note)
                    onNote(note)
                }
            }
        },
        modifier = modifier.testTag("piano_keyboard"),
    )
}

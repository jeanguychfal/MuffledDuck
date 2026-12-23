package com.muffledduck.app.ui.piano

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.muffledduck.app.Note
import com.muffledduck.app.PianoView

/** The piano keyboard, as a [PianoView]. [onNoteChanged] gets the note that should sound, or null. */
@Composable
internal fun PianoKeyboardView(onNoteChanged: (Note?) -> Unit, modifier: Modifier) {
    AndroidView(
        factory = { viewContext -> PianoView(viewContext).also { it.onNoteChanged = onNoteChanged } },
        modifier = modifier,
    )
}

package com.muffledduck.app.ui.edit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.ToolIcons
import com.muffledduck.app.ui.mix.MixScreen

/**
 * Where sounds are edited: the first screen, to import a sound or choose a recording, the editor while one is open, or
 * the mix while it is shown.
 * It needs no audio input, so the microphone is off here and its banner does not show.
 */
val EditTool = Tool(
    id = "edit",
    title = Phrases.toolEdit,
    icon = ToolIcons.edit,
    needs = emptySet(),
    hasSettingsSheet = false,
    portrait = { EditScreen(it, landscape = false) },
    landscape = { EditScreen(it, landscape = true) },
)

@Composable
private fun EditScreen(context: ToolContext, landscape: Boolean) {
    val open by context.record.editor.recording.collectAsState()
    val mix by context.record.mixer.shown.collectAsState()
    if (open != null) {
        EditorScreen(context.record.editor, landscape)
    } else if (mix) {
        MixScreen(context, landscape)
    } else {
        EditHome(context, landscape)
    }
}

package com.muffledduck.app.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.LocalOpenTool
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.ToolIcons
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.edit.EditTool
import com.muffledduck.app.ui.phrase

/** Records takes and plays them: time, level meter and button above the list, or beside it in landscape. */
val RecordTool = Tool(
    id = "record",
    title = Phrases.toolRecord,
    icon = ToolIcons.record,
    needs = setOf(AudioNeed.InputLevel),
    hasSettingsSheet = false,
    portrait = { RecordPortrait(it) },
    landscape = { RecordLandscape(it) },
)

@Composable
private fun RecordPortrait(context: ToolContext) {
    val openTool = LocalOpenTool.current
    Column(Modifier.fillMaxSize()) {
        TakeControls(context, messageLines = 1, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        HorizontalDivider()
        RecordingList(
            context.controllers,
            context.platform.texts,
            oneLine = false,
            onEdit = { edit(context, openTool, it) },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

@Composable
private fun RecordLandscape(context: ToolContext) {
    val openTool = LocalOpenTool.current
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            // The message needs two lines in this narrow column.
            TakeControls(
                context,
                messageLines = 2,
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        VerticalDivider()
        RecordingList(
            context.controllers,
            context.platform.texts,
            oneLine = true,
            onEdit = { edit(context, openTool, it) },
            modifier = Modifier.weight(1.5f).fillMaxHeight(),
        )
    }
}

/**
 * Goes to the Edit tab and opens the recording there. The tab first: its needs, none, reach the audio before the
 * sound is loaded, so that the microphone does not run meanwhile. Nothing if the recording cannot be opened now.
 */
private fun edit(context: ToolContext, openTool: (String) -> Unit, recording: Recording) {
    if (context.controllers.canEdit()) {
        openTool(EditTool.id)
        context.controllers.edit(recording)
    }
}

/** The part that stays in place: the time of the take, the level and Record or Stop. */
@Composable
private fun TakeControls(context: ToolContext, messageLines: Int, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TakeTime(context)
        LevelMeter(context.record, context.platform.texts.tooLoud, messageLines)
        RecordButton(context)
    }
}

@Composable
private fun TakeTime(context: ToolContext) {
    val state by context.record.state.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.phase == TakePhase.Recording || state.phase == TakePhase.Saving) {
            val recording = phrase(Phrases.recordStateRecording)
            Box(
                Modifier.size(16.dp)
                    .background(TunerColors.Off, CircleShape)
                    .semantics { contentDescription = recording }
                    .testTag("record_dot"),
            )
        }
        Text(takeTime(state.elapsedSeconds), style = MaterialTheme.typography.displayMedium, modifier = Modifier.testTag("record_time"))
    }
}

/**
 * Record when idle, then Starting until the first sound, then Stop. Record needs the microphone; Stop does not,
 * so that a take can always be ended.
 */
@Composable
private fun RecordButton(context: ToolContext) {
    val state by context.record.state.collectAsState()
    val status by context.audio.status.collectAsState()
    val idle = state.phase == TakePhase.Idle
    val stop = state.phase == TakePhase.Recording || state.phase == TakePhase.Saving
    Button(
        onClick = { if (stop) context.record.stop() else context.record.record() },
        enabled = if (idle) !status.needsPermission && status.error.isEmpty() else state.phase == TakePhase.Recording,
        modifier = Modifier.testTag("record_button"),
    ) {
        if (state.phase != TakePhase.Starting) {
            Box(Modifier.padding(end = 8.dp).size(12.dp).background(LocalContentColor.current, if (stop) RectangleShape else CircleShape))
        }
        Text(
            phrase(
                when {
                    stop -> Phrases.recordStop
                    idle -> Phrases.recordStart
                    else -> Phrases.recordStarting
                },
            ),
        )
    }
}

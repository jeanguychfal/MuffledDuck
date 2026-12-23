package com.muffledduck.app.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecordNotice
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase

/**
 * The place above the tool. A notice of the recording shows on any tab, until OK; a take shows as a strip with
 * its time and Stop, where [showStrip] (every tab but Record); otherwise [otherwise] has the place.
 */
@Composable
fun RecordBanner(
    record: RecordController,
    couldNotStart: Phrase,
    showStrip: Boolean,
    otherwise: @Composable () -> Unit,
) {
    val state by record.state.collectAsState()
    val notice = state.notice
    when {
        notice != null -> Notice(notice, couldNotStart, record::dismissNotice)
        showStrip && state.phase != TakePhase.Idle -> Strip(
            time = takeTime(state.elapsedSeconds),
            canStop = state.phase == TakePhase.Recording,
            onStop = record::stop,
        )
        else -> otherwise()
    }
}

/** Minutes and seconds: 0:42. */
internal fun takeTime(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
private fun Strip(time: String, canStop: Boolean, onStop: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().testTag("record_strip")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(TunerColors.Off, CircleShape))
            Text(phrase(Phrases.recordStrip, time), modifier = Modifier.padding(start = 8.dp).weight(1f))
            Button(onClick = onStop, enabled = canStop, modifier = Modifier.testTag("record_strip_stop")) {
                Text(phrase(Phrases.recordStop))
            }
        }
    }
}

@Composable
private fun Notice(notice: RecordNotice, couldNotStart: Phrase, onDismiss: () -> Unit) {
    val text = when (notice) {
        is RecordNotice.StoppedEarly -> phrase(Phrases.recordStoppedEarly, notice.name)
        RecordNotice.CouldNotStart -> phrase(couldNotStart)
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("record_notice")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSecondaryContainer)
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("record_notice_ok")) {
                Text(phrase(Phrases.noticeOk))
            }
        }
    }
}

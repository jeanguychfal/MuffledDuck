package com.muffledduck.app.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase
import kotlin.math.roundToInt

private const val MIN_DB = -60f

/** The colors of the Tuner: green up to -12 dB, amber up to -3 dB, red above. */
internal fun meterColor(levelDb: Float): Color = when {
    levelDb <= -12f -> TunerColors.InTune
    levelDb <= -3f -> TunerColors.Close
    else -> TunerColors.Off
}

/**
 * The peak level from -60 to 0 dB, its number, and the warning that the sound is too loud. Empty while the
 * microphone is off. The level changes 60 times a second: it is read here only, so that nothing else redraws.
 */
@Composable
fun LevelMeter(record: RecordController, tooLoud: Phrase, messageLines: Int) {
    val level by record.level.collectAsState()
    val levelDb = level.levelDb
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f)
                    .height(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .testTag("level_track"),
            ) {
                if (levelDb != null) {
                    Box(
                        Modifier.fillMaxWidth((levelDb - MIN_DB) / -MIN_DB)
                            .fillMaxHeight()
                            .background(meterColor(levelDb))
                            .testTag("level_fill"),
                    )
                }
            }
            Text(
                if (levelDb != null) {
                    phrase(Phrases.recordLevelDb, levelDb.roundToInt())
                } else {
                    phrase(Phrases.recordLevelOff)
                },
                modifier = Modifier.padding(start = 8.dp).widthIn(min = 52.dp).testTag("level_db"),
                textAlign = TextAlign.End,
            )
        }
        // Its lines are kept when it is empty, so that the button below does not move when it appears.
        Text(
            if (level.tooLoud) phrase(tooLoud) else "",
            modifier = Modifier.padding(top = 4.dp).testTag("level_message"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            minLines = messageLines,
        )
    }
}

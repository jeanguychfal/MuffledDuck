package com.muffledduck.app.ui.piano

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.muffledduck.app.HeldNotes
import com.muffledduck.app.Note
import com.muffledduck.app.PianoLayout
import com.muffledduck.app.PianoStyle
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

/**
 * The piano keyboard of the PC: the phone's look, played with the left button of the mouse. Sliding changes the note;
 * releasing the button stops it, also outside the keyboard or the window. [onNoteChanged] gets the note that should
 * sound, or null.
 */
@Composable
internal fun PianoKeyboardView(onNoteChanged: (Note?) -> Unit, modifier: Modifier) {
    val notify by rememberUpdatedState(onNoteChanged)
    var held by remember { mutableStateOf(emptySet<Note>()) }
    val measurer = rememberTextMeasurer()
    val description = phrase(Phrases.pianoDescription)
    Canvas(
        modifier
            .clipToBounds()
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                val notes = HeldNotes()
                // The pointers whose press started on the keyboard.
                val pressed = mutableSetOf<PointerId>()
                var sounding: Note? = null
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val layout = PianoLayout(size.width.toFloat(), size.height.toFloat())
                        for (change in event.changes) {
                            val down = isDown(event, change)
                            if (down && event.type == PointerEventType.Press) {
                                pressed.add(change.id)
                            }
                            val id = change.id.value.toInt()
                            if (!down) {
                                pressed.remove(change.id)
                                notes.release(id)
                            } else if (change.id in pressed) {
                                notes.set(id, layout.keyAt(change.position.x, change.position.y))
                            }
                        }
                        held = notes.held
                        if (notes.sounding != sounding) {
                            sounding = notes.sounding
                            notify(sounding)
                        }
                    }
                }
            },
    ) {
        val layout = PianoLayout(size.width, size.height)
        for (note in Note.whiteKeys) {
            drawWhiteKey(note, layout, note in held, measurer)
        }
        for (note in Note.blackKeys) {
            drawBlackKey(note, layout, note in held, measurer)
        }
    }
}

/** A finger on the screen, or the left button of a mouse: the other buttons do nothing. */
private fun isDown(event: PointerEvent, change: PointerInputChange): Boolean =
    change.pressed && (change.type != PointerType.Mouse || event.buttons.isPrimaryPressed)

private fun DrawScope.drawWhiteKey(note: Note, layout: PianoLayout, pressed: Boolean, measurer: TextMeasurer) {
    val key = layout.bounds(note)
    val topLeft = Offset(key.left, key.top)
    val size = Size(key.right - key.left, key.bottom - key.top)
    drawRect(Color(if (pressed) PianoStyle.WHITE_PRESSED else PianoStyle.WHITE), topLeft, size)
    drawRect(Color(PianoStyle.BORDER), topLeft, size, style = Stroke(PianoStyle.BORDER_WIDTH.dp.toPx()))
    val baseline = key.bottom - PianoStyle.WHITE_TEXT_BOTTOM.dp.toPx()
    val style = TextStyle(color = Color(PianoStyle.WHITE_TEXT), fontSize = PianoStyle.WHITE_TEXT_SIZE.dp.toSp())
    drawName(note.sharpName, (key.left + key.right) / 2, baseline, style, measurer)
}

private fun DrawScope.drawBlackKey(note: Note, layout: PianoLayout, pressed: Boolean, measurer: TextMeasurer) {
    val key = layout.bounds(note)
    drawRect(
        Color(if (pressed) PianoStyle.BLACK_PRESSED else PianoStyle.BLACK),
        Offset(key.left, key.top),
        Size(key.right - key.left, key.bottom - key.top),
    )
    val style = TextStyle(color = Color(PianoStyle.BLACK_TEXT), fontSize = PianoStyle.BLACK_TEXT_SIZE.dp.toSp())
    val centerX = (key.left + key.right) / 2
    drawName(note.sharpName, centerX, key.bottom - PianoStyle.SHARP_BOTTOM.dp.toPx(), style, measurer)
    drawName(note.flatName ?: "", centerX, key.bottom - PianoStyle.FLAT_BOTTOM.dp.toPx(), style, measurer)
}

/** [name] centered on [centerX], standing on [baseline]. */
private fun DrawScope.drawName(name: String, centerX: Float, baseline: Float, style: TextStyle, measurer: TextMeasurer) {
    val text = measurer.measure(name, style)
    drawText(text, topLeft = Offset(centerX - text.size.width / 2f, baseline - text.firstBaseline))
}

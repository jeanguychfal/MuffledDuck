package com.muffledduck.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.Note
import com.muffledduck.app.PianoLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The piano keyboard of the PC, played with the mouse. */
@OptIn(ExperimentalTestApi::class)
class PianoKeyboardTest {
    private val app = TestApp()

    private fun onThePiano(block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1000, 640) {
        setContent { AppShell(app.context, 1000, 640, onRequestMicPermission = {}, initialToolId = "piano") }
        waitForIdle()
        block()
    }

    /** Low on [note]'s key, where no other key is on top. */
    private fun DesktopComposeUiTest.pointOn(note: Note): Offset {
        val size = onNodeWithTag("piano_keyboard").fetchSemanticsNode().size
        val key = PianoLayout(size.width.toFloat(), size.height.toFloat()).bounds(note)
        return Offset((key.left + key.right) / 2, key.bottom * 0.9f)
    }

    private fun DesktopComposeUiTest.press(point: Offset, button: MouseButton = MouseButton.Primary) {
        onNodeWithTag("piano_keyboard").performMouseInput {
            moveTo(point)
            press(button)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.moveTo(point: Offset) {
        onNodeWithTag("piano_keyboard").performMouseInput { moveTo(point) }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.release(button: MouseButton = MouseButton.Primary) {
        onNodeWithTag("piano_keyboard").performMouseInput { release(button) }
        waitForIdle()
    }

    @Test
    fun holdingTheButtonSoundsAKeyAndSlidingChangesIt() = onThePiano {
        assertNull(app.tone.sounding)
        press(pointOn(Note.G))
        assertEquals(Note.G.frequencyHz, app.tone.sounding)
        moveTo(pointOn(Note.C_SHARP))
        assertEquals(Note.C_SHARP.frequencyHz, app.tone.sounding)
        release()
        assertNull(app.tone.sounding)
    }

    @Test
    fun releasingOutsideTheKeyboardStopsTheSound() = onThePiano {
        val outside = Offset(pointOn(Note.E).x, -50f)
        press(pointOn(Note.E))
        moveTo(outside)
        assertNull(app.tone.sounding)
        moveTo(pointOn(Note.F))
        assertEquals("the button is still held", Note.F.frequencyHz, app.tone.sounding)
        moveTo(outside)
        release()
        assertNull(app.tone.sounding)
        moveTo(pointOn(Note.F))
        assertNull("the button is up", app.tone.sounding)
    }

    @Test
    fun theRightButtonDoesNothing() = onThePiano {
        press(pointOn(Note.A), MouseButton.Secondary)
        assertNull(app.tone.sounding)
        moveTo(pointOn(Note.B))
        assertNull(app.tone.sounding)
        release(MouseButton.Secondary)
        assertNull(app.tone.sounding)
    }

    @Test
    fun theKeyboardIsDescribedAsOnThePhone() = onThePiano {
        onNodeWithTag("piano_keyboard").assertContentDescriptionEquals("Piano keyboard, C4 to B4")
    }
}

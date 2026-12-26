package com.muffledduck.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.tracks.Autotune
import com.muffledduck.app.tracks.MAX_EDITS
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.ticks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()
private const val HINT_ONE = "Drag on the waveform to trim, cut or fade."
private const val NO_ROOM = "No room: a track ends at 31 minutes at the latest."
private const val UNREADABLE = "Type a time such as 1:02.35."

/** The window with the Tools menu and the panel of the Repeat tool (design 008, part 1). */
@OptIn(ExperimentalTestApi::class)
class RepeatPanelTest {
    private fun onTheWindow(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        open: List<String> = listOf("guitar_E2"),
        fontScale: Float = 1f,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.fontScale = fontScale
        window.run(windowWidth, windowHeight, open = open) { window.block(this) }
    }

    /** Tools, then Repeat. */
    private fun TracksApp.repeatFromTools(ui: DesktopComposeUiTest) = with(ui) {
        onNodeWithTag("tracks_tools").performScrollTo()
        click("tracks_tools")
        click("tools_repeat")
    }

    private val TracksApp.copies: Int get() = current.edits.singleOrNull { it.kind == EditKind.Repeat }?.copies ?: 0

    private val TracksApp.every: Long get() = checkNotNull(state.repeat).every

    // AC1: where the buttons are

    @Test
    fun withASelectionRepeatIsBesideUnselectAndNothingCoversTheWholeTrack() {
        for ((width, height) in listOf(1000 to 640, 360 to 640, 640 to 360)) {
            onTheWindow(width, height) { ui ->
                with(ui) {
                    tracks.select(FrameRange(RATE, 3 * RATE))
                    waitForIdle()
                    onNodeWithTag("tracks_unselect").performScrollTo().assertIsDisplayed().assertIsEnabled()
                    onNodeWithTag("tracks_repeat").performScrollTo().assertIsDisplayed().assertIsEnabled()
                    gone("tracks_tools", "tracks_autotune", "tracks_volume", "repeat_done")
                }
            }
        }
    }

    @Test
    fun withoutASelectionToolsOpensAMenuOfTheToolsDelivered() = onTheWindow { ui ->
        with(ui) {
            gone("tracks_repeat", "tracks_autotune", "tools_repeat", "tools_autotune")
            onNodeWithTag("tracks_tools").assertContentDescriptionEquals("Tools for guitar_E2")
            click("tracks_tools")
            enabled("tools_repeat", "tools_autotune")
            gone("tools_volume", "tools_tempo")
            assertNull(state.tool)
        }
    }

    @Test
    fun aTakeClosesTheMenuAndDisablesTools() = onTheWindow { ui ->
        with(ui) {
            click("tracks_tools")
            takeStarts()
            gone("tools_repeat", "tools_autotune")
            disabled("tracks_tools")
        }
    }

    // AC2: Tools is filled exactly when the autotune is on

    @Test
    fun toolsSaysWhetherTheAutotuneIsOn() = onTheWindow { ui ->
        with(ui) {
            fun toggled() = onNodeWithTag("tracks_tools").fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            assertEquals(ToggleableState.Off, toggled())
            click("tracks_tools")
            onNodeWithTag("tools_autotune").assertTextContains("Autotune")
            click("tools_autotune")
            assertEquals(Tool.Autotune, state.tool)
            assertEquals(Autotune(), current.autotune)
            click("autotune_done")
            assertEquals(ToggleableState.On, toggled())
            click("tracks_tools")
            onNodeWithTag("tools_autotune").assertTextContains("Autotune \u00b7 on")
        }
    }

    // AC3: one copy at once, then 0 to 99

    @Test
    fun withoutASelectionTheFirstTapRepeatsTheWholeSound() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            assertEquals(Tool.Repeat, state.tool)
            assertEquals(1, copies)
            assertEquals(20 * RATE, current.numFrames)
            text("repeat_copies", "1")
            onNodeWithTag("repeat_copies").assertContentDescriptionEquals("Copies, 1")
            text("repeat_every", "0:10.00")
            onNodeWithTag("repeat_every").assertContentDescriptionEquals("One every 0:10.00, change")
            text("tracks_info", "1 copy, 0:10.00 more")
            enabled("repeat_copies_minus", "repeat_copies_plus", "repeat_done", "tracks_undo")
            gone("tracks_start", "tracks_level", "tracks_tools", "tracks_trim", "tracks_unselect")
        }
    }

    @Test
    fun minusAndPlusSetTheCopiesFromNoneToNinetyNine() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(2 * RATE, 4 * RATE))
            waitForIdle()
            click("tracks_repeat")
            click("repeat_copies_plus")
            click("repeat_copies_plus")
            assertEquals(3, copies)
            text("repeat_copies", "3")
            text("tracks_info", "3 copies, 0:06.00 more")
            repeat(4) { click("repeat_copies_minus") }
            assertEquals(0, copies)
            text("repeat_copies", "0")
            text("tracks_info", "0 copies, 0:00.00 more")
            assertEquals(10 * RATE, current.numFrames)
            tracks.setCopies(98)
            waitForIdle()
            click("repeat_copies_plus")
            click("repeat_copies_plus")
            assertEquals(99, copies)
            text("repeat_copies", "99")
            onNodeWithTag("repeat_copies_minus").assertContentDescriptionEquals("One copy less")
            onNodeWithTag("repeat_copies_plus").assertContentDescriptionEquals("One copy more")
        }
    }

    @Test
    fun aHeldPlusGoesOnAndTheWholeUseIsOneStep() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            mainClock.autoAdvance = false
            onNodeWithTag("repeat_copies_plus").performMouseInput {
                moveTo(center)
                press()
            }
            passes(1400)
            onNodeWithTag("repeat_copies_plus").performMouseInput { release() }
            mainClock.autoAdvance = true
            waitForIdle()
            assertTrue("$copies copies", copies in 8..14)
            click("repeat_done")
            click("tracks_undo")
            assertEquals(emptyList<Any>(), current.edits)
            disabled("tracks_undo")
        }
    }

    @Test
    fun theCopiesAndTheDistanceAreReadAloudWhenTheyChange() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            for (tag in listOf("repeat_copies", "repeat_every")) {
                val config = onNodeWithTag(tag).fetchSemanticsNode().config
                assertEquals(tag, LiveRegionMode.Polite, config[SemanticsProperties.LiveRegion])
            }
        }
    }

    // One every

    @Test
    fun oneEveryIsSteppedByOneHundredthAndNotBelowThePart() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(0, 2 * RATE))
            waitForIdle()
            click("tracks_repeat")
            click("repeat_every_minus")
            assertEquals(2 * RATE, every)
            text("repeat_every", "0:02.00")
            click("repeat_every_plus")
            click("repeat_every_plus")
            assertEquals(2 * RATE + 960, every)
            text("repeat_every", "0:02.02")
            click("repeat_every_minus")
            text("repeat_every", "0:02.01")
            text("tracks_info", "1 copy, 0:02.01 more")
        }
    }

    private fun TracksApp.typeEvery(ui: DesktopComposeUiTest, typed: String) = with(ui) {
        click("repeat_every")
        onNodeWithTag("time_field").performTextReplacement(typed)
        click("time_ok")
    }

    private fun TracksApp.ofTwoSeconds(ui: DesktopComposeUiTest) = with(ui) {
        tracks.select(FrameRange(0, 2 * RATE))
        waitForIdle()
        click("tracks_repeat")
    }

    @Test
    fun oneEveryIsTyped() = onTheWindow { ui ->
        with(ui) {
            ofTwoSeconds(this)
            typeEvery(this, "3,5")
            gone("time_dialog")
            text("repeat_every", "0:03.50")
            assertEquals(168_000L, every)
            // Shorter than the part is not possible.
            typeEvery(this, "1")
            gone("time_dialog")
            text("repeat_every", "0:02.00")
        }
    }

    @Test
    fun anUnreadableOneEverySaysSoAndChangesNothing() = onTheWindow { ui ->
        with(ui) {
            ofTwoSeconds(this)
            val before = current
            // Also a number of more digits than a time can have.
            for (typed in listOf("two", "-3", "", "10000000000")) {
                typeEvery(this, typed)
                text("time_problem", UNREADABLE)
                assertEquals(typed, before, current)
                click("time_cancel")
            }
            gone("time_dialog")
        }
    }

    @Test
    fun aHugeOneEveryStopsAtTheEndOfTheTimeLine() = onTheWindow { ui ->
        with(ui) {
            ofTwoSeconds(this)
            click("repeat_copies_plus")
            typeEvery(this, "999999999:00")
            gone("time_dialog")
            assertEquals(2, copies)
            assertTrue("${current.end} ticks", current.end <= TimeLine.LONGEST)
            assertTrue("${current.end} ticks", current.end > TimeLine.LONGEST - SECOND)
            text("repeat_every", "15:25.00")
        }
    }

    @Test
    fun theTypedOneEveryIsAskedOnlyWhileTheToolIsOpen() = onTheWindow { ui ->
        with(ui) {
            ofTwoSeconds(this)
            click("repeat_every")
            tracks.closeTool()
            waitForIdle()
            gone("time_dialog")
            ofTwoSeconds(this)
            gone("time_dialog")
        }
    }

    @Test
    fun theShownOneEveryConfirmedChangesNothing() = onTheWindow { ui ->
        with(ui) {
            // Neither the part nor, then, the distance is a whole number of hundredths.
            tracks.select(FrameRange(0, 96_123))
            waitForIdle()
            click("tracks_repeat")
            for (frames in listOf(96_123L, 100_123L)) {
                tracks.setEvery(current.ticks(frames))
                waitForIdle()
                assertEquals(frames, every)
                val before = current
                click("repeat_every")
                click("time_ok")
                gone("time_dialog")
                assertEquals(before, current)
                assertEquals(frames, every)
            }
        }
    }

    @Test
    fun theTypedDialogDoesNotComeBackAfterUndoHasClosedTheTool() = onTheWindow { ui ->
        with(ui) {
            ofTwoSeconds(this)
            click("repeat_every")
            tracks.undo()
            waitForIdle()
            assertNull(state.tool)
            gone("time_dialog")
            tracks.openRepeat()
            waitForIdle()
            assertEquals(Tool.Repeat, state.tool)
            gone("time_dialog")
        }
    }

    @Test
    fun repeatIsDisabledWhenNoMoreEditsCanBeMade() = onTheWindow { ui ->
        with(ui) {
            val part = FrameRange(0, RATE)
            repeat(MAX_EDITS) {
                tracks.select(part)
                tracks.apply(EditKind.FadeIn)
            }
            tracks.select(part)
            waitForIdle()
            assertEquals(MAX_EDITS, current.edits.size)
            assertFalse(state.canRepeat)
            onNodeWithTag("tracks_repeat").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            click("tracks_unselect")
            click("tracks_tools")
            onNodeWithTag("tools_repeat").assertIsDisplayed().assertIsNotEnabled()
            enabled("tools_autotune")
        }
    }

    // Leaving

    @Test
    fun doneRemovesTheSelectionAndPutsTheCursorOnThePart() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(2 * RATE, 4 * RATE))
            waitForIdle()
            click("tracks_repeat")
            tracks.tap(5 * SECOND)
            waitForIdle()
            assertEquals("a tap on the copies", Tool.Repeat, state.tool)
            click("repeat_done")
            assertNull(state.tool)
            assertNull(state.selection)
            assertEquals(2 * SECOND, tracks.cursor.value)
            assertEquals(1, copies)
            gone("repeat_done")
            enabled("tracks_tools", "tracks_start")
        }
    }

    @Test
    fun undoWhileItIsOpenGivesTheSelectionBack() = onTheWindow { ui ->
        with(ui) {
            val part = FrameRange(2 * RATE, 4 * RATE)
            tracks.select(part)
            waitForIdle()
            click("tracks_repeat")
            click("tracks_undo")
            assertNull(state.tool)
            assertEquals(part, state.selection)
            assertEquals(emptyList<Any>(), current.edits)
            enabled("tracks_repeat")
        }
    }

    @Test
    fun aTakeKeepsTheToolDisabledAndDoneStillCloses() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            click("repeat_every")
            takeStarts()
            gone("time_dialog")
            disabled("repeat_copies_minus", "repeat_copies_plus", "repeat_every", "repeat_every_minus", "repeat_every_plus")
            enabled("repeat_done")
            click("repeat_done")
            assertNull(state.tool)
        }
    }

    // The second line

    @Test
    fun withoutRoomForACopyItSaysSo() = onTheWindow(open = emptyList()) { ui ->
        with(ui) {
            app.tracking.formats[recording("sax solo").file] = FakeTrackEngine.Format(48_000, 48_000L * 1000)
            tracks.open(recording("sax solo"))
            waitForIdle()
            repeatFromTools(this)
            assertEquals(Tool.Repeat, state.tool)
            assertEquals(0, copies)
            text("repeat_copies", "0")
            text("tracks_info", NO_ROOM)
            click("repeat_done")
            disabled("tracks_undo")
        }
    }

    @Test
    fun whatWasExportedAndAnErrorComeBeforeTheTextOfTheTool() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            click("tracks_export")
            click("export_confirm")
            text("tracks_info", "Exported as guitar_E2 edited. It is in the Record tab.")
            app.player.canOpen = false
            click("play_guitar_E2")
            text("tracks_info", "Cannot be played now.")
            click("repeat_done")
            text("tracks_info", "Cannot be played now.")
        }
    }

    @Test
    fun openingItClearsWhatWasSaid() = onTheWindow { ui ->
        with(ui) {
            click("tracks_export")
            click("export_confirm")
            repeatFromTools(this)
            text("tracks_info", "1 copy, 0:10.00 more")
            click("repeat_done")
            text("tracks_info", HINT_ONE)
        }
    }

    // AC7: the large view

    private fun DesktopComposeUiTest.waveform(): PixelMap = onNodeWithTag("waveform").captureToImage().toPixelMap()

    /** Across the waveform, where [ticks] of a view of [whole] ticks is, with the margins of 24 dp. */
    private fun PixelMap.across(ticks: Long, whole: Long): Int = (24 + ticks.toDouble() / whole * (width - 48)).toInt()

    /** A dotted line: near [x], above the sound, rows of another color than beside it and rows of the same. */
    private fun PixelMap.isDottedAt(x: Int): Boolean = (x - 1..x + 1).any { at ->
        val rows = (0 until 40).map { this[at, it] != this[at + 6, it] }
        rows.count { it } >= 8 && rows.count { !it } >= 8
    }

    @Test
    fun eachJointHasItsDottedLineAndThereAreNoGrips() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(2 * RATE, 4 * RATE))
            waitForIdle()
            click("tracks_repeat")
            click("repeat_copies_plus")
            val whole = state.view.end - state.view.first
            assertEquals("all of the part and its copies are in view", FrameRange(0, state.whole), state.view)
            val drawn = waveform()
            for (seconds in listOf(4L, 6L)) {
                assertTrue("joint at $seconds s", drawn.isDottedAt(drawn.across(seconds * SECOND, whole)))
            }
            for (seconds in listOf(3L, 5L, 7L)) {
                assertTrue("no line at $seconds s", !drawn.isDottedAt(drawn.across(seconds * SECOND, whole)))
            }
            // The half disc of the grip of the start of a selection, at the bottom left of its border.
            val grip = drawn.across(2 * SECOND, whole) - 8 to drawn.height - 16
            val beside = drawn[grip.first - 30, grip.second]
            assertEquals(beside, drawn[grip.first, grip.second])
            click("repeat_done")
            val after = waveform()
            assertTrue(!after.isDottedAt(after.across(4 * SECOND, whole)))
        }
    }

    @Test
    fun aDragFromWhereAGripWouldBeSelectsAnewAndEndsTheTool() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(2 * RATE, 4 * RATE))
            waitForIdle()
            click("tracks_repeat")
            val whole = state.view.end - state.view.first
            onNodeWithTag("waveform").performTouchInput {
                fun x(seconds: Long) = 24f + seconds * SECOND.toFloat() / whole * (width - 48f)
                down(Offset(x(2) - 4f, height - 16f))
                moveTo(Offset(x(8), height - 16f))
                up()
            }
            waitForIdle()
            assertNull(state.tool)
            assertEquals(1, copies)
            val selection = checkNotNull(state.selection)
            assertEquals(2f, selection.first / RATE.toFloat(), 0.3f)
            assertEquals(8f, selection.end / RATE.toFloat(), 0.3f)
        }
    }

    @Test
    fun aDragGivenUpLeavesNoSelectionBehindTheTool() = onTheWindow { ui ->
        with(ui) {
            repeatFromTools(this)
            onNodeWithTag("waveform").performTouchInput {
                down(0, Offset(width * 0.2f, height / 2f))
                moveTo(0, Offset(width * 0.5f, height / 2f))
                down(1, Offset(width * 0.8f, height / 2f))
                up(1)
                up(0)
            }
            waitForIdle()
            assertNull(state.tool)
            assertNull(state.selection)
        }
    }

    @Test
    fun choosingAnotherTrackEndsIt() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            repeatFromTools(this)
            val other = state.tracks.first { it.id != state.currentId }
            click("lane_${other.id}")
            assertNull(state.tool)
            assertNull(state.selection)
            gone("repeat_done")
        }
    }

    // AC12: heights and reach

    @Test
    fun thePanelAndTheWaveformKeepTheirHeights() {
        for ((width, fontScale) in listOf(360 to 1f, 360 to 1.5f, 480 to 1f)) {
            onTheWindow(width, 800, fontScale = fontScale) { ui ->
                with(ui) {
                    fun height(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().size.height
                    val panel = height("tracks_panel")
                    val view = height("waveform")
                    repeatFromTools(this)
                    assertEquals("$width dp, text x$fontScale", panel, height("tracks_panel"))
                    // AC12 is about the normal text size: with large text the second line may take one line more or less.
                    if (fontScale == 1f) {
                        assertEquals("$width dp", view, height("waveform"))
                    }
                }
            }
        }
    }

    private fun allReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums"), fontScale = fontScale) { ui ->
            with(ui) {
                repeatFromTools(this)
                val controls = listOf(
                    "repeat_copies_minus", "repeat_copies", "repeat_copies_plus", "repeat_every_minus", "repeat_every",
                    "repeat_every_plus", "repeat_done",
                )
                for (tag in controls) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                onNodeWithTag("repeat_done").performClick()
                waitForIdle()
                assertNotEquals(Tool.Repeat, state.tool)
                onNodeWithTag("tracks_undo").assertIsEnabled()
                onNodeWithTag("repeat_done").assertDoesNotExist()
                onNodeWithTag("tracks_tools").performScrollTo().assertIsDisplayed()
                tracks.select(FrameRange(RATE, 3 * RATE))
                waitForIdle()
                onNodeWithTag("tracks_repeat").performScrollTo().assertIsDisplayed()
                onNodeWithTag("tracks_trim").performScrollTo().assertIsEnabled()
            }
        }

    @Test
    fun everyControlIsReachedAt360x640() = allReachedAt(360, 640)

    @Test
    fun everyControlIsReachedInLandscape() = allReachedAt(640, 360)

    @Test
    fun everyControlIsReachedWithLargeText() = allReachedAt(360, 640, 1.5f)

    @Test
    fun everyControlIsReachedWithLargeTextInLandscape() = allReachedAt(640, 360, 1.5f)

    @Test
    fun picturesOfTheMenuAndTheTool() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            onTheWindow(width, height, open = listOf("guitar_E2", "sax solo")) { ui ->
                with(ui) {
                    onNodeWithTag("tracks_tools").performScrollTo()
                    click("tracks_tools")
                    picture("tools_menu_${width}x$height")
                    click("tools_repeat")
                    click("repeat_copies_plus")
                    picture("repeat_${width}x$height")
                }
            }
        }
    }
}

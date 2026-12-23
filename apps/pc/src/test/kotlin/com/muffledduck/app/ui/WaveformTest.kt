package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.edit.Overview
import com.muffledduck.app.ui.edit.Waveform
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** 10 s. In a window 1048 wide, the 1000 pixels between the margins are 480 frames each. */
private const val FRAMES = 480_000L
private const val WIDTH = 1048
private const val HEIGHT = 400

/** The two waveforms, with fingers, mouse and screen reader, against the real controller. */
@OptIn(ExperimentalTestApi::class)
class WaveformTest {
    private val app = TestApp()
    private val editor = app.record.editor

    private val state: EditState get() = editor.state.value!!

    private fun x(frame: Long, view: FrameRange = state.view): Float =
        24f + (frame - view.first) * 1000f / (view.end - view.first)

    private fun open(numFrames: Long = FRAMES) {
        app.editing.numFrames = numFrames
        FakeRecorderEngine.writeWav(File(app.folder, "take.wav"), numFrames * 1000 / RATE)
        app.record.start()
        editor.open(app.record.recordings.value!!.first())
    }

    /** Both waveforms on an opened recording, wired to the controller as the screen does. */
    private fun onTheEditor(block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(WIDTH, HEIGHT) {
        open()
        setContent {
            val shown by editor.state.collectAsState()
            MuffledDuckTheme(ThemeMode.Dark) {
                Column(Modifier.fillMaxSize()) {
                    val now = shown ?: return@Column
                    Waveform(
                        now, editor::tap, editor::select, editor::removeSelection, editor::show,
                        Modifier.weight(1f),
                    )
                    Overview(now, editor::show)
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun DesktopComposeUiTest.node(tag: String): SemanticsNode = onNodeWithTag(tag).fetchSemanticsNode()

    private fun DesktopComposeUiTest.waveHeight(): Float = node("waveform").size.height.toFloat()

    private fun DesktopComposeUiTest.low(x: Float) = Offset(x, waveHeight() / 2)

    /** The middle of the grip that hangs at [frame]: left of the start, right of the end. */
    private fun DesktopComposeUiTest.grip(frame: Long, start: Boolean) =
        Offset(x(frame) + if (start) -8f else 8f, waveHeight() - 16f)

    private fun DesktopComposeUiTest.tap(point: Offset, tag: String = "waveform") {
        onNodeWithTag(tag).performTouchInput {
            down(point)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.drag(from: Offset, to: Offset, tag: String = "waveform") {
        onNodeWithTag(tag).performTouchInput {
            down(from)
            moveTo(Offset((from.x + to.x) / 2, (from.y + to.y) / 2))
            moveTo(to)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.mouseDrag(
        from: Offset,
        to: Offset,
        tag: String = "waveform",
        button: MouseButton = MouseButton.Primary,
    ) {
        onNodeWithTag(tag).performMouseInput {
            moveTo(from)
            press(button)
            moveTo(to)
            release(button)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.click(point: Offset, tag: String = "waveform") {
        onNodeWithTag(tag).performMouseInput {
            moveTo(point)
            press()
            release()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.wheel(point: Offset, notches: Float) {
        onNodeWithTag("waveform").performMouseInput {
            moveTo(point)
            scroll(notches)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.select(first: Long, end: Long) {
        editor.select(FrameRange(first, end))
        waitForIdle()
    }

    private fun DesktopComposeUiTest.show(first: Long, end: Long) {
        editor.show(FrameRange(first, end))
        waitForIdle()
    }

    private fun DesktopComposeUiTest.viewTimes(first: String, end: String) {
        onNodeWithTag("view_start").assertTextEquals(first)
        onNodeWithTag("view_end").assertTextEquals(end)
    }

    private fun DesktopComposeUiTest.spokenState(): String =
        node("waveform").config[SemanticsProperties.StateDescription]

    // AC11, fingers

    @Test
    fun aFingerDragSelectsAndTheTextsShowItsTimes() = onTheEditor {
        viewTimes("0:00.00", "0:10.00")
        drag(low(x(96_000)), low(x(240_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(96_000L, state.cursor)
        assertEquals("Position 0:02.00. Selected 0:02.00 to 0:05.00", spokenState())
    }

    @Test
    fun aDragToTheLeftSelectsToo() = onTheEditor {
        drag(low(x(240_000)), low(x(96_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
    }

    @Test
    fun aTapMovesTheCursorAndOutsideTheSelectionRemovesIt() = onTheEditor {
        tap(low(x(48_000)))
        assertEquals(48_000L, state.cursor)
        assertNull(state.selection)
        select(96_000, 240_000)
        tap(low(x(144_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(144_000L, state.cursor)
        tap(low(x(336_000)))
        assertNull(state.selection)
        assertEquals(336_000L, state.cursor)
        assertEquals("Position 0:07.00", spokenState())
    }

    @Test
    fun aTapInAMarginGoesToThatEnd() = onTheEditor {
        tap(low(1040f))
        assertEquals(FRAMES, state.cursor)
        tap(low(4f))
        assertEquals(0L, state.cursor)
    }

    @Test
    fun aGripAdjustsTheSelectionWithoutJumpingToTheFinger() = onTheEditor {
        select(96_000, 240_000)
        val start = grip(96_000, start = true)
        drag(start, start + Offset(100f, 0f))
        assertEquals(FrameRange(144_000, 240_000), state.selection)
        val end = grip(240_000, start = false)
        drag(end, end + Offset(50f, 0f))
        assertEquals(FrameRange(144_000, 264_000), state.selection)
    }

    @Test
    fun aGripStopsAtTheOtherOne() = onTheEditor {
        select(96_000, 240_000)
        val start = grip(96_000, start = true)
        drag(start, start + Offset(600f, 0f))
        assertEquals(FrameRange(237_600, 240_000), state.selection)
        val end = grip(240_000, start = false)
        drag(end, end - Offset(600f, 0f))
        assertEquals(FrameRange(237_600, 240_000), state.selection)
    }

    @Test
    fun betweenTwoGripsTheNearerIsCaught() = onTheEditor {
        select(96_000, 98_400)
        val end = grip(98_400, start = false)
        drag(end, end + Offset(100f, 0f))
        assertEquals(FrameRange(96_000, 146_400), state.selection)
        select(96_000, 98_400)
        val start = grip(96_000, start = true)
        drag(start, start - Offset(100f, 0f))
        assertEquals(FrameRange(48_000, 98_400), state.selection)
    }

    @Test
    fun aDragOnTheWaveformAboveAGripIsNotTheGrip() = onTheEditor {
        select(96_000, 240_000)
        // 40 px above the middle of the grip: a new selection, not a move of the start.
        val above = grip(96_000, start = true) - Offset(0f, 40f)
        drag(above, above - Offset(48f, 0f))
        assertEquals(FrameRange(69_120, 92_160), state.selection)
    }

    @Test
    fun aTapOnAGripDoesNothing() = onTheEditor {
        select(96_000, 240_000)
        tap(low(x(144_000)))
        editor.play()
        waitForIdle()
        assertTrue(state.playing)
        val before = state
        val seeks = app.player.seeks
        for (point in listOf(grip(96_000, start = true), grip(240_000, start = false))) {
            tap(point)
            assertEquals("finger on $point", before, state)
            click(point)
            assertEquals("mouse on $point", before, state)
        }
        assertEquals("the player is left alone", seeks, app.player.seeks)
        assertTrue(app.player.playing)
    }

    // AC12

    @Test
    fun aDragThatEndsNearAnEndOfTheRecordingGoesThere() = onTheEditor {
        // 7 px are within 8 dp, 10 px are not.
        drag(low(x(96_000)), low(31f))
        assertEquals(FrameRange(0, 96_000), state.selection)
        drag(low(x(240_000)), low(1017f))
        assertEquals(FrameRange(240_000, FRAMES), state.selection)
        drag(low(x(96_000)), low(34f))
        assertEquals(FrameRange(4800, 96_000), state.selection)
    }

    @Test
    fun aGripSnapsOnlyTheEdgeItMoves() = onTheEditor {
        select(2400, 240_000)
        val end = grip(240_000, start = false)
        drag(end, end + Offset(495f, 0f))
        assertEquals(FrameRange(2400, FRAMES), state.selection)
    }

    @Test
    fun noSelectionIsShorterThanTwentiethOfASecond() = onTheEditor {
        mouseDrag(low(x(96_000)), low(x(96_000) + 3f))
        assertEquals(FrameRange(96_000, 98_400), state.selection)
    }

    // Mouse

    @Test
    fun theMouseSelectsAdjustsAndClicks() = onTheEditor {
        mouseDrag(low(x(96_000)), low(x(240_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        val start = grip(96_000, start = true)
        mouseDrag(start, start - Offset(100f, 0f))
        assertEquals(FrameRange(48_000, 240_000), state.selection)
        click(low(x(144_000)))
        assertEquals(144_000L, state.cursor)
        click(low(x(336_000)))
        assertNull(state.selection)
    }

    @Test
    fun theOtherButtonsOfTheMouseDoNothing() = onTheEditor {
        mouseDrag(low(x(96_000)), low(x(240_000)), button = MouseButton.Secondary)
        assertNull(state.selection)
        assertEquals(0L, state.cursor)
    }

    // AC14

    @Test
    fun theWheelZoomsAroundThePointer() = onTheEditor {
        wheel(low(x(120_000)), -1f)
        assertEquals(FrameRange(24_000, 408_000), state.view)
        assertEquals("the sound under the pointer stays there", 274f, x(120_000), 1f)
        viewTimes("0:00.50", "0:08.50")
        wheel(low(274f), 1f)
        assertEquals(FrameRange(0, FRAMES), state.view)
    }

    @Test
    fun theWheelStopsAtOneSecond() = onTheEditor {
        wheel(low(x(240_000)), -30f)
        assertEquals(RATE.toLong(), state.view.end - state.view.first)
        assertEquals(524f, x(240_000), 1f)
    }

    @Test
    fun twoNotchesBeforeTheScreenIsRedrawnBothCount() = onTheEditor {
        onNodeWithTag("waveform").performMouseInput {
            moveTo(Offset(24f, 100f))
            scroll(-1f)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(FrameRange(0, 307_200), state.view)
    }

    // AC13, fingers

    @Test
    fun twoFingersZoomAndScrollAndLeaveTheSelectionWhereItIs() = onTheEditor {
        select(96_000, 240_000)
        val y = waveHeight() / 2
        val middle = x(192_000)
        onNodeWithTag("waveform").performTouchInput {
            down(0, Offset(middle - 50f, y))
            down(1, Offset(middle + 50f, y))
            updatePointerTo(0, Offset(middle - 100f, y))
            updatePointerTo(1, Offset(middle + 100f, y))
            move()
        }
        waitForIdle()
        // Twice as close, the same sound between the fingers.
        assertEquals(FrameRange(96_000, 336_000), state.view)
        onNodeWithTag("waveform").performTouchInput {
            updatePointerTo(0, Offset(middle - 200f, y))
            updatePointerTo(1, Offset(middle, y))
            move()
            up(0)
            // The finger that is left does nothing.
            moveTo(1, Offset(middle + 300f, y))
            up(1)
        }
        waitForIdle()
        assertEquals(FrameRange(120_000, 360_000), state.view)
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(96_000L, state.cursor)
    }

    @Test
    fun aSecondFingerPutsBackWhatTheFirstHadSelected() = onTheEditor {
        tap(low(x(48_000)))
        val y = waveHeight() / 2
        onNodeWithTag("waveform").performTouchInput {
            down(0, Offset(x(96_000), y))
            moveTo(0, Offset(x(240_000), y))
        }
        waitForIdle()
        assertEquals("the selection reaches the controller during the drag", FrameRange(96_000, 240_000), state.selection)
        onNodeWithTag("waveform").performTouchInput {
            down(1, Offset(x(336_000), y))
            up(1)
            up(0)
        }
        waitForIdle()
        assertNull(state.selection)
        assertEquals(48_000L, state.cursor)

        select(96_000, 240_000)
        tap(low(x(144_000)))
        onNodeWithTag("waveform").performTouchInput {
            down(0, Offset(x(288_000), y))
            moveTo(0, Offset(x(432_000), y))
            down(1, Offset(x(48_000), y))
            up(1)
            up(0)
        }
        waitForIdle()
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(144_000L, state.cursor)
    }

    // An edit while a finger is down

    @Test
    fun anEditInTheMiddleOfADragEndsWhatTheDragDoes() = onTheEditor {
        val y = waveHeight() / 2
        onNodeWithTag("waveform").performTouchInput {
            down(Offset(x(48_000), y))
            moveTo(Offset(x(432_000), y))
        }
        waitForIdle()
        // As with a second finger on the button.
        editor.apply(EditKind.Trim)
        waitForIdle()
        onNodeWithTag("waveform").performTouchInput {
            moveTo(Offset(600f, y))
            up()
        }
        waitForIdle()
        assertNull(state.selection)
        assertEquals(0L, state.cursor)
    }

    // AC13, the small waveform

    @Test
    fun aTapOnTheSmallWaveformCentersTheViewAndADragMovesIt() = onTheEditor {
        select(96_000, 144_000)
        show(0, 96_000)
        // The small one is 1044 px wide between its insets, for the whole recording.
        fun at(frame: Long) = Offset(2f + frame * 1044f / FRAMES, 24f)
        tap(at(240_000), "overview")
        assertEquals(FrameRange(192_000, 288_000), state.view)
        onNodeWithTag("overview").assertContentDescriptionEquals("Visible part, from 0:04.00 to 0:06.00")
        // Held near its left side, it moves by as much as the finger.
        drag(at(200_000), at(296_000), "overview")
        assertEquals(FrameRange(288_000, 384_000), state.view)
        // A click outside it, then a drag from outside: it first comes under the pointer.
        click(at(96_000), "overview")
        assertEquals(FrameRange(48_000, 144_000), state.view)
        mouseDrag(at(240_000), at(288_000), "overview")
        assertEquals(FrameRange(240_000, 336_000), state.view)
        drag(at(288_000), at(479_000), "overview")
        assertEquals(FrameRange(384_000, FRAMES), state.view)
        assertEquals(FrameRange(96_000, 144_000), state.selection)
    }

    // Nothing to touch

    @Test
    fun whileTheSoundIsChangedTouchesDoNothing() = runDesktopComposeUiTest(WIDTH, HEIGHT) {
        val calls = mutableListOf<String>()
        val busy = picture(peaks(), selection = FrameRange(96_000, 240_000)).copy(busy = true)
        setContent {
            Column(Modifier.fillMaxSize()) {
                Waveform(
                    busy,
                    { calls.add("tap") },
                    { calls.add("select") },
                    { calls.add("remove") },
                    { calls.add("show") },
                    Modifier.weight(1f),
                )
                Overview(busy, { calls.add("show") })
            }
        }
        waitForIdle()
        tap(low(x(48_000, busy.view)))
        drag(low(100f), low(600f))
        wheel(low(500f), -1f)
        tap(Offset(500f, 24f), "overview")
        onNodeWithTag("waveform").performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        for (action in node("waveform").config[SemanticsActions.CustomActions]) {
            assertTrue(!action.action())
        }
        assertEquals(emptyList<String>(), calls)
    }

    // AC36

    @Test
    fun theWaveformsHaveTheirSpokenLabels() = onTheEditor {
        onNodeWithTag("waveform").assertContentDescriptionEquals("Waveform, 0:10.00 long")
        onNodeWithTag("overview").assertContentDescriptionEquals("Visible part, from 0:00.00 to 0:10.00")
        assertEquals(
            listOf("Start the selection here", "End the selection here", "Remove the selection"),
            node("waveform").config[SemanticsActions.CustomActions].map { it.label },
        )
    }

    private fun DesktopComposeUiTest.act(label: String) {
        node("waveform").config[SemanticsActions.CustomActions].first { it.label == label }.action()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.moveCursor(seconds: Float) {
        onNodeWithTag("waveform").performSemanticsAction(SemanticsActions.SetProgress) { it(seconds) }
        waitForIdle()
    }

    @Test
    fun aSelectionIsMadeWithTheScreenReadersActionsOnly() = onTheEditor {
        val slider = node("waveform").config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)!!
        assertEquals(0f..10f, slider.range)
        moveCursor(2f)
        assertEquals(96_000L, state.cursor)
        act("Start the selection here")
        assertEquals(FrameRange(96_000, FRAMES), state.selection)
        moveCursor(5f)
        act("End the selection here")
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(2f, node("waveform").config[SemanticsProperties.ProgressBarRangeInfo].current, 0f)
        act("Remove the selection")
        assertNull(state.selection)
        moveCursor(3f)
        act("End the selection here")
        assertEquals(FrameRange(0, 144_000), state.selection)
    }

    // Drawing

    @Test
    fun theColumnsAreComputedOnlyWhenThePeaksTheViewOrTheSizeChange() = runDesktopComposeUiTest(WIDTH, HEIGHT) {
        var shown by mutableStateOf(picture(peaks()))
        var height by mutableStateOf(300)
        var large = 0
        var small = 0
        setContent {
            Column {
                Waveform(shown, {}, {}, {}, {}, Modifier.height(height.dp), onColumns = { large++ })
                Overview(shown, {}, onColumns = { small++ })
            }
        }
        fun drawnAfter(expectedLarge: Int, expectedSmall: Int, change: () -> Unit) {
            val before = large to small
            change()
            waitForIdle()
            onRoot().captureToImage()
            assertEquals(expectedLarge to expectedSmall, large - before.first to small - before.second)
        }
        onRoot().captureToImage()
        assertEquals(1 to 1, large to small)
        drawnAfter(0, 0) { shown = shown.copy(cursor = 100_000, playing = true) }
        drawnAfter(0, 0) { shown = shown.copy(selection = FrameRange(48_000, 96_000)) }
        drawnAfter(1, 0) { shown = shown.copy(view = FrameRange(0, 96_000)) }
        drawnAfter(1, 1) { shown = shown.copy(peaks = peaks()) }
        drawnAfter(1, 0) { height = 200 }
    }

    /** The rows of the pixels of [x] that hold the shape. */
    private fun DesktopComposeUiTest.shapeAt(x: Int, color: Color): Int {
        val pixels = onNodeWithTag("waveform").captureToImage().toPixelMap()
        return (0 until pixels.height).count { close(pixels[x, it], color) }
    }

    private fun close(a: Color, b: Color): Boolean =
        abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.1f

    private fun drawn(
        state: EditState,
        check: DesktopComposeUiTest.(shape: Color, height: Int) -> Unit,
    ) = runDesktopComposeUiTest(WIDTH, HEIGHT) {
        var shape = Color.Unspecified
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                shape = MaterialTheme.colorScheme.secondary
                Surface(Modifier.fillMaxSize()) {
                    Waveform(state, {}, {}, {}, {})
                }
            }
        }
        waitForIdle()
        check(shape, node("waveform").size.height)
    }

    @Test
    fun aSingleClickInSilenceShowsAtEveryZoom() {
        // One sample, at 2 s: the loudest, so it fills the height.
        val peaks = FloatArray((FRAMES / 64).toInt()).also { it[96_000 / 64] = 0.5f }
        for (view in listOf(FrameRange(0, FRAMES), FrameRange(72_000, 120_000), FrameRange(48_000, 240_000))) {
            drawn(picture(peaks, cursor = 0).copy(view = view, scale = 2f)) { shape, height ->
                val x = x(96_000, view).toInt()
                val tallest = (x - 2..x + 2).maxOf { shapeAt(it, shape) }
                assertTrue("$view: $tallest of $height", tallest >= height - 2)
                assertTrue("silence beside it", shapeAt(x + 40, shape) <= 3)
            }
        }
    }

    @Test
    fun silenceIsAFlatLine() = drawn(picture(FloatArray((FRAMES / 64).toInt()), cursor = 0).copy(scale = 20f)) { shape, _ ->
        for (x in listOf(30, 524, 1018)) {
            assertTrue(shapeAt(x, shape) in 1..3)
        }
        assertEquals("the margins are empty", 0, shapeAt(1036, shape))
    }

    @Test
    fun aQuietSoundIsMagnifiedByTheScale() {
        val peaks = FloatArray((FRAMES / 64).toInt()) { 0.01f }
        drawn(picture(peaks, cursor = 0).copy(scale = 20f)) { shape, height ->
            assertEquals(height * 0.2f, shapeAt(524, shape).toFloat(), 2f)
        }
    }

    // Pictures

    /** A take: noise, then notes that die away, one of them loud. */
    private fun peaks(): FloatArray = FloatArray((FRAMES / 64).toInt()) { i ->
        val t = i * 64f / RATE
        val note = listOf(1.0f to 0.45f, 2.2f to 0.6f, 3.1f to 0.35f, 4.6f to 0.7f, 6.4f to 0.5f)
            .lastOrNull { t >= it.first && t < it.first + 1.5f }
        val wobble = 0.75f + 0.25f * abs(sin(i * 2 * PI.toFloat() / 37f))
        val level = if (note == null) 0f else note.second * kotlin.math.exp(-(t - note.first) * 2.2f)
        maxOf(0.008f, level * wobble)
    }

    private fun picture(
        peaks: FloatArray,
        selection: FrameRange? = null,
        view: FrameRange = FrameRange(0, FRAMES),
        cursor: Long = selection?.first ?: 120_000,
    ) = EditState(
        name = "guitar_E2",
        phase = EditPhase.Ready,
        sampleRate = RATE,
        numFrames = FRAMES,
        minFrames = 2400,
        peaks = peaks,
        scale = minOf(20f, 1f / peaks.maxOf { it }),
        cursor = cursor,
        selection = selection,
        view = view,
        edits = 0,
        busy = false,
        playing = false,
        problem = null,
        askingToDiscard = false,
    )

    /** Printed as in ScreensTest, to be looked at in the log. */
    private fun print(name: String, state: EditState, width: Int, height: Int, theme: ThemeMode) =
        runDesktopComposeUiTest(width, height) {
            setContent {
                MuffledDuckTheme(theme) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Waveform(state, {}, {}, {}, {}, Modifier.weight(1f))
                            Spacer(Modifier.height(8.dp))
                            // Where the screen puts the two zoom buttons beside it.
                            Overview(state, {}, Modifier.padding(horizontal = 56.dp))
                        }
                    }
                }
            }
            waitForIdle()
            val bytes = ByteArrayOutputStream()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
            println("SCREENSHOT waveform_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
        }

    @Test
    fun picturesOfTheWaveforms() {
        val take = peaks()
        val part = FrameRange(105_600, 201_600)
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            val colors = theme.name.lowercase()
            print("portrait_$colors", picture(take), 360, 480, theme)
            print("portrait_selection_$colors", picture(take, part), 360, 480, theme)
            print("landscape_$colors", picture(take), 640, 280, theme)
            print("landscape_selection_$colors", picture(take, part), 640, 280, theme)
            val zoomed = picture(take, part, FrameRange(72_000, 240_000))
            print("zoomed_selection_$colors", zoomed, 360, 480, theme)
        }
        print("zoomed_closest", picture(take, view = FrameRange(96_000, 144_000)), 640, 280, ThemeMode.Dark)
        print("short_selection", picture(take, FrameRange(216_000, 218_400)), 360, 480, ThemeMode.Dark)
        print("everything_selected", picture(take, FrameRange(0, FRAMES)), 360, 480, ThemeMode.Dark)
        print("silent", picture(FloatArray((FRAMES / 64).toInt()), cursor = 0), 360, 480, ThemeMode.Dark)
        val click = FloatArray((FRAMES / 64).toInt()).also { it[2000] = 0.9f }
        print("one_loud_peak", picture(click, cursor = 0), 360, 480, ThemeMode.Dark)
        print("large_window", picture(take, part), 1000, 560, ThemeMode.Dark)
    }
}

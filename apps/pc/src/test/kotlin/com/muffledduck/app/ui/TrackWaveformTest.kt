package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalViewConfiguration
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
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Placing
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.tracks.Navigator
import com.muffledduck.app.ui.tracks.TrackLanes
import com.muffledduck.app.ui.tracks.TrackWaveform
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val TRACK_RATE = 48_000

/** 10 s. In a window 1048 wide, the 1000 pixels between the margins are 480 frames each. */
internal const val TRACK_FRAMES = 480_000L
internal const val TRACK_WIDTH = 1048
private const val HEIGHT = 400

/** Of the 48 kHz frame [frame], on the time line. */
internal fun ticks(frame: Long): Long = TimeLine.ticks(frame, TRACK_RATE)

/** Of a time in hundredths of a second: 1 pixel of a view of 10 s that is 1000 wide. */
internal fun cs(hundredths: Long): Long = hundredths * (TICKS_PER_SECOND / 100)

internal val TEN_SECONDS = FrameRange(0, ticks(TRACK_FRAMES))

/** Loud all over: with a scale of 2 it fills the height of its shape. */
internal fun loud(numFrames: Long = TRACK_FRAMES) = FloatArray(((numFrames + 63) / 64).toInt()) { 0.5f }

internal fun track(
    id: Int,
    name: String = "take $id",
    numFrames: Long = TRACK_FRAMES,
    start: Long = 0,
    muted: Boolean = false,
    scale: Float = 2f,
) = Track(
    id, Recording(name, File("$name.wav"), 1000, numFrames * 1000 / TRACK_RATE), TRACK_RATE, numFrames, 2400, scale,
    start = start, muted = muted,
)

internal fun close(a: Color, b: Color): Boolean =
    abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.1f

/** The pixels of the column [x] that have [color]. */
internal fun PixelMap.count(x: Int, color: Color): Int = (0 until height).count { close(this[x, it], color) }

/**
 * Stands for the controller of the window: holds the state and the cursor, and does with them what ADR 0012 says of the
 * commands the three drawings give.
 */
internal class FakeWindow(
    tracks: List<Track>,
    view: FrameRange = TEN_SECONDS,
    peaks: Map<Int, FloatArray> = tracks.associate { it.id to loud(it.numFrames) },
) {
    var state by mutableStateOf(
        TracksState(tracks, currentId = tracks.firstOrNull()?.id, shapes = peaks, view = view),
    )
    val cursor = MutableStateFlow(0L)

    /** The names of the commands given, in order. */
    val calls = mutableListOf<String>()

    val track: Track get() = state.current!!
    val starts: List<Long> get() = state.tracks.map { it.start / cs(1) }

    fun tap(at: Long) {
        calls.add("tap")
        cursor.value = at
        val selection = state.selection ?: return
        if (at < track.start + ticks(selection.first) || at >= track.start + ticks(selection.end)) {
            state = state.copy(selection = null)
        }
    }

    fun select(range: FrameRange) {
        calls.add("select")
        state = state.copy(selection = range)
        cursor.value = track.start + ticks(range.first)
    }

    fun removeSelection() {
        calls.add("removeSelection")
        state = state.copy(selection = null)
    }

    fun show(view: FrameRange) {
        calls.add("show")
        state = state.copy(view = view)
    }

    fun choose(id: Int) {
        calls.add("choose")
        state = state.copy(currentId = id, selection = null)
    }

    fun moveTo(id: Int, start: Long) {
        calls.add("moveTo")
        change(id) { it.copy(start = Placing.placed(it, start)) }
    }

    fun nudge(id: Int, by: Long) = moveTo(id, state.tracks.first { it.id == id }.start + by)

    fun change(id: Int, change: (Track) -> Track) {
        state = state.copy(tracks = state.tracks.map { if (it.id == id) change(it) else it })
    }
}

/** The large view of the current track, with fingers, mouse and screen reader. */
@OptIn(ExperimentalTestApi::class)
class TrackWaveformTest {
    private val window = FakeWindow(listOf(track(1, "take")))

    /** How far a finger goes before its drag is recognized: a grip counts from there. */
    private var slop = 0f

    private val state: TracksState get() = window.state
    private val cursor: Long get() = window.cursor.value

    private fun x(frame: Long, view: FrameRange = state.view): Float =
        24f + (ticks(frame) - view.first) * 1000f / (view.end - view.first)

    private fun range(first: Long, end: Long) = FrameRange(ticks(first), ticks(end))

    private fun onTheLargeView(block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        setContent {
            slop = LocalViewConfiguration.current.touchSlop
            MuffledDuckTheme(ThemeMode.Dark) {
                Surface(Modifier.fillMaxSize()) {
                    TrackWaveform(
                        window.state, window.cursor, window::tap, window::select, window::removeSelection,
                        window::show,
                    )
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun DesktopComposeUiTest.node(): SemanticsNode = onNodeWithTag("waveform").fetchSemanticsNode()

    private fun DesktopComposeUiTest.waveHeight(): Float = node().size.height.toFloat()

    private fun DesktopComposeUiTest.low(x: Float) = Offset(x, waveHeight() / 2)

    /** The middle of the grip that hangs at [frame]: left of the start, right of the end. */
    private fun DesktopComposeUiTest.grip(frame: Long, start: Boolean) =
        Offset(x(frame) + if (start) -8f else 8f, waveHeight() - 16f)

    private fun DesktopComposeUiTest.tap(point: Offset) {
        onNodeWithTag("waveform").performTouchInput {
            down(point)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.drag(from: Offset, to: Offset) {
        onNodeWithTag("waveform").performTouchInput {
            down(from)
            moveTo(Offset((from.x + to.x) / 2, (from.y + to.y) / 2))
            moveTo(to)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.mouseDrag(from: Offset, to: Offset, button: MouseButton = MouseButton.Primary) {
        onNodeWithTag("waveform").performMouseInput {
            moveTo(from)
            press(button)
            moveTo(to)
            release(button)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.click(point: Offset) {
        onNodeWithTag("waveform").performMouseInput {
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
        window.select(FrameRange(first, end))
        waitForIdle()
    }

    private fun DesktopComposeUiTest.viewTimes(first: String, end: String) {
        onNodeWithTag("view_start").assertTextEquals(first)
        onNodeWithTag("view_end").assertTextEquals(end)
    }

    private fun DesktopComposeUiTest.spokenState(): String = node().config[SemanticsProperties.StateDescription]

    /** A track of 4 s that starts at 2 s. */
    private fun later() {
        window.state = state.copy(tracks = listOf(track(1, "take", 192_000, start = ticks(96_000))))
    }

    // Fingers

    @Test
    fun aFingerDragSelectsAndTheTextsShowItsTimes() = onTheLargeView {
        viewTimes("0:00.00", "0:10.00")
        onNodeWithTag("current_name").assertTextEquals("take")
        drag(low(x(96_000)), low(x(240_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(ticks(96_000), cursor)
        assertEquals("Position 0:02.00. Selected 0:02.00 to 0:05.00", spokenState())
    }

    @Test
    fun aDragToTheLeftSelectsToo() = onTheLargeView {
        drag(low(x(240_000)), low(x(96_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
    }

    @Test
    fun aTapMovesTheCursorAndOutsideTheSelectionRemovesIt() = onTheLargeView {
        tap(low(x(48_000)))
        assertEquals(ticks(48_000), cursor)
        assertNull(state.selection)
        select(96_000, 240_000)
        tap(low(x(144_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(ticks(144_000), cursor)
        tap(low(x(336_000)))
        assertNull(state.selection)
        assertEquals(ticks(336_000), cursor)
        assertEquals("Position 0:07.00", spokenState())
    }

    @Test
    fun aTapInAMarginGoesToThatEndOfTheView() = onTheLargeView {
        tap(low(1040f))
        assertEquals(ticks(TRACK_FRAMES), cursor)
        tap(low(4f))
        assertEquals(0L, cursor)
    }

    @Test
    fun aGripAdjustsTheSelectionWithoutJumpingToTheFinger() = onTheLargeView {
        select(96_000, 240_000)
        val start = grip(96_000, start = true)
        drag(start, start + Offset(100f + slop, 0f))
        assertEquals(FrameRange(144_000, 240_000), state.selection)
        val end = grip(240_000, start = false)
        drag(end, end + Offset(50f + slop, 0f))
        assertEquals(FrameRange(144_000, 264_000), state.selection)
    }

    @Test
    fun aGripDoesNotLeapWhenItsDragStarts() = onTheLargeView {
        select(96_000, 240_000)
        val start = grip(96_000, start = true)
        drag(start, start + Offset(slop + 1, 0f))
        assertEquals(FrameRange(96_480, 240_000), state.selection)
    }

    @Test
    fun aClickOrATapThatSlipsByOnePixelSelectsNothing() = onTheLargeView {
        mouseDrag(low(x(96_000)), low(x(96_000) + 1f))
        drag(low(x(144_000)), low(x(144_000) + 1f))
        assertNull(state.selection)
        assertEquals(listOf("tap", "tap"), window.calls)
        assertEquals(ticks(144_000), cursor)
    }

    @Test
    fun aGripStopsAtTheOtherOne() = onTheLargeView {
        select(96_000, 240_000)
        val start = grip(96_000, start = true)
        drag(start, start + Offset(600f, 0f))
        assertEquals(FrameRange(237_600, 240_000), state.selection)
        val end = grip(240_000, start = false)
        drag(end, end - Offset(600f, 0f))
        assertEquals(FrameRange(237_600, 240_000), state.selection)
    }

    @Test
    fun betweenTwoGripsTheNearerIsCaught() = onTheLargeView {
        select(96_000, 98_400)
        val end = grip(98_400, start = false)
        drag(end, end + Offset(100f + slop, 0f))
        assertEquals(FrameRange(96_000, 146_400), state.selection)
        select(96_000, 98_400)
        val start = grip(96_000, start = true)
        drag(start, start - Offset(100f + slop, 0f))
        assertEquals(FrameRange(48_000, 98_400), state.selection)
    }

    @Test
    fun aDragOnTheWaveformAboveAGripIsNotTheGrip() = onTheLargeView {
        select(96_000, 240_000)
        // 40 px above the middle of the grip: a new selection, not a move of the start.
        val above = grip(96_000, start = true) - Offset(0f, 40f)
        drag(above, above - Offset(48f, 0f))
        assertEquals(FrameRange(69_120, 92_160), state.selection)
    }

    @Test
    fun aTapOnAGripDoesNothing() = onTheLargeView {
        select(96_000, 240_000)
        window.calls.clear()
        for (point in listOf(grip(96_000, start = true), grip(240_000, start = false))) {
            tap(point)
            click(point)
        }
        assertEquals(emptyList<String>(), window.calls)
    }

    @Test
    fun aDragThatEndsNearAnEndOfTheSoundGoesThere() = onTheLargeView {
        // 7 px are within 8 dp, 10 px are not.
        drag(low(x(96_000)), low(31f))
        assertEquals(FrameRange(0, 96_000), state.selection)
        drag(low(x(240_000)), low(1017f))
        assertEquals(FrameRange(240_000, TRACK_FRAMES), state.selection)
        drag(low(x(96_000)), low(34f))
        assertEquals(FrameRange(4800, 96_000), state.selection)
    }

    @Test
    fun aGripSnapsOnlyTheEdgeItMoves() = onTheLargeView {
        select(2400, 240_000)
        val end = grip(240_000, start = false)
        drag(end, end + Offset(495f + slop, 0f))
        assertEquals(FrameRange(2400, TRACK_FRAMES), state.selection)
    }

    @Test
    fun noSelectionIsShorterThanTwentiethOfASecond() = onTheLargeView {
        mouseDrag(low(x(96_000)), low(x(96_000) + 3f))
        assertEquals(FrameRange(96_000, 98_400), state.selection)
    }

    // A track that does not start at 0

    @Test
    fun aDragFromTheSilenceIntoTheSoundSelectsOnlyTheSound() = onTheLargeView {
        later()
        waitForIdle()
        // From 1 s to 3 s: the sound starts at 2 s, so its first second.
        drag(low(x(48_000)), low(x(144_000)))
        assertEquals(FrameRange(0, 48_000), state.selection)
        assertEquals(ticks(96_000), cursor)
        assertEquals("Position 0:02.00. Selected 0:02.00 to 0:03.00", spokenState())
        // From after the sound back into it.
        drag(low(x(384_000)), low(x(240_000)))
        assertEquals(FrameRange(144_000, 192_000), state.selection)
        // From silence to silence, across it: all of it.
        drag(low(x(48_000)), low(x(384_000)))
        assertEquals(FrameRange(0, 192_000), state.selection)
    }

    @Test
    fun aDragEntirelyInTheSilenceSelectsNothingAndATapThereMovesTheCursor() = onTheLargeView {
        later()
        waitForIdle()
        drag(low(x(4800)), low(x(72_000)))
        drag(low(x(336_000)), low(x(432_000)))
        assertNull(state.selection)
        assertEquals(emptyList<String>(), window.calls)
        tap(low(x(384_000)))
        assertEquals(ticks(384_000), cursor)
        // What was selected stays.
        select(0, 48_000)
        window.calls.clear()
        drag(low(x(336_000)), low(x(432_000)))
        assertEquals(FrameRange(0, 48_000), state.selection)
        assertEquals(emptyList<String>(), window.calls)
    }

    @Test
    fun aDragThatGoesBackIntoTheSilenceLeavesWhatWasSelected() = onTheLargeView {
        later()
        waitForIdle()
        val y = waveHeight() / 2
        onNodeWithTag("waveform").performTouchInput {
            down(Offset(x(48_000), y))
            moveTo(Offset(x(192_000), y))
        }
        waitForIdle()
        assertEquals(FrameRange(0, 96_000), state.selection)
        onNodeWithTag("waveform").performTouchInput {
            moveTo(Offset(x(60_000), y))
            up()
        }
        waitForIdle()
        assertNull(state.selection)
        assertEquals(0L, cursor)
    }

    @Test
    fun theGripsOfALaterTrackAreAtItsPlace() = onTheLargeView {
        later()
        select(48_000, 144_000)
        // At 3 s and 5 s of the time line.
        val start = grip(144_000, start = true)
        drag(start, start + Offset(50f + slop, 0f))
        assertEquals(FrameRange(72_000, 144_000), state.selection)
    }

    // Mouse

    @Test
    fun theMouseSelectsAdjustsAndClicks() = onTheLargeView {
        mouseDrag(low(x(96_000)), low(x(240_000)))
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        val start = grip(96_000, start = true)
        mouseDrag(start, start - Offset(102f, 0f))
        assertEquals(FrameRange(48_000, 240_000), state.selection)
        click(low(x(144_000)))
        assertEquals(ticks(144_000), cursor)
        click(low(x(336_000)))
        assertNull(state.selection)
    }

    @Test
    fun theOtherButtonsOfTheMouseDoNothing() = onTheLargeView {
        mouseDrag(low(x(96_000)), low(x(240_000)), MouseButton.Secondary)
        assertEquals(emptyList<String>(), window.calls)
    }

    // Zoom

    @Test
    fun theWheelZoomsAroundThePointer() = onTheLargeView {
        wheel(low(x(120_000)), -1f)
        assertEquals(range(24_000, 408_000), state.view)
        assertEquals("the sound under the pointer stays there", 274f, x(120_000), 1f)
        viewTimes("0:00.50", "0:08.50")
        wheel(low(274f), 1f)
        assertEquals(TEN_SECONDS, state.view)
    }

    @Test
    fun theWheelStopsAtOneSecond() = onTheLargeView {
        wheel(low(x(240_000)), -30f)
        assertEquals(TICKS_PER_SECOND.toLong(), state.view.end - state.view.first)
        assertEquals(524f, x(240_000), 1f)
    }

    @Test
    fun twoNotchesBeforeTheScreenIsRedrawnBothCount() = onTheLargeView {
        onNodeWithTag("waveform").performMouseInput {
            moveTo(Offset(24f, 100f))
            scroll(-1f)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(range(0, 307_200), state.view)
    }

    @Test
    fun theZoomGoesOutToTheWholeTimeLine() = onTheLargeView {
        window.state = state.copy(tracks = listOf(track(1), track(2, start = ticks(TRACK_FRAMES))))
        waitForIdle()
        wheel(low(500f), 30f)
        // 20 s of tracks, and a quarter more.
        assertEquals(range(0, 1_200_000), state.view)
    }

    @Test
    fun twoFingersZoomAndScrollAndLeaveTheSelectionWhereItIs() = onTheLargeView {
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
        assertEquals(range(96_000, 336_000), state.view)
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
        assertEquals(range(120_000, 360_000), state.view)
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(ticks(96_000), cursor)
    }

    @Test
    fun aSecondFingerPutsBackWhatTheFirstHadSelected() = onTheLargeView {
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
        assertEquals(ticks(48_000), cursor)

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
        assertEquals(ticks(144_000), cursor)
    }

    @Test
    fun anEditInTheMiddleOfADragEndsWhatTheDragDoes() = onTheLargeView {
        val y = waveHeight() / 2
        onNodeWithTag("waveform").performTouchInput {
            down(Offset(x(48_000), y))
            moveTo(Offset(x(432_000), y))
        }
        waitForIdle()
        // As with a second finger on the button.
        window.change(1) { it.copy(numFrames = 384_000) }
        window.removeSelection()
        window.calls.clear()
        waitForIdle()
        onNodeWithTag("waveform").performTouchInput {
            moveTo(Offset(600f, y))
            up()
        }
        waitForIdle()
        assertEquals(emptyList<String>(), window.calls)
    }

    // Nothing to touch

    @Test
    fun whileTheWindowIsBusyTouchesDoNothing() = onTheLargeView {
        select(96_000, 240_000)
        window.state = state.copy(busy = true)
        window.calls.clear()
        waitForIdle()
        tap(low(x(48_000)))
        drag(low(100f), low(600f))
        wheel(low(500f), -1f)
        onNodeWithTag("waveform").performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        for (action in node().config[SemanticsActions.CustomActions]) {
            assertTrue(!action.action())
        }
        assertEquals(emptyList<String>(), window.calls)
    }

    // Spoken

    @Test
    fun theWaveformHasItsSpokenLabels() = onTheLargeView {
        onNodeWithTag("waveform").assertContentDescriptionEquals("Waveform, 0:10.00 long")
        assertEquals(
            listOf("Start the selection here", "End the selection here", "Remove the selection"),
            node().config[SemanticsActions.CustomActions].map { it.label },
        )
    }

    private fun DesktopComposeUiTest.act(label: String) {
        node().config[SemanticsActions.CustomActions].first { it.label == label }.action()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.moveCursor(seconds: Float) {
        onNodeWithTag("waveform").performSemanticsAction(SemanticsActions.SetProgress) { it(seconds) }
        waitForIdle()
    }

    @Test
    fun aSelectionIsMadeWithTheScreenReadersActionsOnly() = onTheLargeView {
        val slider = node().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)!!
        assertEquals(0f..10f, slider.range)
        moveCursor(2f)
        assertEquals(ticks(96_000), cursor)
        act("Start the selection here")
        assertEquals(FrameRange(96_000, TRACK_FRAMES), state.selection)
        moveCursor(5f)
        act("End the selection here")
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(2f, node().config[SemanticsProperties.ProgressBarRangeInfo].current, 0f)
        act("Remove the selection")
        assertNull(state.selection)
        moveCursor(3f)
        act("End the selection here")
        assertEquals(FrameRange(0, 144_000), state.selection)
    }

    // Drawing

    @Test
    fun theColumnsAreComputedOnlyWhenTheSoundThePlaceTheViewOrTheSizeChange() =
        runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
            var height by mutableStateOf(300)
            var computed = 0
            setContent {
                Column {
                    TrackWaveform(
                        window.state, window.cursor, {}, {}, {}, {}, Modifier.height(height.dp),
                        onColumns = { computed++ },
                    )
                }
            }
            fun drawnAfter(expected: Int, change: () -> Unit) {
                val before = computed
                change()
                waitForIdle()
                onRoot().captureToImage()
                assertEquals(expected, computed - before)
            }
            onRoot().captureToImage()
            assertEquals(1, computed)
            drawnAfter(0) { window.cursor.value = ticks(100_000) }
            drawnAfter(0) { window.state = state.copy(selection = FrameRange(48_000, 96_000), playing = true) }
            drawnAfter(1) { window.state = state.copy(view = range(0, 96_000)) }
            drawnAfter(1) { window.state = state.copy(shapes = mapOf(1 to loud())) }
            drawnAfter(1) { window.change(1) { it.copy(start = ticks(4800)) } }
            drawnAfter(1) { height = 200 }
        }

    /** What is drawn, with the shape's color and the height of the large view. */
    private fun drawn(
        tracks: List<Track>,
        peaks: FloatArray,
        view: FrameRange = TEN_SECONDS,
        check: DesktopComposeUiTest.(pixels: PixelMap, shape: Color) -> Unit,
    ) = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        val shown = FakeWindow(tracks, view, tracks.associate { it.id to peaks })
        // Out of the view: its line is not in the way.
        shown.cursor.value = view.end + 1
        var shape = Color.Unspecified
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                shape = MaterialTheme.colorScheme.secondary
                Surface(Modifier.fillMaxSize()) {
                    TrackWaveform(shown.state, shown.cursor, {}, {}, {}, {})
                }
            }
        }
        waitForIdle()
        check(onNodeWithTag("waveform").captureToImage().toPixelMap(), shape)
    }

    @Test
    fun aSingleClickInSilenceShowsAtEveryZoom() {
        // One sample, at 2 s: the loudest, so it fills the height.
        val peaks = FloatArray((TRACK_FRAMES / 64).toInt()).also { it[96_000 / 64] = 0.5f }
        for (view in listOf(TEN_SECONDS, range(72_000, 120_000), range(48_000, 240_000))) {
            drawn(listOf(track(1)), peaks, view) { pixels, shape ->
                val x = x(96_000, view).toInt()
                val tallest = (x - 2..x + 2).maxOf { pixels.count(it, shape) }
                assertTrue("$view: $tallest of ${pixels.height}", tallest >= pixels.height - 2)
                assertTrue("silence beside it", pixels.count(x + 40, shape) <= 3)
            }
        }
    }

    @Test
    fun silenceIsAFlatLine() {
        drawn(listOf(track(1, scale = 20f)), FloatArray((TRACK_FRAMES / 64).toInt())) { pixels, shape ->
            for (x in listOf(30, 524, 1018)) {
                assertTrue(pixels.count(x, shape) in 1..3)
            }
            assertEquals("the margins are empty", 0, pixels.count(1036, shape))
        }
    }

    @Test
    fun aQuietSoundIsMagnifiedByTheScale() {
        drawn(listOf(track(1, scale = 20f)), FloatArray((TRACK_FRAMES / 64).toInt()) { 0.01f }) { pixels, shape ->
            assertEquals(pixels.height * 0.2f, pixels.count(524, shape).toFloat(), 2f)
        }
    }

    @Test
    fun thereIsNothingWhereTheTrackHasNoSound() {
        // From 2 s to 6 s, silent: its flat line says where it is.
        val silent = FloatArray(3000)
        drawn(listOf(track(1, numFrames = 192_000, start = ticks(96_000))), silent) { pixels, shape ->
            for (x in listOf(30, 222, 626, 1018)) {
                assertEquals("at $x", 0, pixels.count(x, shape))
            }
            for (x in listOf(225, 400, 622)) {
                assertTrue("at $x", pixels.count(x, shape) in 1..3)
            }
        }
    }

    @Test
    fun theSelectionAndItsGripsAreDrawn() = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        val shown = FakeWindow(listOf(track(1)), peaks = mapOf(1 to FloatArray((TRACK_FRAMES / 64).toInt())))
        shown.select(FrameRange(96_000, 240_000))
        shown.cursor.value = ticks(TRACK_FRAMES) + 1
        var primary = Color.Unspecified
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                primary = MaterialTheme.colorScheme.primary
                Surface(Modifier.fillMaxSize()) {
                    TrackWaveform(shown.state, shown.cursor, {}, {}, {}, {})
                }
            }
        }
        waitForIdle()
        val pixels = onNodeWithTag("waveform").captureToImage().toPixelMap()
        // From x = 224 to x = 524, above the flat line of the silence.
        assertTrue("the part is shaded", !close(pixels[374, 20], pixels[100, 20]))
        assertTrue(close(pixels[100, 20], pixels[700, 20]))
        for (x in listOf(223, 524)) {
            assertTrue("a border at $x", close(pixels[x, 20], primary))
        }
        val grips = pixels.height - 16
        assertTrue("the start's grip", close(pixels[216, grips], primary))
        assertTrue("the end's grip", close(pixels[532, grips], primary))
    }

    // Pictures

    /** A take: noise, then notes that die away, one of them loud. */
    private fun take(numFrames: Long, shift: Float = 0f): FloatArray = FloatArray((numFrames / 64).toInt()) { i ->
        val t = i * 64f / TRACK_RATE + shift
        val note = listOf(1.0f to 0.45f, 2.2f to 0.6f, 3.1f to 0.35f, 4.6f to 0.7f, 6.4f to 0.5f)
            .lastOrNull { t >= it.first && t < it.first + 1.5f }
        val wobble = 0.75f + 0.25f * abs(sin(i * 2 * PI.toFloat() / 37f))
        val level = if (note == null) 0f else note.second * exp(-(t - note.first) * 2.2f)
        maxOf(0.008f, level * wobble)
    }

    /** The three drawings as the window will stack them, printed as in ScreensTest, to be looked at in the log. */
    private fun picture(
        name: String,
        width: Int,
        height: Int,
        theme: ThemeMode,
        lanes: Int = 100,
        change: (TracksState) -> TracksState = { it },
    ) = runDesktopComposeUiTest(width, height) {
        val tracks = listOf(
            track(1, "guitar_E2", scale = 1.4f),
            track(2, "sax solo", 288_000, start = ticks(168_000), scale = 1.4f),
            track(3, "drums", 192_000, start = ticks(48_000), muted = true, scale = 1.4f),
        )
        val shown = FakeWindow(
            tracks,
            FrameRange(0, Placing.whole(tracks)),
            tracks.associate { it.id to take(it.numFrames, it.id * 0.7f) },
        )
        shown.state = change(shown.state.copy(currentId = 2))
        shown.cursor.value = ticks(216_000)
        setContent {
            MuffledDuckTheme(theme) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        TrackLanes(shown.state, shown.cursor, {}, { _, _ -> }, { _, _ -> }, {}, Modifier.height(lanes.dp))
                        Spacer(Modifier.height(4.dp))
                        // Where the screen puts the two zoom buttons beside it.
                        Navigator(shown.state, shown.cursor, {}, Modifier.padding(horizontal = 56.dp))
                        TrackWaveform(shown.state, shown.cursor, {}, {}, {}, {}, Modifier.weight(1f))
                    }
                }
            }
        }
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT timeline_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    @Test
    fun picturesOfTheTimeLine() {
        val part = FrameRange(48_000, 144_000)
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            val colors = theme.name.lowercase()
            picture("portrait_$colors", 360, 440, theme)
            picture("selection_$colors", 360, 440, theme) { it.copy(selection = part) }
        }
        picture("landscape", 640, 320, ThemeMode.Dark, lanes = 80)
        picture("zoomed", 360, 440, ThemeMode.Dark) { it.copy(selection = part, view = range(144_000, 336_000)) }
        picture("large_window", 1000, 560, ThemeMode.Dark, lanes = 160) { it.copy(selection = part) }
    }
}

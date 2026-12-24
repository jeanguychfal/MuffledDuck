package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.ui.tracks.TrackLanes
import com.muffledduck.app.ui.tracks.TrackWaveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val EIGHT_SECONDS = 8L * TRACK_RATE
private const val FOUR_SECONDS = 4L * TRACK_RATE
private const val HEIGHT = 400
private const val MARGIN = 24

/**
 * The lanes of the tracks, with fingers, mouse and screen reader. With the view of 10 s, a pixel between the margins is
 * a hundredth of a second.
 */
@OptIn(ExperimentalTestApi::class)
class TrackLanesTest {
    private lateinit var window: FakeWindow

    private val starts: List<Long> get() = window.starts

    /** What the lanes asked to show while dragging, in hundredths. */
    private val dragged = mutableListOf<Long?>()

    private var secondary = Color.Unspecified
    private var onSurface = Color.Unspecified

    /** How often the columns of a shape were computed. */
    private var computed = 0

    /** How far a finger goes before its drag is recognized: the drag counts from there. */
    private var slop = 0f

    private fun tracksOf(vararg lengths: Long): List<Track> {
        val names = listOf("guitar_E2", "sax solo", "drums", "voice")
        return lengths.indices.map { track(it + 1, names[it], lengths[it]) }
    }

    private fun onTheLanes(
        vararg lengths: Long,
        view: FrameRange = TEN_SECONDS,
        height: Int = HEIGHT,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        window = FakeWindow(tracksOf(*lengths), view)
        setContent {
            slop = LocalViewConfiguration.current.touchSlop
            MuffledDuckTheme(ThemeMode.Dark) {
                secondary = MaterialTheme.colorScheme.secondary
                onSurface = MaterialTheme.colorScheme.onSurface
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        TrackLanes(
                            window.state, window.cursor, window::choose, window::moveTo, window::nudge,
                            { start -> dragged.add(start?.let { it / cs(1) }) }, Modifier.height(height.dp),
                            onColumns = { computed++ },
                        )
                    }
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun lane(index: Int): String = "lane_${index + 1}"

    private fun DesktopComposeUiTest.drag(index: Int, from: Float, to: Float) {
        onNodeWithTag(lane(index)).performTouchInput {
            down(Offset(from, 30f))
            moveTo(Offset((from + to) / 2, 30f))
            moveTo(Offset(to, 30f))
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.drag(index: Int, by: Int) {
        val from = if (by < 0) 1000f else 30f
        drag(index, from, from + by + if (by < 0) -slop else slop)
    }

    private fun DesktopComposeUiTest.tap(index: Int) {
        onNodeWithTag(lane(index)).performTouchInput {
            down(Offset(500f, 30f))
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.move(index: Int, hundredths: Long) {
        window.moveTo(index + 1, cs(hundredths))
        waitForIdle()
    }

    // Moving

    @Test
    fun aDragMovesOnlyTheTrackOfItsLaneByTheDistanceOfTheDrag() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        drag(1, 123)
        assertEquals(listOf(0L, 123L), starts)
        assertEquals(2, window.state.currentId)
        assertEquals(null, dragged.last())
        assertEquals(123L, dragged[dragged.size - 2])
        drag(0, 40)
        assertEquals(listOf(40L, 123L), starts)
        assertEquals(1, window.state.currentId)
    }

    @Test
    fun theTrackDoesNotLeapWhenItsDragStarts() = onTheLanes(EIGHT_SECONDS) {
        move(0, 100)
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(500f, 30f))
            moveTo(Offset(500f + slop + 1, 30f))
        }
        waitForIdle()
        assertEquals(101L, dragged.last())
        // Back to where the finger went down: as far the other way.
        onNodeWithTag(lane(0)).performTouchInput {
            moveTo(Offset(500f, 30f))
            up()
        }
        waitForIdle()
        assertEquals(listOf(100 - slop.toLong()), starts)
    }

    @Test
    fun theSameRecordingTwiceSticksToItsTwin() = onTheLanes(EIGHT_SECONDS) {
        val first = window.state.tracks.first()
        window.state = window.state.copy(
            tracks = listOf(first, first.copy(id = 2)),
            shapes = window.state.shapes + (2 to window.state.shapes.getValue(1)),
        )
        waitForIdle()
        drag(1, 795)
        assertEquals(listOf(0L, 800L), starts)
    }

    @Test
    fun aDragInALaneSelectsNothing() = onTheLanes(EIGHT_SECONDS) {
        drag(0, 200)
        assertEquals(listOf("choose", "moveTo"), window.calls)
    }

    @Test
    fun theMouseDragsWithItsLeftButtonOnly() = onTheLanes(EIGHT_SECONDS) {
        fun mouseDrag(button: MouseButton) {
            onNodeWithTag(lane(0)).performMouseInput {
                moveTo(Offset(100f, 30f))
                press(button)
                moveTo(Offset(175f, 30f))
                moveTo(Offset(250f, 30f))
                release(button)
            }
            waitForIdle()
        }
        mouseDrag(MouseButton.Secondary)
        assertEquals(listOf(0L), starts)
        mouseDrag(MouseButton.Primary)
        assertEquals(listOf(148L), starts)
    }

    @Test
    fun aClickThatMovesByOnePixelOnlyChoosesTheLane() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        fun click() {
            onNodeWithTag(lane(1)).performMouseInput {
                moveTo(Offset(500f, 30f))
                press()
                moveTo(Offset(501f, 30f))
                release()
            }
            waitForIdle()
        }
        // A place of its own, and one near enough to 0:00 to stick to it.
        for (hundredths in listOf(300L, 5L)) {
            move(1, hundredths)
            window.choose(1)
            waitForIdle()
            click()
            assertEquals(listOf(0L, hundredths), starts)
            assertEquals(2, window.state.currentId)
            assertEquals(emptyList<Long?>(), dragged)
        }
    }

    @Test
    fun aDragReleasedOutsideItsLaneMovesTheTrack() = onTheLanes(EIGHT_SECONDS) {
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(200f, 30f))
            moveTo(Offset(300f + slop, 200f))
            up()
        }
        waitForIdle()
        assertEquals(listOf(200L), starts)
        assertEquals(null, dragged.last())
    }

    @Test
    fun theSecondFingerGoesOnWithTheDragOfTheFirst() = onTheLanes(EIGHT_SECONDS) {
        onNodeWithTag(lane(0)).performTouchInput {
            down(0, Offset(100f, 30f))
            moveTo(0, Offset(200f + slop, 30f))
            down(1, Offset(600f, 30f))
            up(0)
            moveTo(1, Offset(650f, 30f))
        }
        waitForIdle()
        assertEquals(150L, dragged.last())
        onNodeWithTag(lane(0)).performTouchInput { up(1) }
        waitForIdle()
        assertEquals(listOf(150L), starts)
        assertEquals(null, dragged.last())
    }

    @Test
    fun duringADragATapOnAnotherLaneDoesNothing() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        // The root: the two lanes are 48 dp high, one below the other.
        onRoot().performTouchInput {
            down(0, Offset(100f, 30f))
            moveTo(0, Offset(200f + slop, 30f))
            down(1, Offset(500f, 78f))
            up(1)
        }
        waitForIdle()
        assertEquals(1, window.state.currentId)
        onRoot().performTouchInput { up(0) }
        waitForIdle()
        assertEquals(listOf(100L, 0L), starts)
    }

    @Test
    fun aDragSticksWithin8DpToZeroAndToTheEndsAndStartsOfTheOthers() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        // The end of the first one.
        drag(1, 792)
        assertEquals(800L, starts[1])
        move(1, 0)
        drag(1, 791)
        assertEquals("9 dp are too far", 791L, starts[1])
        move(1, 300)
        drag(1, -292)
        assertEquals(0L, starts[1])
        move(1, 300)
        drag(1, -291)
        assertEquals(9L, starts[1])
        // The start of another.
        move(0, 100)
        move(1, 400)
        drag(1, -295)
        assertEquals(100L, starts[1])
    }

    @Test
    fun aDragSticksToTheCursor() = onTheLanes(EIGHT_SECONDS) {
        window.cursor.value = cs(555)
        drag(0, 548)
        assertEquals(listOf(555L), starts)
        move(0, 0)
        drag(0, 546)
        assertEquals("9 dp are too far", listOf(546L), starts)
    }

    @Test
    fun whatIsShownDuringADragSticksToo() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(895f + slop, 30f))
        }
        waitForIdle()
        assertEquals(800L, dragged.last())
        assertEquals("not moved before the release", 0L, starts[1])
        onNodeWithTag(lane(1)).performTouchInput { up() }
        waitForIdle()
        assertEquals(800L, starts[1])
        assertEquals(null, dragged.last())
    }

    @Test
    fun aTapOnlyChoosesTheLane() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        move(1, 200)
        window.choose(2)
        waitForIdle()
        window.calls.clear()
        tap(0)
        assertEquals(1, window.state.currentId)
        assertEquals(listOf("choose"), window.calls)
        assertEquals(emptyList<Long?>(), dragged)
    }

    @Test
    fun aDragUpOrDownScrollsAndMovesNothing() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, height = 80) {
        fun top(): Float = onNodeWithTag(lane(1)).fetchSemanticsNode().positionInRoot.y
        val before = top()
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 40f))
            moveTo(Offset(104f, 10f))
            moveTo(Offset(108f, -20f))
            up()
        }
        waitForIdle()
        assertTrue(top() < before)
        assertEquals(listOf(0L, 0L, 0L), starts)
        assertEquals(emptyList<Long?>(), dragged)
    }

    @Test
    fun theListScrollsToTheCurrentTrack() =
        onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, FOUR_SECONDS, height = 96) {
            window.choose(4)
            waitForIdle()
            onNodeWithTag(lane(3)).assertIsDisplayed()
            window.choose(1)
            waitForIdle()
            onNodeWithTag(lane(0)).assertIsDisplayed()
        }

    private fun DesktopComposeUiTest.top(index: Int): Float =
        onNodeWithTag(lane(index)).fetchSemanticsNode().positionInRoot.y

    @Test
    fun theListDoesNotScrollUnderAFingerThatDrags() =
        onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, height = 72) {
            // Half of the second lane is seen.
            val before = top(1)
            println("DEBUG before $before ${top(0)} ${onNodeWithTag(lane(1)).fetchSemanticsNode().boundsInRoot}")
            onNodeWithTag(lane(1)).performTouchInput {
                down(Offset(100f, 10f))
                moveTo(Offset(300f, 10f))
            }
            waitForIdle()
            println("DEBUG during ${top(1)} ${top(0)} ${window.state.currentId} ${window.calls} $dragged")
            assertEquals(2, window.state.currentId)
            assertEquals(before, top(1), 0f)
            onNodeWithTag(lane(1)).performTouchInput { up() }
            waitForIdle()
            assertTrue("then it is brought into view", top(1) < before)
        }

    private fun DesktopComposeUiTest.say(what: String) {
        waitForIdle()
        val focused = (0..2).filter {
            onNodeWithTag(lane(it)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true
        }
        println("DEBUG $what top1=${top(1)} focused=$focused current=${window.state.currentId}")
    }

    @Test
    fun debugDownOnly() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, height = 72) {
        say("start")
        onNodeWithTag(lane(1)).performTouchInput { down(Offset(100f, 10f)) }
        say("down")
        onNodeWithTag(lane(1)).performTouchInput { up() }
        say("up")
    }

    @Test
    fun debugChooseOnly() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, height = 72) {
        window.choose(2)
        say("chosen")
    }

    @Test
    fun debugSmallMove() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, height = 72) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 10f))
            moveTo(Offset(130f, 10f))
        }
        say("moved 30")
        onNodeWithTag(lane(1)).performTouchInput { moveTo(Offset(300f, 10f)) }
        say("moved 200")
        onNodeWithTag(lane(1)).performTouchInput { up() }
        say("up")
    }

    /** A finger that goes down the list, away from the lanes' times. */
    private fun DesktopComposeUiTest.scrollBy(index: Int, y: Float) {
        onNodeWithTag(lane(index)).performTouchInput {
            down(Offset(100f, 20f))
            moveTo(Offset(100f, 20f + y / 2))
            moveTo(Offset(100f, 20f + y))
            up()
        }
        waitForIdle()
    }

    @Test
    fun aChangeOfTheCurrentTrackBringsItsLaneBack() =
        onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, FOUR_SECONDS, height = 96) {
            window.choose(4)
            waitForIdle()
            scrollBy(2, 300f)
            onNodeWithTag(lane(3)).assertIsNotDisplayed()
            // As Undo of a move, a level or an edit does.
            window.change(4) { it.copy(levelDb = -3) }
            waitForIdle()
            onNodeWithTag(lane(3)).assertIsDisplayed()
        }

    @Test
    fun scrollingAwayFromTheCurrentTrackStays() =
        onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS, FOUR_SECONDS, height = 96) {
            scrollBy(0, -300f)
            onNodeWithTag(lane(0)).assertIsNotDisplayed()
        }

    @Test
    fun noDragStartsATrackBeforeZero() = onTheLanes(EIGHT_SECONDS) {
        move(0, 100)
        drag(0, -600)
        assertEquals(listOf(0L), starts)
    }

    @Test
    fun noDragEndsATrackAfter31Minutes() =
        onTheLanes(1800L * TRACK_RATE, view = FrameRange(0, cs(225_000))) {
            // A lane holds 2250 s: 800 px are far past the end of the time line.
            drag(0, 800)
            assertEquals(listOf(6000L), starts)
        }

    // Not ready

    @Test
    fun duringATakeNothingMoves() = onTheLanes(EIGHT_SECONDS) {
        window.state = window.state.copy(blocked = true)
        waitForIdle()
        onNodeWithTag(lane(0)).assertIsNotEnabled()
        drag(0, 100)
        tap(0)
        onNodeWithTag(lane(0)).performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        assertEquals(emptyList<String>(), window.calls)
        assertEquals(emptyList<Long?>(), dragged)
    }

    @Test
    fun aTakeInTheMiddleOfADragLeavesTheTrackWhereItWas() = onTheLanes(EIGHT_SECONDS) {
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(300f, 30f))
        }
        waitForIdle()
        window.state = window.state.copy(blocked = true)
        waitForIdle()
        assertEquals(null, dragged.last())
        window.state = window.state.copy(blocked = false)
        onNodeWithTag(lane(0)).performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf(0L), starts)
        onNodeWithTag(lane(0)).assertIsEnabled()
    }

    @Test
    fun aTrackRemovedInTheMiddleOfItsDragEndsIt() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(300f, 30f))
        }
        waitForIdle()
        window.state = window.state.copy(tracks = window.state.tracks.take(1), currentId = 1)
        waitForIdle()
        assertEquals(null, dragged.last())
        onRoot().performTouchInput { up() }
        drag(0, 100)
        assertEquals(listOf(100L), starts)
    }

    // Spoken

    @Test
    fun aLaneSaysItsTrackItsPlaceAndWhetherItIsCurrent() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        move(1, 1235)
        window.choose(2)
        waitForIdle()
        onNodeWithTag(lane(0)).assertContentDescriptionEquals("guitar_E2, starts at 0:00.00, 0:08.00 long")
        onNodeWithTag(lane(1)).assertContentDescriptionEquals("sax solo, starts at 0:12.35, 0:04.00 long")
        onNodeWithTag(lane(1)).assertIsSelected()
        onNodeWithTag(lane(0)).assertIsNotSelected()
        window.change(2) { it.copy(muted = true) }
        waitForIdle()
        onNodeWithTag(lane(1)).assertContentDescriptionEquals("sax solo, starts at 0:12.35, 0:04.00 long, muted")
    }

    @Test
    fun aScreenReaderMovesATrackByOneSecond() = onTheLanes(EIGHT_SECONDS) {
        fun setProgress(seconds: Float) {
            onNodeWithTag(lane(0)).performSemanticsAction(SemanticsActions.SetProgress) { it(seconds) }
            waitForIdle()
        }
        // Whatever step it asks for, the direction counts.
        setProgress(93f)
        assertEquals(listOf(100L), starts)
        setProgress(93f)
        assertEquals(listOf(200L), starts)
        setProgress(0f)
        assertEquals(listOf(100L), starts)
        setProgress(1f)
        assertEquals("where it is already", listOf(100L), starts)
        val range = onNodeWithTag(lane(0)).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(1f, range.current, 0f)
        assertEquals(0f..1852f, range.range)
    }

    // Drawing

    private fun DesktopComposeUiTest.pixels(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    /** The first and last columns of a lane that hold its shape, under the name and above the frame, or null. */
    private fun DesktopComposeUiTest.shape(index: Int): IntRange? {
        val pixels = pixels(lane(index))
        val columns = (0 until pixels.width).filter { x -> (20 until 44).any { close(pixels[x, it], secondary) } }
        return if (columns.isEmpty()) null else columns.first()..columns.last()
    }

    /** Out of the view: its line would hide a column of the shapes. */
    private fun DesktopComposeUiTest.hideTheCursor() {
        window.cursor.value = cs(10_000)
        waitForIdle()
    }

    @Test
    fun theLanesShareTheViewAndAreAtLeast48DpHigh() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, 480, TRACK_FRAMES) {
        hideTheCursor()
        move(1, 300)
        assertEquals(MARGIN until MARGIN + 800, shape(0))
        assertEquals(MARGIN + 300 until MARGIN + 700, shape(1))
        // 0.01 s: still 8 dp wide.
        assertEquals(MARGIN until MARGIN + 8, shape(2))
        for (index in 0..3) {
            assertEquals(48, onNodeWithTag(lane(index)).fetchSemanticsNode().size.height)
        }
        // 2 s of it: nothing in the margins.
        window.show(FrameRange(cs(400), cs(600)))
        waitForIdle()
        assertEquals(MARGIN until MARGIN + 1000, shape(0))
        assertEquals(MARGIN until MARGIN + 1000, shape(1))
        assertEquals(null, shape(2))
    }

    @Test
    fun aDragOnlyTranslatesTheShape() = onTheLanes(EIGHT_SECONDS, EIGHT_SECONDS) {
        hideTheCursor()
        onRoot().captureToImage()
        val before = computed
        assertEquals(2, before)
        onNodeWithTag(lane(1)).performTouchInput { down(Offset(100f, 30f)) }
        for (x in listOf(130f, 180f, 250f, 300f)) {
            onNodeWithTag(lane(1)).performTouchInput { moveTo(Offset(x, 30f)) }
            waitForIdle()
            val by = (x - 100 - slop).toInt()
            assertEquals(MARGIN + by until MARGIN + by + 800, shape(1))
            assertEquals("the other lane stays", MARGIN until MARGIN + 800, shape(0))
        }
        assertEquals(before, computed)
        onNodeWithTag(lane(1)).performTouchInput { up() }
        waitForIdle()
        val last = (200 - slop).toInt()
        assertEquals(MARGIN + last until MARGIN + last + 800, shape(1))
    }

    @Test
    fun zoomedInATrackMovedByAWholeScreenIsNotComputedAgain() =
        onTheLanes(EIGHT_SECONDS, view = FrameRange(cs(400), cs(500))) {
            // From 4.2 s on: 200 of the 1000 pixels of 1 s are before it.
            move(0, 420)
            onRoot().captureToImage()
            val before = computed
            assertEquals(MARGIN + 200 until MARGIN + 1000, shape(0))
            onNodeWithTag(lane(0)).performTouchInput {
                down(Offset(1030f, 30f))
                moveTo(Offset(30f - slop, 30f))
            }
            waitForIdle()
            // It starts at 3.2 s now, and fills the view.
            assertEquals(MARGIN until MARGIN + 1000, shape(0))
            onNodeWithTag(lane(0)).performTouchInput { moveTo(Offset(1030f + 700f - slop, 30f)) }
            waitForIdle()
            assertEquals(MARGIN + 900 until MARGIN + 1000, shape(0))
            assertEquals(before, computed)
        }

    @Test
    fun aDragOverMoreThanAViewLeavesNothingBlank() =
        onTheLanes(EIGHT_SECONDS, view = FrameRange(cs(400), cs(500))) {
            move(0, 420)
            onRoot().captureToImage()
            val before = computed
            onNodeWithTag(lane(0)).performTouchInput {
                down(Offset(1030f, 30f))
                moveTo(Offset(1030f - 1500f - slop, 30f))
            }
            waitForIdle()
            // It starts at 2.7 s now, and fills the view.
            assertEquals(MARGIN until MARGIN + 1000, shape(0))
            assertEquals(before + 1, computed)
        }

    @Test
    fun movingTheCursorComputesNoColumns() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        onRoot().captureToImage()
        val before = computed
        for (at in listOf(100L, 400L, 900L)) {
            window.cursor.value = cs(at)
            waitForIdle()
            onRoot().captureToImage()
        }
        assertEquals(before, computed)
    }

    @Test
    fun aLineShowsTheCursorAcrossTheLanes() = onTheLanes(EIGHT_SECONDS, EIGHT_SECONDS) {
        // Below the shapes of the first lane, where there is nothing else.
        val empty = 47
        assertTrue("at 0:00 too", close(pixels("lanes_line")[MARGIN, empty], onSurface))
        window.cursor.value = cs(400)
        waitForIdle()
        val there = pixels("lanes_line")
        val x = MARGIN + 400
        for (y in listOf(empty, 30, 60, 90)) {
            assertTrue("at $y", close(there[x, y], onSurface))
        }
        assertTrue(!close(there[x + 3, empty], onSurface))
        window.show(FrameRange(cs(500), cs(600)))
        waitForIdle()
        val out = pixels("lanes_line")
        assertTrue("out of view", (0 until out.width).none { close(out[it, empty], onSurface) })
    }

    // One time line

    @Test
    fun aMomentIsAtTheSamePlaceInEveryLaneAndInTheLargeView() = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        // One click in each, 2 s after its start: at 2 s, 3 s and 4.5 s.
        val peaks = FloatArray((TRACK_FRAMES / 64).toInt()).also { it[96_000 / 64] = 0.5f }
        val tracks = listOf(track(1), track(2, start = cs(100)), track(3, start = cs(250)))
        val shown = FakeWindow(tracks, peaks = tracks.associate { it.id to peaks })
        shown.cursor.value = cs(260)
        var color = Color.Unspecified
        var line = Color.Unspecified
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                color = MaterialTheme.colorScheme.secondary
                line = MaterialTheme.colorScheme.onSurface
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        TrackLanes(
                            shown.state, shown.cursor, {}, { _, _ -> }, { _, _ -> }, {}, Modifier.height(150.dp),
                        )
                        TrackWaveform(shown.state, shown.cursor, {}, {}, {}, {}, Modifier.weight(1f))
                    }
                }
            }
        }
        fun tallest(pixels: PixelMap): Int = (0 until pixels.width).maxBy { pixels.count(it, color) }
        for (view in listOf(TEN_SECONDS, FrameRange(cs(150), cs(550)), FrameRange(cs(180), cs(480)))) {
            for ((index, track) in tracks.withIndex()) {
                shown.state = shown.state.copy(view = view, currentId = track.id)
                waitForIdle()
                val lane = tallest(pixels(lane(index)))
                val large = tallest(pixels("waveform"))
                val wanted = MARGIN + (track.start + cs(200) - view.first) * 1000.0 / (view.end - view.first)
                assertEquals("lane $view ${track.id}", wanted, lane.toDouble(), 2.0)
                assertEquals("$view ${track.id}", lane.toFloat(), large.toFloat(), 1f)
            }
            val lanes = pixels("lanes_line")
            val large = pixels("waveform")
            fun lineIn(pixels: PixelMap, y: Int): Int = (0 until pixels.width).first { close(pixels[it, y], line) }
            assertEquals(lineIn(lanes, 47).toFloat(), lineIn(large, large.height / 2).toFloat(), 1f)
        }
    }
}

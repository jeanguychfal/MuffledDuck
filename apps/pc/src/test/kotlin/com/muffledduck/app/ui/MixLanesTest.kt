package com.muffledduck.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertContentDescriptionEquals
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
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.mix.MixSound
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.mix.MixLanes
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** 8 s: alone or with shorter ones, a lane holds 10 s. */
private const val EIGHT_SECONDS = 8L * RATE
private const val FOUR_SECONDS = 4L * RATE

/** The 1000 pixels between the insets are then 1 hundredth of a second each. */
private const val WIDTH = 1016
private const val HEIGHT = 400
private const val INSET = 8

/** The lanes of the mix, with fingers, mouse and screen reader, against the real controller. */
@OptIn(ExperimentalTestApi::class)
class MixLanesTest {
    private val app = TestApp()
    private val mixer = app.record.mixer

    private val sounds: List<MixSound> get() = mixer.state.value.sounds
    private val starts: List<Long> get() = sounds.map { it.startCs }

    /** What the lanes asked to show while dragging. */
    private val dragged = mutableListOf<Long?>()

    /** Of the theme, once drawn: the line's. */
    private var onSurface = Color.Unspecified

    /** How often the columns of a shape were computed. */
    private var computed = 0
    private var scroll: ScrollState? = null

    private fun addSounds(vararg lengths: Long) {
        val names = listOf("guitar_E2", "sax solo", "drums", "voice")
        for (index in lengths.indices) {
            FakeRecorderEngine.writeWav(File(app.folder, "${names[index]}.wav"), lengths[index] * 1000 / RATE)
        }
        app.record.start()
        mixer.show()
        for (index in lengths.indices) {
            app.editing.numFrames = lengths[index]
            mixer.add(app.record.recordings.value!!.first { it.name == names[index] })
        }
    }

    private fun onTheLanes(
        vararg lengths: Long,
        height: Int = HEIGHT,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(WIDTH, height) {
        addSounds(*lengths)
        setContent {
            val state by mixer.state.collectAsState()
            MuffledDuckTheme(ThemeMode.Dark) {
                Surface(Modifier.fillMaxSize()) {
                    val scrolled = rememberScrollState().also { scroll = it }
                    Column(Modifier.verticalScroll(scrolled)) {
                        MixLanes(
                            state, mixer.positionMs, mixer::select, mixer::moveTo, mixer::nudge,
                            { dragged.add(it) }, onColumns = { computed++ },
                        )
                        Spacer(Modifier.height(100.dp))
                    }
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun lane(index: Int): String = "mix_lane_${sounds[index].id}"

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
        val from = if (by < 0) 900f else 100f
        drag(index, from, from + by)
    }

    private fun DesktopComposeUiTest.tap(index: Int) {
        onNodeWithTag(lane(index)).performTouchInput {
            down(Offset(500f, 30f))
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.move(index: Int, cs: Long) {
        mixer.moveTo(sounds[index].id, cs)
        waitForIdle()
    }

    // AC6

    @Test
    fun aDragMovesOnlyTheSoundOfItsLaneByTheDistanceOfTheDrag() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        drag(1, 123)
        assertEquals(listOf(0L, 123L), starts)
        assertEquals(sounds[1].id, mixer.state.value.selectedId)
        assertEquals(null, dragged.last())
        assertEquals(123L, dragged[dragged.size - 2])
        drag(0, 40)
        assertEquals(listOf(40L, 123L), starts)
        assertEquals(sounds[0].id, mixer.state.value.selectedId)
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
        assertEquals(listOf(150L), starts)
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
        for (cs in listOf(300L, 5L)) {
            move(1, cs)
            mixer.select(sounds[0].id)
            waitForIdle()
            click()
            assertEquals(listOf(0L, cs), starts)
            assertEquals(sounds[1].id, mixer.state.value.selectedId)
            assertEquals(emptyList<Long?>(), dragged)
        }
    }

    @Test
    fun aDragReleasedOutsideItsLaneMovesTheSound() = onTheLanes(EIGHT_SECONDS) {
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(200f, 30f))
            moveTo(Offset(300f, 200f))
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
            moveTo(0, Offset(200f, 30f))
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
            moveTo(0, Offset(200f, 30f))
            down(1, Offset(500f, 78f))
            up(1)
        }
        waitForIdle()
        assertEquals(sounds[0].id, mixer.state.value.selectedId)
        onRoot().performTouchInput { up(0) }
        waitForIdle()
        assertEquals(listOf(100L, 0L), starts)
    }

    @Test
    fun theSameRecordingTwiceSticksToItsTwin() = onTheLanes(EIGHT_SECONDS) {
        mixer.add(sounds[0].recording)
        waitForIdle()
        drag(1, 795)
        assertEquals(listOf(0L, 800L), starts)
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
        // A lane now holds 11.25 s: 262 px are 2.95 s.
        drag(1, -262)
        assertEquals(100L, starts[1])
    }

    @Test
    fun whatIsShownDuringADragSticksToo() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(895f, 30f))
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
        tap(0)
        assertEquals(sounds[0].id, mixer.state.value.selectedId)
        assertEquals(listOf(0L, 200L), starts)
        assertEquals(emptyList<Long?>(), dragged)
    }

    @Test
    fun aDragUpOrDownScrollsAndMovesNothing() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS, height = 120) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 40f))
            moveTo(Offset(104f, 10f))
            moveTo(Offset(108f, -20f))
            up()
        }
        waitForIdle()
        assertTrue(scroll!!.value > 0)
        assertEquals(listOf(0L, 0L), starts)
        assertEquals(emptyList<Long?>(), dragged)
    }

    // AC7

    @Test
    fun noDragStartsASoundBeforeZero() = onTheLanes(EIGHT_SECONDS) {
        move(0, 100)
        drag(0, -600)
        assertEquals(listOf(0L), starts)
    }

    @Test
    fun noDragEndsASoundAfter31Minutes() = onTheLanes(1800L * RATE) {
        // A lane holds 2250 s: 800 px are far past the end of the mix.
        drag(0, 800)
        assertEquals(listOf(6000L), starts)
    }

    // A take

    @Test
    fun duringATakeNothingMoves() = onTheLanes(EIGHT_SECONDS) {
        mixer.setBlocked(true)
        waitForIdle()
        onNodeWithTag(lane(0)).assertIsNotEnabled()
        drag(0, 100)
        tap(0)
        onNodeWithTag(lane(0)).performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        assertEquals(listOf(0L), starts)
        assertEquals(emptyList<Long?>(), dragged)
    }

    @Test
    fun aTakeInTheMiddleOfADragLeavesTheSoundWhereItWas() = onTheLanes(EIGHT_SECONDS) {
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(300f, 30f))
        }
        waitForIdle()
        mixer.setBlocked(true)
        waitForIdle()
        assertEquals(null, dragged.last())
        mixer.setBlocked(false)
        onNodeWithTag(lane(0)).performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf(0L), starts)
        onNodeWithTag(lane(0)).assertIsEnabled()
    }

    @Test
    fun aSoundRemovedInTheMiddleOfItsDragEndsIt() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        onNodeWithTag(lane(1)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(300f, 30f))
        }
        waitForIdle()
        mixer.remove(sounds[1].id)
        waitForIdle()
        assertEquals(null, dragged.last())
        onRoot().performTouchInput { up() }
        drag(0, 100)
        assertEquals(listOf(100L), starts)
    }

    // AC29

    @Test
    fun aLaneSaysItsSoundItsPlaceAndWhetherItIsChosen() = onTheLanes(EIGHT_SECONDS, FOUR_SECONDS) {
        move(1, 1235)
        onNodeWithTag(lane(0)).assertContentDescriptionEquals("guitar_E2, starts at 0:00.00, 0:08.00 long")
        onNodeWithTag(lane(1)).assertContentDescriptionEquals("sax solo, starts at 0:12.35, 0:04.00 long")
        onNodeWithTag(lane(1)).assertIsSelected()
        onNodeWithTag(lane(0)).assertIsNotSelected()
        mixer.setMuted(sounds[1].id, true)
        waitForIdle()
        onNodeWithTag(lane(1)).assertContentDescriptionEquals("sax solo, starts at 0:12.35, 0:04.00 long, muted")
    }

    @Test
    fun aScreenReaderMovesASoundByOneSecond() = onTheLanes(EIGHT_SECONDS) {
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

    private fun close(a: Color, b: Color): Boolean =
        abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.1f

    private fun DesktopComposeUiTest.pixels(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    /** The first and last columns of a lane that hold its shape, and null without any. */
    private fun DesktopComposeUiTest.shape(index: Int, color: Color): IntRange? {
        val pixels = pixels(lane(index))
        val columns = (INSET until pixels.width - INSET).filter { x ->
            (0 until pixels.height).count { close(pixels[x, it], color) } >= 10
        }
        return if (columns.isEmpty()) null else columns.first()..columns.last()
    }

    private fun drawn(vararg lengths: Long, block: DesktopComposeUiTest.(shape: Color) -> Unit) {
        var color = Color.Unspecified
        runDesktopComposeUiTest(WIDTH, HEIGHT) {
            addSounds(*lengths)
            setContent {
                val state by mixer.state.collectAsState()
                MuffledDuckTheme(ThemeMode.Dark) {
                    color = MaterialTheme.colorScheme.secondary
                    onSurface = MaterialTheme.colorScheme.onSurface
                    Surface(Modifier.fillMaxSize()) {
                        Column {
                            MixLanes(
                                state, mixer.positionMs, mixer::select, mixer::moveTo, mixer::nudge,
                                { dragged.add(it) }, onColumns = { computed++ },
                            )
                        }
                    }
                }
            }
            waitForIdle()
            block(color)
        }
    }

    @Test
    fun allLanesShareOneTimeScaleAndAreAtLeast48DpHigh() = drawn(EIGHT_SECONDS, FOUR_SECONDS, 480, 480) { color ->
        move(1, 300)
        assertEquals(INSET until INSET + 800, shape(0, color))
        assertEquals(INSET + 300 until INSET + 700, shape(1, color))
        // 0.01 s: still 8 dp wide.
        assertEquals(INSET until INSET + 8, shape(2, color))
        for (index in 0..3) {
            assertEquals(48, onNodeWithTag(lane(index)).fetchSemanticsNode().size.height)
        }
    }

    // AC30

    @Test
    fun aDragOnlyTranslatesTheShapeAndTheScaleWaitsForTheRelease() = drawn(EIGHT_SECONDS, EIGHT_SECONDS) { color ->
        onRoot().captureToImage()
        val before = computed
        assertEquals(2, before)
        onNodeWithTag(lane(1)).performTouchInput { down(Offset(100f, 30f)) }
        for (x in listOf(130f, 180f, 250f, 300f)) {
            onNodeWithTag(lane(1)).performTouchInput { moveTo(Offset(x, 30f)) }
            waitForIdle()
            val by = x.toInt() - 100
            assertEquals(INSET + by until INSET + by + 800, shape(1, color))
            assertEquals("the other lane stays", INSET until INSET + 800, shape(0, color))
        }
        assertEquals(before, computed)
        onNodeWithTag(lane(1)).performTouchInput { up() }
        waitForIdle()
        // A lane now holds 12.5 s.
        assertEquals(INSET until INSET + 640, shape(0, color))
        assertEquals(INSET + 160 until INSET + 800, shape(1, color))
    }

    @Test
    fun aLineShowsThePositionAcrossTheLanes() =
        drawn(EIGHT_SECONDS, EIGHT_SECONDS) { _ ->
            // Below the shapes of the first lane, where there is nothing else.
            val empty = 47
            assertTrue("no line at 0 while stopped", !close(pixels("mix_line")[INSET, empty], onSurface))
            mixer.seekTo(4000)
            waitForIdle()
            val there = pixels("mix_line")
            val x = INSET + 400
            for (y in listOf(empty, 30, 60, 90)) {
                assertTrue("at $y", close(there[x, y], onSurface))
            }
            assertTrue(!close(there[x + 3, empty], onSurface))
            mixer.play()
            mixer.seekTo(0)
            waitForIdle()
            assertTrue("while playing, also at 0", close(pixels("mix_line")[INSET, empty], onSurface))
        }

    // Pictures

    /** Printed as in ScreensTest, to be looked at in the log. */
    private fun picture(name: String, width: Int, height: Int, theme: ThemeMode) =
        runDesktopComposeUiTest(width, height) {
            setContent {
                val state by mixer.state.collectAsState()
                MuffledDuckTheme(theme) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                            MixLanes(state, mixer.positionMs, {}, { _, _ -> }, { _, _ -> }, {})
                        }
                    }
                }
            }
            waitForIdle()
            val bytes = ByteArrayOutputStream()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
            println("SCREENSHOT mixlanes_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
        }

    @Test
    fun picturesOfTheLanes() {
        addSounds(EIGHT_SECONDS, FOUR_SECONDS, EIGHT_SECONDS / 8, 480)
        mixer.moveTo(sounds[1].id, 400)
        mixer.moveTo(sounds[2].id, 250)
        mixer.moveTo(sounds[3].id, 900)
        mixer.setMuted(sounds[2].id, true)
        mixer.select(sounds[1].id)
        mixer.seekTo(3000)
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            picture(theme.name.lowercase(), 360, 210, theme)
        }
        picture("wide", 700, 210, ThemeMode.Dark)
    }
}

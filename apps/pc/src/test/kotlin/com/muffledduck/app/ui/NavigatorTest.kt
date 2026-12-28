package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.tracks.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEIGHT = 100

/** The navigator. With one track of 10 s, its 1044 pixels between the insets are the whole time line. */
@OptIn(ExperimentalTestApi::class)
class NavigatorTest {
    private val window = FakeWindow(listOf(track(1)))

    private var primary = Color.Unspecified
    private var onSurface = Color.Unspecified

    private fun onTheNavigator(block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                primary = MaterialTheme.colorScheme.primary
                onSurface = MaterialTheme.colorScheme.onSurface
                Surface(Modifier.fillMaxSize()) {
                    // The column lets it take its own height: the surface would stretch it.
                    Column {
                        Navigator(window.state, window.cursor, window::show)
                    }
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun at(frame: Long) = Offset(2f + frame * 1044f / TRACK_FRAMES, 24f)

    private fun DesktopComposeUiTest.tap(point: Offset) {
        onNodeWithTag("navigator").performTouchInput {
            down(point)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.drag(from: Offset, to: Offset) {
        onNodeWithTag("navigator").performTouchInput {
            down(from)
            moveTo(Offset((from.x + to.x) / 2, from.y))
            moveTo(to)
            up()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.mouse(from: Offset, to: Offset) {
        onNodeWithTag("navigator").performMouseInput {
            moveTo(from)
            press()
            moveTo(to)
            release()
        }
        waitForIdle()
    }

    /** Within a tenth of a millisecond: a pixel is not a whole number of ticks. */
    private fun assertView(first: Long, end: Long) {
        assertEquals(ticks(first).toDouble(), window.state.view.first.toDouble(), 2800.0)
        assertEquals(ticks(end).toDouble(), window.state.view.end.toDouble(), 2800.0)
    }

    @Test
    fun aTapCentersTheViewAndADragMovesIt() = onTheNavigator {
        window.show(FrameRange(0, ticks(96_000)))
        waitForIdle()
        tap(at(240_000))
        assertView(192_000, 288_000)
        onNodeWithTag("navigator").assertContentDescriptionEquals("Visible part, from 0:04.00 to 0:06.00")
        // Held near its left side, it moves by as much as the finger.
        drag(at(200_000), at(296_000))
        assertView(288_000, 384_000)
        // A click outside it, then a drag from outside: it first comes under the pointer.
        mouse(at(96_000), at(96_000))
        assertView(48_000, 144_000)
        mouse(at(240_000), at(288_000))
        assertView(240_000, 336_000)
        drag(at(288_000), at(479_000))
        assertView(384_000, TRACK_FRAMES)
    }

    @Test
    fun aClickThatSlipsByOnePixelIsATap() = onTheNavigator {
        window.show(FrameRange(0, ticks(96_000)))
        waitForIdle()
        // On the frame: a drag would move it by the pixel, a tap centers it there.
        mouse(at(72_000), at(72_000) + Offset(1f, 0f))
        assertView(24_000, 120_000)
    }

    @Test
    fun theFrameIsDrawnAroundTheVisiblePart() = onTheNavigator {
        window.show(FrameRange(ticks(96_000), ticks(192_000)))
        waitForIdle()
        val pixels = pixels()
        // From x = 210.8 to x = 419.6: its sides, 2 px on each, over the whole height, and its top.
        for (x in listOf(210, 419)) {
            assertTrue("a side at $x", close(pixels[x, 8], onSurface))
        }
        assertTrue("the top", close(pixels[300, 0], onSurface))
        assertTrue("nothing outside", !close(pixels[600, 0], onSurface))
        assertTrue("shaded inside", !close(pixels[300, 8], pixels[600, 8]))
    }

    @Test
    fun whileTheWindowIsBusyTouchesDoNothing() = onTheNavigator {
        window.state = window.state.copy(exporting = true, view = FrameRange(0, ticks(96_000)))
        waitForIdle()
        tap(at(240_000))
        drag(at(48_000), at(240_000))
        onNodeWithTag("navigator").assertIsNotEnabled()
        assertEquals(emptyList<String>(), window.calls)
    }

    @Test
    fun itAlwaysShowsTheWholeTimeLine() = onTheNavigator {
        // 20 s of tracks, and a quarter more: 25 s.
        window.state = window.state.copy(
            tracks = listOf(track(1), track(2, start = cs(1000))), view = FrameRange(0, cs(500)),
        )
        waitForIdle()
        tap(Offset(2f + 1044f / 2, 24f))
        assertEquals(cs(1000).toDouble(), window.state.view.first.toDouble(), 2800.0)
        assertEquals(cs(1500).toDouble(), window.state.view.end.toDouble(), 2800.0)
    }

    private fun DesktopComposeUiTest.pixels(): PixelMap = onNodeWithTag("navigator").captureToImage().toPixelMap()

    @Test
    fun thereIsABarForEachTrackAndTheCurrentOneIsDistinct() = onTheNavigator {
        // The whole is 10 s: 8 s of tracks and a quarter more. The frame is on the first second.
        window.state = window.state.copy(
            tracks = listOf(
                track(1, numFrames = 192_000),
                track(2, numFrames = 96_000, start = cs(600)),
                track(3, numFrames = 96_000, start = cs(300)),
            ),
            currentId = 2,
            view = FrameRange(0, cs(100)),
        )
        window.cursor.value = cs(900)
        waitForIdle()
        val pixels = pixels()
        // Three rows of 8 dp in the middle of 48: their middles.
        val rows = listOf(16, 24, 32)
        fun x(seconds: Float) = (2 + seconds / 10 * 1044).toInt()
        val empty = pixels[x(5f), 6]
        for ((row, seconds) in rows.zip(listOf(2f, 7f, 4f))) {
            assertTrue("a bar in row $row", !close(pixels[x(seconds), row], empty))
            assertTrue("nothing beside it in row $row", close(pixels[x(8.5f), row], empty))
        }
        assertTrue(close(pixels[x(7f), 24], primary))
        assertTrue(!close(pixels[x(2f), 16], primary))
        assertTrue(!close(pixels[x(4f), 32], primary))
        assertTrue("the cursor", !close(pixels[x(9f), 6], empty))
    }
}

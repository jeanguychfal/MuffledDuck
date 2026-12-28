package com.muffledduck.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.MouseInjectionScope
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Autotune
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.tracks.FoundNote
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteFix
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.ui.tracks.TrackNotes
import com.muffledduck.app.ui.tracks.noteName
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEIGHT = 400

/** Between two marks of a test map: 10 ms. */
private const val MARK = 480

/** A note of a test map: its frames, the pitch played, and how far its vibrato goes from it. */
internal class Sung(
    val first: Long,
    val last: Long,
    val midi: Double,
    val vibrato: Double = 0.0,
    /** The vibrato as a sine, for the pictures, or as two pitches in turn. */
    val smooth: Boolean = false,
)

internal fun mapOfNotes(vararg sung: Sung): PitchMap {
    val marks = mutableListOf<Double>()
    val pitches = mutableListOf<Float>()
    val notes = sung.map { note ->
        val from = marks.size
        for (frame in note.first..note.last step MARK.toLong()) {
            marks.add(frame.toDouble())
            val turn = sin(2 * PI * marks.size / 20)
            val side = if (note.smooth) turn else if (marks.size % 20 < 10) 1.0 else -1.0
            pitches.add((note.midi + side * note.vibrato).toFloat())
        }
        FoundNote(from, marks.size, note.midi, joined = false)
    }
    return PitchMap(
        TRACK_RATE, TRACK_FRAMES, marks.toDoubleArray(), pitches.toFloatArray(), notes, 10.0, 10.0,
    )
}

/** C4, E4 played 40 cents high, G4, each a second long, from 1 s, 3 s and 5 s. */
private val THREE_NOTES = arrayOf(Sung(48_000, 95_520, 60.0), Sung(144_000, 191_520, 64.4), Sung(240_000, 287_520, 67.0))

/** The frame after the last of a note of [THREE_NOTES]. */
private fun end(note: Int): Long = THREE_NOTES[note].last + 1

/** In C4 to G4: two rows more on each side. */
private val ROWS = 58..69

/** The drawing of the notes, with a window that does what the controller does with its commands. */
@OptIn(ExperimentalTestApi::class)
class TrackNotesTest {
    private val window = FakeWindow(listOf(track(1, "take")))
    private val moves = mutableListOf<Int>()
    private val dragged = mutableStateListOf<Int?>()
    private var bars = 0
    private var draws = 0

    /** False: the view is removed. */
    private var there by mutableStateOf(true)

    /** From now on, the touch is taken away from the drawing. */
    private var takes = false

    private var slop = 0f
    private var barColor = Color.Unspecified
    private var chosenColor = Color.Unspecified
    private var surface = Color.Unspecified
    private var lineColor = Color.Unspecified

    private fun show(
        autotune: Autotune = Autotune(),
        map: PitchMap = mapOfNotes(*THREE_NOTES),
        edits: List<Edit> = emptyList(),
    ) {
        window.change(1) { it.copy(autotune = autotune, edits = edits) }
        window.state = window.state.copy(tool = Tool.Autotune, pitchMaps = mapOf(window.track.recording.file to map))
    }

    private fun onTheNotes(
        theme: ThemeMode = ThemeMode.Dark,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(TRACK_WIDTH, HEIGHT) {
        setContent {
            slop = LocalViewConfiguration.current.touchSlop
            MuffledDuckTheme(theme) {
                barColor = MaterialTheme.colorScheme.secondary
                chosenColor = MaterialTheme.colorScheme.primary
                surface = MaterialTheme.colorScheme.surface
                lineColor = MaterialTheme.colorScheme.onSurface
                // Over the drawing, what the system does when it takes a touch: the events come consumed.
                val taking = Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (takes) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                Surface(Modifier.fillMaxSize().then(taking)) {
                    if (there) {
                        TrackNotes(
                            window.state, window.cursor, window::tap, window::select, window::removeSelection,
                            window::show, moves::add, { dragged.add(it) }, onBars = { bars++ }, onDraw = { draws++ },
                        )
                    }
                }
            }
        }
        waitForIdle()
        block()
    }

    private fun DesktopComposeUiTest.pixels(): PixelMap {
        waitForIdle()
        return onNodeWithTag("notes_drawing").captureToImage().toPixelMap()
    }

    private fun DesktopComposeUiTest.drawingHeight(): Float =
        onNodeWithTag("notes_drawing").fetchSemanticsNode().size.height.toFloat()

    private fun DesktopComposeUiTest.row(rows: IntRange = ROWS): Float = drawingHeight() / rows.count()

    private fun DesktopComposeUiTest.y(midi: Double, rows: IntRange = ROWS): Float =
        ((rows.last - midi + 0.5) * row(rows)).toFloat()

    /** The middle, up and down, of what is drawn in [color] in the column of [frame]. */
    private fun PixelMap.middle(color: Color, frame: Long): Float {
        val column = x(frame).roundToInt()
        val at = (0 until height).filter { close(this[column, it], color) }
        return (at.first() + at.last() + 1) / 2f
    }

    /** In how many of the columns of [frames] something bright is drawn at the height [y]. */
    private fun PixelMap.bright(frames: LongRange, y: Float): Int =
        (x(frames.first).toInt()..x(frames.last).toInt()).count { column ->
            (-1..1).any { this[column, y.roundToInt() + it].luminance() > 0.2f }
        }

    /** 10 s on 1000 pixels, from 24. */
    private fun x(frame: Long): Float = 24f + frame / 480f

    /** What is drawn in [color], as boxes from left to right: left, top, right and bottom, ends included. */
    private fun PixelMap.boxes(color: Color): List<List<Int>> {
        val found = mutableListOf<MutableList<Int>>()
        var open: MutableList<Int>? = null
        for (x in 0 until width) {
            val at = (0 until height).filter { close(this[x, it], color) }
            val box = open
            if (at.isEmpty()) {
                open = null
            } else if (box == null) {
                open = mutableListOf(x, at.first(), x, at.last())
                found.add(open)
            } else {
                box[1] = minOf(box[1], at.first())
                box[2] = x
                box[3] = maxOf(box[3], at.last())
            }
        }
        return found
    }

    /** The bars are at the frames of [times], end excluded, at the heights [heard], within 1 dp. */
    private fun DesktopComposeUiTest.assertBars(
        times: List<LongRange>,
        heard: List<Double>,
        rows: IntRange = ROWS,
        color: Color = barColor,
    ) {
        val boxes = pixels().boxes(color)
        assertEquals("bars: $boxes", times.size, boxes.size)
        for ((i, box) in boxes.withIndex()) {
            val (left, top, right, bottom) = box
            assertEquals("left of bar $i", x(times[i].first), left.toFloat(), 1f)
            assertEquals("right of bar $i", x(times[i].last + 1), right + 1f, 1f)
            assertEquals("height of bar $i", y(heard[i], rows), (top + bottom + 1) / 2f, 1f)
        }
    }

    private val threeTimes = THREE_NOTES.map { it.first..it.last }

    // Drawing

    @Test
    fun theNamesOfTheNotesAreThoseOfTheirMidiNumbers() {
        assertEquals("C4", noteName(60))
        assertEquals("C\u266F4", noteName(61))
        assertEquals("A4", noteName(69))
        assertEquals("B3", noteName(59))
        assertEquals("C-1", noteName(0))
    }

    @Test
    fun theTimesAndTheNameAreThoseOfTheWaveform() {
        show()
        onTheNotes {
            onNodeWithTag("view_start").assertTextEquals("0:00.00")
            onNodeWithTag("view_end").assertTextEquals("0:10.00")
            onNodeWithTag("current_name").assertTextEquals("take")
        }
    }

    @Test
    fun eachNoteIsABarAtItsTimeAndAtThePitchHeard() {
        show()
        // At 50%, the E4 played high is on the row of E4.
        onTheNotes { assertBars(threeTimes, listOf(60.0, 64.0, 67.0)) }
    }

    @Test
    fun eightNotesAreEightBars() {
        val scale = intArrayOf(60, 62, 64, 65, 67, 69, 71, 72)
        show(map = mapOfNotes(*Array(8) { Sung(48_000L * it + 9600, 48_000L * it + 38_400, scale[it].toDouble()) }))
        onTheNotes {
            assertBars(List(8) { 48_000L * it + 9600..48_000L * it + 38_400 }, scale.map { it.toDouble() }, 58..74)
        }
    }

    @Test
    fun belowFiftyPerCentABarIsBetweenTwoRows() {
        show(Autotune(strength = 25))
        onTheNotes { assertBars(threeTimes, listOf(60.0, 64.2, 67.0)) }
    }

    @Test
    fun aBarStartsAndEndsAtItsPlaceInALaterViewToo() {
        show()
        window.change(1) { it.copy(start = ticks(48_000)) }
        window.state = window.state.copy(view = FrameRange(ticks(96_000), ticks(336_000)))
        onTheNotes {
            // 5 s on 1000 pixels, from 2 s; the track starts at 1 s.
            val boxes = pixels().boxes(barColor)
            assertEquals(3, boxes.size)
            for ((i, left) in listOf(24f, 424f, 824f).withIndex()) {
                assertEquals("left of bar $i", left, boxes[i][0].toFloat(), 1f)
                assertEquals("right of bar $i", left + 47_521 / 240f, boxes[i][2] + 1f, 1f)
            }
        }
    }

    @Test
    fun aCutShortensAndMovesTheBarsAndARemovedNoteHasNone() {
        show(edits = listOf(Edit(EditKind.Cut, FrameRange(60_000, 72_000)), Edit(EditKind.Cut, FrameRange(108_000, 204_000))))
        window.change(1) { it.copy(numFrames = 372_000) }
        onTheNotes {
            // The two bars of note 0 touch, note 1 is gone, note 2 is 108_000 earlier.
            assertBars(listOf(48_000L until end(0) - 12_000, 132_000L until end(2) - 108_000), listOf(60.0, 67.0))
        }
    }

    @Test
    fun theThreeKindsDifferWithoutColor() {
        // Automatic, placed on G4, left as played, 40 cents over E4.
        val sung = arrayOf(Sung(48_000, 95_520, 64.4), Sung(144_000, 191_520, 64.4), Sung(240_000, 287_520, 64.4))
        show(
            Autotune(fixes = listOf(NoteFix(168_000, 67), NoteFix(264_000, null))),
            map = mapOfNotes(*sung),
        )
        onTheNotes {
            val image = pixels()
            val rows = 62..69
            fun at(frame: Long, midi: Double, below: Float = 0f) =
                image[x(frame).roundToInt(), (y(midi, rows) + below).roundToInt()]
            val quarter = row(rows) * 0.2f
            assertTrue("full", close(at(72_000, 64.0), barColor))
            assertTrue("full", close(at(72_000, 64.0, quarter), barColor))
            assertTrue("a dot", close(at(168_000, 67.0), surface))
            assertTrue("full around the dot", close(at(168_000, 67.0, quarter), barColor))
            assertTrue("full around the dot", close(at(150_000, 67.0), barColor))
            val beside = at(216_000, 64.4, quarter)
            assertTrue("hollow", close(at(264_000, 64.4, quarter), beside))
            assertTrue("hollow, not the bar", !close(at(264_000, 64.4, quarter), barColor))
            assertEquals("three boxes", 3, image.boxes(barColor).size)
        }
    }

    @Test
    fun aThinLineShowsThePitchPlayed() {
        // A vibrato of one semitone around 64.4: the bar is on 64, the line on 63.4 and 65.4.
        show(map = mapOfNotes(Sung(48_000, 143_520, 64.4, vibrato = 1.0)))
        onTheNotes {
            val image = pixels()
            val rows = 61..68
            val frames = 48_000L..143_520L
            assertTrue("above", image.bright(frames, y(65.4, rows)) > 50)
            assertTrue("below", image.bright(frames, y(63.4, rows)) > 50)
            assertEquals("not elsewhere", 0, image.bright(frames, y(66.4, rows)))
        }
    }

    @Test
    fun theLineIsInTheTuningOfTheTrack() {
        // A4 a semitone higher: what was played as 64.4 is 63.4 of the track. The bar is placed away from it.
        show(
            Autotune(a4Hz = 466.1638f, fixes = listOf(NoteFix(96_000, 67))),
            map = mapOfNotes(Sung(48_000, 143_520, 64.4)),
        )
        onTheNotes {
            val image = pixels()
            val rows = 61..69
            val frames = 48_000L..143_520L
            assertTrue("at 63.4", image.bright(frames, y(63.4, rows)) > 150)
            assertEquals("not at 64.4", 0, image.bright(frames, y(64.4, rows)))
        }
    }

    @Test
    fun withTheSwitchOffTheBarsAreDimmedAtThePitchPlayed() {
        show(Autotune(on = false))
        onTheNotes {
            assertEquals("no bar in full color", emptyList<List<Int>>(), pixels().boxes(barColor))
            val image = pixels()
            // Over the line of the key, a quarter of a row below the middle.
            val x = x(168_000).roundToInt()
            val at = image[x, (y(64.4) + row() * 0.25f).roundToInt()]
            assertTrue("dimmed at 64.4: $at", at.luminance() > image[x, (y(64.4) + row()).roundToInt()].luminance() + 0.02f)
            assertTrue("less than a full bar", at.luminance() < barColor.luminance() - 0.1f)
        }
    }

    @Test
    fun theChosenBarsAreInAnotherColorAndTheSelectionHasBorders() {
        show()
        onTheNotes {
            window.select(FrameRange(144_000, end(1)))
            val image = pixels()
            assertEquals(1, image.boxes(barColor).filter { it[0] < x(144_000) - 3 }.size)
            val y = y(64.0).roundToInt() + (row() * 0.2f).roundToInt()
            assertTrue("chosen", close(image[x(168_000).roundToInt(), y], chosenColor))
            val top = 1
            // 2 px before the start: the cursor is on the start.
            assertTrue("left border", close(image[x(144_000).roundToInt() - 2, top], chosenColor))
            assertTrue("right border", close(image[x(end(1)).roundToInt() + 1, top], chosenColor))
            assertTrue("tinted, not full", !close(image[x(168_000).roundToInt(), top], chosenColor))
            assertTrue("tinted", image[x(168_000).roundToInt(), top] != image[x(216_000).roundToInt(), top])
        }
    }

    @Test
    fun rowsOutsideTheKeyAreDarker() {
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            show(Autotune(key = MusicalKey(0, minor = false)))
            onTheNotes(theme) {
                val image = pixels()
                fun background(midi: Int) = image[900, y(midi.toDouble()).roundToInt()].luminance()
                // C, D and E are in C major; C# and D# are not.
                for (outside in listOf(61, 63, 66)) {
                    for (inside in listOf(60, 62, 64, 65)) {
                        assertTrue("$theme: $outside darker than $inside", background(outside) < background(inside) - 0.005f)
                    }
                }
            }
        }
    }

    /** Whether the left margin has a name at the height of [midi]. */
    private fun PixelMap.named(midi: Int, rows: IntRange): Boolean {
        val row = height.toFloat() / rows.count()
        val middle = ((rows.last - midi + 0.5) * row).roundToInt()
        return (0 until 22).any { x ->
            (-2..2).any { abs(this[x, middle + it].luminance() - this[1040, middle + it].luminance()) > 0.15f }
        }
    }

    @Test
    fun tallRowsAllHaveTheirNameAndLowOnesEveryOtherOne() {
        show()
        onTheNotes {
            val image = pixels()
            for (midi in ROWS) {
                assertTrue("name of $midi", image.named(midi, ROWS))
            }
        }
        // From 40 to 72: 37 rows of about 10 dp, so every second one.
        show(map = mapOfNotes(Sung(48_000, 95_520, 40.0), Sung(144_000, 191_520, 72.0)))
        onTheNotes {
            val image = pixels()
            val rows = 38..74
            assertTrue("low rows", row(rows) < 14f && row(rows) >= 7f)
            // The first and the last row are not looked at.
            val inner = 39..73
            assertEquals(inner.filter { it % 2 == 0 }, inner.filter { image.named(it, rows) })
        }
    }

    @Test
    fun theBarsAreKeptUntilTheEditsTheAutotuneOrTheMapChange() {
        show()
        onTheNotes {
            assertEquals(1, bars)
            window.cursor.value = ticks(1000)
            window.select(FrameRange(144_000, end(1)))
            window.show(FrameRange(0, ticks(240_000)))
            window.change(1) { it.copy(levelDb = -3, start = ticks(4800)) }
            waitForIdle()
            assertEquals(1, bars)
            window.change(1) { it.copy(autotune = Autotune(strength = 100)) }
            waitForIdle()
            assertEquals(2, bars)
            window.change(1) { it.copy(edits = listOf(Edit(EditKind.FadeIn, FrameRange(0, 4800)))) }
            waitForIdle()
            assertEquals(3, bars)
            window.state = window.state.copy(pitchMaps = mapOf(window.track.recording.file to mapOfNotes(*THREE_NOTES)))
            waitForIdle()
            assertEquals(4, bars)
        }
    }

    // Gestures

    private fun DesktopComposeUiTest.touch(block: TouchInjectionScope.() -> Unit) {
        onNodeWithTag("notes_drawing").performTouchInput(block)
        waitForIdle()
    }

    private fun DesktopComposeUiTest.mouse(block: MouseInjectionScope.() -> Unit) {
        onNodeWithTag("notes_drawing").performMouseInput(block)
        waitForIdle()
    }

    private fun DesktopComposeUiTest.tap(point: Offset) = touch {
        down(point)
        up()
    }

    private fun DesktopComposeUiTest.drag(from: Offset, by: Offset) = touch {
        down(from)
        moveTo(from + by / 2f)
        moveTo(from + by)
        up()
    }

    /** The middle of the bar of the note [note] of [THREE_NOTES] at 50%. */
    private fun DesktopComposeUiTest.on(note: Int, rows: IntRange = ROWS): Offset =
        Offset(x((THREE_NOTES[note].first + end(note)) / 2), y(doubleArrayOf(60.0, 64.0, 67.0)[note], rows))

    private fun rangeOf(note: Int) = FrameRange(THREE_NOTES[note].first, end(note))

    /** Up, for a positive [semitones]: past the slop, then that many rows. */
    private fun DesktopComposeUiTest.rows(semitones: Float, row: Float = row()): Offset =
        Offset(0f, -(slop + abs(semitones) * row) * sign(semitones))

    private fun assertNothingChosenNorMoved() {
        assertEquals(emptyList<Int>(), moves)
        assertEquals(emptyList<Int?>(), dragged.toList())
    }

    @Test
    fun aTapOnABarChoosesItAndTheCursorGoesToItsStart() {
        show()
        onTheNotes {
            tap(on(1))
            assertEquals(rangeOf(1), window.state.selection)
            assertEquals(ticks(144_000), window.cursor.value)
            tap(on(2))
            assertEquals(rangeOf(2), window.state.selection)
            assertEquals(listOf("select", "select"), window.calls)
            assertNothingChosenNorMoved()
        }
    }

    @Test
    fun aVeryShortNoteIsChosenWithTheShortestSelection() {
        show(map = mapOfNotes(Sung(48_000, 48_960, 60.0)))
        onTheNotes {
            val rows = 57..64
            tap(Offset(x(48_480), y(60.0, rows)))
            assertEquals(FrameRange(48_000, 50_400), window.state.selection)
        }
    }

    @Test
    fun aNoteIsCaughtUpTo24DpAboveAndBelowItsBar() {
        show()
        onTheNotes {
            val half = row() * 0.35f
            for (side in listOf(-1f, 1f)) {
                window.state = window.state.copy(selection = null)
                window.calls.clear()
                tap(on(1) + Offset(0f, side * (half + 25f)))
                assertEquals(listOf("tap"), window.calls)
                tap(on(1) + Offset(0f, side * (half + 23f)))
                assertEquals(rangeOf(1), window.state.selection)
            }
        }
    }

    @Test
    fun aTapWhereThereIsNoNoteIsThatOfTheWaveform() {
        show()
        onTheNotes {
            // Inside the selection it stays, outside it goes.
            tap(on(1))
            window.calls.clear()
            tap(Offset(x(168_000), y(58.0)))
            assertEquals(rangeOf(1), window.state.selection)
            tap(Offset(x(216_000), y(64.0)))
            assertNull(window.state.selection)
            assertEquals(ticks(216_000), window.cursor.value)
            assertEquals(listOf("tap", "tap"), window.calls)
        }
    }

    @Test
    fun aSidewaysDragSelectsAlsoFromABar() {
        show()
        onTheNotes {
            // More across than up.
            drag(Offset(x(72_000), on(0).y), Offset(96_000 / 480f, -60f))
            assertEquals(FrameRange(72_000, 168_000), window.state.selection)
            assertNothingChosenNorMoved()
        }
    }

    @Test
    fun thereAreNoGrips() {
        show()
        onTheNotes {
            window.select(FrameRange(96_000, 240_000))
            val grip = Offset(x(96_000) - 8f, drawingHeight() - 16f)
            drag(grip, Offset(-48f, 0f))
            assertEquals(FrameRange(69_120, 92_160), window.state.selection)
        }
    }

    @Test
    fun aDragThatEndsNearAnEndOfTheSoundGoesThere() {
        show()
        onTheNotes {
            val y = y(58.0)
            drag(Offset(x(96_000), y), Offset(31f - x(96_000), 0f))
            assertEquals(FrameRange(0, 96_000), window.state.selection)
        }
    }

    @Test
    fun aDragUpOnABarChoosesItAndMovesItByWholeSemitones() {
        show()
        onTheNotes {
            val from = on(1)
            touch {
                down(from)
                moveTo(from + Offset(0f, -(slop + row() * 1.8f)))
            }
            assertEquals(rangeOf(1), window.state.selection)
            assertEquals(listOf<Int?>(2), dragged.toList())
            assertEquals("sent on release", emptyList<Int>(), moves)
            // Drawn where it will be, with its dot.
            assertEquals(y(66.0), pixels().middle(chosenColor, 150_000), 1f)
            assertTrue(close(pixels()[from.x.roundToInt(), y(66.0).roundToInt()], surface))
            touch { up() }
            assertEquals(listOf(2), moves)
            assertEquals(listOf<Int?>(2, null), dragged.toList())
            assertEquals(listOf("select"), window.calls)
        }
    }

    @Test
    fun aDragDownMovesDown() {
        show()
        onTheNotes {
            drag(on(1), rows(-3f))
            assertEquals(listOf(-3), moves)
        }
    }

    @Test
    fun theSemitonesAreCountedFromWhereTheDragIsRecognized() {
        show()
        onTheNotes {
            drag(on(1), rows(0.4f))
            assertEquals(emptyList<Int>(), moves)
            assertEquals(listOf<Int?>(0, null), dragged.toList())
            drag(on(1), rows(0.6f))
            assertEquals(listOf(1), moves)
        }
    }

    @Test
    fun onLowRowsASemitoneIsSixteenDpOfFinger() {
        show(map = mapOfNotes(Sung(48_000, 95_520, 40.0), Sung(144_000, 191_520, 72.0)))
        onTheNotes {
            val rows = 38..74
            drag(Offset(x(72_000), y(40.0, rows)), rows(2f, 16f))
            assertEquals(listOf(2), moves)
        }
    }

    @Test
    fun aDragWithinReachOfABarMovesIt() {
        show()
        onTheNotes {
            drag(on(1) + Offset(0f, row() * 0.35f + 20f), rows(1f))
            assertEquals(listOf(1), moves)
        }
    }

    @Test
    fun aVerticalDragWhereThereIsNoNoteDoesNothing() {
        show()
        onTheNotes {
            drag(Offset(x(216_000), y(64.0)), rows(3f))
            assertEquals(emptyList<String>(), window.calls)
            assertNothingChosenNorMoved()
        }
    }

    @Test
    fun aNoteStopsFiveSemitonesFromWhatWasPlayed() {
        show()
        onTheNotes {
            drag(on(0), rows(9f))
            drag(on(2), rows(-9f))
            assertEquals(listOf(5, -5), moves)
        }
    }

    @Test
    fun theChosenNotesMoveTogetherUntilTheFirstReachesItsLimit() {
        // The E4 is already four semitones above what was played.
        show(Autotune(fixes = listOf(NoteFix(168_000, 68))))
        onTheNotes {
            window.select(FrameRange(0, TRACK_FRAMES))
            window.calls.clear()
            val rows = 58..70
            drag(Offset(x(72_000), y(60.0, rows)), rows(3f, row(rows)))
            assertEquals(listOf(1), moves)
            assertEquals("nothing is chosen again", emptyList<String>(), window.calls)
        }
    }

    @Test
    fun anAutomaticNoteIsMovedFromItsTarget() {
        show(Autotune(strength = 25))
        onTheNotes {
            val from = Offset(x(168_000), y(64.2))
            touch {
                down(from)
                moveTo(from + rows(1f))
            }
            assertEquals(y(65.0), pixels().middle(chosenColor, 150_000), 1f)
            touch { up() }
        }
    }

    @Test
    fun aSecondFingerGivesUpAMoveAndPutsTheSelectionBack() {
        show()
        onTheNotes {
            window.cursor.value = ticks(12_000)
            val from = on(1)
            touch {
                down(0, from)
                moveTo(0, from + Offset(0f, -100f))
                down(1, from + Offset(200f, 0f))
            }
            assertNull(dragged.last())
            assertNull(window.state.selection)
            assertEquals(ticks(12_000), window.cursor.value)
            touch {
                moveTo(1, from + Offset(400f, 0f))
                up(0)
                up(1)
            }
            assertTrue("the two fingers zoom", window.state.view.end - window.state.view.first < TEN_SECONDS.end)
            assertEquals(emptyList<Int>(), moves)
        }
    }

    @Test
    fun aTouchTakenAwayMovesNothing() {
        show()
        onTheNotes {
            val from = on(1)
            touch {
                down(from)
                moveTo(from + Offset(0f, -100f))
            }
            takes = true
            touch { up() }
            assertEquals(emptyList<Int>(), moves)
            assertNull(dragged.last())
            assertNull(window.state.selection)
        }
    }

    @Test
    fun nothingIsMovedWhenATakeStartsDuringADrag() {
        show()
        onTheNotes {
            val from = on(1)
            touch {
                down(from)
                moveTo(from + Offset(0f, -100f))
            }
            window.state = window.state.copy(blocked = true)
            waitForIdle()
            touch { up() }
            assertEquals(emptyList<Int>(), moves)
            assertNull(dragged.last())
        }
    }

    @Test
    fun nothingIsMovedWhenTheSwitchGoesOffDuringADrag() {
        show()
        onTheNotes {
            val from = on(1)
            touch {
                down(from)
                moveTo(from + Offset(0f, -100f))
            }
            window.change(1) { it.copy(autotune = Autotune(on = false)) }
            waitForIdle()
            touch { up() }
            assertEquals(emptyList<Int>(), moves)
        }
    }

    @Test
    fun aBarCutByTheViewStopsAtTheMargins() {
        show()
        // From the middle of the first note to the middle of the last one.
        window.state = window.state.copy(view = FrameRange(ticks(72_000), ticks(264_000)))
        onTheNotes {
            val boxes = pixels().boxes(barColor)
            assertEquals(24f, boxes.first()[0].toFloat(), 1f)
            assertEquals(1024f, boxes.last()[2] + 1f, 1f)
        }
    }

    @Test
    fun theRowsStayFromTheFirstTouchToTheLastFingerUp() {
        show()
        onTheNotes {
            val before = pixels().boxes(barColor)[0]
            touch { down(Offset(x(216_000), y(58.0))) }
            // A note elsewhere now: without a touch, the rows would be others.
            window.change(1) { it.copy(autotune = Autotune(fixes = listOf(NoteFix(264_000, 72)))) }
            waitForIdle()
            assertEquals(before, pixels().boxes(barColor)[0])
            touch { up() }
            assertTrue("then they follow", pixels().boxes(barColor)[0] != before)
        }
    }

    @Test
    fun withTheSwitchOffNoDragMovesANoteAndTapsAndDragsAreThoseOfTheWaveform() {
        show(Autotune(on = false))
        onTheNotes {
            val bar = Offset(x(168_000), y(64.4))
            drag(bar, Offset(0f, -100f))
            assertEquals(emptyList<String>(), window.calls)
            assertNull(window.state.selection)
            tap(bar)
            assertEquals(listOf("tap"), window.calls)
            assertEquals(ticks(168_000), window.cursor.value)
            drag(bar, Offset(48f, 0f))
            assertEquals(FrameRange(168_000, 191_040), window.state.selection)
            assertNothingChosenNorMoved()
        }
    }

    @Test
    fun nothingAnswersWhileATakeRuns() {
        show()
        window.state = window.state.copy(blocked = true)
        onTheNotes {
            tap(on(1))
            drag(on(1), Offset(0f, -100f))
            drag(on(1), Offset(100f, 0f))
            assertEquals(emptyList<String>(), window.calls)
            assertNothingChosenNorMoved()
        }
    }

    @Test
    fun theMouseChoosesAndMoves() {
        show()
        onTheNotes {
            mouse {
                moveTo(on(1))
                press(MouseButton.Secondary)
                moveTo(on(1) + Offset(0f, -100f))
                release(MouseButton.Secondary)
            }
            assertEquals(emptyList<String>(), window.calls)
            mouse {
                moveTo(on(1))
                press()
                release()
            }
            assertEquals(rangeOf(1), window.state.selection)
            mouse {
                moveTo(on(2))
                press()
                moveTo(on(2) + Offset(0f, -(2.dp.toPx() + row() * 2)))
                release()
            }
            assertEquals(listOf(2), moves)
            assertEquals(rangeOf(2), window.state.selection)
        }
    }

    @Test
    fun theWheelZooms() {
        show()
        onTheNotes {
            mouse {
                moveTo(Offset(x(120_000), 100f))
                scroll(-1f)
            }
            assertEquals(FrameRange(ticks(24_000), ticks(408_000)), window.state.view)
        }
    }

    // Drawing: what shows in every case

    /** The darkest and the brightest of the two pixels at [y] in the column of [frame]. */
    private fun PixelMap.around(frame: Long, y: Float): Pair<Float, Float> {
        val found = (-1..0).map { this[x(frame).roundToInt(), y.roundToInt() + it].luminance() }
        return found.min() to found.max()
    }

    @Test
    fun overAFilledBarTheLineHasTheColorOfTheDot() {
        // In tune, so that the line is in the middle of each bar: automatic, placed by hand, left as played.
        show(
            Autotune(fixes = listOf(NoteFix(168_000, 64), NoteFix(264_000, null))),
            map = mapOfNotes(Sung(48_000, 95_520, 60.0), Sung(144_000, 191_520, 64.0), Sung(240_000, 287_520, 67.0)),
        )
        onTheNotes {
            val image = pixels()
            assertTrue("dark over a full bar", image.around(72_000, y(60.0)).first < barColor.luminance() - 0.15f)
            assertTrue("dark over a bar with a dot", image.around(150_000, y(64.0)).first < barColor.luminance() - 0.15f)
            assertTrue("light in a hollow bar", image.around(264_000, y(67.0)).second > 0.2f)
        }
    }

    @Test
    fun aBarNarrowerThanTheDotStillShowsItsKind() {
        // 30 ms each, 3 px: automatic, placed by hand, left as played.
        show(
            Autotune(fixes = listOf(NoteFix(144_720, 64), NoteFix(240_720, null))),
            map = mapOfNotes(Sung(48_000, 49_440, 64.0), Sung(144_000, 145_440, 64.0), Sung(240_000, 241_440, 64.0)),
        )
        onTheNotes {
            val image = pixels()
            val rows = 61..68
            val half = row(rows) * 0.35f
            fun filled(frame: Long, below: Float) =
                close(image[x(frame).roundToInt() + 1, (y(64.0, rows) + below).roundToInt()], barColor)
            val inside = row(rows) * 0.15f
            assertTrue("full", filled(48_000, inside) && filled(48_000, -inside))
            assertTrue("full too", filled(144_000, inside) && filled(144_000, -inside))
            assertTrue("hollow", !filled(240_000, inside) && !filled(240_000, -inside))
            // Each edge is 2 dp high.
            assertTrue("with its edges", (1..3).any { filled(240_000, half - it) })
            assertTrue("with its edges", (1..3).any { filled(240_000, it - half) })
            val dot = -half - 4f
            assertTrue("a dot above", filled(144_000, dot))
            assertTrue("no dot", !filled(48_000, dot) && !filled(240_000, dot))
        }
    }

    @Test
    fun theCursorDoesNotRedrawTheNotes() {
        show()
        onTheNotes {
            pixels()
            val before = draws
            assertTrue(before > 0)
            window.cursor.value = ticks(120_000)
            val image = pixels()
            assertTrue("the cursor is drawn", close(image[x(120_000).roundToInt(), 2], lineColor))
            assertEquals(before, draws)
            window.select(rangeOf(1))
            pixels()
            assertTrue("a selection does", draws > before)
        }
    }

    // A drag and what happens beside it

    /** A finger on the note [note], gone [semitones] rows up, still down. */
    private fun DesktopComposeUiTest.hold(semitones: Float = 2f, note: Int = 1) {
        val from = on(note)
        val by = rows(semitones)
        touch {
            down(from)
            moveTo(from + by)
        }
    }

    /** The drag is over at once: nothing is shown as moved, and nothing moves at the release. */
    private fun DesktopComposeUiTest.assertGivenUp() {
        assertNull("told at once", dragged.last())
        touch { up() }
        assertEquals(emptyList<Int>(), moves)
    }

    @Test
    fun aDragIsGivenUpWhenTheSelectionIsRemovedBesideIt() {
        show()
        onTheNotes {
            hold()
            window.removeSelection()
            waitForIdle()
            assertGivenUp()
            assertNull(window.state.selection)
        }
    }

    @Test
    fun aDragIsGivenUpWhenTheSelectionChangesBesideIt() {
        show()
        window.select(rangeOf(1))
        onTheNotes {
            hold()
            window.select(rangeOf(2))
            waitForIdle()
            assertGivenUp()
            assertEquals(rangeOf(2), window.state.selection)
        }
    }

    @Test
    fun aDragIsGivenUpWhenTheTrackChanges() {
        show()
        onTheNotes {
            val before = pixels().middle(barColor, 150_000)
            hold()
            // As an undo does.
            window.change(1) { it.copy(autotune = Autotune(strength = 100)) }
            waitForIdle()
            assertEquals("drawn where it is", before, pixels().middle(chosenColor, 150_000), 1f)
            assertGivenUp()
        }
    }

    @Test
    fun aDragIsGivenUpWhenAnotherTrackBecomesTheCurrentOne() {
        show()
        val other = track(2, "other").copy(autotune = Autotune())
        window.state = window.state.copy(
            tracks = window.state.tracks + other,
            pitchMaps = window.state.pitchMaps + (other.recording.file to mapOfNotes(*THREE_NOTES)),
        )
        onTheNotes {
            val before = pixels().middle(barColor, 150_000)
            hold()
            window.choose(2)
            waitForIdle()
            assertEquals("the other track is as it is", before, pixels().middle(barColor, 150_000), 1f)
            assertGivenUp()
        }
    }

    @Test
    fun aSidewaysDragIsGivenUpWhenTheSelectionIsRemovedBesideIt() {
        show()
        onTheNotes {
            val y = y(58.0)
            touch {
                down(Offset(x(96_000), y))
                moveTo(Offset(x(192_000), y))
            }
            window.removeSelection()
            waitForIdle()
            touch {
                moveTo(Offset(x(240_000), y))
                up()
            }
            assertNull(window.state.selection)
        }
    }

    @Test
    fun aDragEndsWhenTheViewIsRemoved() {
        show()
        onTheNotes {
            hold()
            there = false
            waitForIdle()
            assertNull(dragged.last())
            assertEquals(emptyList<Int>(), moves)
        }
    }

    @Test
    fun theTwoBarsOfACutNoteAreDraggedTogether() {
        show(edits = listOf(Edit(EditKind.Cut, FrameRange(60_000, 72_000))))
        window.change(1) { it.copy(numFrames = 468_000) }
        onTheNotes {
            val from = Offset(x(54_000), y(60.0))
            val by = rows(2f)
            touch {
                down(from)
                moveTo(from + by)
            }
            val image = pixels()
            assertEquals("the bar under the finger", y(62.0), image.middle(chosenColor, 55_000), 1f)
            assertEquals("the other one", y(62.0), image.middle(chosenColor, 70_000), 1f)
            touch { up() }
            assertEquals(listOf(2), moves)
        }
    }

    @Test
    fun aDragBackToWhereItStartedMovesNothing() {
        show()
        onTheNotes {
            val from = on(1)
            hold()
            val back = Offset(0f, -slop)
            touch { moveTo(from + back) }
            assertEquals(y(64.0), pixels().middle(chosenColor, 150_000), 1f)
            touch { up() }
            assertEquals(listOf<Int?>(2, 0, null), dragged.toList())
            assertEquals(emptyList<Int>(), moves)
        }
    }

    @Test
    fun aNoteDraggedPastTheLastRowStaysDrawnOnIt() {
        show()
        onTheNotes {
            hold(5f, note = 2)
            assertEquals("the top row", y(69.0), pixels().middle(chosenColor, 250_000), 1f)
            touch { up() }
            window.state = window.state.copy(selection = null)
            waitForIdle()
            hold(-5f, note = 0)
            assertEquals("the bottom row", y(58.0), pixels().middle(chosenColor, 54_000), 1f)
            touch { up() }
            assertEquals(listOf(5, -5), moves)
        }
    }

    // Spoken labels

    private fun DesktopComposeUiTest.node(): SemanticsNode = onNodeWithTag("notes").fetchSemanticsNode()

    private fun DesktopComposeUiTest.actionNames(): List<String> =
        node().config[SemanticsActions.CustomActions].map { it.label }

    private fun DesktopComposeUiTest.act(name: String) {
        val action = node().config[SemanticsActions.CustomActions].single { it.label == name }
        runOnUiThread { action.action() }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.moveCursor(seconds: Float) {
        onNodeWithTag("notes").performSemanticsAction(SemanticsActions.SetProgress) { it(seconds) }
        waitForIdle()
    }

    @Test
    fun aNoteIsChosenWithoutTouchingTheDrawing() {
        show()
        onTheNotes {
            assertEquals("Notes, 0:10.00 long", node().config[SemanticsProperties.ContentDescription].single())
            assertEquals("no note at 0", false, "Choose the note here" in actionNames())
            moveCursor(3.5f)
            act("Choose the note here")
            assertEquals(rangeOf(1), window.state.selection)
            assertEquals(ticks(144_000), window.cursor.value)
            assertEquals(
                "Position 0:03.00. Selected 0:03.00 to 0:03.99",
                node().config[SemanticsProperties.StateDescription],
            )
            act("Remove the selection")
            assertNull(window.state.selection)
        }
    }

    @Test
    fun theNoteAtTheCursorIsTheOneChosenAtBothItsEnds() {
        show()
        onTheNotes {
            for ((frame, note) in listOf(48_000L to 0, end(0) - 1 to 0, 144_000L to 1, end(2) - 1 to 2)) {
                window.cursor.value = ticks(frame)
                waitForIdle()
                act("Choose the note here")
                assertEquals(rangeOf(note), window.state.selection)
            }
            for (frame in listOf(47_999L, end(0), 120_000L, end(2))) {
                window.cursor.value = ticks(frame)
                waitForIdle()
                assertEquals("at $frame", false, "Choose the note here" in actionNames())
            }
        }
    }

    @Test
    fun withTheSwitchOffNoNoteCanBeChosenByTheScreenReaderEither() {
        show(Autotune(on = false))
        onTheNotes {
            moveCursor(3.5f)
            assertEquals(
                listOf("Start the selection here", "End the selection here", "Remove the selection"),
                actionNames(),
            )
            act("Start the selection here")
            assertEquals(FrameRange(168_000, TRACK_FRAMES), window.state.selection)
            act("End the selection here")
        }
    }

    @Test
    fun theSpokenNodeIsDisabledWhileATakeRuns() {
        show()
        window.state = window.state.copy(blocked = true)
        onTheNotes {
            assertTrue(SemanticsProperties.Disabled in node().config)
            moveCursor(3.5f)
            assertEquals(emptyList<String>(), window.calls)
        }
    }

    private fun phraseSung() = mapOfNotes(
        Sung(9_600, 96_000, 60.3, 0.3, smooth = true), Sung(105_600, 201_600, 62.4, 0.4, smooth = true),
        Sung(216_000, 288_000, 59.2, 0.2, smooth = true), Sung(297_600, 384_000, 64.3, 0.4, smooth = true),
        Sung(393_600, 470_400, 61.3, 0.3, smooth = true),
    )

    /** As the sketch of the design: a phrase in C major, sung with vibrato, in the window of a phone. */
    private fun picture(
        name: String,
        width: Int,
        height: Int,
        autotune: Autotune,
        theme: ThemeMode = ThemeMode.Dark,
        selection: FrameRange? = null,
        map: PitchMap = phraseSung(),
        act: DesktopComposeUiTest.() -> Unit = {},
    ) = runDesktopComposeUiTest(width, height) {
        val window = FakeWindow(listOf(track(1, "voice")))
        window.change(1) { it.copy(autotune = autotune) }
        window.state = window.state.copy(
            tool = Tool.Autotune, selection = selection, pitchMaps = mapOf(window.track.recording.file to map),
        )
        window.cursor.value = ticks(120_000)
        setContent {
            MuffledDuckTheme(theme) {
                Surface(Modifier.fillMaxSize()) {
                    TrackNotes(
                        window.state, window.cursor, window::tap, window::select, window::removeSelection,
                        window::show, {}, {},
                    )
                }
            }
        }
        waitForIdle()
        act()
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT notes_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    @Test
    fun picturesOfTheNotes() {
        val key = MusicalKey(0, minor = false)
        val automatic = Autotune(key = key)
        // The second note placed on E4, the third left as played.
        val byHand = Autotune(key = key, fixes = listOf(NoteFix(153_600, 64), NoteFix(252_000, null)))
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            val colors = theme.name.lowercase()
            picture("automatic_$colors", 360, 300, automatic, theme)
            picture("by_hand_$colors", 360, 300, byHand, theme)
            picture("chosen_$colors", 360, 300, byHand, theme, selection = FrameRange(105_600, 201_601))
            picture("off_$colors", 360, 300, byHand.copy(on = false), theme)
        }
        picture("original", 360, 300, Autotune(key = key, fixes = listOf(9_600L, 105_600L, 216_000L, 297_600L, 393_600L)
            .map { NoteFix(it + 24_000, null) }))
        picture("narrow", 320, 220, byHand)
        picture("landscape", 640, 240, byHand)
        // The fourth note, held five semitones up: two more than the rows have.
        picture("past_the_rows", 360, 300, automatic) {
            onNodeWithTag("notes_drawing").performTouchInput {
                val row = height / 11f
                val from = Offset(24f + 340_000 / 480_000f * (width - 48f), 3.5f * row)
                down(from)
                moveTo(from + Offset(0f, -200f))
            }
            waitForIdle()
        }
        // Notes of 100 ms, 3 px wide: automatic, placed by hand, left as played, in turn.
        val short = mapOfNotes(*Array(6) { Sung(60_000L * it + 24_000, 60_000L * it + 28_800, 60.0 + 2 * (it % 3)) })
        val kinds = Autotune(
            fixes = listOf(1L, 4L).map { NoteFix(60_000 * it + 26_400, 62) } +
                listOf(2L, 5L).map { NoteFix(60_000 * it + 26_400, null) },
        )
        picture("short_notes", 360, 300, kinds, map = short)
    }
}

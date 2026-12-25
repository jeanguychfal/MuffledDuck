package com.muffledduck.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Autotune
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.tracks.FoundNote
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteFix
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.ui.tracks.TrackNotes
import com.muffledduck.app.ui.tracks.noteName
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEIGHT = 400

/** Between two marks of a test map: 10 ms. */
private const val MARK = 480

/** A note of a test map: its frames, the pitch played, and how far its vibrato goes from it. */
internal class Sung(val first: Long, val last: Long, val midi: Double, val vibrato: Double = 0.0)

internal fun mapOfNotes(vararg sung: Sung): PitchMap {
    val marks = mutableListOf<Double>()
    val pitches = mutableListOf<Float>()
    val notes = sung.map { note ->
        val from = marks.size
        for (frame in note.first..note.last step MARK.toLong()) {
            marks.add(frame.toDouble())
            val side = if (marks.size % 20 < 10) 1 else -1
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
        window.state = window.state.copy(autotuneOpen = true, pitchMaps = mapOf(window.track.recording.file to map))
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
                Surface(Modifier.fillMaxSize()) {
                    TrackNotes(
                        window.state, window.cursor, window::tap, window::select, window::removeSelection,
                        window::show, moves::add, { dragged.add(it) }, onBars = { bars++ },
                    )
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
            val boxes = pixels().boxes(barColor)
            // 5 s on 1000 pixels, from 2 s; the track starts at 1 s.
            val left = listOf(24, 24 + 480, 24 + 480 * 2)
            assertEquals(3, boxes.size)
            for (i in 0..2) {
                assertEquals("left of bar $i", left[i].toFloat(), boxes[i][0].toFloat(), 1f)
            }
            assertEquals(24f + 47_521 / 240f, boxes[0][2] + 1f, 1f)
        }
    }

    @Test
    fun aNoteCutInTwoIsTwoBarsAndARemovedOneNone() {
        show(edits = listOf(Edit(EditKind.Cut, FrameRange(60_000, 72_000)), Edit(EditKind.Cut, FrameRange(108_000, 204_000))))
        window.change(1) { it.copy(numFrames = 372_000) }
        onTheNotes {
            // Note 0 in two, note 1 gone, note 2 moved earlier by 108_000.
            assertBars(
                listOf(48_000L until 60_000, 60_000L until end(0) - 12_000, 132_000L until end(2) - 108_000),
                listOf(60.0, 60.0, 67.0),
            )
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
            val drawn = (x(48_000).toInt()..x(143_520).toInt())
            fun has(midi: Double) = drawn.count { column ->
                (-1..1).any { close(image[column, y(midi, rows).roundToInt() + it], lineColor) }
            }
            assertTrue("above", has(65.4) > 50)
            assertTrue("below", has(63.4) > 50)
            assertEquals("not elsewhere", 0, has(66.4))
        }
    }

    @Test
    fun theLineIsInTheTuningOfTheTrack() {
        // A4 a semitone higher: what was played as 64.4 is 63.4 of the track.
        show(Autotune(a4Hz = 466.1638f, on = false), map = mapOfNotes(Sung(48_000, 143_520, 64.4)))
        onTheNotes {
            val image = pixels()
            val rows = 60..67
            val column = x(96_000).roundToInt()
            // The line, dimmed with the bar, is the brightest thing of its column.
            val brightest = (0 until image.height).maxBy { image[column, it].luminance() }
            assertEquals(y(63.4, rows), brightest.toFloat(), 1.5f)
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
            assertTrue("dimmed at 64.4: $at", at.luminance() > image[x, (y(64.4) + row()).roundToInt()].luminance() + 0.05f)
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
            assertTrue("chosen", !close(image[x(168_000).roundToInt(), y], barColor))
            val top = 1
            assertTrue("left border", close(image[x(144_000).roundToInt() - 1, top], chosenColor))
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
                fun background(midi: Int) = image[600, y(midi.toDouble()).roundToInt()].luminance()
                // C, D and E are in C major; C# and D# are not.
                for (outside in listOf(61, 63, 66)) {
                    for (inside in listOf(60, 62, 64, 65)) {
                        assertTrue("$theme: $outside darker than $inside", background(outside) < background(inside) - 0.01f)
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
            (-2..2).any { abs(this[x, middle + it].luminance() - this[23, middle + it].luminance()) > 0.15f }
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

    /** As the sketch of the design: a phrase in C major, sung with vibrato, in the window of a phone. */
    private fun picture(
        name: String,
        width: Int,
        height: Int,
        autotune: Autotune,
        theme: ThemeMode = ThemeMode.Dark,
        selection: FrameRange? = null,
    ) = runDesktopComposeUiTest(width, height) {
        val map = mapOfNotes(
            Sung(9_600, 96_000, 60.3, 0.3), Sung(105_600, 201_600, 62.4, 0.4), Sung(216_000, 288_000, 59.2, 0.2),
            Sung(297_600, 384_000, 64.3, 0.4), Sung(393_600, 470_400, 61.3, 0.3),
        )
        val window = FakeWindow(listOf(track(1, "voice")))
        window.change(1) { it.copy(autotune = autotune) }
        window.state = window.state.copy(
            autotuneOpen = true, selection = selection, pitchMaps = mapOf(window.track.recording.file to map),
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
    }
}

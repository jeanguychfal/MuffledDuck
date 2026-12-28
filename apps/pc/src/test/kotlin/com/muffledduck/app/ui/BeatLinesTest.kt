package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.MatchState
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.findingBeats
import com.muffledduck.app.tracks.lengthAfter
import com.muffledduck.app.tracks.shownLines
import com.muffledduck.app.ui.tracks.Beats
import com.muffledduck.app.ui.tracks.DrawnBeats
import com.muffledduck.app.ui.tracks.TrackBeats
import com.muffledduck.app.ui.tracks.beatColors
import com.muffledduck.app.ui.tracks.beatsOf
import com.muffledduck.app.ui.tracks.beatsOfLane
import com.muffledduck.app.ui.tracks.drawBeats
import com.muffledduck.app.ui.tracks.heldLine
import com.muffledduck.app.ui.tracks.inView
import com.muffledduck.app.ui.tracks.sameTempo
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
private const val RATE = 48_000
private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"

/** The margin on each side of the large view, at a density of 1. */
private const val MARGIN = 24f

/**
 * The beat lines of the large view and what a finger does with them (008, AC49, AC51). The guitar is the reference, from
 * 0:00; the sax is current, from 2.5 s; both are 10 s long, with a line each second from their start, unless a test says
 * otherwise. The match of the fake leaves both as they are.
 */
@OptIn(ExperimentalTestApi::class)
class BeatLinesTest {
    // Where the lines are, without a window

    private fun track(start: Long = 0, tempo: Int = 10_000, edits: List<Edit> = emptyList()) = Track(
        1, Recording("s", File("s.wav"), 1, 10_000), RATE, 10L * RATE, 2_400, 1f, start = start, tempo = tempo,
        edits = edits, numFrames = checkNotNull(lengthAfter(10L * RATE, edits)),
    )

    private fun frames(vararg seconds: Double) = LongArray(seconds.size) { (seconds[it] * RATE).toLong() }

    private fun TrackBeats.all() = LongArray(size) { at(it) }

    private fun ticks(vararg seconds: Double) = LongArray(seconds.size) { (seconds[it] * SECOND).toLong() }

    @Test
    fun theLinesFollowTheStartAndTheTempo() {
        val lines = TrackBeats(track(start = 2 * SECOND, tempo = 8_000), frames(0.0, 1.0, 2.0, 4.0))
        assertArrayEquals(ticks(2.0, 3.25, 4.5, 7.0), lines.all())
        assertEquals("the mean of those of the recording", 5 * SECOND / 3, lines.spacing)
        assertEquals(2, lines.lowerBound(4 * SECOND))
        assertEquals(2, lines.lowerBound(9 * SECOND / 2))
        assertEquals(4, lines.lowerBound(8 * SECOND))
        assertEquals(1, lines.nearest(7 * SECOND / 2))
        assertEquals(2, lines.nearest(4 * SECOND))
        assertEquals(3, lines.nearest(60 * SECOND))
        assertEquals(-1, TrackBeats(track(), LongArray(0)).nearest(0))
    }

    @Test
    fun theLinesFollowCutsAndCopies() {
        val frames = frames(0.5, 1.5, 2.5, 3.5)
        val cut = Edit(EditKind.Cut, FrameRange(1L * RATE, 2L * RATE))
        assertArrayEquals(ticks(0.5, 1.5, 2.5), TrackBeats(track(edits = listOf(cut)), frames).all())
        // Two copies of the second from 1 s, one every 1.5 s: the line of 1.5 s is in each, at its place in the copy.
        val repeat = Edit(EditKind.Repeat, FrameRange(1L * RATE, 2L * RATE), 2, 3L * RATE / 2)
        val copied = TrackBeats(track(edits = listOf(repeat)), frames)
        assertArrayEquals(ticks(0.5, 1.5, 3.0, 4.5, 5.5, 6.5), copied.all())
    }

    @Test
    fun theLinesFollowATrim() {
        val trim = Edit(EditKind.Trim, FrameRange(2L * RATE, 8L * RATE))
        val lines = TrackBeats(track(start = 3 * SECOND, edits = listOf(trim)), frames(0.5, 2.5, 4.5, 7.5, 8.5))
        assertArrayEquals(ticks(3.5, 5.5, 8.5), lines.all())
    }

    @Test
    fun whereLinesWouldBeTooNearOnlyOneInTwoFourEightIsDrawnAndOnlyThoseInView() {
        val lines = TrackBeats(track(), LongArray(20) { it * RATE / 2L })
        val beats = Beats(null, lines, full = true)
        val view = FrameRange(2 * SECOND, 6 * SECOND)
        fun drawn(apart: Long) = beats.inView(view, apart).ours
        assertArrayEquals(ticks(2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0, 5.5, 6.0), drawn(SECOND / 2))
        assertArrayEquals(ticks(2.0, 3.0, 4.0, 5.0, 6.0), drawn(SECOND / 2 + 1))
        assertArrayEquals(ticks(2.0, 4.0, 6.0), drawn(SECOND + 1))
        assertArrayEquals(ticks(4.0), drawn(2 * SECOND + 1))
    }

    /** Lines that are one under the other stay so when only some are drawn. */
    @Test
    fun theThinnedLinesOfTwoMatchedTracksAreOneLine() {
        val theirs = TrackBeats(track(), LongArray(20) { it * RATE / 2L })
        val ours = TrackBeats(track(start = 3 * SECOND / 2), LongArray(17) { it * RATE / 2L })
        val drawn = Beats(theirs, ours, full = false).inView(FrameRange(0, 10 * SECOND), 2 * SECOND)
        assertArrayEquals(ticks(0.0, 2.0, 4.0, 6.0, 8.0), drawn.theirs)
        assertArrayEquals(ticks(2.0, 4.0, 6.0, 8.0), drawn.ours)
    }

    /** A tempo corrected by hand after a match: the lines that are still one beat are drawn together. */
    @Test
    fun theThinnedLinesOfTwoNearTemposStayBesideThoseOfTheReferenceInTheLargeViewAndInALane() {
        val reference = track()
        val corrected = Track(
            2, Recording("s", File("s.wav"), 1, 10_000), RATE, 10L * RATE, 2_400, 1f, start = SECOND / 2,
            tempo = 10_020, numFrames = 10L * RATE,
        )
        val match = MatchState(reference = 1, lines = mapOf(1 to beatLines(120f), 2 to beatLines(120f)))
        val state = TracksState(tracks = listOf(reference, corrected), currentId = 2, tool = Tool.Tempo, match = match)
        for (beats in listOf(beatsOf(state), beatsOfLane(state, corrected, corrected.start))) {
            val drawn = checkNotNull(beats).inView(FrameRange(0, 9 * SECOND), 3 * SECOND / 4).ours
            // Not the lines half a second beside those of the reference, at whole seconds.
            assertEquals((1L..9L).toList(), drawn.map { (it + SECOND / 10) / SECOND })
            assertTrue(drawn.all { abs(it - (it + SECOND / 10) / SECOND * SECOND) < SECOND / 20 })
        }
    }

    /** Of two tempos, a line too near the last one is passed over, and no stretch is left bare. */
    @Test
    fun theThinnedLinesOfTwoTemposAreNeitherNearerThanAskedNorFarApart() {
        val theirs = TrackBeats(track(), LongArray(9) { it * RATE * 6L / 5 })
        val ours = TrackBeats(track(), LongArray(14) { it * RATE * 7L / 10 })
        val drawn = Beats(theirs, ours, full = false).inView(FrameRange(0, 10 * SECOND), SECOND).ours
        val gaps = drawn.toList().zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.all { it >= SECOND && it <= 3 * ours.spacing })
        assertTrue("to the end: ${drawn.toList()}", drawn.first() == 0L && drawn.last() >= 8 * SECOND)
    }

    /** Over 5 minutes at 0.2 BPM from one another, the two drift by a whole beat, again and again. */
    @Test
    fun theThinnedLinesOfALongTrackThatDriftsAreNeverNearerThanAskedAndStayWhereTheyAre() {
        fun long(frames: Long) = Track(
            1, Recording("l", File("l.wav"), 1, 300_000), RATE, 300L * RATE, 2_400, 1f, numFrames = frames,
        )
        val theirs = TrackBeats(long(300L * RATE), LongArray(600) { it * RATE / 2L })
        for (beat in listOf(60 * RATE / 119.8, 60 * RATE / 120.2)) {
            val ours = TrackBeats(long(300L * RATE), LongArray(590) { (it * beat).toLong() })
            val beats = Beats(theirs, ours, full = false)
            val apart = 3 * SECOND / 4
            val whole = beats.inView(FrameRange(0, 300 * SECOND), apart).ours
            val gaps = whole.toList().zipWithNext { a, b -> b - a }
            assertTrue("${gaps.minOrNull()}", gaps.all { it >= apart && it <= 3 * ours.spacing + 2 })
            for (first in 0L until 290L step 7) {
                val view = FrameRange(first * SECOND, (first + 10) * SECOND)
                val expected = whole.filter { it >= view.first && it <= view.end }.toLongArray()
                assertArrayEquals("$first", expected, beats.inView(view, apart).ours)
            }
        }
    }

    @Test
    fun twoTempoAreOneGridWithinATenthOfABpmOrHalfOrDouble() {
        for (bpm in listOf(100f, 100.1f, 99.9f, 50f, 200.1f)) {
            assertTrue("$bpm", sameTempo(bpm, 100f))
        }
        for (bpm in listOf(100.2f, 99.8f, 104f, 150f, 25f, 400f)) {
            assertTrue("$bpm", !sameTempo(bpm, 100f))
        }
    }

    @Test
    fun aLineRightAfterTheStartIsNotHeldNorAnyByAFingerBeforeTheTrack() {
        val start = 10 * SECOND
        fun held(line: Long, from: Long) = heldLine(longArrayOf(line), from, start, 100)
        assertEquals(start + 100, held(start + 100, start + 150))
        assertEquals("too near the start", null, held(start + 99, start + 150))
        assertEquals("a finger right after the start", start + 120, held(start + 120, start + 30))
        assertEquals("at the start", null, held(start + 100, start))
        assertEquals("before it", null, held(start + 100, start - 1))
        assertEquals("too far from the finger", null, held(start + 500, start + 399))
    }

    /**
     * The current track has 1.5 s of silence between two copies: two lines fewer than the reference over that time, an
     * odd number of its drawn steps. Its lines after the gap are still drawn on those of the reference.
     */
    @Test
    fun theThinnedLinesAreStillOneLineAfterACopyWithSilence() {
        val theirs = TrackBeats(track(), LongArray(20) { it * RATE / 2L })
        val repeat = Edit(EditKind.Repeat, FrameRange(1L * RATE, 2L * RATE), 1, 5L * RATE / 2)
        val ours = TrackBeats(track(edits = listOf(repeat)), LongArray(20) { it * RATE / 2L })
        val drawn = Beats(theirs, ours, full = false).inView(FrameRange(0, 9 * SECOND), 2 * SECOND)
        assertArrayEquals(ticks(0.0, 2.0, 4.0, 6.0, 8.0), drawn.theirs)
        // At 2 s it is silent.
        assertArrayEquals(ticks(0.0, 4.0, 6.0, 8.0), drawn.ours)
    }

    /** With beats counted between the others, every line of a right match is halfway: the same one is taken each time. */
    @Test
    fun theThinnedLinesHalfwayBetweenThoseOfTheReferenceStayEvenlySpaced() {
        val theirs = TrackBeats(track(), LongArray(20) { it * RATE / 2L })
        // One tick to each side of halfway.
        val frames = LongArray(18) { it * RATE / 2L + if (it % 2 == 0) 1 else -1 }
        val ours = TrackBeats(track(start = 3 * SECOND / 4), frames)
        val drawn = Beats(theirs, ours, full = false).inView(FrameRange(0, 9 * SECOND), 2 * SECOND)
        assertEquals(listOf(175L, 375L, 575L, 775L), drawn.ours.map { (it * 100 + SECOND / 2) / SECOND })
    }

    /** Over the silence between the copies of the reference, its own go on at the same distance. */
    @Test
    fun theThinnedLinesGoOnOverTheSilenceBetweenCopiesOfTheReference() {
        // 4 beats in 2 s, then 5 copies of them, one every 8 s.
        val repeat = Edit(EditKind.Repeat, FrameRange(0, 2L * RATE), 5, 8L * RATE)
        val theirs = TrackBeats(track(edits = listOf(repeat)), LongArray(4) { it * RATE / 2L })
        val long = Track(
            2, Recording("l", File("l.wav"), 1, 45_000), RATE, 45L * RATE, 2_400, 1f, numFrames = 45L * RATE,
        )
        val beats = Beats(theirs, TrackBeats(long, LongArray(90) { it * RATE / 2L }), full = false)
        fun seconds(from: Int, to: Int) = LongArray(to - from + 1) { (from + it) * SECOND }
        assertArrayEquals(seconds(0, 25), beats.inView(FrameRange(0, 25 * SECOND), SECOND).ours)
        // A view that is all in one silence, and one that ends or starts in one.
        assertArrayEquals(seconds(11, 14), beats.inView(FrameRange(11 * SECOND, 14 * SECOND), SECOND).ours)
        assertArrayEquals(seconds(9, 13), beats.inView(FrameRange(9 * SECOND, 13 * SECOND), SECOND).ours)
        assertArrayEquals(seconds(13, 17), beats.inView(FrameRange(13 * SECOND, 17 * SECOND), SECOND).ours)
    }

    /** A track that starts or ends in a silence of the reference, or lies in it (PM, task 008-27). */
    @Test
    fun theThinnedLinesReachTheStartAndTheEndOfATrackInASilenceOfTheReference() {
        val repeat = Edit(EditKind.Repeat, FrameRange(0, 2L * RATE), 5, 8L * RATE)
        val theirs = TrackBeats(track(edits = listOf(repeat)), LongArray(4) { it * RATE / 2L })
        fun drawn(start: Long, lines: Int): LongArray {
            val ours = TrackBeats(track(start = start), LongArray(lines) { it * RATE / 2L })
            return Beats(theirs, ours, full = false).inView(FrameRange(0, 25 * SECOND), SECOND).ours
        }
        // From 10 s to 19.5 s.
        assertArrayEquals(LongArray(10) { (10 + it) * SECOND }, drawn(10 * SECOND, 20))
        // From 8 s to 13.5 s.
        assertArrayEquals(LongArray(6) { (8 + it) * SECOND }, drawn(8 * SECOND, 12))
        // From 10 s to 14 s: no line of the reference is beside one of its.
        assertArrayEquals(LongArray(5) { (10 + it) * SECOND }, drawn(10 * SECOND, 9))
    }

    /**
     * Whatever the two tracks are: no stretch of the current one in view has as many as two steps of lines with none
     * drawn, no two drawn are too near, a drawn line of the reference keeps the one beside it unless that is too near,
     * and no line moves when the view does.
     */
    @Test
    fun theThinnedLinesLeaveNoStretchOfAnyTrackWithoutOne() {
        val random = Random(27)
        repeat(2_000) { run ->
            val theirs = randomBeats(random)
            val ours = randomBeats(random)
            val apart = SECOND * (1 + random.nextInt(3))
            var step = 1
            while (ours.spacing < apart && ours.spacing * step < apart) {
                step *= 2
            }
            val beats = Beats(theirs, ours, full = false)
            val all = ours.all()
            val whole = beats.inView(FrameRange(0, 200 * SECOND), apart)
            val from = random.nextLong(60 * SECOND)
            val view = FrameRange(from, from + 1 + random.nextLong(30 * SECOND))
            val drawn = beats.inView(view, apart)
            val inView = { at: Long -> at >= view.first && at <= view.end }
            assertArrayEquals("$run", whole.ours.filter(inView).toLongArray(), drawn.ours)
            // With the lines just outside of the view standing in for those at its edges.
            val seen = all.indices.filter { inView(all[it]) }
            if (seen.isNotEmpty()) {
                val indices = drawn.ours.map { all.indexOfFirst { at -> at == it } }
                val marks = listOf(seen.first() - 1) + indices + (seen.last() + 1)
                assertTrue("$run $marks", marks.zipWithNext().all { (a, b) -> b > a && b - a <= 2 * step })
            }
            val places = whole.ours.map { all.indexOfFirst { at -> at == it } }
            assertTrue(
                "$run too near: $places",
                places.indices.drop(1).all { places[it] - places[it - 1] >= step || whole.ours[it] - whole.ours[it - 1] >= apart },
            )
            for (line in drawn.theirs) {
                val early = ours.spacing / 2 + ours.spacing / 16
                val beside = all.firstOrNull { it >= line - early } ?: continue
                if (beside - line <= ours.spacing / 2 && inView(beside)) {
                    assertTrue("$run $line", beside in drawn.ours || whole.ours.any { abs(it - beside) < apart })
                }
            }
        }
    }

    /** Lines at an even beat, in a track with any start, length, offset of its first line and copies with silences. */
    private fun randomBeats(random: Random): TrackBeats {
        val beat = longArrayOf(12_000, 17_760, 24_000, 48_000)[random.nextInt(4)]
        val part = RATE * (1L + random.nextInt(6))
        val edits = if (random.nextBoolean()) {
            listOf(Edit(EditKind.Repeat, FrameRange(0, part), 1 + random.nextInt(4), part + random.nextInt(8) * RATE))
        } else {
            emptyList()
        }
        val first = random.nextLong(beat)
        val end = RATE * 10L - random.nextInt(8) * RATE
        val frames = LongArray(((end - first) / beat).toInt().coerceAtLeast(2)) { first + it * beat }
        return TrackBeats(track(start = random.nextLong(20 * SECOND), edits = edits), frames)
    }

    /** Before and after the lines of the reference, its own go on at the same distance. */
    @Test
    fun theThinnedLinesGoOnBeforeAndAfterTheReference() {
        val theirs = TrackBeats(track(start = 4 * SECOND), LongArray(5) { it * RATE / 2L })
        val ours = TrackBeats(track(), LongArray(20) { it * RATE / 2L })
        val drawn = Beats(theirs, ours, full = false).inView(FrameRange(0, 9 * SECOND), 2 * SECOND)
        assertArrayEquals(ticks(4.0, 6.0), drawn.theirs)
        assertArrayEquals(ticks(0.0, 2.0, 4.0, 6.0, 8.0), drawn.ours)
    }

    // The lines cross the waveform: they are told from it by brightness, in both themes (WCAG 2: at least 3 to 1).
    @Test
    fun aBeatLineIsToldFromTheWaveAndTheBackgroundByItsBrightness() {
        fun contrast(one: Color, other: Color): Float {
            val (dim, bright) = listOf(one.luminance(), other.luminance()).sorted()
            return (bright + 0.05f) / (dim + 0.05f)
        }
        for (theme in listOf(ThemeMode.Dark, ThemeMode.Light)) {
            runDesktopComposeUiTest {
                var wave = Color.Unspecified
                var background = Color.Unspecified
                setContent {
                    MuffledDuckTheme(theme) {
                        wave = MaterialTheme.colorScheme.secondary
                        background = MaterialTheme.colorScheme.surface
                        val colors = beatColors()
                        // The line is on the middle of the pixel 124.
                        Spacer(
                            Modifier.size(249.dp, 40.dp).testTag("lines").drawBehind {
                                drawRect(wave)
                                val drawn = DrawnBeats(longArrayOf(SECOND), LongArray(0))
                                drawBeats(FrameRange(0, 2 * SECOND), drawn, false, colors)
                            },
                        )
                    }
                }
                val picture = onNodeWithTag("lines").captureToImage().toPixelMap()
                val line = picture[124, 5]
                val edge = picture[123, 5]
                assertTrue("$theme: the line and its edge", contrast(line, edge) >= 3)
                assertTrue("$theme: the edge and the wave", contrast(edge, picture[115, 5]) >= 3)
                assertTrue("$theme: the line and the background", contrast(line, background) >= 3)
                assertEquals(theme.name, wave.toArgb(), picture[115, 5].toArgb())
            }
        }
    }

    // The window

    private fun onTracks(
        guitarBpm: Float = 60f,
        saxBpm: Float = 60f,
        saxStart: Long = 5 * SECOND / 2,
        seconds: Long = 14,
        match: Boolean = true,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.run(open = listOf(GUITAR, SAX)) {
            with(window) {
                beats.lines[recording(GUITAR).file] = beatLines(guitarBpm)
                beats.lines[recording(SAX).file] = beatLines(saxBpm)
                // Both as they are: the lines do not move at the tap.
                beats.answer = { _, _, found -> BeatMatch(10_000, found.startSeconds, 0f, found.reference, found.track) }
                val (guitar, sax) = state.tracks.map { it.id }
                tracks.moveTo(guitar, 0)
                tracks.moveTo(sax, saxStart)
                tracks.choose(sax)
                tracks.show(FrameRange(0, seconds * SECOND))
                // The cursor is where no line is, which it would hide.
                tracks.tap(27 * SECOND / 2)
                tracks.openTempo()
                waitForIdle()
                if (match) {
                    tracks.match()
                    waitFor("matched") { state.match?.said != null }
                    waitForIdle()
                }
                block(this@run)
            }
        }
    }

    private fun DesktopComposeUiTest.image(tag: String = "waveform"): PixelMap =
        onNodeWithTag(tag).captureToImage().toPixelMap()

    private fun PixelMap.columnsThatDiffer(other: PixelMap, rows: IntRange): List<Int> =
        (0 until width).filter { x -> rows.any { this[x, it] != other[x, it] } }

    /** Where [seconds] of [view] is across a node that is [width] px wide. */
    private fun across(width: Int, seconds: Double, view: FrameRange): Float =
        MARGIN + ((seconds * SECOND - view.first) / (view.end - view.first)).toFloat() * (width - 2 * MARGIN)

    /** The columns of [columns] are those of lines at [seconds], each of them. */
    private fun assertLines(what: String, columns: List<Int>, width: Int, view: FrameRange, seconds: List<Double>) {
        val places = seconds.map { across(width, it, view) }
        for (x in columns) {
            // A line and its two edges.
            assertTrue("$what: a line at $x, not among $places", places.any { abs(x + 0.5f - it) <= 2.5f })
        }
        for (at in places) {
            assertTrue("$what: no line at $at of $columns", columns.any { abs(it + 0.5f - at) <= 1.5f })
        }
    }

    private fun from(first: Double, last: Double) = generateSequence(first) { it + 1 }.takeWhile { it <= last }.toList()

    private val PixelMap.upper: IntRange get() = 2 until height / 2 - 2
    private val PixelMap.lower: IntRange get() = height / 2 + 2 until height - 2

    /** The picture without the tool, which has no line; then opens Tempo and waits for the lines. */
    private fun TracksApp.plainThenTempo(ui: DesktopComposeUiTest): PixelMap = with(ui) {
        tracks.closeTool()
        waitForIdle()
        val plain = image()
        tracks.openTempo()
        waitFor("lines") { state.shownLines != null && state.findingBeats == null }
        waitForIdle()
        plain
    }

    @Test
    fun theReferenceIsInTheUpperHalfAndTheCurrentTrackInTheLowerAsSoonAsTempoOpensAndOnlyWithIt() =
        onTracks(match = false) { ui ->
            with(ui) {
                val plain = plainThenTempo(this)
                val lines = image()
                val theirs = lines.columnsThatDiffer(plain, plain.upper)
                val ours = lines.columnsThatDiffer(plain, plain.lower)
                assertLines("guitar", theirs, plain.width, state.view, from(0.0, 9.0))
                assertLines("sax", ours, plain.width, state.view, from(2.5, 11.5))
                tracks.closeTool()
                waitForIdle()
                assertEquals(emptyList<Int>(), image().columnsThatDiffer(plain, plain.upper))
            }
        }

    @Test
    fun theLinesOfTheReferenceHaveTheFullHeightWhenItIsTheCurrentTrack() = onTracks(match = false) { ui ->
        with(ui) {
            tracks.setReference(current.id)
            val plain = plainThenTempo(this)
            val lines = image()
            assertLines("above", lines.columnsThatDiffer(plain, plain.upper), plain.width, state.view, from(2.5, 11.5))
            assertLines("below", lines.columnsThatDiffer(plain, plain.lower), plain.width, state.view, from(2.5, 11.5))
        }
    }

    // The lanes (design 010)

    @Test
    fun theLanesHaveTheLinesOfTheirTracks16DpApartAlsoWhileOneIsDragged() =
        // The sax starts 9 beats after the guitar: thinned by its own, its lines would be between those of the guitar.
        onTracks(240f, 240f, saxStart = 9 * SECOND / 4, match = false) { ui ->
            with(ui) {
                val (guitar, sax) = state.tracks.map { "lane_${it.id}" }
                fun halves(first: Double, last: Double) =
                    generateSequence(first) { it + 0.5 }.takeWhile { it <= last }.toList()
                // The sax is dragged by 101 px past the slop, then [held], and put back.
                fun whileDragged(held: () -> Unit) {
                    onNodeWithTag(sax).performTouchInput {
                        down(Offset(width * 0.4f, centerY))
                        moveBy(Offset(viewConfiguration.touchSlop + 1, 0f))
                        moveBy(Offset(100f, 0f))
                    }
                    waitForIdle()
                    held()
                    onNodeWithTag(sax).performTouchInput {
                        moveBy(Offset(-101f, 0f))
                        up()
                    }
                    waitForIdle()
                }
                tracks.closeTool()
                waitForIdle()
                val plain = listOf(image(guitar), image(sax))
                lateinit var plainDragged: PixelMap
                whileDragged { plainDragged = image(sax) }
                tracks.openTempo()
                waitFor("lines") { state.findingBeats == null }
                waitForIdle()
                fun lines(tag: String, without: PixelMap) =
                    image(tag).columnsThatDiffer(without, 0 until without.height)
                val width = plain[0].width
                // Beats 0.25 s apart are about 12 dp apart here: one in two is drawn, and at the same places.
                assertLines("guitar", lines(guitar, plain[0]), width, state.view, halves(0.0, 9.5))
                assertLines("sax", lines(sax, plain[1]), width, state.view, halves(2.5, 12.0))

                val from = current.start.toDouble() / SECOND
                val length = (state.view.end - state.view.first).toDouble() / SECOND
                val to = from + 101 / (width - 2 * MARGIN) * length
                // Of its lines, 0.25 s apart, the first beside one of the guitar, at whole and half seconds.
                val first = generateSequence(to) { it + 0.25 }.first { abs(it - (it * 2).roundToInt() / 2.0) <= 0.133 }
                whileDragged {
                    assertLines("dragged", lines(sax, plainDragged), width, state.view, halves(first, to + 9.75))
                }

                tracks.closeTool()
                waitForIdle()
                assertEquals(emptyList<Int>(), lines(guitar, plain[0]))
            }
        }

    // Holding a line, and sticking

    /** How many seconds of the view [dp] dp of the large view are. */
    private fun TracksApp.secondsOf(ui: DesktopComposeUiTest, dp: Double): Double {
        val width = ui.onNodeWithTag("waveform").fetchSemanticsNode().size.width
        return dp * (state.view.end - state.view.first) / SECOND / (width - 2 * MARGIN)
    }

    /**
     * One finger on the large view from [from] to [to] seconds, in two moves, then [then]. A drag is longer than the
     * slop of 18 dp: at least 0.5 s of the view of 14 s.
     */
    private fun TracksApp.drag(
        ui: DesktopComposeUiTest,
        from: Double,
        to: Double,
        then: TouchInjectionScope.() -> Unit = { up() },
    ) = with(ui) {
        onNodeWithTag("waveform").performTouchInput {
            down(Offset(across(width, from, state.view), height / 2f))
            moveTo(Offset(across(width, (from + to) / 2, state.view), height / 2f))
            moveTo(Offset(across(width, to, state.view), height / 2f))
            then()
        }
        waitForIdle()
    }

    /** The tempo that puts what is at [held] of the time line at [under], for the sax at 100 %. */
    private fun tempo(held: Double, under: Double, start: Double = 2.5) = 10_000 * (held - start) / (under - start)

    @Test
    fun aHeldLineMovesByWhatTheFingerDoesAndSticksToOneOfTheReference() = onTracks { ui ->
        with(ui) {
            // 0.1 s beside the line of 6.5 s: the line is taken to 7 dp before the guitar's at 8 s, and sticks to it.
            drag(this, 6.6, 8.1 - secondsOf(this, 7.0))
            assertEquals(tempo(6.5, 8.0).roundToInt(), current.tempo)
            click("tracks_undo")
            assertEquals("one drag is one step", 10_000, current.tempo)
            // 10 dp from it: not stuck, and the line is where the finger took it.
            val far = 8.0 - secondsOf(this, 10.0)
            drag(this, 6.5, far)
            assertEquals(tempo(6.5, far), current.tempo.toDouble(), 15.0)
        }
    }

    @Test
    fun aLineIsHeldWithin16DpAndOtherwiseTheWaveform() = onTracks { ui ->
        with(ui) {
            // 14 dp from the line of 6.5 s: the line moves by 0.8 s, to 7.3 s.
            val near = 6.5 + secondsOf(this, 14.0)
            drag(this, near, near + 0.8)
            assertEquals(tempo(6.5, 7.3), current.tempo.toDouble(), 15.0)
            click("tracks_undo")
            // 18 dp from it: what is under the finger follows it.
            val far = 6.5 + secondsOf(this, 18.0)
            drag(this, far, far + 0.8)
            assertEquals(tempo(far, far + 0.8), current.tempo.toDouble(), 15.0)
        }
    }

    /** The waveform is not stuck to anything, even where it ends on a line of the reference. */
    @Test
    fun theWaveformDoesNotStick() = onTracks { ui ->
        with(ui) {
            val to = 8.0 - secondsOf(this, 4.0)
            drag(this, 7.0, to)
            assertEquals(tempo(7.0, to), current.tempo.toDouble(), 10.0)
        }
    }

    /** At 120 BPM the lines are 0.5 s apart: under 32 dp in the view of 14 s, 46 dp or more in one of 8 s. */
    @Test
    fun aLineIsHeldOnlyWithLines32DpApart() = onTracks(120f, 120f) { ui ->
        with(ui) {
            val near = 6.5 + secondsOf(this, 8.0)
            drag(this, near, near + 0.8)
            assertEquals("the waveform", tempo(near, near + 0.8), current.tempo.toDouble(), 10.0)
            click("tracks_undo")
            tracks.show(FrameRange(0, 8 * SECOND))
            waitForIdle()
            val closer = 6.5 + secondsOf(this, 8.0)
            drag(this, closer, closer + 0.8)
            assertEquals("the line", tempo(6.5, 7.3), current.tempo.toDouble(), 10.0)
        }
    }

    @Test
    fun theReferenceHoldsItsOwnLinesAndSticksToNone() = onTracks(saxStart = 5 * SECOND / 2) { ui ->
        with(ui) {
            tracks.setReference(current.id)
            tracks.match()
            waitFor("matched") { state.match?.said != null }
            waitForIdle()
            // Its own line of 7.5 s is 4 dp further: it does not stick to it either.
            val to = 7.5 - secondsOf(this, 4.0)
            drag(this, 6.6, to + 0.1)
            assertEquals(tempo(6.5, to), current.tempo.toDouble(), 10.0)
        }
    }

    @Test
    fun aHeldLineDraggedBackToItsStartIsNoStepOfUndo() = onTracks(saxStart = 2 * SECOND + SECOND / 20) { ui ->
        with(ui) {
            val sax = state.tracks[1]
            // Its line of 6.05 s is within 8 dp of the guitar's of 6 s: back at its start, it must not stick there.
            drag(this, 6.1, 7.0) {
                moveTo(Offset(across(width, 6.1, state.view), height / 2f))
                up()
            }
            assertEquals(10_000, current.tempo)
            click("tracks_undo")
            assertEquals("the step before the drag, a move", sax.start != state.tracks[1].start, true)
        }
    }

    @Test
    fun aSecondFingerGivesAHeldLineUp() = onTracks { ui ->
        with(ui) {
            val plain = image()
            val at = current.start
            drag(this, 6.6, 8.1) { down(1, Offset(width * 0.8f, height / 2f)) }
            // Already, with both fingers still down.
            assertEquals("no preview", emptyList<Int>(), image().columnsThatDiffer(plain, 0 until plain.height))
            onNodeWithTag("waveform").performTouchInput {
                up(1)
                up(0)
            }
            waitForIdle()
            assertEquals(10_000, current.tempo)
            click("tracks_undo")
            assertTrue("the step before the drag, a move of the sax", current.start != at)
        }
    }

    // AC37 and AC49: what is held is shown by the dotted line, and the lines move with the sound only.
    @Test
    fun duringTheDragTheDottedLineIsOnTheHeldLineAndTheReleaseShowsTheSame() = onTracks { ui ->
        with(ui) {
            // In several moves, the last one back: the lines are those of the last, not of the first.
            drag(this, 6.6, 8.1) { moveTo(Offset(across(width, 7.1, state.view), height / 2f)) }
            val during = image()
            val lanes = image("lanes_line")
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            val after = image()
            val held = 7.0
            val columns = during.columnsThatDiffer(after, 0 until after.height)
            assertLines("the dotted line alone", columns, after.width, state.view, listOf(held))
            assertLines(
                "in the lanes", lanes.columnsThatDiffer(image("lanes_line"), 0 until lanes.height), lanes.width,
                state.view, listOf(held),
            )
            // The line of the sax is under it at the release, on the guitar's: all of them moved with the sound.
            val ours = from(0.0, 9.0).map { 2.5 + it * 10_000 / current.tempo }
            assertTrue(ours.any { abs(it - held) < 0.001 })
            tracks.closeTool()
            waitForIdle()
            val plain = image()
            assertLines("sax", after.columnsThatDiffer(plain, plain.lower), plain.width, state.view, ours)
        }
    }

    @Test
    fun inAZoomedAndScrolledViewTheLineUnderTheFingerIsHeld() = onTracks { ui ->
        with(ui) {
            tracks.show(FrameRange(4 * SECOND, 12 * SECOND))
            waitForIdle()
            drag(this, 6.5 + secondsOf(this, 10.0), 6.5 + secondsOf(this, 10.0) + 0.5)
            assertEquals(tempo(6.5, 7.0).toInt() + 1, current.tempo)
            assertEquals(FrameRange(4 * SECOND, 12 * SECOND), state.view)
        }
    }

    /** A line of the sax 0.1 s after its start, and a finger 0.05 s before the start, within 16 dp of the line: nothing is held. */
    @Test
    fun aFingerBeforeTheTrackHoldsNoLine() = onTracks(match = false) { ui ->
        with(ui) {
            beats.lines[recording(SAX).file] = BeatLines(LongArray(9) { (it * RATE) + RATE / 10L }, 60f)
            tracks.match()
            waitFor("matched") { state.match?.said != null }
            tracks.show(FrameRange(0, 8 * SECOND))
            waitForIdle()
            drag(this, 2.45, 3.5)
            assertEquals(10_000, current.tempo)
        }
    }

    // A tap is a tap, on a line too.
    @Test
    fun aTapOnALineMovesTheCursor() = onTracks { ui ->
        with(ui) {
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(across(width, 6.5, state.view), height / 2f))
                up()
            }
            waitForIdle()
            assertEquals(6.5, tracks.cursor.value.toDouble() / SECOND, 0.05)
            assertEquals(10_000, current.tempo)
        }
    }

    // In the list

    /** The sax starts 4 dp after the cursor: back where it was, it must not stick to it. */
    @Test
    fun aDragInTheListBackToItsStartLeavesTheTrackAndIsNoStepOfUndo() = onTracks { ui ->
        with(ui) {
            val at = current.start
            val view = state.view
            tracks.tap(at - (4.0 / 900 * (view.end - view.first)).toLong())
            waitForIdle()
            onNodeWithTag("lane_${current.id}").performTouchInput {
                down(Offset(width * 0.4f, centerY))
                moveBy(Offset(viewConfiguration.touchSlop + 1, 0f))
                moveBy(Offset(100f, 0f))
                // Back to where it went down.
                moveTo(Offset(width * 0.4f, centerY))
                up()
            }
            waitForIdle()
            assertEquals(at, current.start)
            click("tracks_undo")
            assertTrue("the step before the drag, a move of the sax", current.start != at)
        }
    }

    /** The sax is dragged by [seconds] in its lane. */
    private fun TracksApp.dragLane(ui: DesktopComposeUiTest, seconds: Double) = with(ui) {
        val view = state.view
        onNodeWithTag("lane_${current.id}").performTouchInput {
            val px = (seconds * SECOND / (view.end - view.first)).toFloat() * (width - 2 * MARGIN)
            down(Offset(width * 0.4f, centerY))
            // Past the slop, from where the travel counts.
            moveBy(Offset(viewConfiguration.touchSlop + 1, 0f))
            moveBy(Offset(px - 1, 0f))
            up()
        }
        waitForIdle()
    }

    private val TracksApp.startSeconds: Double get() = current.start.toDouble() / SECOND

    @Test
    fun inTheListAStartSticksWhereALineOfTheTrackIsOnOneOfTheReference() = onTracks(saxStart = 12 * SECOND / 5) { ui ->
        with(ui) {
            // From 2.4 s to about 4.95 s: the lines are then 0.05 s from those of the guitar, at whole seconds.
            dragLane(this, 2.55)
            assertEquals(5.0, startSeconds, 0.001)
        }
    }

    /** At 62 and 60 BPM, two lines can be brought together, but not the others. */
    @Test
    fun inTheListNothingSticksToTheLinesOfAnotherTempo() = onTracks(60f, 62f, saxStart = 12 * SECOND / 5) { ui ->
        with(ui) {
            dragLane(this, 2.55)
            assertEquals(4.95, startSeconds, 0.03)
        }
    }

    @Test
    fun inTheListTheReferenceSticksToNoLine() = onTracks(saxStart = 12 * SECOND / 5) { ui ->
        with(ui) {
            tracks.choose(state.tracks[0].id)
            waitForIdle()
            // To 4.55 s: its lines would be 0.15 s from those of the sax, and its own.
            dragLane(this, 4.55)
            assertEquals(4.55, startSeconds, 0.03)
        }
    }

    @Test
    fun inTheListNothingSticksWithoutTheToolOrWithLinesNearerThan16Dp() {
        onTracks(saxStart = 12 * SECOND / 5) { ui ->
            with(ui) {
                tracks.closeTool()
                waitForIdle()
                dragLane(this, 2.55)
                assertEquals(4.95, startSeconds, 0.03)
            }
        }
        // 240 BPM: 0.25 s are about 11 dp.
        onTracks(240f, 240f, saxStart = 12 * SECOND / 5) { ui ->
            with(ui) {
                dragLane(this, 2.55)
                assertEquals(4.95, startSeconds, 0.03)
            }
        }
    }
}

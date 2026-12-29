package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"

/** **Count double** and **Count half** (design 010, AC8), with fakes. The guitar has 100 BPM and the sax 96. */
@OptIn(ExperimentalCoroutinesApi::class)
class CountTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        startApp(withProjects = true, beatEngine = beats)
        run()
        beats.lines[recording(GUITAR).file] = beatLines(100f)
        beats.lines[recording(SAX).file] = beatLines(96f)
    }

    /** Opens the [names] as tracks, the last one current, and the Tempo tool. */
    private fun openTempo(vararg names: String) {
        openSound(recording(names.first()))
        if (names.size > 1) {
            addTracks(*names.drop(1).map(::recording).toTypedArray())
        }
        tracks.openTempo()
        run()
    }

    private val bpm: Float get() = checkNotNull(state.tempoBpm)

    private fun lines(id: Int = current.id): LongArray = checkNotNull(state.linesOf(id)).frames

    private fun double() = count(true)

    private fun half() = count(false)

    private fun count(double: Boolean) {
        tracks.countBeats(double)
        run()
    }

    @Test
    fun doubleAndHalfChangeTheLinesAndTheNumberAndNoSample() {
        openTempo(SAX)
        play()
        val written = engine.writes.size
        val former = lines()
        double()
        assertEquals(192f, bpm, 0.01f)
        // At 96 BPM a beat is 30 000 frames.
        assertEquals(2 * former.size, lines().size)
        assertArrayEquals(longArrayOf(0, 15_000, 30_000), lines().copyOf(3))
        assertEquals(1, current.count)
        half()
        half()
        assertEquals(48f, bpm, 0.01f)
        assertArrayEquals(former.filterIndexed { at, _ -> at % 2 == 0 }.toLongArray(), lines())
        assertEquals("no sample", written, engine.writes.size)
        assertEquals(10_000, current.tempo)
        assertEquals("not a tempo set by hand", emptySet<Int>(), state.byHand)
        undo()
        assertEquals("one step each", 96f, bpm, 0.01f)
        undo()
        assertEquals(192f, bpm, 0.01f)
        undo()
        assertNull(current.count)
    }

    @Test
    fun aTrackIsCountedAtMost8TimesAsManyOrAsFew() {
        openTempo(SAX)
        repeat(4) { double() }
        assertEquals(3, current.count)
        assertNull(state.countAfter(1))
        repeat(7) { half() }
        assertEquals(-3, current.count)
        assertNull(state.countAfter(-1))
    }

    @Test
    fun aGapOfTwoBeatsGetsItsLinesAndKeepsItsPlaceInTheCount() {
        beats.lines[recording(SAX).file] = BeatLines(longArrayOf(1_000, 25_000, 49_000, 97_000, 121_000), 120f)
        openTempo(SAX)
        double()
        assertArrayEquals(
            longArrayOf(
                1_000, 13_000, 25_000, 37_000, 49_000, 61_000, 73_000, 85_000, 97_000, 109_000, 121_000, 133_000,
            ),
            lines(),
        )
        half()
        half()
        assertArrayEquals(longArrayOf(1_000, 49_000, 97_000), lines())
    }

    @Test
    fun aCountThatWasChosenStaysAfterAMatch() {
        openTempo(GUITAR, SAX)
        double()
        assertEquals(192f, bpm, 0.01f)
        tracks.match()
        run()
        assertEquals(200f, bpm, 0.02f)
        assertEquals(2 * beatLines(96f).frames.size, lines().size)
        assertEquals(1, current.count)
    }

    @Test
    fun aTrackWithoutAChoiceIsCountedAsNearAsPossibleToTheReference() {
        openTempo(SAX, GUITAR)
        double()
        tracks.choose(state.tracks.first().id)
        run()
        assertEquals(200f, checkNotNull(state.beatsPerMinute?.referenceBpm), 0.01f)
        assertEquals(192f, bpm, 0.01f)
        assertEquals(2 * beatLines(96f).frames.size, lines().size)
        tracks.match()
        run()
        assertEquals(200f, bpm, 0.02f)
        assertEquals(2 * beatLines(96f).frames.size, lines().size)
        assertNull(current.count)
    }

    /** The lines of the current track, as frames of its edited sound: in each copy of the part that one is in. */
    private fun inTheSound(): List<Long> =
        EditedTime.pieces(current.recordedFrames, current.edits).flatMap { piece ->
            lines().filter { it >= piece.recorded && it < piece.recorded + piece.length }
                .map { piece.first + it - piece.recorded }
        }

    /** The sax, with [found] as its beats, without the frames of [part]. */
    private fun openCut(found: LongArray, part: FrameRange) {
        beats.lines[recording(SAX).file] = BeatLines(found, 120f)
        openSound(recording(SAX))
        tracks.select(part)
        tracks.apply(EditKind.Cut)
        run()
        tracks.openTempo()
        run()
    }

    // The beats of the sound that is left are 24 000 frames apart; in the recording, the cut is between two.
    private fun doubledAfterACut(first: Long) {
        openCut(longArrayOf(0, 24_000, 58_800, 82_800), FrameRange(first, first + 10_800))
        double()
        assertEquals(List(8) { it * 12_000L }, inTheSound().take(8))
    }

    @Test
    fun countDoubleAfterACutGoesOnInTheSoundThatIsLeft() = doubledAfterACut(44_000)

    // Here the half beat before the cut is at the joint, so it is that of the part after it.
    @Test
    fun countDoubleHasALineForTheHalfBeatAtACut() = doubledAfterACut(36_000)

    @Test
    fun countHalfTakesEveryOtherBeatAcrossACut() {
        openCut(longArrayOf(0, 24_000, 62_400, 86_400, 110_400), FrameRange(30_000, 44_400))
        half()
        assertEquals(listOf(0L, 48_000L, 96_000L), inTheSound())
    }

    @Test
    fun countDoubleGoesOnAfterEachCopyOfARepeat() {
        beats.lines[recording(SAX).file] = BeatLines(longArrayOf(0, 24_000, 48_000, 72_000, 96_000), 120f)
        openSound(recording(SAX))
        tracks.select(FrameRange(0, 58_000))
        tracks.openRepeat()
        tracks.setCopies(2)
        tracks.closeTool()
        tracks.openTempo()
        run()
        double()
        val copies = (0..2).flatMap { copy -> List(5) { copy * 58_000L + it * 12_000 } }
        assertEquals(copies + List(5) { 176_000L + it * 12_000 }, inTheSound().take(20))
    }

    @Test
    fun countDoubleIsEvenOnAnEvenedTrackWithACut() {
        beats.noBeat.add(recording(SAX).file)
        openSound(recording(SAX))
        tracks.select(FrameRange(96_000, 110_000))
        tracks.apply(EditKind.Cut)
        run()
        tracks.openTempo()
        run()
        for (tenth in listOf(10, 17, 22, 30)) {
            tracks.tap(tenth * TICKS_PER_SECOND.toLong() / 10)
            tracks.markBeat(0)
            run()
        }
        tracks.evenBeats()
        run()
        assertTrue(current.evening.isNotEmpty())
        double()
        val gaps = inTheSound().map { current.ticksAt(it) }.zipWithNext { a, b -> b - a }
        val usual = gaps.sorted()[gaps.size / 2]
        assertTrue("$gaps", gaps.all { abs(it - usual) <= TICKS_PER_SECOND / 1_000 })
    }

    // The sax starts a beat after the guitar: its own first line is the second one of the guitar.
    @Test
    fun twoHalvedTracksHaveTheirLinesOneUnderTheOtherAfterAMatch() {
        beats.answer = { _, _, match -> match.copy(startSeconds = 0.6) }
        openTempo(GUITAR, SAX)
        val (guitar, sax) = state.tracks.map { it.id }
        for (id in listOf(guitar, sax)) {
            tracks.choose(id)
            run()
            half()
        }
        tracks.match()
        run()
        fun heard(id: Int) = lines(id).map { track(id).ticksAt(it) }
        val theirs = heard(guitar)
        for (line in heard(sax).take(5)) {
            assertTrue("$line of $theirs", theirs.any { abs(it - line) <= TICKS_PER_SECOND / 1_000 })
        }
    }

    @Test
    fun aSavedProjectIsOpenedWithTheCount() {
        openTempo(SAX)
        double()
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()
        assertEquals(1, current.count)
    }

    // A repeat off the beat can double the BPM of what *Save this sound* writes: marks 0.25 s apart give 240.
    @Test
    fun countHalfKeepsTheLineOfTheFirstMark() {
        beats.noBeat.add(recording(SAX).file)
        openTempo(SAX)
        for (quarter in listOf(5, 6, 7)) {
            tracks.tap(quarter * TICKS_PER_SECOND.toLong() / 4)
            tracks.markBeat(0)
            run()
        }
        assertEquals(240f, bpm, 0.01f)
        half()
        assertEquals(120f, bpm, 0.01f)
        assertArrayEquals(longArrayOf(12_000, 36_000, 60_000), lines().copyOf(3))
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        startApp(beatEngine = beats)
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

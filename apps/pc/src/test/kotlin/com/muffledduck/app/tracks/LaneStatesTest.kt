package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.ui.tracks.matchForms
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar"
private const val SAX = "sax"
private const val DRUMS = "drums"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** What the lanes say (design 011), with fakes: every recording is 10 s at 100 BPM, but where a test says more. */
@OptIn(ExperimentalCoroutinesApi::class)
class LaneStatesTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX, DRUMS)
        startApp(beatEngine = beats)
        run()
        for (name in listOf(GUITAR, SAX, DRUMS)) {
            beats.lines[recording(name).file] = beatLines(100f)
        }
    }

    private fun open(vararg names: String): List<Int> {
        tracks.open(recording(names.first()))
        run()
        tracks.openPicker()
        names.drop(1).forEach { tracks.toggle(recording(it)) }
        tracks.addPicked()
        run()
        return state.tracks.map { it.id }
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun lane(id: Int): LaneState? = checkNotNull(state.match).lanes[id]

    private fun line(): String = matchForms(state, checkNotNull(state.current)).first()

    @Test
    fun aTrackIsTogetherUntilItIsMovedOrItsTempoChangesAndUndoBringsThatBack() {
        val (guitar, sax) = open(GUITAR, SAX)
        openTempo()
        assertEquals(LaneState.Leads, lane(guitar))
        assertEquals(LaneState.Together, lane(sax))
        assertEquals("All together with guitar.", line())

        tracks.moveTo(sax, SECOND / 10)
        run()
        assertEquals(LaneState.Apart, lane(sax))
        assertEquals("Match all: 1 track goes onto guitar.", line())
        tracks.undo()
        run()
        assertEquals(LaneState.Together, lane(sax))

        tracks.choose(sax)
        tracks.setTempo(10_200)
        run()
        assertEquals(LaneState.Apart, lane(sax))
        tracks.undo()
        run()
        assertEquals(LaneState.Together, lane(sax))

        // Another leader, and the lanes are those next to it.
        tracks.setReference(sax)
        run()
        assertEquals(LaneState.Leads, lane(sax))
        assertEquals(LaneState.Together, lane(guitar))
    }

    @Test
    fun aTrackWithoutABeatSaysWhatToMarkAndOneFarBeatIsNamed() {
        val sixth = 6 * 60 * RATE / 100
        val lines = beatLines(100f).frames.also { it[6] += RATE / 10 }
        beats.lines[recording(SAX).file] = BeatLines(lines, 100f)
        beats.noBeat.add(recording(DRUMS).file)
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()

        val at = (sixth + RATE / 10) * SECOND / RATE
        assertEquals(LaneState.MarkNear(at), lane(sax))
        assertEquals(LaneState.MarkTwoBeats, lane(drums))
        assertEquals("Match all: 1 track goes onto guitar.", line())
    }

    @Test
    fun aTrackWithARepeatedPartSaysSoUnlessItIsTogether() {
        val (_, sax) = open(GUITAR, SAX)
        tracks.choose(sax)
        tracks.select(FrameRange(0, 2 * RATE))
        tracks.openRepeat()
        run()
        tracks.setCopies(1)
        run()
        tracks.closeTool()
        openTempo()
        assertEquals(LaneState.Together, lane(sax))
        tracks.moveTo(sax, SECOND / 10)
        run()
        assertEquals(LaneState.PartRepeats, lane(sax))
    }

    @Test
    fun aSplitTrackIsTogetherOnlyWithEverySectionOfIt() {
        val (_, sax) = open(GUITAR, SAX)
        tracks.choose(sax)
        openTempo()
        tracks.tap(6 * SECOND)
        run()
        tracks.splitHere()
        run()
        assertEquals(1, track(sax).sections.size)
        assertEquals(LaneState.Together, lane(sax))
        // The second section alone.
        tracks.setTempo(10_300)
        run()
        assertTrue("${lane(sax)}", lane(sax) != LaneState.Together)
    }

    @Test
    fun theEngineIsAskedOnlyWhenATrackOrTheLeaderChanges() {
        val (guitar, sax) = open(GUITAR, SAX, DRUMS)
        openTempo()
        val asked = beats.apartCalls
        tracks.choose(guitar)
        tracks.tap(SECOND)
        tracks.choose(sax)
        run()
        assertEquals(asked, beats.apartCalls)
        tracks.moveTo(sax, SECOND)
        run()
        assertEquals("that track alone", asked + 1, beats.apartCalls)
    }

    @Test
    fun togetherIsSaidOnlyWhereAllOfTheTrackCanBeTold() {
        fun run(apart: Apart?, lines: Boolean = true, unsure: Long? = null) = Compared(lines, apart, null, unsure)
        val near = run(Apart(0.01, DoubleArray(0), 8, false))
        assertEquals(LaneState.Together, laneState(listOf(near, near), repeats = false, refused = false))
        assertEquals(LaneState.Apart, laneState(listOf(near, run(null)), false, false))
        assertEquals(LaneState.MarkTwoBeats, laneState(listOf(near, run(null, lines = false)), false, false))
        assertEquals(LaneState.Apart, laneState(listOf(run(Apart(0.0, DoubleArray(0), 0, false))), false, false))
        val doubted = run(Apart(0.01, DoubleArray(0), 8, false), unsure = 7)
        assertEquals(LaneState.MarkNear(7), laneState(listOf(doubted), false, false))
        // Where the last match could not place it, that is what it needs.
        assertEquals(LaneState.MarkTwoBeats, laneState(listOf(run(null)), false, refused = true))
    }

    @Test
    fun theMostThatASoundIsStretchedIsThatOfTheSectionShown() {
        open(GUITAR, SAX)
        val track = state.tracks.first()
        // 4 % slower than recorded up to 1 s, then as recorded.
        val evening = listOf(EvenPoint(0, 0), EvenPoint(RATE, RATE * 100 / 96), EvenPoint(2 * RATE, RATE * 100 / 96 + RATE))
        assertEquals(4, track.copy(evening = evening).mostStretched(0))
        assertEquals(0, track.mostStretched(0))
        val split = track.copy(evening = evening, sections = listOf(Section(RATE, 10_000)))
        assertEquals(4, split.mostStretched(0))
        assertEquals(0, split.mostStretched(1))
    }
}

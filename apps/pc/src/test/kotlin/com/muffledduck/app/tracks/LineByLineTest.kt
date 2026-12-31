package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val VOICE = "my voice"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** **Match all** line by line in random projects (ADR 0024), with the real library. Every recording is 10 s. */
@OptIn(ExperimentalCoroutinesApi::class)
class LineByLineTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val files = FakeBeatEngine()
    private val library = NativeBeatEngine()

    /** A bent match comes back with a part at a third of its speed, which no track can be. */
    private var tooFar = false

    /** No sound has a beat: the known beats are the marks. */
    private val beats = object : BeatEngine by files {
        override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>) =
            library.beats(FloatArray(0), sampleRate, pieces)

        override fun matchLines(
            leader: List<PlacedSection>,
            leaderStart: Double,
            track: PlacedBeats,
            marks: DoubleArray,
            bend: Boolean,
        ): LineMatch? {
            val match = library.matchLines(leader, leaderStart, track, marks, bend)
            if (match == null || !tooFar || !bend) {
                return match
            }
            val bends = listOf(Bend(1.0, 0.0), Bend(2.0, 2.0))
            return LineMatch(match.tempo, match.startSeconds, bends, match.leftOut, match.most, match.track)
        }

        override fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats) =
            library.apartFrom(leader, leaderStart, track)

        override fun marked(
            marks: DoubleArray,
            found: FoundBeats?,
            likely: Double,
            soundSeconds: Double,
            sampleRate: Int,
            pieces: List<Piece>,
            neighbor: Boolean,
        ) = library.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)
    }

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX, VOICE)
        startApp(withProjects = true, beatEngine = beats)
        run()
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    /** A mark every [period] seconds of the recording of the current track, each a little early or late. */
    private fun mark(random: Random, period: Double, waver: Double) {
        var at = 0.6 + random.nextDouble() * 0.2
        var n = 0
        while (at < 9.5) {
            tracks.tap(current.ticksAt((at * RATE).roundToLong()))
            tracks.markBeat(0)
            run()
            at += period * (1 + waver * sin(n * 0.7)) + (random.nextDouble() - 0.5) * 0.01
            n++
        }
    }

    private fun match() {
        openTempo()
        tracks.match()
        run()
    }

    /** The largest distance, in seconds, of a mark of the track [id] from the nearest line of the leader. */
    private fun apart(id: Int, leader: Int): Double {
        val theirs = track(leader)
        val frames = checkNotNull(state.linesOf(leader)).frames
        val lines = EditedTime.pieces(theirs.recordedFrames, theirs.edits).flatMap { piece ->
            frames.filter { it >= piece.recorded && it < piece.recorded + piece.length }
                .map { theirs.ticksAt(piece.first + it - piece.recorded) }
        }
        return track(id).heardMarks().maxOf { mark -> lines.minOf { abs(it - mark.ticks) } }.toDouble() / SECOND
    }

    @Test
    fun afterOneTapEveryMarkIsOnALineOfTheLeaderOrTheTrackIsNotMatched() {
        var matched = 0
        for (seed in 1L..24L) {
            val random = Random(seed)
            setUp()
            val guitar = openSound(recording(GUITAR))
            openTempo()
            // Some at 0:00, where a track can be matched to a place before it.
            val base = if (seed % 5 == 0L) 0 else 2 * SECOND
            tracks.moveTo(guitar, base)
            mark(random, 0.5, if (seed % 3 == 0L) 0.03 else 0.0)
            if (seed % 4 == 0L) {
                // An evened leader.
                tracks.evenBeats()
                run()
            }
            tracks.closeTool()
            val sax = addTracks(recording(SAX)).single()
            tracks.choose(sax)
            tracks.moveTo(sax, base + random.nextInt(SECOND.toInt() / 3))
            openTempo()
            mark(random, 0.48 + random.nextInt(5) * 0.01, 0.03)
            if (seed % 2 == 0L) {
                // A cut from one mark to the second one after it: the beat goes on.
                tracks.closeTool()
                val marks = current.marks
                tracks.select(FrameRange(marks[4], marks[6]))
                tracks.apply(EditKind.Cut)
                run()
            }
            if (seed % 3 == 1L) {
                tracks.setTempo(11_000)
                run()
            }
            tracks.setReference(guitar)

            match()

            if (sax !in (checkNotNull(state.match).said as MatchSaid.Done).matched) {
                continue
            }
            matched++
            openTempo()
            if (state.match?.marked?.get(PartId(sax))?.unsure == null) {
                assertTrue("seed $seed: ${apart(sax, guitar)}", apart(sax, guitar) < 0.021)
            }
            val after = state.tracks
            match()
            assertEquals("seed $seed: a second tap", after, state.tracks)

            // Moved, slowed, then together again.
            tracks.moveTo(sax, track(sax).start + SECOND / 7)
            tracks.setTempo(9_700)
            run()
            match()
            if (state.match?.marked?.get(PartId(sax))?.unsure == null) {
                assertTrue("seed $seed again: ${apart(sax, guitar)}", apart(sax, guitar) < 0.021)
            }

            if (seed % 4 == 1L) {
                // A part heard again has one stretch for both: a track that moves for it goes at one speed.
                val former = track(sax)
                tracks.closeTool()
                val heard = current.marks
                tracks.select(FrameRange(heard[2], heard[5]))
                tracks.openRepeat()
                run()
                tracks.closeTool()
                val repeated = track(sax)
                match()
                assertTrue("seed $seed repeated", track(sax) == repeated || track(sax).evening.isEmpty())
                assertEquals(former.marks, track(sax).marks)
            } else if (seed % 4 == 2L) {
                // With sections, the track keeps its stretch (ADR 0024, until part 2).
                val former = track(sax).evening
                openTempo()
                tracks.tap(current.ticksAt(current.numFrames / 2))
                tracks.splitHere()
                run()
                assertEquals(1, current.sections.size)
                match()
                assertEquals("seed $seed split", former, track(sax).evening)
            }
        }
        assertTrue("$matched", matched >= 20)
    }

    @Test
    fun aTrackWithoutABeatJoinsAfterTwoMarksAndTheOthersDoNotChange() {
        val guitar = openSound(recording(GUITAR))
        openTempo()
        tracks.moveTo(guitar, 2 * SECOND)
        mark(Random(1), 0.5, 0.0)
        tracks.closeTool()
        val (sax, voice) = addTracks(recording(SAX), recording(VOICE))
        tracks.choose(sax)
        tracks.moveTo(sax, 2 * SECOND)
        openTempo()
        mark(Random(2), 0.51, 0.03)
        tracks.setReference(guitar)

        match()

        assertEquals(listOf(voice), (checkNotNull(state.match).said as MatchSaid.Done).noBeat)
        val others = state.tracks.filter { it.id != voice }
        tracks.choose(voice)
        openTempo()
        for (second in listOf(3.02, 3.55)) {
            tracks.tap((second * SECOND).roundToLong())
            tracks.markBeat(0)
            run()
        }
        match()
        assertEquals(others, state.tracks.filter { it.id != voice })
        assertTrue("${apart(voice, guitar)}", apart(voice, guitar) < 0.021)
    }

    @Test
    fun aTrackThatCannotBeBentThatFarGoesAtOneSpeed() {
        val guitar = openSound(recording(GUITAR))
        openTempo()
        tracks.moveTo(guitar, 2 * SECOND)
        mark(Random(1), 0.5, 0.0)
        tracks.closeTool()
        val sax = addTracks(recording(SAX)).single()
        tracks.choose(sax)
        tracks.moveTo(sax, 2 * SECOND)
        openTempo()
        mark(Random(2), 0.51, 0.03)
        tracks.setReference(guitar)
        tooFar = true

        match()

        assertEquals(listOf(sax), (checkNotNull(state.match).said as MatchSaid.Done).matched)
        assertTrue(track(sax).evening.isEmpty())
        assertEquals(10_200.0, track(sax).tempo.toDouble(), 100.0)
    }

    @Test
    fun aSteadyTrackWithMarksEachALittleOffIsStretchedByFivePercentAtMostAndAsPlayedTakesItBack() {
        val guitar = openSound(recording(GUITAR))
        openTempo()
        tracks.moveTo(guitar, 2 * SECOND)
        mark(Random(1), 0.5, 0.0)
        tracks.closeTool()
        val sax = addTracks(recording(SAX)).single()
        tracks.choose(sax)
        tracks.moveTo(sax, 2 * SECOND)
        openTempo()
        val random = Random(2)
        repeat(18) {
            tracks.tap(current.ticksAt(((0.62 + it * 0.5 + (random.nextDouble() - 0.5) * 0.06) * RATE).roundToLong()))
            tracks.markBeat(0)
            run()
        }
        tracks.setReference(guitar)

        match()

        val bent = track(sax)
        val parts = bent.evening.zipWithNext { a, b -> (b.evened - a.evened).toDouble() / (b.frame - a.frame) }
        assertTrue("$parts", parts.all { abs(it - 1) <= 0.05 })
        openTempo()
        tracks.playAsPlayed()
        run()
        assertTrue(current.evening.isEmpty())
        assertEquals("the BPM", bent.tempo, current.tempo)
        assertEquals("the place", bent.asRecorded().start, current.start)
    }
}

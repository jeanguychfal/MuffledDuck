package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MAX_COPIES
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.roundToLong
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000
private const val SECOND = RATE.toLong()
private const val TICKS = TICKS_PER_SECOND.toLong()
private const val FRAME = (TICKS_PER_SECOND / RATE).toDouble()

/** The sections of a track (ADR 0023). Every sound is 10 s, if not said. */
class SectionsTest {
    /** From 1 s to 3 s the recording gets 2.2 s, from 3 s to 5 s it gets 1.8 s. */
    private val evening = listOf(point(1.0, 1.0), point(3.0, 3.2), point(5.0, 5.0))

    private fun point(frame: Double, evened: Double) = EvenPoint((frame * RATE).toLong(), (evened * RATE).toLong())

    private fun track(vararg sections: Section, frames: Long = 10 * SECOND) = Track(
        1, Recording("a", File("a.wav"), 0, 10_000), RATE, frames, RATE / 20L, 1f, sections = sections.toList(),
    )

    private fun section(second: Long, tempo: Int = 10_000) = Section(second * SECOND, tempo)

    private fun Track.with(kind: EditKind, from: Long, to: Long, copies: Int = 0, every: Long = 0): Track {
        val next = edits + Edit(kind, FrameRange(from, to), copies, every)
        return copy(edits = next, numFrames = checkNotNull(lengthAfter(recordedFrames, next)))
    }

    private fun Track.cut(from: Long, to: Long) = with(EditKind.Cut, from * SECOND, to * SECOND)

    /** The seconds from [from] to [to], once more after themselves. */
    private fun Track.repeated(from: Long, to: Long) =
        with(EditKind.Repeat, from * SECOND, to * SECOND, 1, (to - from) * SECOND)

    /** Each as its number and the seconds from and to which it is heard. */
    private fun Track.heardSeconds() = heardSections().map { Triple(it.n, it.first / SECOND, it.end / SECOND) }

    private fun heardAt(track: Track) = programOf(listOf(track), track, only = false, selection = null)

    /**
     * No section has a start of its own: each is where the track has its first frame, and there the part before has its
     * last one. To a frame, which nodes round to; an evened part has its own speeds.
     */
    private fun assertNoGap(track: Track) {
        val heard = track.heardSections()
        for ((before, after) in heard.zipWithNext()) {
            assertEquals(before.end, after.first)
        }
        assertEquals(track.numFrames, heard.last().end)
        for (n in 1..track.sections.size) {
            val part = track.part(n) ?: continue
            val former = track.part(n - 1) ?: continue
            if (track.evening.isEmpty()) {
                val end = former.ticksAt(former.numFrames - 1)
                assertEquals("section $n", end.toDouble(), part.start.toDouble(), FRAME)
            }
            assertEquals("section $n", track.ticksAt(heard.first { it.n == n }.first), part.start)
        }
    }

    /** The section [n] as a track of its own, where it is heard first; null: it is cut away. */
    private fun Track.part(n: Int): Track? {
        val heard = heardSections()
        val i = heard.indexOfFirst { it.n == n }
        return if (i < 0) null else alone(heard, i)
    }

    @Test
    fun aCutOrACopyMovesTheSectionsWithTheirSound() {
        val track = track(section(3), section(6))
        assertEquals(listOf(Triple(0, 0L, 3L), Triple(1, 3L, 6L), Triple(2, 6L, 10L)), track.heardSeconds())
        // The start of the second one is cut away: it begins at its first frame left.
        assertEquals(listOf(Triple(0, 0L, 2L), Triple(1, 2L, 4L), Triple(2, 4L, 8L)), track.cut(2, 4).heardSeconds())
        val gone = track.cut(3, 6)
        assertEquals(listOf(Triple(0, 0L, 3L), Triple(2, 3L, 7L)), gone.heardSeconds())
        assertNull(gone.part(1))
        // Once in each copy, and the silence between two copies is of the section before it.
        val copy = track.with(EditKind.Repeat, 2 * SECOND, 4 * SECOND, 1, 3 * SECOND)
        assertEquals(
            listOf(Triple(0, 0L, 3L), Triple(1, 3L, 5L), Triple(0, 5L, 6L), Triple(1, 6L, 9L), Triple(2, 9L, 13L)),
            copy.heardSeconds(),
        )
    }

    @Test
    fun aPartIsTheSectionAsATrackOfItsOwn() {
        val whole = track()
        assertSame(whole, whole.part(0))
        assertNull(whole.part(1))
        val track = track(section(3, 8_000), section(6)).copy(start = TICKS, marks = listOf(3 * SECOND))
        val part = checkNotNull(track.part(1))
        // One frame more, which the mark at the split needs, and no sections.
        assertEquals(3 * SECOND + 1, part.numFrames)
        assertEquals(Edit(EditKind.Trim, FrameRange(3 * SECOND, 6 * SECOND + 1)), part.edits.single())
        assertEquals(8_000, part.tempo)
        assertEquals(emptyList<Section>(), part.sections)
        assertEquals(4 * TICKS, part.start)
        assertArrayEquals(doubleArrayOf(0.0), part.markSeconds(), 0.0)
        assertArrayEquals(doubleArrayOf(3.0), checkNotNull(track.part(0)).markSeconds(), 0.0)
        assertEquals(6 * SECOND, checkNotNull(track.part(2)).numFrames + 2 * SECOND)
    }

    @Test
    fun theSectionAtAPlaceIsTheOneHeardThere() {
        val track = track(section(3, 8_000), section(6)).copy(start = TICKS)
        assertEquals(0, track.sectionAt(0))
        assertEquals(0, track.sectionAt(4 * TICKS - 1))
        assertEquals(1, track.sectionAt(4 * TICKS))
        assertEquals(2, track.sectionAt(track.end + TICKS))
        assertEquals(1, track.cut(0, 4).sectionAt(0))
    }

    @Test
    fun aSplitAndJoiningEqualTemposChangeNothingThatIsHeard() {
        for (track in listOf(
            track(), track().copy(evening = evening), track(section(5, 8_000)).copy(evening = evening),
            track(section(5, 8_000)).copy(tempo = 9_123),
        )) {
            // Also a frame or two from a point of the evening and from the other section.
            for (mark in listOf(2 * SECOND, 3 * SECOND + 1, 5 * SECOND - 2, 7_654L * 41)) {
                val split = track.split(mark)
                assertEquals(track.sections.size + 1, split.sections.size)
                assertArrayEquals(track.speedMap.nodes, split.speedMap.nodes)
                assertEquals(heardAt(track), heardAt(split))
                assertEquals(track.end, split.end)
                val joined = split.joined(split.sections.indexOfFirst { it.start == mark } + 1)
                assertEquals(track, joined)
                assertEquals(heardAt(track), heardAt(joined))
            }
        }
    }

    /** Where the nodes play [frame]: evenly between the two around it, in ticks. */
    private fun played(track: Track, frame: Long): Double {
        val nodes = track.speedMap.nodes
        fun ticks(i: Int) = TimeLine.ticks(nodes[i], RATE).toDouble()
        var i = 2
        while (i < nodes.size - 2 && nodes[i] < frame) {
            i += 2
        }
        return ticks(i - 1) + (ticks(i + 1) - ticks(i - 1)) * (frame - nodes[i - 2]) / (nodes[i] - nodes[i - 2])
    }

    /** At the start of each section and between, what is drawn is what is heard. */
    private fun assertDrawnAsPlayed(track: Track) {
        if (track.speedMap.nodes.isEmpty()) {
            return
        }
        val starts = track.heardSections().map { it.first }
        for (frame in starts + (0..track.numFrames step track.numFrames / 101)) {
            assertEquals("$track at $frame", played(track, frame), track.ticksAt(frame) - track.start + 0.0, 1.0)
            assertEquals(frame, track.frameAt(track.ticksAt(frame)))
        }
    }

    @Test
    fun whatIsDrawnIsWhatTheNodesPlay() {
        // The cut leaves 2,399 frames of the second section, too few for two nodes.
        val sliver = track(section(4, 7_000), section(6, 15_000)).copy(tempo = 15_000)
            .with(EditKind.Cut, 4 * SECOND + 2_399, 6 * SECOND)
        assertDrawnAsPlayed(sliver)
        val random = Random(17)
        repeat(200) {
            var next = track().copy(tempo = random.nextInt(7_000, 15_001))
            val starts = List(random.nextInt(1, 8)) { random.nextLong(1, 10 * SECOND) }.distinct().sorted()
            var frame = 0L
            var evened = 0L
            val points = List(random.nextInt(0, 8)) {
                val step = random.nextLong(SECOND / 5, SECOND)
                frame += step
                evened += step * random.nextInt(85, 116) / 100
                EvenPoint(frame, evened)
            }
            next = next.copy(evening = points, sections = starts.map { Section(it, random.nextInt(7_000, 15_001)) })
            repeat(random.nextInt(0, 5)) {
                val from = random.nextLong(0, next.numFrames - SECOND)
                val to = from + random.nextLong(1, SECOND)
                next = if (random.nextBoolean()) {
                    next.with(EditKind.Cut, from, to)
                } else {
                    next.with(EditKind.Repeat, from, to, 1, to - from)
                }
            }
            assertDrawnAsPlayed(next)
        }
    }

    @Test
    fun aSplitKeepsTheTempoAndTheOrderOfTheStarts() {
        val track = track(section(6, 8_000)).copy(tempo = 9_000)
        assertEquals(listOf(section(3, 9_000), section(6, 8_000)), track.split(3 * SECOND).sections)
        assertEquals(listOf(section(6, 8_000), section(8, 8_000)), track.split(8 * SECOND).sections)
        for (none in listOf(0L, 6 * SECOND, 10 * SECOND)) {
            assertSame(track, track.split(none))
        }
        val full = track(*Array(MAX_SECTIONS) { Section(it + 1L, 10_000) })
        assertSame(full, full.split(5 * SECOND))
    }

    @Test
    fun eachSectionIsHeardAtItsTempoWhereTheOneBeforeEnds() {
        val track = track(section(4, 8_000), section(8, 12_500))
        assertArrayEquals(
            longArrayOf(0, 0, 4 * SECOND, 4 * SECOND, 8 * SECOND, 9 * SECOND, 10 * SECOND, 106 * SECOND / 10),
            track.speedMap.nodes,
        )
        assertEquals(9 * TICKS, track.ticks(8 * SECOND))
        assertNoGap(track)
        // Odd lengths at odd tempos, which each round; then cut and copied.
        val odd = track(Section(100_001, 9_123), Section(300_007, 10_707)).copy(tempo = 7_001, start = 12_345)
        for (next in listOf(odd, odd.with(EditKind.Cut, 90_001, 110_003), odd.repeated(1, 7), odd.cut(0, 3))) {
            assertNoGap(next)
            assertNoGap(next.withTempo(1, 13_001))
            val nodes = next.speedMap.nodes
            assertEquals(TimeLine.frames(next.ticks(next.numFrames), RATE), nodes.last())
        }
        // Evened too.
        val even = odd.copy(evening = evening)
        assertNoGap(even)
        assertNoGap(even.cut(2, 3))
    }

    @Test
    fun anEvenedTrackIsHeardAtTheTempoOfEachSection() {
        fun frames(vararg seconds: Double) = LongArray(seconds.size) { (seconds[it] * RATE).roundToLong() }
        // From the last point on, at 80%.
        val atAPoint = track(section(5, 8_000)).copy(evening = evening)
        assertArrayEquals(
            frames(0.0, 0.0, 1.0, 1.0, 3.0, 3.2, 5.0, 5.0, 10.0, 11.25), atAPoint.speedMap.nodes,
        )
        // From halfway through the first evened part: its 1.1 s left last 1.375 s, then 1.8 s 2.25 s and 5 s 6.25 s.
        val between = track(section(2, 8_000)).copy(evening = evening)
        assertArrayEquals(
            frames(0.0, 0.0, 1.0, 1.0, 2.0, 2.1, 3.0, 3.475, 5.0, 5.725, 10.0, 11.975), between.speedMap.nodes,
        )
    }

    @Test
    fun aFrameIsFoundAgainFromWhereItIsHeard() {
        val track = track(Section(100_001, 9_123), section(7, 14_999)).copy(tempo = 7_001, evening = evening)
        for (frame in (-2_000L..track.numFrames + 2_000 step 997) + listOf(100_000L, 100_001L, 7 * SECOND)) {
            assertEquals(frame, track.frames(track.ticks(frame)))
        }
        // The evening is the same without the sections.
        assertEquals(track.copy(sections = emptyList()).speedMap.evened(2 * SECOND), track.speedMap.evened(2 * SECOND))
    }

    @Test
    fun theOneTempoThatIsHeardIsInTheNodesIfItIsNotThatOfTheTrack() {
        // The first section is cut away.
        val cut = track(section(4, 8_000)).cut(0, 4)
        assertArrayEquals(longArrayOf(0, 0, 6 * SECOND, 75 * SECOND / 10), cut.speedMap.nodes)
        assertEquals(cut.copy(sections = emptyList(), tempo = 8_000).end, cut.end)
        // Also if it is 100%.
        val recorded = track(section(4)).copy(tempo = 8_000).cut(0, 4)
        assertArrayEquals(longArrayOf(0, 0, 6 * SECOND, 6 * SECOND), recorded.speedMap.nodes)
        // The second one is cut away: the tempo of the track says it all.
        assertArrayEquals(longArrayOf(), track(section(4, 8_000)).cut(4, 10).speedMap.nodes)
    }

    @Test
    fun noPairOfNodesIsOfAFewFrames() {
        // The cut leaves 5 frames of the second section.
        val track = track(section(4, 8_000), section(6, 12_500)).with(EditKind.Cut, 4 * SECOND + 5, 6 * SECOND)
        val sounds = track.speedMap.nodes.filterIndexed { i, _ -> i % 2 == 0 }
        assertEquals(listOf(0L, 4 * SECOND, track.numFrames), sounds)
        assertDrawnAsPlayed(track)
    }

    @Test
    fun aSectionIsKeptToWhatItsEveningAllows() {
        // Alone, 3 s to 5 s may have 77% to 135%, as in SpeedMapTest; 6 s on is as recorded.
        val track = track(section(3), section(6)).copy(evening = evening)
        assertEquals(13_500, track.withTempo(1, 15_000).sections[0].tempo)
        assertEquals(15_000, track.withTempo(2, 15_000).sections[1].tempo)
        assertEquals(7_700, track.withTempo(0, 7_000).tempo)
        assertEquals(7_700, Placing.tempo(track, 7_000))
        // Heard again after the section that follows: all of it counts.
        val copy = track(section(2), section(4)).copy(evening = evening).repeated(1, 3)
        assertEquals(7_700, copy.withTempo(1, 7_000).sections[0].tempo)
    }

    @Test
    fun aSectionIsNoSlowerThanWhatEndsAfter31Minutes() {
        // Sections of 20, 5 and 5 minutes. The other two last 25, so that the second one may last 6: 83.34%.
        val minute = 60 * SECOND
        val track = track(Section(20 * minute, 10_000), Section(25 * minute, 10_000), frames = 30 * minute)
            .copy(start = 0)
        val slow = track.withTempo(1, 7_000)
        assertEquals(8_334, slow.sections[0].tempo)
        assertTrue(slow.end <= TimeLine.LONGEST)
        assertTrue(slow.copy(sections = listOf(slow.sections[0].copy(tempo = 8_333), slow.sections[1])).end
            > TimeLine.LONGEST)
        // There is no room for the first one to get slower at all, and Placing says the same.
        val full = slow.copy(start = TimeLine.LONGEST - slow.end)
        assertEquals(10_000, full.withTempo(0, 7_000).tempo)
        assertEquals(10_000, Placing.tempo(full, 7_000))
    }

    @Test
    fun joiningKeepsTheFirstTempoAsNearAsTheLimitsAllow() {
        assertEquals(listOf(section(6)), track(section(3, 8_000), section(6)).joined(1).sections)
        assertEquals(10_000, track(section(3, 8_000)).joined(1).tempo)
        // The first tempo is more than the evened section that joins it allows.
        val even = track(section(3, 13_000)).copy(tempo = 15_000, evening = evening)
        assertEquals(13_500, even.joined(1).tempo)
        // The first tempo would take the second section past 31 minutes: faster, as far as it must.
        val long = track(section(60, 15_000), frames = 25 * 60 * SECOND).copy(tempo = 7_000)
        val joined = long.joined(1)
        assertTrue(joined.tempo in 8_000..8_100)
        assertTrue(joined.end <= TimeLine.LONGEST)
    }

    @Test
    fun theCopiesOfASlowedSectionStopAtTheEndOfTheTimeLine() {
        // 12 minutes, the second minute at 70%: 18 minutes are free, and a copy of it lasts 86 s, not 60.
        val minute = 60 * SECOND
        val track = track(Section(minute, 7_000), Section(2 * minute, 10_000), frames = 12 * minute)
        val window = OneTrackWindow(track, FrameRange(minute, 2 * minute))
        val tool = RepeatTool(window)
        tool.open()
        tool.setCopies(MAX_COPIES)
        val state = window.state
        assertEquals(13, checkNotNull(state.repeat).most)
        assertTrue(checkNotNull(state.current).end <= TimeLine.LONGEST)
    }

    /** What a tool needs, with one track and [selection] in it. */
    private class OneTrackWindow(track: Track, selection: FrameRange) : ToolWindow {
        override var state = TracksState(
            tracks = listOf(track), currentId = track.id, selection = selection,
            shapes = mapOf(track.id to FloatArray((track.numFrames / 64).toInt() + 1)),
        )

        override fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?) {
            state = state.copy(tracks = changed.map { it.track }, selection = selection, view = view)
        }

        override fun show(state: TracksState) {
            this.state = state
        }

        override fun pause() = Unit
    }
}

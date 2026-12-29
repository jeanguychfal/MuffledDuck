package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.ui.tracks.MarkMove
import com.muffledduck.app.ui.tracks.draggedStart
import com.muffledduck.app.ui.tracks.withHeld
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000
private const val SECOND = TICKS_PER_SECOND.toLong()

private operator fun Piece.contains(frame: Long): Boolean = frame >= recorded && frame < recorded + length

private val TEMPOS = listOf(7_000, 7_500, 10_000, 12_000, 15_000)

/** 0.15 s: how near a start can come to its neighbor. */
private const val GAP = RATE * 15L / 100

/**
 * A held start of a section (ADR 0023): it goes the way of the finger at the tempo before it. On no screen, so it runs
 * without one.
 */
class DraggedStartTest {
    private val recording = Recording("s", File("s.wav"), 1, 10_000)

    /** 10 s at [tempo], split at each of [starts], which have their marks, with the tempo from there on. */
    private fun track(tempo: Int, vararg starts: Pair<Long, Int>, edits: List<Edit> = emptyList()): Track {
        var track = Track(
            1, recording, RATE, 10L * RATE, 2_400, 1f, edits = edits, marks = starts.map { it.first },
        ).withTempo(0, tempo)
        starts.forEachIndexed { i, (start, its) -> track = track.split(start).withTempo(i + 1, its) }
        return track
    }

    /** 2 to 6 s once more, so 4 s is heard twice. */
    private val repeat = listOf(
        Edit(EditKind.Repeat, FrameRange(2L * RATE, 6L * RATE), copies = 1, every = 4L * RATE),
    )

    /** A start that is held: the one at [frame], in the copy [copy] of the pieces of [track]. */
    private class Held(val track: Track, val frame: Long, val copy: Int) {
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        val run: List<Piece>

        init {
            fun runsOn(at: Int) = pieces[at].recorded >= pieces[at - 1].recorded + pieces[at - 1].length
            var first = copy
            while (first > 0 && runsOn(first)) {
                first--
            }
            var last = copy
            while (last < pieces.lastIndex && runsOn(last + 1)) {
                last++
            }
            run = pieces.subList(first, last + 1)
        }

        /** Where [mark] is in the edited sound, in the copy that is held. */
        fun sound(mark: Long): Long {
            val piece = run.first { mark in it }
            return piece.first + mark - piece.recorded
        }

        /** Where the start is heard in the copy that is held, on [of], which has it at [mark]. */
        fun heard(of: Track, mark: Long): Long = of.ticksAt(sound(mark))

        /** [track] as released with the start at [mark]. */
        fun released(mark: Long): Track = track.copy(
            marks = (track.marks - frame + mark).sorted(),
            sections = track.sections.map { if (it.start == frame) it.copy(start = mark) else it },
        )

        /** The finger goes by [by] from where the start is drawn; what is drawn is what is released. */
        fun drag(by: Long): HeardMark {
            val drag = track.draggedStart(frame, heard(track, frame), heard(track, frame) + by)
            val case = "$frame in copy $copy by $by, ${track.edits}, ${track.sections}, ${track.evening}"
            assertTrue("$case: out of the copy that is held, ${drag.mark}", run.any { drag.mark in it })
            assertEquals("$case: released elsewhere", drag.mark, track.movedMark(frame, drag.mark))
            val state = TracksState(listOf(track), currentId = 1, tool = Tool.Tempo)
            val drawn = withHeld(state, MarkMove(1, frame, drag.mark, drag.ticks)).tracks.single()
            assertEquals("$case: drawn", released(drag.mark), drawn)
            assertEquals("$case: the dotted line", heard(drawn, drag.mark), drag.ticks)
            return drag
        }

        /** The start released at [mark], held again in the same copy. */
        fun again(mark: Long) = Held(released(mark), mark, copy)

        /** The finger's way that takes this start to [mark] of the recording: that at the tempo before it. */
        fun wayTo(mark: Long): Long {
            val before = track.copy(sections = track.sections.filter { it.start != frame })
            return before.ticksAt(sound(mark)) - before.ticksAt(sound(frame))
        }
    }

    private fun copiesOf(track: Track, frame: Long): List<Int> {
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        return pieces.indices.filter { frame in pieces[it] }
    }

    // The case of the review: what the start gains in the second copy, it loses in the first one.
    @Test
    fun aStartHeldInEitherCopyGoesTheWayOfTheFingerAtTheTempoBeforeIt() {
        val track = track(15_000, 4L * RATE to 7_500, edits = repeat)
        for (copy in copiesOf(track, 4L * RATE)) {
            for (by in listOf(-SECOND / 100, SECOND / 100)) {
                val drag = Held(track, 4L * RATE, copy).drag(by)
                val expected = 4.0 * RATE + by.toDouble() / SECOND * RATE * 1.5
                assertEquals("copy $copy by $by", expected, drag.mark.toDouble(), 2.0)
            }
        }
    }

    @Test
    fun aHeldStartStopsBesideTheStartsAroundIt() {
        val track = track(10_000, 3L * RATE to 9_000, 5L * RATE to 8_000, 7L * RATE to 9_000)
        val held = Held(track, 5L * RATE, 0)
        assertEquals(7L * RATE - GAP, held.drag(5 * SECOND).mark)
        assertEquals(3L * RATE + GAP, held.drag(-5 * SECOND).mark)
        assertEquals(GAP, Held(track, 3L * RATE, 0).drag(-5 * SECOND).mark)
    }

    @Test
    fun aHeldStartNeverLeapsAndComesBack() {
        val random = Random(21)
        var later = 0
        repeat(200) { case ->
            val held = any(random)
            if (held.copy != copiesOf(held.track, held.frame).first()) {
                later++
            }
            // The finger there and back, 10 ms at a time.
            var last = held.drag(-SECOND).mark
            for (step in -99..100) {
                val mark = held.drag(step * SECOND / 100).mark
                assertTrue("case $case at $step: back from $last to $mark", mark >= last)
                val leap = held.sound(mark) - held.sound(last)
                assertTrue("case $case at $step: a leap of $leap", leap <= RATE / 20)
                last = mark
            }
            // Released far off, it can be taken back.
            val far = held.drag(random.nextLong(-2 * SECOND, 2 * SECOND)).mark
            val off = held.again(far)
            assertEquals("case $case: from $far", held.frame.toDouble(), off.drag(off.wayTo(held.frame)).mark.toDouble(), 2.0)
            // Step by step, as spoken: as many back as there were.
            for (way in listOf(-SECOND / 100, SECOND / 100)) {
                var now = held
                var steps = 0
                while (steps < 30) {
                    val mark = now.drag(way).mark
                    // At a limit, where a longer way takes it no farther, the last step is a short one.
                    if (mark == now.drag(2 * way).mark) {
                        break
                    }
                    now = now.again(mark)
                    steps++
                }
                repeat(steps) { now = now.again(now.drag(-way).mark) }
                assertEquals("case $case: $steps steps of $way", held.frame.toDouble(), now.frame.toDouble(), RATE / 100.0)
            }
        }
        assertTrue("in a later copy $later", later > 15)
    }

    // Where nothing that is heard before the held copy changes: in the first copy above all.
    @Test
    fun aHeldStartStaysUnderTheFingerWhereNothingBeforeItChanges() {
        val random = Random(8)
        var cases = 0
        var evened = 0
        while (cases < 1_500) {
            val held = any(random)
            val track = held.track
            val i = track.sections.indexOfFirst { it.start == held.frame }
            val from = maxOf((track.sections.getOrNull(i - 1)?.start ?: 0) + GAP, held.run.first().recorded)
            val end = minOf(
                track.sections.getOrNull(i + 1)?.let { it.start - GAP } ?: (track.recordedFrames - RATE / 10),
                held.run.last().let { it.recorded + it.length },
            )
            val mark = if (from < end) random.nextLong(from, end) else continue
            val changed = minOf(mark, held.frame)..maxOf(mark, held.frame)
            val before = held.pieces.take(held.copy)
            // A place where the start can get to: not one beside another mark, or past it.
            if (held.run.none { mark in it } || track.movedMark(held.frame, mark, held.run) != mark ||
                before.any { it.recorded <= changed.last && it.recorded + it.length > changed.first }
            ) {
                continue
            }
            // The map joins a part under 0.05 s to its neighbor: so near to a point of the evening, no start is exact.
            val nodes = held.released(mark).speedMap.nodes
            val at = held.sound(mark)
            val joined = track.sections[i].tempo != (track.sections.getOrNull(i - 1)?.tempo ?: track.tempo) &&
                nodes.isNotEmpty() && nodes.indices.step(2).none { nodes[it] == at }
            if (joined) {
                continue
            }
            cases++
            if (track.evening.isNotEmpty()) {
                evened++
            }
            // The finger goes to where the start is heard once it is at [mark].
            val to = held.heard(held.released(mark), mark)
            val drag = held.drag(to - held.heard(track, held.frame))
            val case = "case $cases: ${held.frame} to $mark, ${track.edits}, ${track.sections}, ${track.evening}"
            // Each map rounds to frames, and a frame of the recording is heard over up to 1.43: 0.06 ms in all.
            assertEquals("$case: the finger", to.toDouble(), drag.ticks.toDouble(), 3.0 * SECOND / RATE)
        }
        assertTrue("evened $evened", evened > 500)
    }

    /** A start held in a track with a repeat, a cut, evening and splits, as it happens. */
    private fun any(random: Random): Held {
        fun second(tenths: Int) = tenths * RATE.toLong() / 10
        while (true) {
            val edits = mutableListOf<Edit>()
            if (random.nextInt(4) > 0) {
                val first = random.nextInt(0, 60)
                val length = random.nextInt(10, 40)
                val every = second(length + random.nextInt(0, 5))
                val range = FrameRange(second(first), second(first + length))
                edits += Edit(EditKind.Repeat, range, copies = random.nextInt(1, 3), every = every)
            }
            if (random.nextBoolean()) {
                val first = random.nextInt(0, 80)
                edits += Edit(EditKind.Cut, FrameRange(second(first), second(first + random.nextInt(1, 15))))
            }
            lengthAfter(10L * RATE, edits) ?: continue
            val starts = (1..random.nextInt(1, 4)).map { second(2 * random.nextInt(3, 47)) }.distinct().sorted()
            val evening = if (random.nextBoolean()) {
                emptyList()
            } else {
                val middle = random.nextInt(30, 70)
                listOf(
                    EvenPoint(0, 0),
                    EvenPoint(second(middle), second(middle + random.nextInt(-5, 6))),
                    EvenPoint(second(90), second(90)),
                )
            }
            val sections = starts.map { it to TEMPOS.random(random) }.toTypedArray()
            val track = track(TEMPOS.random(random), *sections, edits = edits).copy(evening = evening)
            val frame = starts.random(random)
            val copy = copiesOf(track, frame).randomOrNull(random) ?: continue
            val held = Held(track, frame, copy)
            // Two copies can be heard at one place, after a cut: then either is the one that is held.
            val same = copiesOf(track, frame).count {
                Held(track, frame, it).heard(track, frame) == held.heard(track, frame)
            }
            if (same == 1) {
                return held
            }
        }
    }
}

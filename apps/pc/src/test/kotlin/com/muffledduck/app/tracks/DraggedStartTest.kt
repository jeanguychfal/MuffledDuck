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
import kotlin.math.sign
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000
private const val SECOND = TICKS_PER_SECOND.toLong()

private operator fun Piece.contains(frame: Long): Boolean = frame >= recorded && frame < recorded + length

/** A start of a section held in a copy of a repeated part (ADR 0023). On no screen, so it runs without one. */
class DraggedStartTest {
    private val recording = Recording("s", File("s.wav"), 1, 10_000)

    /** 10 s, 2 to 6 s once more, so 4 s is heard twice; a section from 4 s on, with its mark. */
    private fun repeated(before: Int, after: Int): Track {
        val repeat = Edit(EditKind.Repeat, FrameRange(2L * RATE, 6L * RATE), copies = 1, every = 4L * RATE)
        return Track(
            1, recording, RATE, 10L * RATE, 2_400, 1f, edits = listOf(repeat), tempo = before,
            sections = listOf(Section(0, before), Section(4L * RATE, after)), marks = listOf(4L * RATE),
        )
    }

    /** Where [frame] of the recording is heard, in the order of the sound. */
    private fun Track.copies(frame: Long): List<Long> =
        EditedTime.pieces(recordedFrames, edits).filter { frame in it }.map { ticksAt(it.first + frame - it.recorded) }

    /** What is drawn while the start is held: the dotted line at the start, where the released track has it. */
    private fun Track.drawn(frame: Long, drag: HeardMark): Track {
        val state = TracksState(listOf(this), currentId = 1, tool = Tool.Tempo)
        val held = withHeld(state, MarkMove(1, frame, drag.mark, drag.ticks)).tracks.single()
        assertTrue("the dotted line is on a copy of the start", held.copies(drag.mark).any { it == drag.ticks })
        return held
    }

    // The case of the review: what the start gains in the second copy, it loses in the first one.
    @Test
    fun aStartHeldInEitherCopyGoesTheWayOfTheFingerAtTheTempoBeforeIt() {
        val track = repeated(15_000, 7_500)
        for (from in track.copies(4L * RATE)) {
            for (by in listOf(-SECOND / 100, SECOND / 100)) {
                val drag = track.draggedStart(4L * RATE, from, from + by)
                val expected = 4.0 * RATE + by.toDouble() / SECOND * RATE * 1.5
                assertEquals("from $from by $by", expected, drag.mark.toDouble(), 2.0)
                track.drawn(4L * RATE, drag)
            }
        }
    }

    @Test
    fun aStartHeldInASecondCopyStaysUnderTheFinger() {
        for (tempos in listOf(10_000 to 7_500, 7_500 to 15_000)) {
            val track = repeated(tempos.first, tempos.second)
            for (from in track.copies(4L * RATE)) {
                for (by in listOf(-SECOND / 5, SECOND / 5)) {
                    val drag = track.draggedStart(4L * RATE, from, from + by)
                    assertEquals("$tempos by $by", (from + by).toDouble(), drag.ticks.toDouble(), SECOND / 1000.0)
                    track.drawn(4L * RATE, drag)
                }
            }
        }
    }

    @Test
    fun aHeldStartFollowsTheFingerOrStopsAtItsLimitAndStaysInItsPlace() {
        val random = Random(21)
        var held = 0
        var followed = 0
        var again = 0
        while (held < 1_500) {
            val track = any(random) ?: continue
            val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
            val i = random.nextInt(1, track.sections.size)
            val frame = track.sections[i].start
            val copies = pieces.indices.filter { frame in pieces[it] }
            if (copies.isEmpty()) {
                continue
            }
            held++
            val copy = copies.random(random)
            fun ticks(t: Track, mark: Long, p: Piece) = t.ticksAt(p.first + mark - p.recorded)
            val from = ticks(track, frame, pieces[copy])
            // Two copies can be heard at one place, after a cut: then either is the one that is held.
            if (copies.count { ticks(track, frame, pieces[it]) == from } > 1) {
                continue
            }
            val by = random.nextLong(-2 * SECOND, 2 * SECOND)
            if (by == 0L) {
                continue
            }
            var first = copy
            while (first > 0 && pieces[first].recorded >= pieces[first - 1].recorded + pieces[first - 1].length) {
                first--
            }
            var last = copy
            while (last < pieces.lastIndex && pieces[last + 1].recorded >= pieces[last].recorded + pieces[last].length) {
                last++
            }
            val run = pieces.subList(first, last + 1)

            val drag = track.draggedStart(frame, from, from + by)

            val case = "case $held: $frame by $by, ${track.edits}, ${track.sections}, ${track.evening}"
            assertTrue("$case: the other way", if (by > 0) drag.mark >= frame else drag.mark <= frame)
            val piece = run.firstOrNull { drag.mark in it }
            assertTrue("$case: out of the copy that is held, ${drag.mark}", piece != null)
            val moved = track.drawn(frame, drag)
            assertEquals("$case: drawn", ticks(moved, drag.mark, piece!!), drag.ticks)
            if (copy != copies.first()) {
                again++
            }
            val end = if (by > 0) run.last().let { it.recorded + it.length - 1 } else run.first().recorded
            val follows = abs(drag.ticks - from - by) <= SECOND / 1000
            // The map joins a part under 0.05 s to its neighbor, so so near to the end a start is heard by leaps.
            val atLimit = abs(drag.mark - track.movedMark(frame, end, run)) <= RATE / 20
            // No copy before it, or a tempo before that is the slower one: the finger can be followed.
            val canFollow = track.sections[i - 1].tempo <= track.sections[i].tempo ||
                pieces.take(copy).none { frame in it || drag.mark in it }
            // The finger is where nothing is heard, as in the silence between two copies: between two frames.
            fun there(mark: Long): Long {
                val sections = track.sections.mapIndexed { at, it -> if (at == i) it.copy(start = mark) else it }
                return ticks(track.copy(sections = sections), mark, run.first { mark in it })
            }
            // The frames of the recording that are heard next to it, across a cut too.
            val next = listOfNotNull(
                run.mapNotNull { if (it.recorded < drag.mark) minOf(drag.mark, it.recorded + it.length) - 1 else null }
                    .maxOrNull(),
                run.mapNotNull { if (it.recorded + it.length > drag.mark + 1) maxOf(drag.mark + 1, it.recorded) else null }
                    .minOrNull(),
            )
            val between = next.any { (there(it) - from - by).sign * (drag.ticks - from - by).sign < 0 }
            if (follows) {
                followed++
            } else if (canFollow) {
                assertTrue("$case: at ${drag.ticks} and not ${from + by}, ${drag.mark}", atLimit || between)
            } else if (!atLimit) {
                // What it gains here it loses in the copies before: it goes on at the tempo before it.
                val before = track.copy(sections = track.sections.filterIndexed { at, _ -> at != i })
                val own = run.first { frame in it }
                val sound = before.frameAt(ticks(before, frame, run.first { frame in it }) + by)
                val there = track.movedMark(frame, recordedIn(run, sound), run)
                assertEquals("$case: at the tempo before", there.toDouble(), drag.mark.toDouble(), 2.0)
            }
        }
        assertTrue("followed $followed of $held", followed > held / 3)
        assertTrue("in a later copy $again of $held", again > held / 10)
    }

    /** A track with a repeat, a cut, evening and sections, as it happens; null: the edits are out of the sound. */
    private fun any(random: Random): Track? {
        fun second(tenths: Int) = tenths * RATE.toLong() / 10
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
        lengthAfter(10L * RATE, edits) ?: return null
        val starts = (1..random.nextInt(1, 4)).map { second(2 * random.nextInt(3, 47)) }.distinct().sorted()
        val tempos = listOf(7_000, 7_500, 10_000, 12_000, 15_000)
        val sections = (listOf(0L) + starts).map { Section(it, tempos.random(random)) }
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
        return Track(
            1, recording, RATE, 10L * RATE, 2_400, 1f, edits = edits, tempo = sections.first().tempo,
            sections = sections, marks = starts, evening = evening,
        )
    }
}

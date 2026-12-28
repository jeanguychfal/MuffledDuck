package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RECORDED = 480_000L

private fun trim(first: Long, end: Long) = Edit(EditKind.Trim, FrameRange(first, end))

private fun cut(first: Long, end: Long) = Edit(EditKind.Cut, FrameRange(first, end))

private fun fadeIn(first: Long, end: Long) = Edit(EditKind.FadeIn, FrameRange(first, end))

private fun fadeOut(first: Long, end: Long) = Edit(EditKind.FadeOut, FrameRange(first, end))

private fun repeat(first: Long, end: Long, copies: Int, every: Long = end - first) =
    Edit(EditKind.Repeat, FrameRange(first, end), copies, every)

/** In [samples], a frame of silence between copies. */
private const val SILENCE = -1L

class EditedTimeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun pieces(vararg edits: Edit) = EditedTime.pieces(RECORDED, edits.toList())

    @Test
    fun withoutEditsOnePieceIsTheWholeRecording() {
        assertEquals(listOf(Piece(0, 0, RECORDED)), pieces())
    }

    @Test
    fun trimKeepsAPartAndMovesItToTheStart() {
        assertEquals(listOf(Piece(10_000, 0, 20_000)), pieces(trim(10_000, 30_000)))
    }

    @Test
    fun cutSplitsAPieceAndShiftsWhatFollows() {
        assertEquals(
            listOf(Piece(0, 0, 10_000), Piece(30_000, 10_000, RECORDED - 30_000)),
            pieces(cut(10_000, 30_000)),
        )
        assertEquals("at the start", listOf(Piece(30_000, 0, RECORDED - 30_000)), pieces(cut(0, 30_000)))
        assertEquals("at the end", listOf(Piece(0, 0, 400_000)), pieces(cut(400_000, RECORDED)))
    }

    @Test
    fun fadesChangeNothing() {
        assertEquals(pieces(), pieces(fadeIn(0, 10_000), fadeOut(20_000, 40_000)))
    }

    @Test
    fun editsApplyToTheSoundThatTheOnesBeforeLeave() {
        // Cut across the joint of a cut, then trim into both sides of it.
        assertEquals(
            listOf(Piece(0, 0, 5_000), Piece(35_000, 5_000, RECORDED - 35_000)),
            pieces(cut(10_000, 30_000), cut(5_000, 15_000)),
        )
        assertEquals(
            listOf(Piece(8_000, 0, 2_000), Piece(30_000, 2_000, 4_000)),
            pieces(cut(10_000, 30_000), trim(8_000, 14_000)),
        )
    }

    /** The frames of the recording that are left, one for each sample of the edited sound, edit by edit. */
    private fun samples(edits: List<Edit>): List<Long> = edits.fold((0 until RECORDED).toList()) { sound, edit ->
        val first = edit.range.first.toInt()
        val end = edit.range.end.toInt()
        when (edit.kind) {
            EditKind.Trim -> sound.subList(first, end)
            EditKind.Cut -> sound.subList(0, first) + sound.subList(end, sound.size)
            EditKind.FadeIn, EditKind.FadeOut, EditKind.Volume -> sound
            EditKind.Repeat -> {
                val part = sound.subList(first, end)
                val gap = List(edit.every.toInt() - part.size) { SILENCE }
                sound.subList(0, end) + (1..edit.copies).flatMap { gap + part } + sound.subList(end, sound.size)
            }
        }
    }

    @Test
    fun aRepeatGivesThePartOnceForEachCopyAndMovesTheRest() {
        assertEquals(
            listOf(
                Piece(0, 0, 30_000),
                Piece(10_000, 30_000, 20_000),
                Piece(10_000, 50_000, 20_000),
                Piece(30_000, 70_000, RECORDED - 30_000),
            ),
            pieces(repeat(10_000, 30_000, copies = 2)),
        )
    }

    @Test
    fun theSilenceBetweenCopiesIsNoPiece() {
        assertEquals(
            listOf(Piece(0, 0, 30_000), Piece(10_000, 35_000, 20_000), Piece(30_000, 55_000, RECORDED - 30_000)),
            pieces(repeat(10_000, 30_000, copies = 1, every = 25_000)),
        )
    }

    @Test
    fun aRepeatOfACopyAndACutAcrossAJointCountTheCopies() {
        val edits = arrayOf(repeat(10_000, 30_000, copies = 1), cut(20_000, 40_000), repeat(0, 20_000, copies = 1))
        assertEquals(
            listOf(
                Piece(0, 0, 20_000), Piece(0, 20_000, 20_000), Piece(20_000, 40_000, 10_000),
                Piece(30_000, 50_000, RECORDED - 30_000),
            ),
            pieces(*edits),
        )
    }

    @Test
    fun thePiecesHaveTheSamplesOfRandomEditsWithRepeats() {
        val random = Random(8)
        repeat(30) { run ->
            var sound = (0 until RECORDED).toList()
            val edits = mutableListOf<Edit>()
            for (step in 0 until 6) {
                val first = random.nextInt(sound.size - 3_000).toLong()
                val end = first + 2_400 + random.nextInt(minOf(60_000, sound.size - first.toInt() - 2_400))
                val edit = when (random.nextInt(3)) {
                    0 -> cut(first, end)
                    else -> repeat(first, end, 1 + random.nextInt(3), end - first + random.nextInt(2) * 500)
                }
                edits.add(edit)
                sound = samples(edits)
                val pieces = EditedTime.pieces(RECORDED, edits)
                val drawn = MutableList(sound.size) { SILENCE }
                for (piece in pieces) {
                    for (i in 0 until piece.length) {
                        drawn[(piece.first + i).toInt()] = piece.recorded + i
                    }
                }
                assertEquals("run $run after $edits", sound, drawn)
                assertEquals("in order", pieces.map { it.first }.sorted(), pieces.map { it.first })
                assertEquals("run $run", sound.size.toLong(), lengthAfter(RECORDED, edits))
            }
        }
    }

    @Test
    fun thePiecesHaveTheLengthsAndSamplesOfTheEngineForTenMixedEdits() {
        val edits = listOf(
            fadeIn(0, 20_000), cut(50_000, 90_000), trim(10_000, 400_000), cut(0, 7_000), fadeOut(300_000, 383_000),
            cut(40_000, 100_000), cut(20_000, 60_000), trim(2_500, 220_000), cut(200_000, 217_500), cut(100, 2_600),
        )
        val file = folder.newFile("take.wav")
        val engine = FakeTrackEngine(numFrames = RECORDED)
        for (count in 0..edits.size) {
            val done = edits.take(count)
            val pieces = EditedTime.pieces(RECORDED, done)
            val length = engine.read(File(file.path), done)!!.numFrames
            assertEquals("after $count", length, pieces.sumOf { it.length })
            // Each starts where the one before ends.
            assertEquals("after $count", pieces.runningFold(0L) { at, piece -> at + piece.length }.dropLast(1),
                pieces.map { it.first })
            val left = pieces.flatMap { piece -> (piece.recorded until piece.recorded + piece.length).toList() }
            assertEquals("after $count", samples(done), left)
        }
    }
}

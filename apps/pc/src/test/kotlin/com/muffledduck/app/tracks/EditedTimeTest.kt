package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeTrackEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RECORDED = 480_000L

private fun trim(first: Long, end: Long) = Edit(EditKind.Trim, FrameRange(first, end))

private fun cut(first: Long, end: Long) = Edit(EditKind.Cut, FrameRange(first, end))

private fun fadeIn(first: Long, end: Long) = Edit(EditKind.FadeIn, FrameRange(first, end))

private fun fadeOut(first: Long, end: Long) = Edit(EditKind.FadeOut, FrameRange(first, end))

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
            EditKind.FadeIn, EditKind.FadeOut -> sound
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

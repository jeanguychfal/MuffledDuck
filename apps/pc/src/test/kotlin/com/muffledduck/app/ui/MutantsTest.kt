package com.muffledduck.app.ui

import com.muffledduck.app.ui.tracks.mutant
import org.junit.Test
import org.junit.runner.JUnitCore

/** Temporary: each mutant in turn against the tests of the notes view. */
class MutantsTest {
    @Test
    fun mutants() {
        val names = listOf("counted from the touch", "no 16 dp minimum", "any drag on a bar moves", "switch off also catches bars", "no reach above and below", "rows not held", "bars not kept", "dragged note not chosen first", "moved although a take started", "a move of 0 is sent", "dragged note not redrawn", "no dragged(null) at the end", "line not in the track tuning", "no dot", "original not hollow", "rows of the key not told apart", "every row named", "second finger keeps the chosen note", "a taken touch is a release", "switch off not dimmed", "choose with the switch off", "end of a note is in it", "no limit", "no shortest selection", "no snap", "tap on a bar is a plain tap", "a tap after a drag", "bars not clipped to the margins", "chosen not colored", "line point everywhere")
        for ((i, name) in names.withIndex()) {
            mutant = i + 1
            val result = JUnitCore.runClasses(TrackNotesTest::class.java)
            val failed = result.failures.map { it.description.methodName }.filter { it != "picturesOfTheNotes" }
            println("MUTANT ${i + 1} $name | ${failed.size} of ${result.runCount}: ${failed.take(4)}")
        }
        mutant = 0
    }
}

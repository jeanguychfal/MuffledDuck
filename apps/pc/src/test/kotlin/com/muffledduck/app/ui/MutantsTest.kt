package com.muffledduck.app.ui

import com.muffledduck.app.ui.tracks.mutant
import org.junit.Test
import org.junit.runner.JUnitCore

/** Temporary: each mutant in turn against the tests of the notes view. */
class MutantsTest {
    @Test
    fun mutants() {
        val names = listOf("moved although a take started", "bars not clipped to the margins")
        for ((i, name) in names.withIndex()) {
            mutant = i + 1
            val result = JUnitCore.runClasses(TrackNotesTest::class.java)
            val failed = result.failures.map { it.description.methodName }.filter { it != "picturesOfTheNotes" }
            println("MUTANT ${i + 1} $name | ${failed.size} of ${result.runCount}: ${failed.take(4)}")
        }
        mutant = 0
    }
}

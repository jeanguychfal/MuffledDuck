package com.muffledduck.app.pc

import java.io.File
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LogFileTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun lines(name: String) = File(temporary.root, "data/$name").readLines()

    @Test
    fun keepsThisRunAndTheOneBefore() {
        val folder = File(temporary.root, "data")
        LogFile(folder).write("first")
        LogFile(folder).write("second")
        assertTrue(lines("muffledduck.log").single().endsWith(" second"))
        assertTrue(lines("muffledduck.previous.log").single().endsWith(" first"))
        LogFile(folder).write("third")
        assertTrue(lines("muffledduck.previous.log").single().endsWith(" second"))
        assertEquals(2, folder.list()!!.size)
    }

    @Test
    fun linesFromSeveralThreadsStayWhole() {
        val log = LogFile(File(temporary.root, "data"))
        val threads = List(4) { thread { repeat(100) { log.write("line of some length") } } }
        threads.forEach { it.join() }
        val written = lines("muffledduck.log")
        assertEquals(400, written.size)
        assertTrue(written.all { it.endsWith(" line of some length") })
    }

    @Test
    fun aFolderThatCannotBeMadeLosesTheLinesWithoutThrowing() {
        val taken = temporary.newFile("taken")
        LogFile(taken).write("nowhere")
        assertFalse(File(taken, "muffledduck.log").exists())
    }
}

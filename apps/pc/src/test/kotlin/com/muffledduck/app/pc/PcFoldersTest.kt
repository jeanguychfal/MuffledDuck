package com.muffledduck.app.pc

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcFoldersTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val home = File("home")

    @Test
    fun onWindowsTheDataIsInLocalAppDataAndTheTakesInTheMusicFolderOfTheSystem() {
        val folders = pcDirectories(null, windows = true, localAppData = "local", home = home) { "moved/Ma musique été" }
        assertEquals(File("local", "MuffledDuck"), folders.data)
        assertEquals(File("moved/Ma musique été", "MuffledDuck"), folders.recordings)
        assertEquals(folders.data, pcDataFolder(null, windows = true, localAppData = "local", home = home))
    }

    @Test
    fun withoutAnAnswerFromTheSystemTheUsualFolders() {
        val windows = pcDirectories(null, windows = true, localAppData = null, home = home) { null }
        assertEquals(File(home, "AppData/Local/MuffledDuck"), windows.data)
        assertEquals(File(home, "Music/MuffledDuck"), windows.recordings)
        val linux = pcDirectories(null, windows = false, localAppData = null, home = home) { null }
        assertEquals(File(home, ".local/share/MuffledDuck"), linux.data)
    }

    @Test
    fun aReplacementHoldsBothAndTheSystemIsNotAsked() {
        val folders = pcDirectories(File("été"), musicFolder = { throw AssertionError("asked") })
        assertEquals(File("été").absoluteFile, folders.data)
        assertEquals(File(File("été").absoluteFile, "recordings"), folders.recordings)
        assertFalse("nothing is created", folders.data.exists())
    }

    @Test
    fun aWrappedFailureIsPlacedWhereItBegan() {
        val cause = IllegalStateException()
        cause.stackTrace = arrayOf(StackTraceElement("com.muffledduck.app.pc.PcApp", "start", "PcApp.kt", 7))
        val line = describeFailure("cannot start", java.lang.reflect.InvocationTargetException(cause))
        assertEquals(
            "cannot start: InvocationTargetException, caused by IllegalStateException at " +
                "com.muffledduck.app.pc.PcApp.start:7",
            line,
        )
    }

    @Test
    fun aFailureIsDescribedWithoutItsMessages() {
        val failure = IllegalStateException("Répétition.wav", IOException("/home/someone/Music"))
        val line = describeFailure("not caught", failure)
        assertTrue(line, line.startsWith("not caught: IllegalStateException, caused by IOException at "))
        assertTrue(line, "PcFoldersTest" in line)
        assertFalse(line, "Répétition" in line || "someone" in line)
    }
}

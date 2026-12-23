package com.muffledduck.app.pc

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcOptionsTest {
    private fun parse(vararg args: String) = PcOptions.parse(arrayOf(*args))

    @Test
    fun withoutArgumentsNothingIsAsked() {
        val options = parse()
        assertNull(options.tool)
        assertNull(options.testToneHz)
        assertNull(options.data)
        assertNull(options.report)
        assertFalse(options.record)
        assertEquals(12, options.seconds)
        assertEquals(emptyList<String>(), options.problems)
    }

    @Test
    fun everyArgumentIsRead() {
        val options = parse(
            "--tool", "spectrum", "--test-tone", "440", "--record", "--data", "C:\\a folder", "--report", "out",
            "--seconds", "5",
        )
        assertEquals("spectrum", options.tool)
        assertEquals(440f, options.testToneHz)
        assertEquals(File("C:\\a folder"), options.data)
        assertEquals(File("out"), options.report)
        assertTrue(options.record)
        assertEquals(5, options.seconds)
        assertEquals(emptyList<String>(), options.problems)
    }

    @Test
    fun whatCannotBeUsedIsSkippedAndToldWithoutWhatWasTyped() {
        val options = parse("C:\\secret.wav", "--test-tone", "loud", "--seconds", "0", "--tool", "piano", "--data")
        assertEquals("piano", options.tool)
        assertNull(options.testToneHz)
        assertNull(options.data)
        assertEquals(12, options.seconds)
        assertEquals(4, options.problems.size)
        assertTrue(options.problems.toString(), options.problems.none { "secret" in it || "loud" in it })
    }

    private fun directories(
        replacement: File? = null,
        windows: Boolean,
        localAppData: String? = null,
        music: String? = null,
    ) = pcDirectories(replacement, windows, localAppData, home = File("/home/x"), musicFolder = { music })

    @Test
    fun onWindowsTheDataIsInLocalAppDataAndTheTakesInTheMusicFolder() {
        val found = directories(windows = true, localAppData = "/local", music = "/moved/Música")
        assertEquals(File("/local/MuffledDuck"), found.data)
        assertEquals(File("/moved/Música/MuffledDuck"), found.recordings)
        assertEquals(File("/home/x/AppData/Local/MuffledDuck"), directories(windows = true).data)
    }

    @Test
    fun onLinuxTheyAreInTheHomeFolder() {
        val found = directories(windows = false, localAppData = "/local")
        assertEquals(File("/home/x/.local/share/MuffledDuck"), found.data)
        assertEquals(File("/home/x/Music/MuffledDuck"), found.recordings)
    }

    @Test
    fun aGivenFolderReplacesBoth() {
        val folder = File("given").absoluteFile
        val found = directories(File("given"), windows = true, localAppData = "/local", music = "/music")
        assertEquals(folder, found.data)
        assertEquals(File(folder, "recordings"), found.recordings)
    }
}

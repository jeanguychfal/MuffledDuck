package com.muffledduck.app.projects

import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    private val reserved = listOf("CON", "PRN", "AUX", "NUL") + (0..9).flatMap { listOf("COM$it", "LPT$it") }

    @Test
    fun aReservedNameIsRefusedInAnyCaseAndBeforeADot() {
        for (name in reserved) {
            for (typed in listOf(name, name.lowercase(), " $name ", "$name.txt", "${name.lowercase()}.a.b", "$name .x", "$name.wav")) {
                assertEquals(typed, NameProblem.Reserved, FileNames.problem(typed, emptyList()))
            }
        }
        for (typed in listOf("CONcert", "Lpt10", "COM", "a.CON", "my nul", "NULL")) {
            assertEquals(typed, null, FileNames.problem(typed, emptyList()))
        }
    }

    @Test
    fun theConsoleAndSuperscriptNamesAreReservedToo() {
        val more = listOf("CONIN$", "CONOUT$") +
            listOf("\u00b9", "\u00b2", "\u00b3").flatMap { listOf("COM$it", "LPT$it") }
        for (name in more) {
            for (typed in listOf(name, name.lowercase(), "$name.txt")) {
                assertEquals(typed, NameProblem.Reserved, FileNames.problem(typed, emptyList()))
            }
            assertFalse(name, FileNames.isPlain("$name.wav"))
            assertEquals("${name}_.wav", FileNames.forSound(name, emptyList()))
        }
    }

    @Test
    fun aFolderThatWindowsTakesForAnotherIsNoSegment() {
        for (name in listOf("Jam.", "Jam ", "CON", "con", "COM1", "LPT\u00b2", "conin$")) {
            assertFalse("'$name'", FileNames.isSegment(name))
        }
        // Every name that the app lets a project have is one; so is a folder that Windows 11 allows.
        for (name in listOf("Jam", "Jam (2)", "a. b", "CONcert", "con.x", "guitar_E2", "x".repeat(60))) {
            assertTrue("'$name'", FileNames.isSegment(name))
        }
    }

    @Test
    fun recordingsKeepTheirRules() {
        assertEquals(null, RecordingNames.problem("CON", emptyList()))
    }

    @Test
    fun theRulesOfARecordingHoldForAProject() {
        assertEquals(NameProblem.Empty, FileNames.problem("  ", emptyList()))
        for (typed in listOf("..", ".", "../x", "a/b", "a\\b", "C:x", "a?", ".hidden", "end.", "a\tb", "a\nb", "a\u0000b")) {
            assertEquals(typed, NameProblem.Forbidden, FileNames.problem(typed, emptyList()))
        }
        assertEquals(NameProblem.AlreadyUsed, FileNames.problem("jam", listOf("Jam")))
        assertEquals(null, FileNames.problem("Jam (2)", listOf("Jam")))
    }

    @Test
    fun theFileOfASoundHasItsName() {
        assertEquals("guitar_E2.wav", FileNames.forSound("guitar_E2", emptyList()))
        assertEquals("a-b-c-d.wav", FileNames.forSound("a/b:c\td", emptyList()))
        assertEquals("--x-.wav", FileNames.forSound("\"<x>", emptyList()))
        assertEquals("CON_.wav", FileNames.forSound("CON", emptyList()))
        assertEquals("nul_.txt.wav", FileNames.forSound("nul.txt", emptyList()))
        assertEquals("-x.wav", FileNames.forSound("../x", emptyList()))
        assertEquals("a.wav", FileNames.forSound("  ..a.. ", emptyList()))
        assertEquals("sound.wav", FileNames.forSound(" . ", emptyList()))
    }

    @Test
    fun theFileOfASoundIsFreeIgnoringCase() {
        val taken = listOf("Sax Solo.wav", "sax solo (2).WAV", "project.muffledduck", "drums")
        assertEquals("sax solo (3).wav", FileNames.forSound("sax solo", taken))
        assertEquals("drums.wav", FileNames.forSound("drums", taken))
        assertEquals("voice (2).wav", FileNames.forSound("voice", listOf("voice.wav")))
    }

    @Test
    fun theFileOfASoundHas60CharactersAtMost() {
        val long = "a".repeat(200)
        assertEquals("a".repeat(60) + ".wav", FileNames.forSound(long, emptyList()))
        assertEquals("a".repeat(60) + " (2).wav", FileNames.forSound(long, listOf("a".repeat(60) + ".wav")))
        // No character is cut in two, and the cut leaves no space or dot at the end.
        assertEquals("a".repeat(59) + ".wav", FileNames.forSound("a".repeat(59) + "\uD83C\uDFB7", emptyList()))
        assertEquals("a".repeat(59) + ".wav", FileNames.forSound("a".repeat(59) + ". b", emptyList()))
        val reservedLong = FileNames.forSound("CON." + "b".repeat(100), emptyList())
        assertEquals("CON_." + "b".repeat(55) + ".wav", reservedLong)
    }

    @Test
    fun everyFileOfASoundIsPlain() {
        val names = reserved + listOf("..", "../../etc", "a\\b", "x".repeat(400), "", ".", "  ", "a:b", "COM1.wav", "\u0000")
        for (name in names) {
            val file = FileNames.forSound(name, emptyList())
            assertTrue("$name gave $file", FileNames.isPlain(file))
        }
    }

    @Test
    fun aPlainFileNameStaysInItsFolder() {
        for (file in listOf("a.wav", "a b (2).wav", "a*?.wav", "a".repeat(251) + ".wav", "a.WAV")) {
            assertTrue(file, FileNames.isPlain(file))
        }
        val bad = listOf(
            "", ".wav", "a", "a.mp3", "../a.wav", "a/b.wav", "a\\b.wav", "C:a.wav", ".a.wav", "a\nb.wav", "NUL.wav",
            "con.a.wav", "a".repeat(252) + ".wav",
        )
        for (file in bad) {
            assertFalse(file, FileNames.isPlain(file))
        }
    }
}

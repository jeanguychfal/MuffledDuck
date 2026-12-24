package com.muffledduck.app.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class RecordingNamesTest {
    private val start = LocalDateTime.of(2026, 12, 22, 14, 30, 5, 999_000_000)

    @Test
    fun theDefaultNameIsTheStartDateAndTime() {
        assertEquals("2026-12-22 14.30.05", RecordingNames.defaultName(start, emptyList()))
        assertEquals(
            "2027-01-02 03.04.05",
            RecordingNames.defaultName(LocalDateTime.of(2027, 1, 2, 3, 4, 5), listOf("2026-12-22 14.30.05")),
        )
    }

    @Test
    fun aTakenDefaultNameGetsTheFirstFreeNumber() {
        val name = "2026-12-22 14.30.05"
        assertEquals("$name (2)", RecordingNames.defaultName(start, listOf(name)))
        assertEquals("$name (4)", RecordingNames.defaultName(start, listOf(name, "$name (2)", "$name (3)")))
        assertEquals("$name (2)", RecordingNames.defaultName(start, listOf(name, "$name (3)")))
        assertEquals(name, RecordingNames.defaultName(start, listOf("$name (2)")))
    }

    @Test
    fun cleanTrimsAndRemovesATypedExtension() {
        assertEquals("guitar_E2", RecordingNames.clean("  guitar_E2  "))
        assertEquals("guitar_E2", RecordingNames.clean("guitar_E2.wav"))
        assertEquals("guitar_E2", RecordingNames.clean(" guitar_E2 .WAV "))
        assertEquals("sax solo", RecordingNames.clean("sax solo"))
        assertEquals("", RecordingNames.clean(" .wav "))
    }

    @Test
    fun anEmptyNameIsRefused() {
        for (typed in listOf("", "   ", ".wav", "  .wav  ")) {
            assertEquals(typed, NameProblem.Empty, RecordingNames.problem(typed, emptyList()))
        }
    }

    @Test
    fun forbiddenCharactersAndOuterDotsAreRefused() {
        for (character in "/\\:*?\"<>|") {
            val typed = "a${character}b"
            assertEquals(typed, NameProblem.Forbidden, RecordingNames.problem(typed, emptyList()))
        }
        for (typed in listOf(".hidden", "take.", "..", " .take ", "take..wav")) {
            assertEquals(typed, NameProblem.Forbidden, RecordingNames.problem(typed, emptyList()))
        }
    }

    @Test
    fun aNameOfAnotherRecordingIsRefusedIgnoringCase() {
        val others = listOf("Sax solo", "guitar_E2")
        assertEquals(NameProblem.AlreadyUsed, RecordingNames.problem("sax SOLO", others))
        assertEquals(NameProblem.AlreadyUsed, RecordingNames.problem(" guitar_E2.wav ", others))
        assertNull(RecordingNames.problem("sax solo 2", others))
    }

    @Test
    fun ordinaryNamesAreAllowed() {
        for (typed in listOf("guitar_F#2", "take 1.2", "2026-12-22 14.30.05 (2)", "\u00e9t\u00e9 \uD83C\uDFB7")) {
            assertNull(typed, RecordingNames.problem(typed, emptyList()))
        }
    }

    @Test
    fun anEditedCopyGetsAFreeName() {
        assertEquals("sax edited", RecordingNames.edited("sax", listOf("sax")))
        assertEquals("sax edited (2)", RecordingNames.edited("sax edited", listOf("SAX edited")))
    }

    @Test
    fun theLongestNameIs60Characters() {
        assertEquals(60, RecordingNames.MAX_LENGTH)
    }

    @Test
    fun anExportIsProposedAsMixOrAsTheEditedName() {
        assertEquals("Mix", RecordingNames.forExport(null, emptyList()))
        assertEquals("Mix (2)", RecordingNames.forExport(null, listOf("mix")))
        assertEquals("sax edited", RecordingNames.forExport("sax", listOf("sax")))
    }
}

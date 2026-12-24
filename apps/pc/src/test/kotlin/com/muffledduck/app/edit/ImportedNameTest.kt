package com.muffledduck.app.edit

import com.muffledduck.app.record.RecordingNames
import org.junit.Assert.assertEquals
import org.junit.Test

/** The name of an imported sound (design 004, AC17). */
class ImportedNameTest {
    private fun assertNames(vararg expected: Pair<String?, String>) {
        for ((fileName, name) in expected) {
            assertEquals("$fileName", name, RecordingNames.imported(fileName))
        }
    }

    @Test
    fun theEndingIsTakenOff() = assertNames(
        "sax solo.mp3" to "sax solo",
        "sax solo.FLAC" to "sax solo",
        "take.wav.mp3" to "take.wav",
        "memo.m4a" to "memo",
        "memo.3gpp" to "memo",
        "a.b c" to "a.b c",
    )

    @Test
    fun whatIsNotAnEndingStays() = assertNames(
        "2026-12-22 14.30.05" to "2026-12-22 14.30.05",
        "version.123456" to "version.123456",
        "notes.backup" to "notes.backup",
        "no ending" to "no ending",
        "trailing." to "trailing",
    )

    @Test
    fun forbiddenAndControlCharactersBecomeDashes() = assertNames(
        "a/b\\c:d*e?f\"g<h>i|j.mp3" to "a-b-c-d-e-f-g-h-i-j",
        "tab\there\nnow\u0000.wav" to "tab-here-now-",
    )

    @Test
    fun spacesAndDotsAtBothEndsGo() = assertNames(
        " . hidden . .mp3" to "hidden",
        "..two..dots...flac" to "two..dots",
    )

    @Test
    fun aLongNameIsCutTo60WithoutCuttingACharacter() = assertNames(
        "a".repeat(80) + ".mp3" to "a".repeat(60),
        // An emoji of two chars across the limit goes whole.
        "a".repeat(59) + "\uD83C\uDFB7 solo.mp3" to "a".repeat(59),
        // The cut leaves no space or dot at the end.
        "a".repeat(58) + " .bcd efg.mp3" to "a".repeat(58),
    )

    @Test
    fun withoutAUsableNameItIsImportedSound() = assertNames(
        null to "Imported sound",
        "" to "Imported sound",
        ".mp3" to "Imported sound",
        " . . " to "Imported sound",
    )
}

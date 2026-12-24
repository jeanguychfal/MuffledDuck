package com.muffledduck.app.edit

import com.muffledduck.app.record.RecordingNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditedNameTest {
    private fun edited(name: String, vararg taken: String): String = RecordingNames.edited(name, taken.toList())

    @Test
    fun theCopySaysEdited() {
        assertEquals("guitar_E2 edited", edited("guitar_E2", "guitar_E2"))
    }

    @Test
    fun aTakenNameGetsANumberIgnoringCase() {
        assertEquals("sax edited (2)", edited("sax", "SAX Edited"))
        assertEquals("sax edited (3)", edited("sax", "sax edited", "sax edited (2)"))
    }

    @Test
    fun editedIsNotSaidTwice() {
        assertEquals("sax edited (2)", edited("sax edited", "sax edited"))
        assertEquals("sax edited", edited("sax edited (7)"))
        assertEquals("sax (2) edited", edited("sax (2)"))
        assertEquals("sax edited by me edited", edited("sax edited by me"))
    }

    @Test
    fun theWholeHasAtMost60Characters() {
        val name = "a".repeat(60)
        assertEquals("a".repeat(53) + " edited", edited(name))
        assertEquals("a".repeat(49) + " edited (2)", edited(name, "a".repeat(53) + " edited"))
        assertEquals("a".repeat(53) + " edited", edited("a".repeat(53)))
    }

    @Test
    fun noSpaceIsLeftBeforeEdited() {
        assertEquals("a".repeat(52) + " edited", edited("a".repeat(52) + " bcd"))
    }

    @Test
    fun anEmojiIsNeverCutInTwo() {
        val emojis = listOf(
            "\uD83C\uDFB7", // saxophone, a surrogate pair
            "\uD83D\uDC69\u200D\uD83C\uDFA4", // singer, joined
            "\uD83D\uDC4D\uD83C\uDFFD", // thumb with a skin tone
            "\u2764\uFE0F", // heart with its variation selector
            "\uD83C\uDDEB\uD83C\uDDF7", // a flag, two letters
            "e\u0301", // a letter and its accent
        )
        for (emoji in emojis) {
            for (before in 40..53) {
                val name = "a".repeat(before) + emoji.repeat(10)
                val result = edited(name)
                assertTrue(result, result.length <= 60)
                val kept = result.removeSuffix(" edited").drop(before)
                assertEquals("$emoji after $before", emoji.repeat(kept.length / emoji.length), kept)
            }
        }
    }

    @Test
    fun anExportOfSeveralTracksIsProposedAsMix() {
        assertEquals("Mix", RecordingNames.forExport(null, listOf("sax")))
        assertEquals("Mix (2)", RecordingNames.forExport(null, listOf("MIX")))
        assertEquals("Mix (3)", RecordingNames.forExport(null, listOf("mix", "Mix (2)")))
    }

    @Test
    fun anExportOfOneTrackIsProposedAsItsEditedName() {
        assertEquals("x edited", RecordingNames.forExport("x", listOf("x")))
        assertEquals("x edited (2)", RecordingNames.forExport("x edited", listOf("X EDITED")))
        assertEquals("a".repeat(53) + " edited", RecordingNames.forExport("a".repeat(60), emptyList()))
    }
}

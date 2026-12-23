package com.muffledduck.app.pc

import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.PlatformTexts
import com.muffledduck.app.ui.phrase
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcTextsTest {
    private val folder = File("C:\\Users\\100% \\Music\\MuffledDuck")
    private val texts = pcTexts(folder)

    private fun all(texts: PlatformTexts): List<String> = listOf(
        texts.share, texts.recordingsKept, texts.tooLoud, texts.couldNotStart, texts.readingsHelp,
        requireNotNull(texts.microphoneError),
    ).map { phrase(it) }

    @Test
    fun theyAreThoseOfTheDesign() {
        assertEquals(
            listOf(
                "Show in folder",
                "Recordings are in ${folder.path}. Removing the app keeps them.",
                "Too loud: move away from the microphone",
                "Recording could not start. Check the microphone and the free space on the disk.",
                "How often the pitch is measured. More gives a reading sooner after the sound and a smoother line, " +
                    "and uses more of the processor. Above about 100 the computer's audio blocks may be the limit. " +
                    "Smoothing counts readings, so its time changes with this. Default 50.",
                "The microphone cannot be used. Check that one is plugged in, and that Windows lets desktop apps use " +
                    "it: Settings > Privacy & security > Microphone.",
            ),
            all(texts),
        )
    }

    @Test
    fun noTextOfThePcSpeaksOfAPhone() {
        val phone = PlatformTexts()
        val replaced = setOf(phone.share, phone.recordingsKept, phone.tooLoud, phone.couldNotStart, phone.readingsHelp)
        val shared = Phrases::class.java.declaredFields
            .filter { it.type == Phrase::class.java }
            .map { field -> field.apply { isAccessible = true }.get(Phrases) as Phrase }
        assertTrue("the phrases are found", shared.size > 60)
        val word = Regex("\\bphone\\b", RegexOption.IGNORE_CASE)
        val shown = shared.filter { it !in replaced }.map { it.pattern } + all(pcTexts(File("folder")))
        assertEquals(emptyList<String>(), shown.filter { word.containsMatchIn(it) })
    }
}

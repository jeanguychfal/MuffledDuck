package com.muffledduck.app.ui

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** The formatted texts, as the phone writes them in two languages. */
class PhraseTest {
    private lateinit var initial: Locale

    @Before
    fun rememberLocale() {
        initial = Locale.getDefault()
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(initial)
    }

    private fun assertTexts(locale: Locale, point: String) {
        Locale.setDefault(locale)
        assertEquals("+7${point}6 cents · 234${point}10 Hz", phrase(Phrases.centsAndHz, 7.6f, 234.1f))
        assertEquals("String 5 (A2) +3 cents", phrase(Phrases.guitarStringHint, 5, "A2", 3.1f))
        assertEquals("Written pitch · concert A\u266F3", phrase(Phrases.writtenHint, "A\u266F3"))
        assertEquals("Concert pitch · written C5", phrase(Phrases.concertHint, "C5"))
        assertEquals("A2 +3¢ 110${point}2 Hz", phrase(Phrases.overlayReading, "A2", 3.1f, 110.2f))
        assertEquals("A4 = 440${point}0 Hz", phrase(Phrases.a4Value, 440f))
        assertEquals("C4: 261${point}63 Hz", phrase(Phrases.noteLabel, "C4", 261.626f))
        assertEquals("Smoothing: 20 readings (400 ms)", phrase(Phrases.smoothingValue, 20, 400))
        assertEquals("Readings: 50 per second", phrase(Phrases.readingsValue, 50))
        assertEquals("Test tone: 440${point}0 Hz", phrase(Phrases.testToneValue, 440f))
        assertEquals("Version 0.1.7", phrase(Phrases.versionLabel, "0.1.7"))
        assertEquals("Input: 48000 Hz · dropped samples 0 · input starts 2", phrase(Phrases.statusLine, 48000.0, 0L, 2))
        assertEquals("Recording 0:42", phrase(Phrases.recordStrip, "0:42"))
        assertEquals("Recording stopped early. Saved as a take.", phrase(Phrases.recordStoppedEarly, "a take"))
        assertEquals("-9 dB", phrase(Phrases.recordLevelDb, -9))
        assertEquals("0:03 · 0${point}4 MB", phrase(Phrases.recordingDetails, "0:03", phrase(Phrases.recordingSize, 0.4f)))
        assertEquals("Play a take", phrase(Phrases.playRecording, "a take"))
        assertEquals("Pause a take", phrase(Phrases.pauseRecording, "a take"))
        assertEquals("More actions for a take", phrase(Phrases.recordingMenu, "a take"))
        assertEquals("Delete 100%? This cannot be undone.", phrase(Phrases.deleteQuestion, "100%"))
    }

    @Test
    fun inEnglish() = assertTexts(Locale.US, ".")

    @Test
    fun inFrench() = assertTexts(Locale.FRANCE, ",")

    @Test
    fun withoutArgumentsThePatternIsNotFormatted() {
        val path = Phrase("Recordings are in C:\\100%s\\MuffledDuck.")
        assertSame(path.pattern, phrase(path))
    }
}

package com.muffledduck.app.edit

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class EditTimeTest {
    @Test
    fun minutesSecondsAndHundredths() {
        assertEquals("0:00.00", editTime(0, 48_000))
        assertEquals("0:12.34", editTime(592_320, 48_000))
        assertEquals("1:23.45", editTime(3_680_145, 44_100))
        assertEquals("31:00.00", editTime(1860L * 192_000, 192_000))
    }

    @Test
    fun theTimeIsCutNotRounded() {
        assertEquals("0:00.99", editTime(47_999, 48_000))
        assertEquals("0:59.99", editTime(60L * 48_000 - 1, 48_000))
        assertEquals("1:00.00", editTime(60L * 48_000, 48_000))
    }

    @Test
    fun theDecimalMarkIsAPointInEveryLanguage() {
        val language = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("0:01.50", editTime(72_000, 48_000))
        } finally {
            Locale.setDefault(language)
        }
    }

    @Test
    fun beforeTheSoundIsKnownItIsZero() {
        assertEquals("0:00.00", editTime(0, 0))
    }
}

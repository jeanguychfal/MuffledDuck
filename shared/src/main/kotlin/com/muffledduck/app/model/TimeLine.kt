package com.muffledduck.app.model

import com.muffledduck.app.tracks.SAME_TEMPO
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** The unit of the time line: a frame of every usual rate, 1 ms and 0.01 s are whole numbers of them (ADR 0012). */
const val TICKS_PER_SECOND = 28_224_000

/** Pure functions, in ticks. */
internal object TimeLine {
    /** 31 minutes: no track ends later. */
    const val LONGEST = 1860L * TICKS_PER_SECOND

    private const val TICKS_PER_MS = TICKS_PER_SECOND / 1000L
    private const val TICKS_PER_HUNDREDTH = TICKS_PER_SECOND / 100L

    /** Minutes, then seconds below 60; or seconds alone. At most 9 digits, so that the ticks fit in a Long. */
    private val typedTime = Regex("""(?:(\d{1,9}):([0-5]?\d)|(\d{1,9}))([.,]\d+)?""")

    /** Rounded. */
    fun ticks(frames: Long, sampleRate: Int): Long = rounded(frames * TICKS_PER_SECOND, sampleRate.toLong())

    /** Rounded; negative too, for a view that starts before the sound. */
    fun frames(ticks: Long, sampleRate: Int): Long = rounded(ticks * sampleRate, TICKS_PER_SECOND.toLong())

    /*
     * The only two places that know what a tempo does to a length (ADR 0018), in ticks or in frames of one sound.
     * A frame turned into ticks, heard, recorded and turned back is the same frame at every rate up to 192 kHz.
     */

    /**
     * How long [recorded] lasts at [tempo], rounded. Of the frames of a sound, this is the number of frames at that
     * tempo, as the library has it.
     */
    fun heard(recorded: Long, tempo: Int): Long = rounded(recorded * SAME_TEMPO, tempo.toLong())

    /** What of the recording is heard in [heard] at [tempo], rounded. */
    fun recorded(heard: Long, tempo: Int): Long = rounded(heard * tempo, SAME_TEMPO.toLong())

    fun ofMs(ms: Long): Long = ms * TICKS_PER_MS

    /** Rounded. */
    fun ms(ticks: Long): Long = rounded(ticks, TICKS_PER_MS)

    /** 1:02.35, rounded. */
    fun text(ticks: Long): String {
        val hundredths = rounded(ticks, TICKS_PER_HUNDREDTH)
        return String.format(
            Locale.ROOT, "%d:%02d.%02d", hundredths / 6000, hundredths / 100 % 60, hundredths % 100,
        )
    }

    /** "12.5", "1:02.35" or "1:02,35", with spaces around; null: not a time. */
    fun parsed(typed: String): Long? {
        val match = typedTime.matchEntire(typed.trim()) ?: return null
        val (minutes, seconds, secondsAlone, decimals) = match.destructured
        val whole = minutes.ifEmpty { "0" }.toLong() * 60 + seconds.ifEmpty { secondsAlone }.toLong()
        val fraction = BigDecimal("0" + decimals.replace(',', '.'))
            .multiply(BigDecimal(TICKS_PER_SECOND))
            .setScale(0, RoundingMode.HALF_UP)
            .toLong()
        return whole * TICKS_PER_SECOND + fraction
    }

    /** [value] / [divisor] to the nearest whole number, a half up. */
    private fun rounded(value: Long, divisor: Long): Long = Math.floorDiv(value + divisor / 2, divisor)
}

package com.muffledduck.app.mix

import kotlin.math.abs

/** Pure functions, in hundredths of a second (ADR 0011). */
internal object MixTime {
    /** 31 minutes: no sound ends later. */
    const val LONGEST_CS = 186_000L
    private const val SHORTEST_SCALE_CS = 100L

    /** Rounded up. */
    fun lengthCs(numFrames: Long, sampleRate: Int): Long = (numFrames * 100 + sampleRate - 1) / sampleRate

    /** Rounded. */
    fun frames(cs: Long, sampleRate: Int): Long = (cs * sampleRate + 50) / 100

    /** [startCs], kept so that [sound] starts at 0 or later and ends at [LONGEST_CS] or earlier. */
    fun placed(sound: MixSound, startCs: Long): Long = startCs.coerceIn(0, latestStart(sound))

    /** [placed], then on the nearest of 0 and the starts and ends of [others], if one is within [withinCs]. */
    fun snapped(sound: MixSound, startCs: Long, others: List<MixSound>, withinCs: Long): Long {
        val at = placed(sound, startCs)
        val latest = latestStart(sound)
        val points = others.filter { it.id != sound.id }.flatMap { listOf(it.startCs, endCs(it)) } + 0L
        val nearest = points.filter { it <= latest }.minByOrNull { abs(it - at) }
        return if (nearest != null && abs(nearest - at) <= withinCs) nearest else at
    }

    /** What the width of a lane holds: 5/4 of the end of the last sound, muted or not; at least 1 s. */
    fun scaleCs(sounds: List<MixSound>): Long =
        maxOf(SHORTEST_SCALE_CS, (sounds.maxOfOrNull { endCs(it) } ?: 0) * 5 / 4)

    private fun endCs(sound: MixSound): Long = sound.startCs + lengthCs(sound.numFrames, sound.sampleRate)

    private fun latestStart(sound: MixSound): Long =
        maxOf(0, LONGEST_CS - lengthCs(sound.numFrames, sound.sampleRate))
}

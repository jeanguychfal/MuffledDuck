package com.muffledduck.app.edit

import java.util.Locale

/** 1:23.45: minutes, seconds and hundredths, cut and not rounded. */
internal fun editTime(frames: Long, sampleRate: Int): String {
    val hundredths = if (sampleRate > 0) frames * 100 / sampleRate else 0
    return String.format(
        Locale.ROOT, "%d:%02d.%02d", hundredths / 6000, hundredths / 100 % 60, hundredths % 100,
    )
}

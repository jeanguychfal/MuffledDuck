package com.muffledduck.app

/** The look of the piano keys. Colors as ARGB, sizes in dp, not scaled with the text size. */
object PianoStyle {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val WHITE_PRESSED = 0xFFAACDFF.toInt()
    const val WHITE_TEXT = 0xFF000000.toInt()
    const val BLACK = 0xFF141414.toInt()
    const val BLACK_PRESSED = 0xFF285AAA.toInt()
    const val BLACK_TEXT = 0xFFFFFFFF.toInt()
    const val BORDER = 0xFF000000.toInt()
    const val BORDER_WIDTH = 1.5f
    const val WHITE_TEXT_SIZE = 18f
    /** Baseline of the name, above the key's lower edge. */
    const val WHITE_TEXT_BOTTOM = 12f
    const val BLACK_TEXT_SIZE = 12f
    const val SHARP_BOTTOM = 22f
    const val FLAT_BOTTOM = 8f
}

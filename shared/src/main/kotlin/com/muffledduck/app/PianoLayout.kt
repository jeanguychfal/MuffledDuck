package com.muffledduck.app

/** A key's rectangle in pixels. Plain Kotlin so the geometry can be unit tested off-device. */
data class KeyBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/**
 * Geometry of a one-octave keyboard (C to B) drawn in a [width] x [height] area:
 * seven equal white keys, with the five black keys sitting on the lines between them,
 * as on a real piano.
 */
class PianoLayout(val width: Float, val height: Float) {
    private val whiteWidth = width / Note.whiteKeys.size
    private val blackWidth = whiteWidth * BLACK_WIDTH_RATIO
    private val blackHeight = height * BLACK_HEIGHT_RATIO

    fun bounds(note: Note): KeyBounds {
        if (note.isBlack) {
            // A black key straddles the line after the white key just below it (C♯ after C, ...).
            val lineX = (Note.whiteKeys.indexOf(Note.entries[note.ordinal - 1]) + 1) * whiteWidth
            return KeyBounds(lineX - blackWidth / 2, 0f, lineX + blackWidth / 2, blackHeight)
        }
        val index = Note.whiteKeys.indexOf(note)
        return KeyBounds(index * whiteWidth, 0f, (index + 1) * whiteWidth, height)
    }

    /** The key under a point. Black keys are on top, so they are checked first. */
    fun keyAt(x: Float, y: Float): Note? =
        Note.blackKeys.firstOrNull { bounds(it).contains(x, y) }
            ?: Note.whiteKeys.firstOrNull { bounds(it).contains(x, y) }

    companion object {
        const val BLACK_WIDTH_RATIO = 0.6f
        const val BLACK_HEIGHT_RATIO = 0.62f
    }
}

package com.muffledduck.app.tracks

/**
 * The mean energy of each 10 ms of a sound at [sampleRate], weighted as the ear hears (ADR 0017); the last block may
 * be shorter.
 */
class Loudness(val sampleRate: Int, val powers: FloatArray) {
    /** The frames of a block, to the nearest, as edit::loudnessOf counts them. */
    val blockFrames: Int get() = (sampleRate + 50) / 100
}

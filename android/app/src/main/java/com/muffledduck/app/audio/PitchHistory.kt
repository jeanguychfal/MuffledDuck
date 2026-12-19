package com.muffledduck.app.audio

/**
 * The last [capacity] cents readings for the pitch-over-time strip (NaN = no pitch at that moment).
 * UI-side storage only; written by the poll loop, cleared from the main thread.
 */
class PitchHistory(val capacity: Int = 300) {
    private val values = FloatArray(capacity) { Float.NaN }
    private var next = 0
    private var count = 0

    @Synchronized
    fun add(cents: Float?) {
        values[next] = cents ?: Float.NaN
        next = (next + 1) % capacity
        count = minOf(count + 1, capacity)
    }

    @Synchronized
    fun clear() {
        values.fill(Float.NaN)
        next = 0
        count = 0
    }

    /** Oldest first, always [capacity] long (NaN-padded at the start until full). */
    @Synchronized
    fun snapshot(): FloatArray {
        val out = FloatArray(capacity) { Float.NaN }
        for (i in 0 until count) {
            out[capacity - count + i] = values[(next - count + i + capacity) % capacity]
        }
        return out
    }
}

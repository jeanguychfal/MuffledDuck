package com.muffledduck.app.audio

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.delay

/** A frame clock on a fixed timer: for JVM tests (no display) and as a fallback. */
class IntervalFrameClock(private val intervalMs: Long) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        delay(intervalMs)
        return onFrame(System.nanoTime())
    }
}

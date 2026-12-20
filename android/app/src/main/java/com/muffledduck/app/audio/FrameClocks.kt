package com.muffledduck.app.audio

import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * A frame clock that ticks on the display's vsync, like Compose's own, but delivered on a
 * dedicated thread: a busy UI thread never delays it. Readings polled on this clock reach the
 * screen on the next frame, without the extra wait of a fixed timer that drifts against vsync.
 */
class VsyncFrameClock : MonotonicFrameClock {
    private val thread = HandlerThread("vsync").apply { start() }
    private val handler = Handler(thread.looper)

    /** Runs on the vsync thread: Choreographer.getInstance() is per thread and needs its Looper. */
    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R =
        suspendCancellableCoroutine { continuation ->
            val callback = Choreographer.FrameCallback { frameTimeNanos ->
                continuation.resumeWith(runCatching { onFrame(frameTimeNanos) })
            }
            handler.post { choreographer.postFrameCallback(callback) }
            continuation.invokeOnCancellation { handler.post { choreographer.removeFrameCallback(callback) } }
        }
}

/** A frame clock on a fixed timer: for JVM tests (no display) and as a fallback. */
class IntervalFrameClock(private val intervalMs: Long) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        delay(intervalMs)
        return onFrame(System.nanoTime())
    }
}

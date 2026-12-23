package com.muffledduck.app.pc

import androidx.compose.runtime.MonotonicFrameClock
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.record.RecordController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SECOND_NANOS = 1_000_000_000L

/**
 * The phone's AppForeground for the PC: runs from start to closing, whatever the window does. Each turn of [frames]
 * polls the recording, off the main thread; each second the microphone is checked, on the main thread ([scope]), and
 * the native log collected.
 */
class PcLoop(
    private val audio: AudioController,
    private val record: RecordController,
    private val scope: CoroutineScope,
    private val frames: MonotonicFrameClock,
    private val drainLog: () -> Unit,
    private val pollDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** Main thread, once: recovers the interrupted takes, opens the microphone and starts the loop. */
    fun start() {
        record.start()
        audio.setForeground(true)
        scope.launch(pollDispatcher) {
            var checkedAtNanos: Long? = null
            while (isActive) {
                frames.withFrameNanos { now ->
                    record.pollOnce(now)
                    val last = checkedAtNanos
                    if (last == null) {
                        checkedAtNanos = now
                    } else if (now - last >= SECOND_NANOS) {
                        checkedAtNanos = now
                        scope.launch { audio.checkInput() }
                        drainLog()
                    }
                }
            }
        }
    }
}

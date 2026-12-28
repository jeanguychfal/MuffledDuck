package com.muffledduck.app.pc

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.wiring.AppControllers
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val LOG_WAIT_MS = 500L

/** For the safety copy, which is small: the rest of the limit is for what comes after it. */
private const val SAFETY_WAIT_MS = 2000L

/**
 * Ends the take, closes the microphone, waits for the safety copy of the tracks, writes settings and log ([finish]),
 * then calls [exit]. After [limitMs] it logs
 * that the save was given up, then calls [exit] all the same. [engine] is the audio-control thread.
 */
internal class Closing(
    private val audio: AudioController,
    private val controllers: AppControllers,
    private val engine: ExecutorService,
    private val finish: () -> Unit,
    private val limitMs: Long = 4500,
    private val log: (String) -> Unit,
    private val exit: () -> Unit,
) {
    private var closing = false
    private val exited = AtomicBoolean()

    /** Main thread, which it does not block. A second call is ignored. */
    fun close() {
        if (closing) {
            return
        }
        closing = true
        val done = CountDownLatch(1)
        // First: whatever hangs after this, the app ends.
        enforceLimit(done)
        controllers.setForeground(false)
        audio.setForeground(false)
        // Queued after the take's end and the microphone's closing: it runs once they are done.
        engine.execute {
            try {
                // Asked for by setForeground: the process must not end before it is on the disk.
                controllers.awaitSafetyCopy(minOf(SAFETY_WAIT_MS, limitMs))
                finish()
            } finally {
                done.countDown()
                exitOnce()
            }
        }
    }

    private fun enforceLimit(done: CountDownLatch) {
        thread(isDaemon = true, name = "closing-limit") {
            if (!done.await(limitMs, TimeUnit.MILLISECONDS)) {
                val inProgress = controllers.record.state.value.phase != TakePhase.Idle
                // On a thread of its own: the disk may be what hangs.
                thread(isDaemon = true, name = "closing-log") {
                    log("closing: gave up after $limitMs ms, take in progress: $inProgress")
                }.join(LOG_WAIT_MS)
                exitOnce()
            }
        }
    }

    private fun exitOnce() {
        if (exited.compareAndSet(false, true)) {
            exit()
        }
    }
}

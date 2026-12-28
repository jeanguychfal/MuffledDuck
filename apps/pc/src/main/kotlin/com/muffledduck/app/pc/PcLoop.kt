package com.muffledduck.app.pc

import androidx.compose.runtime.MonotonicFrameClock
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.wiring.AppControllers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SECOND_NANOS = 1_000_000_000L

/** More than this added to the time slept from one turn to the next: the computer slept. */
private const val SLEEP_MS = 500L

/**
 * The phone's AppForeground for the PC: runs from start to closing, whatever the window does. Each turn of [frames]
 * polls the recording, off the main thread; each second the microphone is checked, on the main thread ([scope]), and
 * the native log collected. A sleep of the computer, seen in [sleptMs], ends the take. [keepAwake] is told whether a
 * take, a playback, an import or the save of a project runs, the tracks are written to be heard, or their notes are
 * searched.
 */
class PcLoop(
    private val audio: AudioController,
    private val controllers: AppControllers,
    private val scope: CoroutineScope,
    private val frames: MonotonicFrameClock,
    private val sleptMs: () -> Long,
    private val drainLog: () -> Unit,
    private val pollDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val keepAwake: (Boolean) -> Unit = {},
) {
    /** Main thread, once: recovers the interrupted takes, opens the microphone and starts the loop. */
    fun start() {
        controllers.start()
        audio.setForeground(true)
        scope.launch {
            combine(
                controllers.record.state, controllers.record.playback.state, controllers.importer.state, controllers.tracks.state,
            ) { take, playback, import, tracks ->
                take.phase != TakePhase.Idle || playback.playing || tracks.playing || tracks.saving ||
                    tracks.finding != null || import.phase != ImportPhase.Idle
            }.distinctUntilChanged().collect { keepAwake(it) }
        }
        var slept = sleptMs()
        scope.launch(pollDispatcher) {
            var checkedAtNanos: Long? = null
            while (isActive) {
                frames.withFrameNanos { now ->
                    val sleptNow = sleptMs()
                    if (sleptNow - slept > SLEEP_MS) {
                        scope.launch { controllers.record.interrupt() }
                    }
                    slept = sleptNow
                    controllers.record.pollOnce(now)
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

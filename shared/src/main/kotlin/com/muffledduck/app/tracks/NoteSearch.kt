package com.muffledduck.app.tracks

import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The search for the notes of a recording, one at a time (ADR 0014).
 *
 * Called on the main thread; [scope] is a main-thread scope. The engine runs on [workDispatcher], by steps, and the
 * outcomes are posted back with [postToMain]: those of a search given up are recognized by a number and ignored.
 * [log] takes one line for each search found, failed or given up, never with a name or a path.
 */
internal class NoteSearch(
    private val engine: PitchEngine,
    private val scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    /** The searches and the cancellations. */
    private val wish = Wish()

    /** A search has not given its outcome yet. Main thread. */
    private var running = false

    /**
     * [onProgress] gets the percentage each time it changes, then [onDone] the map, or null if the search failed.
     */
    fun start(track: Track, onProgress: (percent: Int) -> Unit, onDone: (PitchMap?) -> Unit) {
        val mine = wish.renew()
        running = true
        val startedAtNanos = System.nanoTime()
        scope.launch(workDispatcher) {
            // A failure is also no memory left for a note: the search fails, not the app.
            wish.outcome(mine, postToMain, { find(mine, track, onProgress) }) { map, cause ->
                running = false
                log(map?.let { found(it, startedAtNanos) } ?: "tracks: the notes cannot be searched$cause")
                onDone(map)
            }
        }
    }

    /** Gives the search up: neither function of [start] is called any more. */
    fun cancel() {
        if (!running) {
            return
        }
        running = false
        wish.renew()
        log("tracks: the search for notes is given up")
    }

    /** Worker thread. Null: failed, or given up. */
    private fun find(mine: Int, track: Track, onProgress: (Int) -> Unit): PitchMap? {
        val search = engine.open(track.recording.file, track.sampleRate, track.recordedFrames) ?: return null
        return runSteps(search::step, search::result, search::close, { wish.stands(mine) }) { perMille ->
            wish.post(mine, postToMain) { onProgress(perMille / 10) }
        }
    }

    private fun found(map: PitchMap, startedAtNanos: Long): String {
        val ms = (System.nanoTime() - startedAtNanos) / 1_000_000
        val clear = if (map.soundSeconds > 0) (100 * map.clearSeconds / map.soundSeconds).roundToInt() else 0
        return "tracks: notes found in $ms ms, notes: ${map.notes.size}, clear: $clear%"
    }
}

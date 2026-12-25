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
    /** Counts the searches and the cancellations. */
    @Volatile private var wish = 0

    /** A search has not given its outcome yet. Main thread. */
    private var running = false

    /**
     * [onProgress] gets the percentage each time it changes, then [onDone] the map, or null if the search failed.
     */
    fun start(track: Track, onProgress: (percent: Int) -> Unit, onDone: (PitchMap?) -> Unit) {
        val mine = ++wish
        running = true
        val startedAtNanos = System.nanoTime()
        scope.launch(workDispatcher) {
            if (mine != wish) {
                return@launch
            }
            var cause = ""
            val map = try {
                find(mine, track, onProgress)
            } catch (e: Throwable) {
                // The notes cannot be given, with no memory left for one: the search fails, not the app.
                // Only the class: a message can hold a path.
                cause = " (${e.javaClass.simpleName})"
                null
            }
            postToMain {
                if (mine == wish) {
                    running = false
                    log(map?.let { found(it, startedAtNanos) } ?: "tracks: the notes cannot be searched$cause")
                    onDone(map)
                }
            }
        }
    }

    /** Gives the search up: neither function of [start] is called any more. */
    fun cancel() {
        if (!running) {
            return
        }
        running = false
        wish++
        log("tracks: the search for notes is given up")
    }

    /** Worker thread. Null: failed, or given up. */
    private fun find(mine: Int, track: Track, onProgress: (Int) -> Unit): PitchMap? {
        val search = engine.open(track.recording.file, track.sampleRate, track.recordedFrames) ?: return null
        try {
            var percent = 0
            while (mine == wish) {
                val perMille = search.step() ?: return null
                if (perMille >= 1000) {
                    return search.result()
                }
                if (perMille / 10 != percent) {
                    percent = perMille / 10
                    val reached = percent
                    postToMain {
                        if (mine == wish) {
                            onProgress(reached)
                        }
                    }
                }
            }
            return null
        } finally {
            search.close()
        }
    }

    private fun found(map: PitchMap, startedAtNanos: Long): String {
        val ms = (System.nanoTime() - startedAtNanos) / 1_000_000
        val clear = if (map.soundSeconds > 0) (100 * map.clearSeconds / map.soundSeconds).roundToInt() else 0
        return "tracks: notes found in $ms ms, notes: ${map.notes.size}, clear: $clear%"
    }
}

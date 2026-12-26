package com.muffledduck.app.tracks

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** After the last change of the window: a tempo that is still being chosen is not planned. */
private const val WAIT_MS = 300L

/**
 * The splices of the sounds at a tempo, planned ahead while the window is idle, one sound at a time, so that play does
 * not wait (ADR 0018). Each step puts the plan so far where a writing finds it ([TrackEngine.planning]).
 *
 * Called on the main thread; [scope] is a main-thread scope. The engine runs on [workDispatcher], by steps. A sound's
 * file is open from its first step to the end of its last: at most one step longer once the search is given up, which
 * [release] makes [engineDispatcher] (the audio-control thread) wait for. [log] takes one line for a search in which a
 * sound cannot be planned, never with a name or a path.
 */
internal class SpliceSearch(
    private val engine: TrackEngine,
    private val scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher,
    private val engineDispatcher: CoroutineDispatcher,
    private val log: (String) -> Unit,
) {
    /** Counts the searches and the give-ups. */
    @Volatile private var wish = 0

    /** What is being searched, or was; null: given up. Main thread. */
    private var followed: List<MixPart>? = null

    private var waiting: Job? = null

    /** A search was started since the last [release]. Main thread. */
    private var mayHold = false

    /** Held by the worker while it may have a file open. */
    private val holding = Any()

    /**
     * [idle] is what the window would plan, the first sound first; null: it is not idle, and the search is given up at
     * the end of its step. A search of the same sounds as the last one does nothing: where they start and how loud they
     * are is no part of a plan.
     */
    fun follow(idle: Program?) {
        val wanted = idle?.parts
            ?.filter { it.tempo != SAME_TEMPO }
            ?.map { it.copy(startFrame = 0, levelDb = 0) }
            ?.takeIf { it.isNotEmpty() }
        if (wanted == followed) {
            return
        }
        followed = wanted
        val mine = ++wish
        waiting?.cancel()
        if (wanted == null) {
            return
        }
        mayHold = true
        waiting = scope.launch {
            delay(WAIT_MS)
            scope.launch(workDispatcher) { search(mine, wanted) }
        }
    }

    /**
     * Before files are replaced or deleted, after `follow(null)`: what is asked of [engineDispatcher] from now on comes
     * once no file is held, which on Windows it could not replace or delete. It waits there for one step at most.
     */
    fun release() {
        if (!mayHold) {
            return
        }
        mayHold = false
        scope.launch(engineDispatcher) { synchronized(holding) {} }
    }

    /** Worker thread. */
    private fun search(mine: Int, parts: List<MixPart>) {
        var failure: String? = null
        for (part in parts) {
            val cause = try {
                if (plan(mine, part)) null else ""
            } catch (e: Throwable) {
                // Play will say what is wrong. Only the class: a message can hold a path.
                " (${e.javaClass.simpleName})"
            }
            failure = failure ?: cause
        }
        failure?.let { log("tracks: a tempo cannot be prepared$it") }
    }

    /** Worker thread. False: [part] cannot be planned. */
    private fun plan(mine: Int, part: MixPart): Boolean = synchronized(holding) {
        if (mine != wish) {
            return true
        }
        val planning = engine.planning(part) ?: return false
        try {
            while (mine == wish) {
                val complete = planning.step() ?: return false
                if (complete) {
                    break
                }
            }
            true
        } finally {
            planning.close()
        }
    }
}

package com.muffledduck.app.tracks

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// What NoteSearch, BeatSearch and SpliceSearch share.

/** Counts what is asked for and given up, so that a work given up is recognized by its number. */
internal class Wish {
    @Volatile private var latest = 0

    /** Main thread. Gives up what was asked before, and numbers what is asked now. */
    fun renew(): Int = ++latest

    fun stands(mine: Int): Boolean = mine == latest

    /** [block] on the main thread, unless [mine] is given up by then. */
    fun post(mine: Int, postToMain: (() -> Unit) -> Unit, block: () -> Unit) {
        postToMain {
            if (stands(mine)) {
                block()
            }
        }
    }

    /**
     * Worker thread. [work], then [done] on the main thread with what [caught] gives of it; neither once [mine] is given
     * up.
     */
    fun <R> outcome(mine: Int, postToMain: (() -> Unit) -> Unit, work: () -> R, done: (R?, String) -> Unit) {
        if (!stands(mine)) {
            return
        }
        val (result, cause) = caught(work)
        post(mine, postToMain) { done(result, cause) }
    }
}

/**
 * What [block] gives, or null if it throws; and the cause to end a log line with, empty if it does not. Only the class:
 * a message can hold a path.
 */
internal fun <R> caught(block: () -> R): Pair<R?, String> =
    try {
        block() to ""
    } catch (e: Throwable) {
        null to " (${e.javaClass.simpleName})"
    }

/**
 * Worker thread. Takes the steps of an open search, per mille, while it is [wanted]; [further] hears each new percent.
 * The search is closed at the end, whatever ends it. Null: failed, or given up.
 */
internal fun <R> runSteps(
    step: () -> Int?,
    result: () -> R,
    close: () -> Unit,
    wanted: () -> Boolean,
    further: (perMille: Int) -> Unit,
): R? {
    try {
        var percent = 0
        while (wanted()) {
            val perMille = step() ?: return null
            if (perMille >= 1000) {
                return result()
            }
            if (perMille / 10 != percent) {
                percent = perMille / 10
                further(perMille)
            }
        }
        return null
    } finally {
        close()
    }
}

/** The files that a search on a worker may hold open, so that [engineDispatcher] can wait until it holds none. */
internal class FileHold(private val scope: CoroutineScope, private val engineDispatcher: CoroutineDispatcher) {
    /** A search was started since the last [release]. Main thread. */
    private var mayHold = false

    /** Held by the worker while it may have a file open. */
    private val holding = Any()

    /** Main thread, when a search is started. */
    fun expect() {
        mayHold = true
    }

    /** Worker thread. [block] opens and closes its file inside. */
    fun <R> hold(block: () -> R): R = synchronized(holding, block)

    /** What is asked of [engineDispatcher] from now on comes once no file is held. */
    fun release() {
        if (!mayHold) {
            return
        }
        mayHold = false
        scope.launch(engineDispatcher) { synchronized(holding) {} }
    }
}

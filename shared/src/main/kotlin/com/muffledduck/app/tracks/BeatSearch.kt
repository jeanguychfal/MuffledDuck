package com.muffledduck.app.tracks

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Without an engine: every file is refused. */
internal object NoBeatEngine : BeatEngine {
    override fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch? = null

    override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats? = null

    override fun match(reference: PlacedBeats, track: PlacedBeats): BeatMatch? = null
}

/** A recording whose rises are wanted. */
internal data class Recorded(val file: File, val sampleRate: Int, val recordedFrames: Long)

/**
 * The rises of the recordings (ADR 0019), made once for each file and kept, one file at a time, by steps; and the work on
 * them that a match needs.
 *
 * Called on the main thread; [scope] is a main-thread scope. The engine runs on [workDispatcher], and the outcomes are
 * posted back with [postToMain]: those of a search given up are recognized by a number and ignored. A file is open from
 * the first step of its search to the end of its last: [release] makes [engineDispatcher] wait for it. [log] takes one
 * line for each file searched or failed, never with a name or a path.
 */
internal class BeatSearch(
    private val engine: BeatEngine,
    private val scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    /** Called when a search has gone further or has ended. */
    var onSearched: () -> Unit = {}

    private val rises = mutableMapOf<File, FloatArray>()
    private val failed = mutableSetOf<File>()

    /** The files to search, the first one first. Main thread. */
    private var wanted: List<Recorded> = emptyList()

    /** The file being searched; null: none. Main thread. */
    private var searching: File? = null

    /** How far the search of [searching] is, per mille. Main thread. */
    private var reached = 0

    /** Counts the searches and the give-ups of them. */
    @Volatile private var wish = 0

    /** Counts the works and their give-ups. */
    @Volatile private var workWish = 0

    /** A search was started since the last [release]. Main thread. */
    private var mayHold = false

    /** Held by the worker while it may have a file open. */
    private val holding = Any()

    /** A file is being searched. */
    val busy: Boolean get() = searching != null

    fun risesOf(file: File): FloatArray? = rises[file]

    fun failed(file: File): Boolean = file in failed

    /** How far the search of [file] is, per mille: 1000 once it has its rises. */
    fun reached(file: File): Int =
        when {
            file in rises -> 1000
            file == searching -> reached
            else -> 0
        }

    /**
     * Searches those of [files] that are not known, in their order; an empty list gives the search up. The file being
     * searched goes on if it is still wanted, wherever it is now.
     */
    fun follow(files: List<Recorded>) {
        wanted = files
        val now = searching
        if (now != null && files.any { it.file == now }) {
            return
        }
        if (now != null) {
            searching = null
            wish++
        }
        next()
    }

    /** The files that could not be searched are tried again. */
    fun retry() {
        failed.clear()
    }

    /** As SpliceSearch.release: before files are replaced or deleted, after `follow(emptyList())`. */
    fun release() {
        if (!mayHold) {
            return
        }
        mayHold = false
        scope.launch(engineDispatcher) { synchronized(holding) {} }
    }

    /**
     * After a save: the rises follow the [copies] of the files, and those of the sound that was [rewritten] are no more
     * those of its file.
     */
    fun moved(copies: Map<File, File>, rewritten: File?) {
        // The file being searched may be the one that changed.
        searching = null
        wish++
        val followed = copies.mapNotNull { (from, to) -> rises[from]?.let { to to it } }
        rises.putAll(followed)
        rewritten?.let { rises.remove(it) }
    }

    /**
     * [block] on the worker, then [done] with what it gave; null: it failed. One at a time: a new one, or
     * [giveUpWork], gives up the one before, whose [done] is then not called.
     */
    fun <R : Any> work(block: (BeatEngine) -> R, done: (R?) -> Unit) {
        val mine = ++workWish
        scope.launch(workDispatcher) {
            if (mine != workWish) {
                return@launch
            }
            var cause = ""
            val result = try {
                block(engine)
            } catch (e: Throwable) {
                // Only the class: a message can hold a path.
                cause = " (${e.javaClass.simpleName})"
                null
            }
            postToMain {
                if (mine == workWish) {
                    if (result == null) {
                        log("tracks: the tracks cannot be matched$cause")
                    }
                    done(result)
                }
            }
        }
    }

    fun giveUpWork() {
        workWish++
    }

    /** The window closes: everything is given up and forgotten. */
    fun clear() {
        follow(emptyList())
        giveUpWork()
        rises.clear()
        failed.clear()
    }

    private fun next() {
        val recorded = wanted.firstOrNull { it.file !in rises && it.file !in failed } ?: return
        searching = recorded.file
        reached = 0
        mayHold = true
        val mine = ++wish
        scope.launch(workDispatcher) { search(mine, recorded) }
    }

    /** Worker thread. */
    private fun search(mine: Int, recorded: Recorded) {
        val startedAtNanos = System.nanoTime()
        var cause = ""
        val found = try {
            find(mine, recorded)
        } catch (e: Throwable) {
            cause = " (${e.javaClass.simpleName})"
            null
        }
        postToMain {
            if (mine == wish) {
                searching = null
                if (found != null) {
                    rises[recorded.file] = found
                    log("tracks: beats searched in ${(System.nanoTime() - startedAtNanos) / 1_000_000} ms")
                } else {
                    failed.add(recorded.file)
                    log("tracks: the beats cannot be searched$cause")
                }
                next()
                onSearched()
            }
        }
    }

    /** Worker thread. Null: failed, or given up. */
    private fun find(mine: Int, recorded: Recorded): FloatArray? = synchronized(holding) {
        if (mine != wish) {
            return null
        }
        val search = engine.open(recorded.file, recorded.sampleRate, recorded.recordedFrames) ?: return null
        try {
            var percent = 0
            while (mine == wish) {
                val perMille = search.step() ?: return null
                if (perMille >= 1000) {
                    return search.result()
                }
                if (perMille / 10 != percent) {
                    percent = perMille / 10
                    postToMain {
                        if (mine == wish) {
                            reached = perMille
                            onSearched()
                        }
                    }
                }
            }
            null
        } finally {
            search.close()
        }
    }
}

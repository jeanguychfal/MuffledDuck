package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Without an engine: every file is refused. */
internal object NoBeatEngine : BeatEngine {
    override fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch? = null

    override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats? = null

    override fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean): BeatMatch? = null

    override fun marked(
        marks: DoubleArray,
        found: FoundBeats?,
        likely: Double,
        soundSeconds: Double,
        sampleRate: Int,
        pieces: List<Piece>,
        neighbor: Boolean,
    ): MarkedLines? = null
}

/** A sound whose beats are wanted: a recording with its [edits]. */
internal data class Recorded(
    val file: File,
    val sampleRate: Int,
    val recordedFrames: Long,
    val edits: List<Edit> = emptyList(),
)

/** Of a sound without a clear beat, and of one whose beats failed. */
internal val NO_BEATS = FoundBeats(DoubleArray(0), BeatLines(LongArray(0), 0f))

/**
 * The rises of the recordings (ADR 0019), made once for each file and kept, one file at a time, by steps; the beats of
 * each sound, a recording with its edits, worked out as soon as its file has its rises (ADR 0022); and the work on them
 * that a match needs.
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

    /** The beats of the sounds, each known by its file and its edits. */
    private val found = mutableMapOf<Pair<File, List<Edit>>, FoundBeats>()

    /** The sounds to search, the first one first. Main thread. */
    private var wanted: List<Recorded> = emptyList()

    /** The file being searched, for its rises or for the beats of a sound of it; null: none. Main thread. */
    private var searching: File? = null

    /** How far the search of [searching] is, per mille. Main thread. */
    private var reached = 0

    /** The searches and the give-ups of them. */
    private val wish = Wish()

    /** The works and their give-ups. */
    private val workWish = Wish()

    private val held = FileHold(scope, engineDispatcher)

    /** A file or a sound is being searched. */
    val busy: Boolean get() = searching != null

    fun risesOf(file: File): FloatArray? = rises[file]

    fun failed(file: File): Boolean = file in failed

    /** The beats of the sound of [file] with [edits]; null: not known yet. */
    fun foundOf(file: File, edits: List<Edit>): FoundBeats? = found[file to edits]

    /** [BeatEngine.marked]: pure, and so at once, on the thread that asks. */
    fun marked(
        marks: DoubleArray,
        found: FoundBeats?,
        likely: Double,
        soundSeconds: Double,
        sampleRate: Int,
        pieces: List<Piece>,
        neighbor: Boolean = false,
    ): MarkedLines? = engine.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)

    /** [BeatEngine.apartFrom]: on the thread that asks, as [marked]. */
    fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats): Apart? =
        engine.apartFrom(leader, leaderStart, track)

    /** How far the search of [file] is, per mille: 1000 once it has its rises. */
    fun reached(file: File): Int =
        when {
            file in rises -> 1000
            file == searching -> reached
            else -> 0
        }

    /**
     * Searches what is not known of [files], in their order, the rises of a file and then the beats of its sound; an
     * empty list gives the search up. The file being searched goes on if it is still wanted, wherever it is now.
     */
    fun follow(files: List<Recorded>) {
        wanted = files
        val now = searching
        if (now != null && files.any { it.file == now }) {
            return
        }
        if (now != null) {
            searching = null
            wish.renew()
        }
        next()
    }

    /** The files that could not be searched, and the sounds whose beats failed, are tried again. */
    fun retry() {
        failed.clear()
        found.values.removeAll { it === NO_BEATS }
    }

    /** As SpliceSearch.release: before files are replaced or deleted, after `follow(emptyList())`. */
    fun release() = held.release()

    /**
     * After a save: the rises follow the [copies] of the files, and those of the sound that was [rewritten] are no more
     * those of its file. The beats go as the rises do.
     */
    fun moved(copies: Map<File, File>, rewritten: File?) {
        // The file being searched may be the one that changed.
        searching = null
        wish.renew()
        val followed = copies.mapNotNull { (from, to) -> rises[from]?.let { to to it } }
        rises.putAll(followed)
        rewritten?.let { rises.remove(it) }
        val theirs = found.entries.mapNotNull { (sound, beats) ->
            copies[sound.first]?.let { (it to sound.second) to beats }
        }
        found.putAll(theirs)
        rewritten?.let { gone -> found.keys.removeAll { it.first == gone } }
    }

    /**
     * [block] on the worker, then [done] with what it gave; null: it failed. One at a time: a new one, or
     * [giveUpWork], gives up the one before, whose [done] is then not called.
     */
    fun <R : Any> work(block: (BeatEngine) -> R, done: (R?) -> Unit) {
        val mine = workWish.renew()
        scope.launch(workDispatcher) {
            workWish.outcome(mine, postToMain, { block(engine) }) { result, cause ->
                if (result == null) {
                    log("tracks: the tracks cannot be matched$cause")
                }
                done(result)
            }
        }
    }

    fun giveUpWork() {
        workWish.renew()
    }

    /** The window closes: everything is given up and forgotten. */
    fun clear() {
        follow(emptyList())
        giveUpWork()
        rises.clear()
        failed.clear()
        found.clear()
    }

    private fun next() {
        val recorded = wanted.firstOrNull { it.file !in failed && foundOf(it.file, it.edits) == null } ?: return
        searching = recorded.file
        val known = rises[recorded.file]
        val mine = wish.renew()
        if (known == null) {
            reached = 0
            held.expect()
            scope.launch(workDispatcher) { search(mine, recorded) }
        } else {
            // No file is opened: nothing to hold.
            scope.launch(workDispatcher) { beats(mine, recorded, known) }
        }
    }

    /** Worker thread. */
    private fun beats(mine: Int, recorded: Recorded, rises: FloatArray) {
        val pieces = EditedTime.pieces(recorded.recordedFrames, recorded.edits)
        wish.outcome(mine, postToMain, { engine.beats(rises, recorded.sampleRate, pieces) }) { beats, cause ->
            searching = null
            if (beats == null) {
                log("tracks: the beats cannot be searched$cause")
            }
            found[recorded.file to recorded.edits] = beats ?: NO_BEATS
            next()
            onSearched()
        }
    }

    /** Worker thread. */
    private fun search(mine: Int, recorded: Recorded) {
        val startedAtNanos = System.nanoTime()
        val (found, cause) = caught { find(mine, recorded) }
        wish.post(mine, postToMain) {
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

    /** Worker thread. Null: failed, or given up. */
    private fun find(mine: Int, recorded: Recorded): FloatArray? = held.hold {
        if (!wish.stands(mine)) {
            return@hold null
        }
        val search = engine.open(recorded.file, recorded.sampleRate, recorded.recordedFrames) ?: return@hold null
        runSteps(search::step, search::result, search::close, { wish.stands(mine) }) { perMille ->
            wish.post(mine, postToMain) {
                reached = perMille
                onSearched()
            }
        }
    }
}

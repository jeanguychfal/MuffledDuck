package com.muffledduck.app.tracks

import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The line across the tracks follows the sound about 30 times a second. */
private const val LINE_PERIOD_MS = 33L

/** After a change while playing: quick taps are applied together. */
private const val RESTART_DELAY_MS = 300L

/** A preparation that lasts longer is shown. */
private const val PREPARING_AFTER_MS = 1000L

private const val PREVIEW_NAME = "Mix"

/** How writing a [Program] ended. */
internal sealed interface Written {
    class Done(val turnedDownDb: Int) : Written

    /** The part at [index] cannot be read. */
    class Gone(val index: Int) : Written

    data object NotWritten : Written

    data object Abandoned : Written
}

/**
 * audio-control thread. Writes [program] by steps, as long as [wanted], and gives [progress] the permille written
 * after each. The target is closed, whatever happens.
 */
internal fun writeProgram(
    engine: TrackEngine,
    program: Program,
    target: File,
    durable: Boolean,
    wanted: () -> Boolean = { true },
    progress: (Int) -> Unit = {},
): Written {
    val writing = engine.write(program, target, durable) ?: return Written.NotWritten
    try {
        var step = MixStep.More
        while (step == MixStep.More && wanted()) {
            step = writing.step()
            progress(writing.permille)
        }
        return when (step) {
            MixStep.More -> Written.Abandoned
            MixStep.Done -> Written.Done(ceil(writing.turnedDownDb).toInt())
            MixStep.SoundGone -> Written.Gone(writing.goneIndex)
            MixStep.NotWritten -> Written.NotWritten
        }
    } finally {
        writing.close()
    }
}

/** The name of the recording of a part, as shown. */
internal fun MixPart.soundName(): String = name

/** The frames of a part as heard, after its edits and its tempo, at its file's rate. */
private fun MixPart.heardFrames(): Long = TimeLine.heard(lengthAfter(recordedFrames, edits) ?: 0, tempo)

/** Where the range of the program starts, in ticks. */
internal fun Program.startTicks(): Long = TimeLine.ticks(first, sampleRate)

/** Where the range ends, in ticks: at the end of the last part at the latest. */
internal fun Program.endTicks(): Long {
    // A converted length is rounded to the nearest frame, as mix::ResampledSource does.
    val last = parts.maxOf { it.startFrame + (it.heardFrames() * sampleRate + it.sampleRate / 2) / it.sampleRate }
    return TimeLine.ticks(minOf(end, last), sampleRate)
}

/**
 * The sound of the window (ADR 0012): writes what is heard to [previewFile], plays it through [playback], and follows
 * it. One sound at a time. A track alone that nothing changes is played itself. What the list of recordings plays is
 * never closed.
 *
 * Called on the main thread. Writing runs on [engineDispatcher] (the audio-control thread, the same instance as
 * [playback]) and the outcome is posted back with [postToMain]. [scope] is a main-thread scope. Times are ticks of
 * the time line.
 */
internal class TrackPlayer(
    private val engine: TrackEngine,
    private val previewFile: File?,
    private val playback: PlaybackController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val listener: Listener,
) {
    interface Listener {
        fun onPosition(ticks: Long)

        /** The end of the range was reached. */
        fun onEnded()

        /** Stopped before the end. Without a [problem], by the system or by something else that plays. */
        fun onStopped(problem: TracksProblem?)

        fun onTurnedDown(db: Int)

        /** How far the preparation of a sound waited for is, in percent; null: none is. */
        fun onPreparing(percent: Int?) {}
    }

    /** What the preview holds, and the sizes of its files and its own when it was written. */
    private class Preview(val program: Program, val sizes: List<Long>, val size: Long, val turnedDownDb: Int)

    /** The sound wanted; null: nothing plays. */
    private var program: Program? = null
    private var position = 0L

    /** What was last given to the player, by this window. */
    private var opened: File? = null

    /** Where the range of the sound in the player starts and ends. */
    private var heardStart = 0L
    private var heardEnd = 0L

    /** The player holds [opened] and is followed by [followJob]. */
    private var following = false
    private var followJob: Job? = null
    private var restartJob: Job? = null

    /** Counts the preparations and their cancellations. */
    @Volatile private var wish = 0

    /** From the start of a preparation until nothing is waited for: ends when the wait is long enough to show. */
    private var waitJob: Job? = null

    /** Of this wait: how far it is, in percent, never going back. */
    private var percent = 0

    /** audio-control thread. */
    private var preview: Preview? = null

    fun play(program: Program, from: Long) {
        restartJob?.cancel()
        if (following && holds()) {
            playback.pause()
        }
        unfollow()
        this.program = program
        position = from
        start()
    }

    /** While playing: nothing if equal; otherwise [program] is heard from the same time after a short silence. */
    fun changeTo(program: Program) {
        if (this.program == null || this.program == program) {
            return
        }
        this.program = program
        // A preparation under way is of the sound as it was.
        wish++
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(RESTART_DELAY_MS)
            restart()
        }
    }

    fun seekTo(ticks: Long) {
        position = ticks
        if (!following || !holds()) {
            return
        }
        val reached = heardStart + TimeLine.ofMs(playback.state.value.durationMs)
        if (restartJob?.isActive == true && ticks !in heardStart..reached) {
            // The sound still heard does not reach there: it stops, and the restart starts from this time.
            playback.pause()
            unfollow()
        } else {
            playback.seekTo(TimeLine.ms(ticks - heardStart))
        }
    }

    /**
     * The time of the time line that is heard at this instant; null: nothing is heard, or a changed sound is being
     * prepared.
     */
    fun heardNow(): Long? {
        val sounding = following && holds() && playback.state.value.playing && !playback.isOpening
        if (program == null || !sounding || restartJob?.isActive == true) {
            return null
        }
        return heardStart + TimeLine.ofMs(playback.positionNowMs())
    }

    /** Also gives up a preparation and a restart. Reports where the sound stopped, if it played. */
    fun pause() {
        if (program == null) {
            return
        }
        val heard = following && holds()
        stop()
        if (heard) {
            playback.pause()
            val player = playback.state.value
            if (!player.failed) {
                position = heardStart + TimeLine.ofMs(player.positionMs)
                listener.onPosition(position)
            }
        }
    }

    /** [pause], and the player forgets what this window gave it. */
    fun close() {
        pause()
        closePlayer()
        opened = null
    }

    /**
     * After a save: the sounds of [files] are now their copies, byte for byte. Nothing plays after this, and the
     * preview stays what it is.
     */
    fun moved(files: Map<File, Recording>) {
        pause()
        // The recording itself may still be loaded: it must be free for the list.
        if (opened in files) {
            closePlayer()
            opened = null
        }
        // Behind a preparation under way, and before the next one.
        scope.launch(engineDispatcher) {
            preview = preview?.let { there ->
                val parts = there.program.parts.map { part ->
                    files[part.file]?.let { part.copy(file = it.file, name = it.name) } ?: part
                }
                Preview(there.program.copy(parts = parts), there.sizes, there.size, there.turnedDownDb)
            }
        }
    }

    /** audio-control thread. */
    fun deletePreview() {
        preview = null
        previewFile?.let { delete(it) }
    }

    private fun restart() {
        // The old sound may have ended or been stopped, and not been noticed yet.
        follow()
        if (program == null) {
            return
        }
        if (following) {
            unfollow()
            playback.pause()
            position = heardStart + TimeLine.ofMs(playback.state.value.positionMs)
            listener.onPosition(position)
        }
        start()
    }

    /** Plays [program] from [position], or from its start if that is outside its range. */
    private fun start() {
        val wanted = program ?: return
        // Also of the recording itself: a preparation under way must not replace it later.
        val mine = ++wish
        if (position < wanted.startTicks() || position >= wanted.endTicks()) {
            position = wanted.startTicks()
            listener.onPosition(position)
        }
        closePlayer()
        val alone = wanted.parts.singleOrNull()
        val untouched = alone != null && alone.edits.isEmpty() && alone.levelDb == 0 && alone.tuning == null &&
            alone.tempo == SAME_TEMPO
        if (alone != null && untouched && wanted.end == Long.MAX_VALUE) {
            val durationMs = alone.recordedFrames * 1000 / alone.sampleRate
            listener.onTurnedDown(0)
            startPlayer(Recording(alone.soundName(), alone.file, alone.file.length(), durationMs))
            return
        }
        val target = previewFile
        if (target == null) {
            cannotPlay()
            return
        }
        beginWait()
        scope.launch(engineDispatcher) {
            var reached = 0
            val written = prepare(wanted, target, { mine == wish }) { permille ->
                // Once for each percent: the steps are many.
                if (permille / 10 > reached) {
                    reached = permille / 10
                    val now = reached
                    postToMain { prepared(mine, now) }
                }
            }
            val size = if (written is Written.Done) target.length() else 0
            postToMain {
                if (mine == wish) {
                    when (written) {
                        is Written.Done -> {
                            listener.onTurnedDown(written.turnedDownDb)
                            val durationMs = TimeLine.ms(wanted.endTicks() - wanted.startTicks())
                            startPlayer(Recording(PREVIEW_NAME, target, size, durationMs))
                        }
                        is Written.Gone -> gone(wanted.parts[written.index])
                        Written.NotWritten -> cannotPlay()
                        Written.Abandoned -> {}
                    }
                }
            }
        }
    }

    /** audio-control thread. The preview is written only if it does not hold [wanted] already. */
    private fun prepare(
        wanted: Program,
        target: File,
        stillWanted: () -> Boolean,
        progress: (Int) -> Unit,
    ): Written {
        if (!stillWanted()) {
            return Written.Abandoned
        }
        val sizes = wanted.parts.map { it.file.length() }
        val there = preview
        // A missing file has a length of 0, which no file of a sound has.
        if (there != null && there.program == wanted && there.sizes == sizes && target.length() == there.size) {
            return Written.Done(there.turnedDownDb)
        }
        preview = null
        val written = writeProgram(engine, wanted, target, durable = false, stillWanted, progress)
        if (written is Written.Done) {
            preview = Preview(wanted, sizes, target.length(), written.turnedDownDb)
        } else {
            delete(target)
        }
        return written
    }

    private fun startPlayer(recording: Recording) {
        val wanted = program ?: return
        heardStart = wanted.startTicks()
        heardEnd = wanted.endTicks()
        opened = recording.file
        playback.play(recording, LINE_PERIOD_MS)
        playback.seekTo(TimeLine.ms(position - heardStart))
        endWait()
        // Only now: until here, the player's position is not yet the one asked for.
        following = true
        followJob?.cancel()
        followJob = scope.launch { playback.state.collect { follow() } }
    }

    private fun unfollow() {
        following = false
        followJob?.cancel()
        followJob = null
    }

    /** Nothing plays, or is about to. */
    private fun stop() {
        wish++
        restartJob?.cancel()
        unfollow()
        program = null
        endWait()
    }

    private fun beginWait() {
        if (waitJob == null) {
            waitJob = scope.launch {
                delay(PREPARING_AFTER_MS)
                listener.onPreparing(percent)
            }
        }
    }

    private fun endWait() {
        waitJob?.cancel()
        waitJob = null
        percent = 0
        listener.onPreparing(null)
    }

    /** The preparation [mine] is at [reached] percent. */
    private fun prepared(mine: Int, reached: Int) {
        val wait = waitJob
        if (mine == wish && wait != null && reached > percent) {
            percent = reached
            if (wait.isCompleted) {
                listener.onPreparing(percent)
            }
        }
    }

    /** Keeps the time with the player. */
    private fun follow() {
        if (!following) {
            return
        }
        val player = playback.state.value
        if (!holds()) {
            stop()
            listener.onStopped(null)
        } else if (player.failed) {
            val part = program?.parts?.singleOrNull()
            if (part != null && part.file == opened && !part.file.isFile) {
                gone(part)
            } else {
                cannotPlay()
            }
        } else if (player.playing) {
            position = heardStart + TimeLine.ofMs(player.positionMs)
            listener.onPosition(position)
        } else if (player.positionMs == 0L) {
            // The player is back at its start: the end was reached.
            if (restartJob?.isActive == true && checkNotNull(program).endTicks() > heardEnd) {
                // The sound about to be heard goes on further: the restart starts from here.
                unfollow()
                position = heardEnd
                listener.onPosition(position)
            } else {
                stop()
                listener.onEnded()
            }
        } else {
            position = heardStart + TimeLine.ofMs(player.positionMs)
            stop()
            listener.onPosition(position)
            listener.onStopped(null)
        }
    }

    private fun gone(part: MixPart) {
        log("tracks: a sound cannot be read")
        stop()
        listener.onStopped(TracksProblem.SoundGone(part.soundName()))
    }

    private fun cannotPlay() {
        log("tracks: cannot be played")
        stop()
        listener.onStopped(TracksProblem.CannotPlay)
    }

    private fun holds(): Boolean = opened != null && playback.state.value.recording?.file == opened

    /**
     * Closes the playback if the player holds what this window gave it. A recording that plays when the window does
     * not follow it was started by the list.
     */
    private fun closePlayer() {
        if (holds() && (opened == previewFile || !playback.state.value.playing)) {
            playback.close()
        }
    }

    private fun delete(file: File) {
        if (!file.delete() && file.exists()) {
            log("tracks: a temporary file cannot be deleted")
        }
    }
}

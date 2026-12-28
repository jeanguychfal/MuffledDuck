package com.muffledduck.app.ui.tracks

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.linesOf
import com.muffledduck.app.tracks.shownLines
import com.muffledduck.app.tracks.ticks
import com.muffledduck.app.tracks.ticksAt
import kotlin.math.abs

/** Where lines would be nearer than this, only one in 2, 4, 8… is drawn (design 008). */
internal val LINE_APART = 8.dp

/** A line is held only where the lines are drawn this far apart. */
internal val HOLD_APART = 32.dp

/** How near the finger must be to the line that it holds. */
internal val HOLD_REACH = 16.dp

/** How near a held line comes to one of the reference before it sticks. */
internal val STICK_WITHIN = 8.dp

/** In the list, a start sticks only where the lines are this far apart. */
internal val LIST_APART = 16.dp
private val LINE_WIDTH = 1.dp
private val EDGE_WIDTH = 1.dp

/** Two BPM this near are the same, to a float's precision (ADR 0019). */
private const val AS_NEAR = 0.1001f

/**
 * The beat lines of [track] on the time line, in ticks and in order. [frames] are of its recording, in order: a line is
 * in each copy of the part that it is in, and nowhere where its sound is cut. Found by bisection: there can be
 * thousands.
 */
internal class TrackBeats(private val track: Track, private val frames: LongArray, bpm: Float = 0f) {
    /** The beats a minute of the lines as heard, in the count of the reference. */
    val heardBpm: Float = bpm * track.tempo / SAME_TEMPO

    private val pieces = EditedTime.pieces(track.recordedFrames, track.edits)

    /** For each piece, the first of [frames] in it, and how many lines the pieces before it have. */
    private val from = IntArray(pieces.size)
    private val before = IntArray(pieces.size + 1)

    init {
        for ((i, piece) in pieces.withIndex()) {
            from[i] = firstAtLeast(0, frames.size) { frames[it] >= piece.recorded }
            val end = firstAtLeast(from[i], frames.size) { frames[it] >= piece.recorded + piece.length }
            before[i + 1] = before[i] + end - from[i]
        }
    }

    val size: Int get() = before[pieces.size]

    /** How far apart two lines are at this tempo, in ticks; the most there is with a single one. */
    val spacing: Long = if (frames.size < 2) {
        Long.MAX_VALUE
    } else {
        track.ticks((frames.last() - frames.first()) / (frames.size - 1))
    }

    fun at(index: Int): Long {
        val i = firstAtLeast(0, pieces.size) { before[it + 1] > index }
        val piece = pieces[i]
        return track.ticksAt(piece.first + frames[from[i] + index - before[i]] - piece.recorded)
    }

    /** The first line at [ticks] or after it; [size]: none. */
    fun lowerBound(ticks: Long): Int = firstAtLeast(0, size) { at(it) >= ticks }

    /** The line nearest to [ticks]; -1: there is none. */
    fun nearest(ticks: Long): Int {
        val after = lowerBound(ticks)
        return when {
            after == 0 -> if (size == 0) -1 else 0
            after == size || ticks - at(after - 1) <= at(after) - ticks -> after - 1
            else -> after
        }
    }
}

/** The first of [low] until [high] that [reached], which holds from there on; [high]: none. */
private fun firstAtLeast(low: Int, high: Int, reached: (Int) -> Boolean): Int {
    var first = low
    var end = high
    while (first < end) {
        val middle = (first + end) ushr 1
        if (reached(middle)) {
            end = middle
        } else {
            first = middle + 1
        }
    }
    return first
}

/**
 * The lines of the reference and those of the current track (ADR 0019). [full]: the current track is the reference,
 * its lines are [ours] and have the full height.
 */
internal class Beats(val theirs: TrackBeats?, val ours: TrackBeats?, val full: Boolean)

/** The lines that are drawn, in ticks. */
internal class DrawnBeats(val theirs: LongArray, val ours: LongArray)

/** The lines of [state]; null: none. */
internal fun beatsOf(state: TracksState): Beats? {
    val shown = state.shownLines ?: return null
    val current = state.current ?: return null
    val reference = state.tracks.firstOrNull { it.id == shown.referenceId } ?: return null
    val theirs = shown.reference?.let { TrackBeats(reference, it.frames, it.bpm) }
    return if (current.id == reference.id) {
        Beats(null, theirs, full = true)
    } else {
        Beats(theirs, shown.track?.let { TrackBeats(current, it.frames, it.bpm) }, full = false)
    }
}

/**
 * The lines of the lane of [track], shown at [start], thinned as in the large view: beside those of the reference, so
 * that matched lines are one under the other. Null: none.
 */
internal fun beatsOfLane(state: TracksState, track: Track, start: Long): Beats? {
    val lines = state.linesOf(track.id)?.takeIf { it.frames.isNotEmpty() } ?: return null
    val reference = state.tracks.firstOrNull { it.id == state.match?.reference && it.id != track.id }
    val theirs = reference?.let { other -> state.linesOf(other.id)?.let { TrackBeats(other, it.frames, it.bpm) } }
    return Beats(theirs, TrackBeats(track.copy(start = start), lines.frames, lines.bpm), full = theirs == null)
}

/**
 * What a drag of the track [id] in the list can stick to: its lines, from its start, and those of the reference. None
 * without both, where one of them has lines nearer than [apart] ticks, or where the two are not at the same tempo; none
 * either for the reference.
 */
internal fun beatsToStickTo(state: TracksState, id: Int, apart: Long): Pair<LongArray, LongArray> {
    val beats = beatsOf(state.copy(currentId = id))
    val ours = beats?.ours
    val theirs = beats?.theirs
    if (ours == null || theirs == null || minOf(ours.spacing, theirs.spacing) < apart ||
        !sameTempo(ours.heardBpm, theirs.heardBpm)
    ) {
        return LongArray(0) to LongArray(0)
    }
    val start = state.tracks.first { it.id == id }.start
    return LongArray(ours.size) { ours.at(it) - start } to LongArray(theirs.size) { theirs.at(it) }
}

/** [bpm] is that of [reference] within 0.1, or half or double of it: the lines of the two then make one grid. */
internal fun sameTempo(bpm: Float, reference: Float): Boolean =
    floatArrayOf(0.5f, 1f, 2f).any { abs(bpm * it - reference) <= AS_NEAR }

/**
 * Those of [view], one in 2, 4, 8… where they would be less than [apart] ticks from one another. Of the current track,
 * the ones drawn are those nearest to the drawn ones of the reference, so that matched lines still make one line, also
 * after a cut or a copy. Where the reference has no line, before it, after it or in its silences, every so many from
 * the ones beside it. At two tempos, a line that would be too near the one drawn before is passed over.
 */
internal fun Beats.inView(view: FrameRange, apart: Long): DrawnBeats {
    val theirStep = theirs?.let { step(it.spacing, apart) } ?: 1
    val drawnOurs = when {
        ours == null || ours.size == 0 -> LongArray(0)
        theirs == null || theirs.size == 0 -> ours.drawn(view, step(ours.spacing, apart), 0)
        else -> ours.beside(theirs, theirStep, view, step(ours.spacing, apart), apart)
    }
    return DrawnBeats(theirs?.drawn(view, theirStep, 0) ?: LongArray(0), drawnOurs)
}

/** The lines of [view] that are drawn beside one in [theirStep] of [theirs], which has lines; [step] elsewhere. */
private fun TrackBeats.beside(
    theirs: TrackBeats,
    theirStep: Int,
    view: FrameRange,
    step: Int,
    apart: Long,
): LongArray {
    // All are drawn: there is nothing to choose.
    if (step == 1) {
        return drawn(view, 1, 0)
    }
    // A line of the two is one beat of both within half of their distance. Where one is halfway between two, as with
    // beats counted between the others, the earlier one is taken each time, rounding or not.
    val half = spacing / 2
    val early = half + spacing / 16
    // The line that is one beat with the one of the reference at [index]; -1: none.
    fun takenBy(index: Int): Int {
        val at = theirs.at(index)
        val own = lowerBound(at - early)
        return if (own < size && at(own) - at <= half) own else -1
    }
    // Far enough after the line at [last] to be drawn too: [step] lines on, or [apart] where a silence is between.
    fun farEnough(own: Int, last: Int) = own - last >= step || at(own) - at(last) >= apart
    // Back to a line before the view that is drawn whatever comes before it, being far enough from the one that the
    // reference takes before it: what is drawn in the view is counted from there, the same for every view.
    var index = theirs.lowerBound(view.first - half) / theirStep * theirStep
    var found = -1
    var foundAt = 0
    while (index > 0) {
        index -= theirStep
        val own = takenBy(index)
        if (own >= 0 && own != found) {
            if (found >= 0 && farEnough(found, own)) {
                index = foundAt
                break
            }
            if (at(own) < view.first) {
                found = own
                foundAt = index
            }
        }
        if (theirs.at(index) < at(0) - half) {
            break
        }
    }
    // Every line taken, and "every so many" from each: back to the start from the first one, on up to the next one,
    // and on to the end from the last one.
    val lines = ArrayList<Long>()
    fun draw(own: Int) {
        if (at(own) in view.first..view.end) {
            lines.add(at(own))
        }
    }
    var last = -1
    while (index < theirs.size && theirs.at(index) - at(size - 1) <= early) {
        val own = takenBy(index)
        if (own >= 0 && (last < 0 || (own > last && farEnough(own, last)))) {
            val before = if (last < 0) own % step until own step step else last + step..own - step step step
            for (between in before) {
                draw(between)
            }
            draw(own)
            last = own
            if (at(own) > view.end) {
                break
            }
        }
        index += theirStep
    }
    if (last < 0) {
        return drawn(view, step, 0)
    }
    for (after in last + step until size step step) {
        draw(after)
    }
    return lines.toLongArray()
}

/** One in how many is drawn. */
private fun step(spacing: Long, apart: Long): Int {
    var step = 1
    while (spacing < apart && spacing * step < apart && step < 1 shl 30) {
        step *= 2
    }
    return step
}

/** The lines of [view] that are [step] apart, [anchor] being one of them. */
private fun TrackBeats.drawn(view: FrameRange, step: Int, anchor: Int): LongArray {
    var i = lowerBound(view.first)
    i += Math.floorMod(anchor - i, step)
    val end = lowerBound(view.end + 1)
    val count = if (i < end) (end - i - 1) / step + 1 else 0
    return LongArray(count) { at(i + it * step) }
}

/**
 * A beat line, with an [edge] on each side in the colour of the background: no one colour is bright enough against both
 * the waveform and the background, so the edge sets the line off the waveform and the line stands out from the edge.
 */
internal class BeatColors(val line: Color, val edge: Color)

@Composable
internal fun beatColors(): BeatColors =
    BeatColors(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.surface)

/**
 * The lines of the large view (design 008): the reference in the upper half, the current track in the lower; the
 * reference alone, when it is the current track, over the full height.
 */
internal fun DrawScope.drawBeats(view: FrameRange, beats: DrawnBeats, full: Boolean, colors: BeatColors) {
    val geometry = WaveformGeometry(view, size.width, TIME_MARGIN.toPx())
    val half = size.height / 2
    drawLines(geometry, beats.theirs, 0f, half, colors)
    drawLines(geometry, beats.ours, if (full) 0f else half, size.height, colors)
}

private fun DrawScope.drawLines(
    geometry: WaveformGeometry,
    ticks: LongArray,
    top: Float,
    bottom: Float,
    colors: BeatColors,
) {
    val width = LINE_WIDTH.toPx()
    for (at in ticks) {
        val x = geometry.xOf(at)
        drawLine(colors.edge, Offset(x, top), Offset(x, bottom), width + 2 * EDGE_WIDTH.toPx())
        drawLine(colors.line, Offset(x, top), Offset(x, bottom), width)
    }
}

/** The lines of a lane, over its shape: those of [beats] that are its own, [LIST_APART] or more from one another. */
internal fun Modifier.laneBeats(view: FrameRange, beats: Beats?, colors: BeatColors): Modifier =
    if (beats == null) {
        this
    } else {
        drawWithCache {
            val margin = TIME_MARGIN.toPx()
            val width = maxOf(1f, size.width - 2 * margin)
            val apart = (LIST_APART.toPx().toDouble() / width * (view.end - view.first)).toLong()
            val ticks = beats.inView(view, apart).ours
            val geometry = WaveformGeometry(view, size.width, margin)
            onDrawWithContent {
                drawContent()
                drawLines(geometry, ticks, 0f, size.height, colors)
            }
        }
    }

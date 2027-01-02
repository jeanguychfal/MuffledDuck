package com.muffledduck.app.ui.tracks

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.heardMarks
import com.muffledduck.app.tracks.heardSections
import com.muffledduck.app.tracks.linesOf
import com.muffledduck.app.tracks.marking
import com.muffledduck.app.tracks.sectionTempo
import com.muffledduck.app.tracks.shownLines
import com.muffledduck.app.tracks.ticks
import com.muffledduck.app.tracks.ticksAt
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/** Where lines would be nearer than this, only one in 2, 4, 8… is drawn (design 008). */
internal val LINE_APART = 8.dp

/** In the list, a start sticks only where the lines are this far apart. */
internal val LIST_APART = 16.dp
private val LINE_WIDTH = 1.dp
private val EDGE_WIDTH = 1.dp

/** Three times a line, so that the two are told apart without colour (design 010). */
private val MARK_WIDTH = LINE_WIDTH * 3
private val HANDLE_RADIUS = 6.dp
private val HELD_DOT = 4.dp
private val LANE_HANDLE_RADIUS = 4.dp

/** Beside the number in the flag of a section: more than half of the cursor's line, which may stand on its start. */
private val FLAG_PADDING = 4.dp

/** The band of the next place, at the bottom. */
private val BAND_HEIGHT = 12.dp
private val LANE_BAND_HEIGHT = 6.dp
private const val BAND_ALPHA = 0.35f

/** Two BPM this near are the same, to a float's precision (ADR 0019). */
private const val AS_NEAR = 0.1001f

/** The most that two counts are apart, as a power of 2: each track 2 to the 3rd either way, and 2 between them. */
private const val MOST_DOUBLINGS = 7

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
    } else if (track.sections.isNotEmpty()) {
        nearestSection()
    } else if (track.speedMap.nodes.isEmpty()) {
        track.ticks((frames.last() - frames.first()) / (frames.size - 1))
    } else {
        usualGap()
    }

    /**
     * Of the lines as heard, the middle one of their distances: the speed of an evened track varies, so no one stretch
     * of its recording says it. A cut or a copy changes a few of the distances only.
     */
    private fun usualGap(from: Int = 0, end: Int = size): Long {
        val gaps = LongArray(maxOf(0, end - from - 1)) { at(from + it + 1) - at(from + it) }
        gaps.sort()
        return if (gaps.isEmpty()) Long.MAX_VALUE else gaps[gaps.size / 2]
    }

    /**
     * With sections, each has its own tempo and lines: the usual distance in the one whose lines are nearest to one
     * another, so that none is drawn closer than asked.
     */
    private fun nearestSection(): Long {
        val ends = track.heardSections().map { lowerBound(track.ticksAt(it.end)) }
        var from = 0
        var least = Long.MAX_VALUE
        for (end in ends) {
            least = minOf(least, usualGap(from, end))
            from = end
        }
        return least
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

/** The lines of one track and those of the reference of the lane, as they come: see [laneLines]. */
internal class LaneLines(val own: BeatLines?, val theirs: BeatLines?)

/** The reference of the lane of [track]; null: none, or it is [track]. */
internal fun TracksState.referenceOf(track: Track): Track? =
    tracks.firstOrNull { it.id == match?.reference && it.id != track.id }

/** What [beatsOfLane] and the lane of [track] need of its lines; working them out takes a while for a long track. */
internal fun TracksState.laneLines(track: Track): LaneLines =
    LaneLines(linesOf(track.id), referenceOf(track)?.let { linesOf(it.id) })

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
internal fun beatsOfLane(state: TracksState, track: Track, start: Long, lane: LaneLines = state.laneLines(track)): Beats? {
    val lines = lane.own?.takeIf { it.frames.isNotEmpty() } ?: return null
    val theirs = state.referenceOf(track)?.let { other -> lane.theirs?.let { TrackBeats(other, it.frames, it.bpm) } }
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
    // Nor a track with sections at several tempos: its lines are at no one of them.
    val several = state.tracks.first { it.id == id }.let { track -> track.sections.any { it.tempo != track.tempo } }
    if (ours == null || theirs == null || several || minOf(ours.spacing, theirs.spacing) < apart ||
        !sameTempo(ours.heardBpm, theirs.heardBpm)
    ) {
        return LongArray(0) to LongArray(0)
    }
    val start = state.tracks.first { it.id == id }.start
    return LongArray(ours.size) { ours.at(it) - start } to LongArray(theirs.size) { theirs.at(it) }
}

/**
 * [bpm] is that of [reference] within 0.1 once doubled or halved as far as a match and the counts of the two tracks can
 * set them apart: the lines of the two then make one grid.
 */
internal fun sameTempo(bpm: Float, reference: Float): Boolean =
    (-MOST_DOUBLINGS..MOST_DOUBLINGS).any { abs(bpm * 2f.pow(it) - reference) <= AS_NEAR }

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

/**
 * The marks that are drawn in the large view, in ticks and in order: those of the reference and those of the current
 * track. [full]: the current track is the reference, or the only one, and its marks are [ours].
 */
internal class DrawnMarks(val theirs: LongArray, val ours: LongArray, val full: Boolean)

private fun Track.markTicks(): LongArray = heardMarks().let { marks -> LongArray(marks.size) { marks[it].ticks } }

/** The marks of [state]: none without the Tempo tool. */
internal fun marksOf(state: TracksState): DrawnMarks {
    val current = state.current?.takeIf { state.tool == Tool.Tempo }
        ?: return DrawnMarks(LongArray(0), LongArray(0), full = true)
    val reference = state.tracks.firstOrNull { it.id == state.match?.reference && it.id != current.id }
    return DrawnMarks(reference?.markTicks() ?: LongArray(0), current.markTicks(), full = reference == null)
}

/** The marks of the lane of [track], shown at [start]. */
internal fun marksOfLane(state: TracksState, track: Track, start: Long): LongArray =
    if (state.tool == Tool.Tempo) track.copy(start = start).markTicks() else LongArray(0)

/**
 * Where the current track of [state] is best marked next: two of its beats around that place, in ticks, moved by
 * [moved] as its lane is while dragged. Null: no place is named.
 */
internal fun nextPlace(state: TracksState, moved: Long = 0, lines: BeatLines? = null): FrameRange? {
    val next = state.marking?.next ?: return null
    val current = state.current ?: return null
    val bpm = (lines ?: state.linesOf(current.id))?.bpm?.takeIf { it > 0f } ?: return null
    val beat = (TICKS_PER_SECOND * 60.0 * SAME_TEMPO / (bpm.toDouble() * state.sectionTempo)).roundToLong()
    return FrameRange(maxOf(0, next + moved - beat), maxOf(0, next + moved + beat))
}

/** Where a section starts, in [ticks], and the [number] in its flag, counted as "section 2/3" counts. */
internal data class SectionStart(val ticks: Long, val number: Int)

/**
 * Where the heard sections of this track change, in order: not the start of the track. One in a repeated part is in each
 * copy; one that is cut away, nowhere. A start need not have a mark, as after *Save this sound*.
 */
internal fun Track.sectionStarts(): List<SectionStart> {
    if (sections.isEmpty()) {
        return emptyList()
    }
    val heard = heardSections()
    val numbers = heard.map { it.n }.distinct().sorted()
    return heard.drop(1).map { SectionStart(ticksAt(it.first), numbers.indexOf(it.n) + 1) }
}

/** The starts of the sections of the current track of [state]: none without the Tempo tool. */
internal fun startsOf(state: TracksState): List<SectionStart> =
    state.current?.takeIf { state.tool == Tool.Tempo }?.sectionStarts().orEmpty()

/** The starts of the sections in the lane of [track], shown at [start]. */
internal fun startsOfLane(state: TracksState, track: Track, start: Long): LongArray =
    if (state.tool != Tool.Tempo || track.sections.isEmpty()) {
        LongArray(0)
    } else {
        track.copy(start = start).sectionStarts().map { it.ticks }.toLongArray()
    }

/** The pale band of the next [place], along the bottom: about here, not here. */
private fun DrawScope.drawPlace(view: FrameRange, place: FrameRange, height: Float, color: Color) {
    val first = maxOf(place.first, view.first)
    val end = minOf(place.end, view.end)
    if (end <= first) {
        return
    }
    val geometry = WaveformGeometry(view, size.width, TIME_MARGIN.toPx())
    val left = geometry.xOf(first)
    drawRect(color.copy(alpha = BAND_ALPHA), Offset(left, size.height - height), Size(geometry.xOf(end) - left, height))
}

/** Those of [ticks] that are in [view], from [top] to [bottom], with a round handle of [radius] at the bottom. */
private fun DrawScope.drawMarks(
    view: FrameRange,
    ticks: LongArray,
    top: Float,
    bottom: Float,
    radius: Float,
    colors: BeatColors,
) {
    val geometry = WaveformGeometry(view, size.width, TIME_MARGIN.toPx())
    val width = MARK_WIDTH.toPx()
    val edge = EDGE_WIDTH.toPx()
    for (at in ticks) {
        if (at !in view.first..view.end) {
            continue
        }
        val x = geometry.xOf(at)
        drawLine(colors.edge, Offset(x, top), Offset(x, bottom), width + 2 * edge)
        drawLine(colors.line, Offset(x, top), Offset(x, bottom), width)
        if (radius > 0f) {
            val handle = Offset(x, bottom - radius - edge)
            drawCircle(colors.edge, radius + edge, handle)
            drawCircle(colors.line, radius, handle)
        }
    }
}

/** The marks of the large view, each in the half of its track, as the lines are. */
internal fun DrawScope.drawMarks(view: FrameRange, marks: DrawnMarks, colors: BeatColors) {
    val half = size.height / 2
    val radius = HANDLE_RADIUS.toPx()
    drawMarks(view, marks.theirs, 0f, half, radius, colors)
    drawMarks(view, marks.ours, if (marks.full) 0f else half, size.height, radius, colors)
}

/**
 * The starts of sections in the large view: each a line as thick as a mark over the full height, with its number in a
 * flag at the top, whose text [numbers] has, by number. Its handle, if it has a mark, is that of the mark.
 */
internal fun DrawScope.drawStarts(
    view: FrameRange,
    starts: List<SectionStart>,
    numbers: Map<Int, TextLayoutResult>,
    colors: BeatColors,
) {
    val ticks = LongArray(starts.size) { starts[it].ticks }
    drawMarks(view, ticks, 0f, size.height, 0f, colors)
    val geometry = WaveformGeometry(view, size.width, TIME_MARGIN.toPx())
    val edge = EDGE_WIDTH.toPx()
    val padding = FLAG_PADDING.toPx()
    for (start in starts) {
        val number = numbers[start.number]
        if (start.ticks !in view.first..view.end || number == null) {
            continue
        }
        val x = geometry.xOf(start.ticks)
        val flag = Size(number.size.width + 2 * padding, number.size.height.toFloat())
        drawRect(colors.edge, Offset(x - edge, 0f), Size(flag.width + 2 * edge, flag.height + edge))
        drawRect(colors.line, Offset(x, 0f), flag)
        drawText(number, colors.edge, Offset(x + padding, 0f))
    }
}

/** The dotted line at the mark that the finger holds, which crosses all tracks. */
internal fun DrawScope.drawHeld(view: FrameRange, ticks: Long, colors: BeatColors) {
    if (ticks !in view.first..view.end) {
        return
    }
    val x = WaveformGeometry(view, size.width, TIME_MARGIN.toPx()).xOf(ticks)
    val dots = PathEffect.dashPathEffect(floatArrayOf(HELD_DOT.toPx(), HELD_DOT.toPx()))
    val width = MARK_WIDTH.toPx()
    drawLine(colors.edge, Offset(x, 0f), Offset(x, size.height), width + 2 * EDGE_WIDTH.toPx(), pathEffect = dots)
    drawLine(colors.line, Offset(x, 0f), Offset(x, size.height), width, pathEffect = dots)
}

/** The band of the next place in the large view. */
internal fun DrawScope.drawNextPlace(view: FrameRange, place: FrameRange, colors: BeatColors) {
    drawPlace(view, place, BAND_HEIGHT.toPx(), colors.line)
}

/**
 * The lines of a lane, over its shape: those of [beats] that are its own, [LIST_APART] or more from one another; its
 * [marks], all of them; and the band of the [next] place.
 */
internal fun Modifier.laneBeats(
    view: FrameRange,
    beats: Beats?,
    marks: LongArray,
    next: FrameRange?,
    colors: BeatColors,
    starts: LongArray = LongArray(0),
): Modifier =
    if (beats == null && marks.isEmpty() && next == null && starts.isEmpty()) {
        this
    } else {
        drawWithCache {
            val margin = TIME_MARGIN.toPx()
            val width = maxOf(1f, size.width - 2 * margin)
            val apart = (LIST_APART.toPx().toDouble() / width * (view.end - view.first)).toLong()
            val ticks = beats?.inView(view, apart)?.ours ?: LongArray(0)
            val geometry = WaveformGeometry(view, size.width, margin)
            onDrawWithContent {
                drawContent()
                if (next != null) {
                    drawPlace(view, next, LANE_BAND_HEIGHT.toPx(), colors.line)
                }
                drawLines(geometry, ticks, 0f, size.height, colors)
                drawMarks(view, starts, 0f, size.height, 0f, colors)
                drawMarks(view, marks, 0f, size.height, LANE_HANDLE_RADIUS.toPx(), colors)
            }
        }
    }

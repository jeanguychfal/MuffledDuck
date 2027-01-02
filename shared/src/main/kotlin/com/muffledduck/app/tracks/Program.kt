package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TimeLine
import java.io.File

/**
 * What is heard or exported. [first] and [end] are frames at [sampleRate], without [end]; an [end] of
 * Long.MAX_VALUE is the end of the last part.
 */
data class Program(val parts: List<MixPart>, val sampleRate: Int, val first: Long, val end: Long)

/**
 * The map of the recording of [track]; null: not searched. A map of another rate or length is of what the file held
 * before it was overwritten outside the app: it is not used.
 */
internal fun Map<File, PitchMap>.of(track: Track): PitchMap? = get(track.recording.file)
    ?.takeIf { it.sampleRate == track.sampleRate && it.recordedFrames == track.recordedFrames }

/**
 * Everything that is not muted, or with [only] and two tracks or more the [current] one, muted or not. A [selection]
 * of [current], in its frames, keeps that stretch of time. A track is tuned if [pitchMaps] has the map of its recording.
 * Null: nothing to hear.
 */
internal fun programOf(
    tracks: List<Track>,
    current: Track,
    only: Boolean,
    selection: FrameRange?,
    pitchMaps: Map<File, PitchMap> = emptyMap(),
): Program? {
    val alone = only && tracks.size > 1
    val heard = if (alone) listOf(current) else tracks.filterNot { it.muted }
    if (heard.isEmpty()) {
        return null
    }
    val sampleRate = if (alone) current.sampleRate else tracks.maxOf { it.sampleRate }
    fun frame(ticks: Long): Long = TimeLine.frames(ticks, sampleRate)

    var first = frame(heard.minOf { it.start })
    var end = Long.MAX_VALUE
    if (selection != null) {
        first = frame(current.ticksAt(selection.first))
        end = frame(current.ticksAt(selection.end))
        // The mixer refuses an empty range: nothing is heard after the last sound.
        if (first >= minOf(end, frame(heard.maxOf { it.end }))) {
            return null
        }
    }
    val parts = heard.map {
        val tuning = NoteRules.tuning(it.autotune, pitchMaps.of(it))
        MixPart(
            it.recording.file, it.sampleRate, it.recordedFrames, it.edits, frame(it.start), it.levelDb,
            name = it.recording.name, tuning = tuning, tempo = it.tempo, nodes = it.speedMap.nodes.asList(),
        )
    }
    return Program(parts, sampleRate, first, end)
}

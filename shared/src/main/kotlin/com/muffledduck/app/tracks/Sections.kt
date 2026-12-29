package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine

/*
 * The sections of a track (ADR 0023). The first one, 0, starts at the start of the recording and has [Track.tempo];
 * section n >= 1 is Track.sections[n - 1]. Frames are those of the edited sound, unless said. Pure functions.
 */

/** A section as it is heard: from [first] up to, without, [end] it is section [n]. */
internal class HeardSection(val n: Int, val first: Long, val end: Long)

/** What a section of a track is known by. */
data class PartId(val track: Int, val section: Int = 0)

/** The tempo of the section [n]. */
internal fun Track.tempoOf(n: Int): Int = if (n == 0) tempo else sections[n - 1].tempo

/**
 * The sections that are heard, in order and with no gap: one in a repeated part, once in each copy; one that is cut
 * away, not at all. The silence between two copies is of the section before it.
 */
internal fun Track.heardSections(): List<HeardSection> {
    val heard = mutableListOf<HeardSection>()
    var done = 0L
    fun add(n: Int, end: Long) {
        if (end <= done) {
            return
        }
        val last = heard.lastOrNull()
        if (last?.n == n) {
            heard[heard.lastIndex] = HeardSection(n, last.first, end)
        } else {
            heard.add(HeardSection(n, done, end))
        }
        done = end
    }
    for (piece in EditedTime.pieces(recordedFrames, edits)) {
        add(heard.lastOrNull()?.n ?: 0, piece.first)
        var n = sections.count { it.start <= piece.recorded }
        val pieceEnd = piece.recorded + piece.length
        while (done < piece.first + piece.length) {
            val end = minOf(pieceEnd, sections.getOrNull(n)?.start ?: pieceEnd)
            add(n, piece.first + end - piece.recorded)
            n++
        }
    }
    add(heard.lastOrNull()?.n ?: 0, numFrames)
    return heard
}

/** The sound of this track from [first] up to [end], as a track without sections at [tempo]; its start is not moved. */
internal fun Track.slice(first: Long, end: Long, tempo: Int): Track = copy(
    tempo = tempo,
    sections = emptyList(),
    edits = edits + Edit(EditKind.Trim, FrameRange(first, end)),
    numFrames = end - first,
)

/**
 * The section [n] as a track of its own, where it is heard first; null: it is cut away. This track, if it has no split.
 * Its last frame is the first one of the section that follows, so that a mark there is in both.
 *
 * It is for lines and BPM: only the map of the whole track says where a frame is heard. That of a part starts with it,
 * and can be some milliseconds off further on, in an evened track or beside a section of a few frames.
 */
internal fun Track.part(n: Int): Track? {
    if (sections.isEmpty()) {
        return takeIf { n == 0 }
    }
    val heard = heardSections()
    val i = heard.indexOfFirst { it.n == n }
    if (i < 0) {
        return null
    }
    val next = heard.getOrNull(i + 1)
    val end = heard[i].end + if (next != null && next.n > n) 1 else 0
    return slice(heard[i].first, end, tempoOf(n)).copy(start = ticksAt(heard[i].first))
}

/** The tempo of each section that is heard, in the order of the sections; without sections, that of the track. */
internal fun Track.heardTempos(): List<Int> =
    if (sections.isEmpty()) listOf(tempo) else heardSections().map { it.n }.distinct().sorted().map { tempoOf(it) }

/** The section heard at [ticks] of the time line: before the track the first one, after it the last. */
internal fun Track.sectionAt(ticks: Long): Int {
    val heard = heardSections()
    return (heard.firstOrNull { ticks < ticksAt(it.end) } ?: heard.last()).n
}

/**
 * With a section that starts at [mark], a frame of the recording: the same tempo on both sides, so nothing is heard
 * differently. This track if a section starts there already, or there are [MAX_SECTIONS].
 */
internal fun Track.split(mark: Long): Track {
    if (mark <= 0 || mark >= recordedFrames || sections.size >= MAX_SECTIONS || sections.any { it.start == mark }) {
        return this
    }
    val n = sections.count { it.start < mark }
    return copy(sections = sections.take(n) + Section(mark, tempoOf(n)) + sections.drop(n))
}

/**
 * With the section [n], 1 or more, joined with the one before, whose tempo goes on: as near as [withTempo] allows it
 * for the two together. This track if they would end after 31 minutes even so.
 */
internal fun Track.joined(n: Int): Track {
    val former = tempoOf(n)
    val joined = copy(sections = sections.filterIndexed { i, _ -> i != n - 1 })
    val tempo = joined.tempoOf(n - 1)
    // At one tempo, both are within the limits already.
    if (tempo == former) {
        return joined
    }
    return joined.withTempo(n - 1, tempo).takeIf { it.end <= TimeLine.LONGEST } ?: this
}

/**
 * With [tempo] for the section [n], as near as the limits allow: every part of an evened section within 70 to 150% of
 * the recording, wherever it is heard, and the track, as it will be, ending at [TimeLine.LONGEST] at the latest.
 */
internal fun Track.withTempo(n: Int, tempo: Int): Track {
    if (sections.isEmpty()) {
        return copy(tempo = Placing.tempo(this, tempo))
    }
    var slowest = SLOWEST_TEMPO
    var fastest = FASTEST_TEMPO
    for (heard in heardSections().filter { it.n == n }) {
        val limits = slice(heard.first, heard.end, tempoOf(n)).speedMap.tempos
        slowest = maxOf(slowest, limits.first)
        fastest = minOf(fastest, limits.last)
    }
    fun at(value: Int): Track = if (n == 0) {
        copy(tempo = value)
    } else {
        copy(sections = sections.mapIndexed { i, it -> if (i == n - 1) it.copy(tempo = value) else it })
    }
    fun fits(track: Track) = track.end <= TimeLine.LONGEST
    val wanted = tempo.coerceIn(slowest, fastest)
    val next = at(wanted)
    if (fits(next)) {
        return next
    }
    // Faster is shorter: the slowest one above that fits, or the fastest if none does.
    var no = wanted
    var yes = fastest
    while (yes - no > 1) {
        val middle = (no + yes) / 2
        if (fits(at(middle))) {
            yes = middle
        } else {
            no = middle
        }
    }
    return at(yes)
}

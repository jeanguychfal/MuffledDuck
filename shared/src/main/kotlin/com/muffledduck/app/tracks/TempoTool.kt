package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import kotlin.math.roundToInt

/** What the step of one use of the slider, or of one held button, is known by. */
internal data class TempoUse(val trackId: Int, val press: Int)

/**
 * The Tempo tool while it is open (ADR 0018): the tempo of the current track, which the window shows from the state.
 * Opening removes the selection, and none is made while it is open. Main thread, no file.
 */
internal class TempoTool(private val window: ToolWindow) {
    /** Nothing if [TracksState.canTempo] is false. */
    fun open() {
        val s = window.state
        if (s.canTempo) {
            window.show(s.copy(tool = Tool.Tempo, selection = null))
        }
    }

    /**
     * [tempo] for the current track, as near as [Placing.tempo] allows: one step, or none if it changes nothing.
     * Changes of one [use] in a row are one step. A whole view stays whole.
     */
    fun set(tempo: Int, use: Any?) {
        val s = window.state
        if (s.tool != Tool.Tempo || !s.ready) {
            return
        }
        val track = s.current ?: return
        val next = track.copy(tempo = Placing.tempo(track, tempo))
        if (next == track) {
            return
        }
        val view = if (s.view == FrameRange(0, s.whole)) {
            FrameRange(0, Placing.whole(s.tracks.map { if (it.id == next.id) next else it }))
        } else {
            s.view
        }
        // In frames, the shape is the same.
        window.change(listOf(Changed(next, null)), null, view, use)
    }

    /** Closes the tool; the tempo stays. */
    fun close() {
        val s = window.state
        window.show(s.copy(tool = s.tool.takeUnless { it == Tool.Tempo }))
    }
}

/** What is typed, shown and dragged of a tempo, in hundredths of a percent. */
internal object Tempos {
    /** Whole percent, and up to two decimals after a point or a comma. */
    private val typedTempo = Regex("""(\d{1,3})(?:[.,](\d{1,2}))?""")

    /** "104", "103.75" or "103,75", with spaces around; null: not a tempo from 70 to 150. */
    fun parsed(typed: String): Int? {
        val match = typedTempo.matchEntire(typed.trim()) ?: return null
        val (percent, decimals) = match.destructured
        val tempo = percent.toInt() * 100 + decimals.padEnd(2, '0').toInt()
        return tempo.takeIf { it in SLOWEST_TEMPO..FASTEST_TEMPO }
    }

    /** "104.2" for 10420, without the sign of percent. */
    fun text(tempo: Int): String {
        val decimals = (tempo % 100).toString().padStart(2, '0').trimEnd('0')
        return if (decimals.isEmpty()) "${tempo / 100}" else "${tempo / 100}.$decimals"
    }

    /**
     * The tempo that a drag of [track] from [from] to [to], in ticks, gives: what was under the finger at [from] is
     * heard at [to], and the start stays. It is what a release sets, limits included, so a preview of
     * `track.copy(tempo = …)` shows what the release gives. At or before the start: the fastest. A drag that begins
     * at or before the start holds nothing: the tempo of the track.
     */
    fun dragged(track: Track, from: Long, to: Long): Int {
        // Bounded first: a finger can be anywhere.
        val held = from.coerceIn(0, TimeLine.LONGEST) - track.start
        val under = to.coerceIn(0, TimeLine.LONGEST) - track.start
        if (held <= 0) {
            return track.tempo
        }
        val wanted = if (under <= 0) {
            FASTEST_TEMPO
        } else {
            (track.tempo.toDouble() * held / under)
                .coerceIn(SLOWEST_TEMPO.toDouble(), FASTEST_TEMPO.toDouble())
                .roundToInt()
        }
        return Placing.tempo(track, wanted)
    }
}

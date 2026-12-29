package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import java.text.DecimalFormatSymbols
import kotlin.math.roundToInt

/** What the step of one typed value, or of one held button, is known by. */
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

    /**
     * **Count double** ([by] 1) or **Count half** (-1) for the current track: one step, which changes no sound. Nothing
     * where [countAfter] gives none.
     */
    fun count(by: Int) {
        val s = window.state
        if (s.tool != Tool.Tempo || !s.ready) {
            return
        }
        val track = s.current ?: return
        val count = s.countAfter(by) ?: return
        window.change(listOf(Changed(track.copy(count = count), null)), null, s.view, null)
    }

    /** Closes the tool; the tempo stays. */
    fun close() {
        val s = window.state
        window.show(s.copy(tool = s.tool.takeUnless { it == Tool.Tempo }))
    }
}

/** What is typed, shown and stepped of a tempo. */
internal object Tempos {
    /** A whole number, and up to two decimals after a point or a comma. */
    private val typedNumber = Regex("""(\d{1,3})(?:[.,](\d{1,2}))?""")

    /** "104", "103.75" or "103,75", with spaces around, in hundredths; null: not such a number. */
    fun parsed(typed: String): Int? {
        val match = typedNumber.matchEntire(typed.trim()) ?: return null
        val (whole, decimals) = match.destructured
        return whole.toInt() * 100 + decimals.padEnd(2, '0').toInt()
    }

    /** "104.2" for 10420 hundredths. */
    fun text(hundredths: Int): String {
        val decimals = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
        return if (decimals.isEmpty()) "${hundredths / 100}" else "${hundredths / 100}.$decimals"
    }

    /** A BPM as it is shown, to a tenth, with the decimal separator of the phone, as the second line has it. */
    fun shown(bpm: Float): String =
        text(tenths(bpm) * 10).replace('.', DecimalFormatSymbols.getInstance().decimalSeparator)

    /** Rounded as the second line writes it: in Float, 96.35, which is a little less, would round up. */
    private fun tenths(bpm: Float): Int = (bpm.toDouble() * 10).roundToInt()

    /** The tempo, in hundredths of a percent, at which a track that has [bpm] at [tempo] has [wanted]. */
    fun at(tempo: Int, bpm: Float, wanted: Double): Int = (wanted * tempo / bpm).roundToInt()

    /** The whole number after what [shown] gives for [bpm], or before it. */
    fun next(bpm: Float, faster: Boolean): Int {
        val tenths = tenths(bpm)
        return if (faster) tenths / 10 + 1 else (tenths + 9) / 10 - 1
    }
}

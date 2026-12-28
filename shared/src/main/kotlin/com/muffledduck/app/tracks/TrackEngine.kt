package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.SAME_TEMPO
import java.io.File

/** A sound with its edits. [peaks] is the loudest sample of every 64 of the edited sound. */
class SoundShape(
    val sampleRate: Int,
    val recordedFrames: Long,
    val numFrames: Long,
    val minFrames: Long,
    val peaks: FloatArray,
)

/**
 * A sound to write. [sampleRate] and [recordedFrames] are the file's own; [startFrame] is at the rate of what is
 * written.
 */
data class MixPart(
    val file: File,
    val sampleRate: Int,
    val recordedFrames: Long,
    val edits: List<Edit>,
    val startFrame: Long,
    val levelDb: Int,
    /** The shown name, for [TracksProblem.SoundGone]. */
    val name: String = file.name.removeSuffix(".wav"),
    /** Null: the sound as recorded. */
    val tuning: Tuning? = null,
    /** After the edits, in hundredths of a percent. */
    val tempo: Int = SAME_TEMPO,
    /**
     * A tempo that varies along the edited sound (ADR 0022): for each node, a frame of the sound and the frame where it
     * is heard, both at [sampleRate], from 0, 0 to the two lengths. Empty: [tempo] alone.
     */
    val nodes: List<Long> = emptyList(),
) {
    /** Heard other than as recorded: its splices have to be planned. */
    internal val isStretched: Boolean get() = tempo != SAME_TEMPO || nodes.isNotEmpty()
}

enum class MixStep { More, Done, SoundGone, NotWritten }

/** NativeTrackEngine, through JNI. audio-control thread only. No file stays open after a call but a writing's. */
interface TrackEngine {
    /** Null: cannot be read, or an edit is refused; the reason is logged. */
    fun read(file: File, edits: List<Edit>): SoundShape?

    /**
     * How loud each 10 ms of the sound with its [edits] is. Null: cannot be read, or an edit is refused; the reason
     * is logged.
     */
    fun loudness(file: File, edits: List<Edit>): Loudness?

    /** Null: refused, which counts as "not written". */
    fun write(program: Program, target: File, durable: Boolean): MixWriting?

    /** The splices of the sound of [part], ahead (ADR 0018). Any thread. Null: nothing to plan, or refused. */
    fun planning(part: MixPart): Planning? = null
}

/** A sound being written. audio-control thread only. */
interface MixWriting {
    fun step(): MixStep

    /** After [MixStep.SoundGone]: which of the parts. */
    val goneIndex: Int

    /** After [MixStep.Done]. */
    val turnedDownDb: Float

    /** How far it is, 0 to 1000, while the splices of its sounds are planned too. Never goes back. */
    val permille: Int get() = 0

    /** Always called, before the target is deleted or renamed. */
    fun close()
}

/** The splices of one sound being planned. One thread at a time. */
interface Planning {
    /** Plans a piece. True: complete; null: failed. */
    fun step(): Boolean?

    fun close()
}

/** No sound can be read or written: until the app gives a real engine. */
internal object NoTrackEngine : TrackEngine {
    override fun read(file: File, edits: List<Edit>): SoundShape? = null

    override fun loudness(file: File, edits: List<Edit>): Loudness? = null

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? = null
}

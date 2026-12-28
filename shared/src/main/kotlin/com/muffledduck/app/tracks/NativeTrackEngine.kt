package com.muffledduck.app.tracks

import com.muffledduck.app.loadNativeLibrary
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import java.io.File

/** The codes of a step, as TrackJni.cpp: from SOUND_GONE on, a sound cannot be read, and the code says which. */
private const val MORE = 0
private const val DONE = 1
private const val NOT_WRITTEN = 2
private const val SOUND_GONE = 3

/** The codes of a step of a planning, as TrackJni.cpp. */
private const val PLAN_COMPLETE = 1
private const val PLAN_FAILED = -1

/**
 * TrackEngine backed by the C++ readTrack, readLoudness, MixWriter and SplicePlanner, through JNI. The native side logs
 * why something failed. [plans]: what has been planned for the tempos, shared by writings and plannings.
 */
class NativeTrackEngine internal constructor(private val plans: SplicePlans) : TrackEngine {
    constructor() : this(SplicePlans())

    override fun read(file: File, edits: List<Edit>): SoundShape? {
        val facts = LongArray(4) // rate, recordedFrames, numFrames, minFrames
        val peaks = nativeRead(file.utf8Path(), numbersOf(edits), facts) ?: return null
        return SoundShape(facts[0].toInt(), facts[1], facts[2], facts[3], peaks)
    }

    override fun loudness(file: File, edits: List<Edit>): Loudness? {
        val facts = IntArray(1) // rate
        val powers = nativeLoudness(file.utf8Path(), numbersOf(edits), facts) ?: return null
        return Loudness(facts[0], powers)
    }

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? {
        val parts = program.parts
        // Before the files are opened; null for a sound that needs no plan.
        val keys = parts.map { if (it.isStretched) plans.keyOf(it) else null }
        val handle = nativeOpen(
            Array(parts.size) { parts[it].file.utf8Path() },
            IntArray(parts.size) { parts[it].sampleRate },
            LongArray(parts.size) { parts[it].recordedFrames },
            Array(parts.size) { numbersOf(parts[it].edits) },
            Array(parts.size) { parts[it].tuning?.map?.marks },
            Array(parts.size) { parts[it].tuning?.map?.pitches },
            Array(parts.size) { index -> parts[index].tuning?.let { numbersOfNotes(it.map.notes) } },
            Array(parts.size) { index -> parts[index].tuning?.let { numbersOfMoves(it.moves) } },
            LongArray(parts.size) { parts[it].startFrame },
            FloatArray(parts.size) { parts[it].levelDb.toFloat() },
            program.sampleRate,
            program.first,
            program.end,
            target.utf8Path(),
            durable,
            IntArray(parts.size) { parts[it].tempo },
            Array(parts.size) { index -> keys[index]?.let { plans.of(it) } },
            Array(parts.size) { parts[it].nodes.toLongArray() },
        )
        return if (handle != 0L) Writing(handle, keys) else null
    }

    override fun planning(part: MixPart): Planning? {
        if (!part.isStretched) {
            return null
        }
        val key = plans.keyOf(part)
        val handle = nativePlanOpen(
            part.file.utf8Path(),
            part.sampleRate,
            part.recordedFrames,
            numbersOf(part.edits),
            part.tuning?.map?.marks,
            part.tuning?.map?.pitches,
            part.tuning?.let { numbersOfNotes(it.map.notes) },
            part.tuning?.let { numbersOfMoves(it.moves) },
            part.tempo,
            plans.of(key),
            part.nodes.toLongArray(),
        )
        return if (handle != 0L) Ahead(handle, key) else null
    }

    /** Once closed, it does nothing. */
    private inner class Ahead(private var handle: Long, private val key: SplicePlans.Key) : Planning {
        override fun step(): Boolean? {
            if (handle == 0L) {
                return null
            }
            val code = nativePlanStep(handle)
            if (code == PLAN_FAILED) {
                return null
            }
            nativePlanSplices(handle)?.let { plans.keep(key, it) }
            return code == PLAN_COMPLETE
        }

        override fun close() {
            if (handle != 0L) {
                nativePlanClose(handle)
                handle = 0L
            }
        }
    }

    /** Once closed, it does nothing. */
    private inner class Writing(private var handle: Long, private val keys: List<SplicePlans.Key?>) :
        MixWriting {
        override var goneIndex = 0
            private set

        override val turnedDownDb: Float
            get() = if (handle != 0L) nativeTurnedDownDb(handle) else 0f

        private var closedAt = 0

        override val permille: Int
            get() = if (handle != 0L) nativePermille(handle) else closedAt

        override fun step(): MixStep {
            if (handle == 0L) {
                return MixStep.NotWritten
            }
            return when (val code = nativeStep(handle)) {
                MORE -> MixStep.More
                DONE -> MixStep.Done
                NOT_WRITTEN -> MixStep.NotWritten
                else -> {
                    goneIndex = code - SOUND_GONE
                    MixStep.SoundGone
                }
            }
        }

        override fun close() {
            if (handle != 0L) {
                try {
                    // What is planned serves the next writing, also after a failure or when this one is given up.
                    keys.forEachIndexed { i, key ->
                        if (key != null) {
                            nativeSplices(handle, i)?.let { plans.keep(key, it) }
                        }
                    }
                    closedAt = nativePermille(handle)
                } finally {
                    nativeClose(handle)
                }
                handle = 0L
            }
        }
    }

    private companion object {
        init {
            loadNativeLibrary()
        }

        /** The native side takes paths as UTF-8 bytes (JNI strings would break names with an emoji). */
        fun File.utf8Path(): ByteArray = absolutePath.toByteArray(Charsets.UTF_8)

        /**
         * For each edit: kind, first, end, count, then count numbers: copies and every for a Repeat; first, end and
         * centibels for each gain of a Volume.
         */
        fun numbersOf(edits: List<Edit>): LongArray {
            val numbers = ArrayList<Long>(edits.size * 4)
            for (edit in edits) {
                val own = when (edit.kind) {
                    EditKind.Repeat -> listOf(edit.copies.toLong(), edit.every)
                    EditKind.Volume -> edit.gains.flatMap {
                        listOf(it.range.first, it.range.end, it.centibels.toLong())
                    }
                    EditKind.Trim, EditKind.Cut, EditKind.FadeIn, EditKind.FadeOut -> emptyList()
                }
                numbers += listOf(edit.kind.ordinal.toLong(), edit.range.first, edit.range.end, own.size.toLong())
                numbers += own
            }
            return numbers.toLongArray()
        }

        /** Four for each note: firstMark, endMark, midi, joined (0 or 1). */
        fun numbersOfNotes(notes: List<FoundNote>): DoubleArray {
            val numbers = DoubleArray(notes.size * 4)
            notes.forEachIndexed { i, note ->
                numbers[4 * i] = note.firstMark.toDouble()
                numbers[4 * i + 1] = note.endMark.toDouble()
                numbers[4 * i + 2] = note.midi
                numbers[4 * i + 3] = if (note.joined) 1.0 else 0.0
            }
            return numbers
        }

        /** Two for each move: semitones, flatten. */
        fun numbersOfMoves(moves: List<NoteMove>): FloatArray =
            FloatArray(moves.size * 2) { if (it % 2 == 0) moves[it / 2].semitones else moves[it / 2].flatten }

        @JvmStatic external fun nativeRead(path: ByteArray, edits: LongArray, facts: LongArray): FloatArray?

        @JvmStatic external fun nativeLoudness(path: ByteArray, edits: LongArray, facts: IntArray): FloatArray?

        @JvmStatic
        external fun nativeOpen(
            paths: Array<ByteArray>,
            sampleRates: IntArray,
            recordedFrames: LongArray,
            edits: Array<LongArray>,
            marks: Array<DoubleArray?>,
            pitches: Array<FloatArray?>,
            notes: Array<DoubleArray?>,
            moves: Array<FloatArray?>,
            starts: LongArray,
            levelsDb: FloatArray,
            sampleRate: Int,
            first: Long,
            end: Long,
            target: ByteArray,
            durable: Boolean,
            tempos: IntArray,
            plans: Array<DoubleArray?>,
            nodes: Array<LongArray>,
        ): Long

        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeTurnedDownDb(handle: Long): Float
        @JvmStatic external fun nativeClose(handle: Long)
        @JvmStatic external fun nativePermille(handle: Long): Int

        /** The plan of one sound of a writing, as far as it is made; null: none. */
        @JvmStatic external fun nativeSplices(handle: Long, sound: Int): DoubleArray?

        @JvmStatic
        external fun nativePlanOpen(
            path: ByteArray,
            sampleRate: Int,
            recordedFrames: Long,
            edits: LongArray,
            marks: DoubleArray?,
            pitches: FloatArray?,
            notes: DoubleArray?,
            moves: FloatArray?,
            tempo: Int,
            plan: DoubleArray?,
            nodes: LongArray,
        ): Long

        @JvmStatic external fun nativePlanStep(handle: Long): Int
        @JvmStatic external fun nativePlanSplices(handle: Long): DoubleArray?
        @JvmStatic external fun nativePlanClose(handle: Long)
    }
}

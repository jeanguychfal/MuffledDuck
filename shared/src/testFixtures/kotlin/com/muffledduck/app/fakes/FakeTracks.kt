package com.muffledduck.app.fakes

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.MAX_COPIES
import com.muffledduck.app.model.MAX_GAINS
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.tracks.Loudness
import com.muffledduck.app.tracks.MixPart
import com.muffledduck.app.tracks.MixStep
import com.muffledduck.app.tracks.MixWriting
import com.muffledduck.app.tracks.Planning
import com.muffledduck.app.tracks.Program
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.TrackEngine
import java.io.File

/** edit::kMaxEditedSeconds: no edit leaves more. */
private const val LONGEST_SECONDS = 1860L

/** tempo::kSlowest to tempo::kFastest. */
private val tempos = SLOWEST_TEMPO..FASTEST_TEMPO

/**
 * A TrackEngine without native code: no sound is read, only the lengths of the edits are worked out. As the real one,
 * it holds nothing for a file between two calls, cannot read a file that is gone, and refuses the edits that
 * edit::EditSession refuses, a tempo outside 70 to 150% and nodes that tempo::TempoSource refuses. A writing reports
 * a sound that is gone, has changed or has a refused edit. It takes [steps] steps, the last one Done; the file is a
 * fake WAV of [FakeRecorderEngine], which holds its length in milliseconds, at the tempos or nodes of its sounds, and
 * holds "partial" until then. A planning takes [planSteps] steps.
 */
class FakeTrackEngine(
    var sampleRate: Int = 48_000,
    /** Of a file that [formats] does not have. */
    var numFrames: Long = 480_000,
) : TrackEngine {
    /** What a file holds. */
    data class Format(val sampleRate: Int, val numFrames: Long)

    /** One call of read. */
    data class Read(val file: File, val edits: List<Edit>)

    /** One call of write. */
    data class Write(val program: Program, val target: File, val durable: Boolean)

    val formats = mutableMapOf<File, Format>()
    val unreadable = mutableSetOf<File>()
    var editSucceeds = true
    var canWrite = true
    var writeSucceeds = true
    var steps = 1
    var turnedDownDb = 0f
    var planSteps = 1
    /** Before each step of a planning. */
    var onPlanStep: (MixPart) -> Unit = {}
    var loudest = 0.5f

    /** The energies of the blocks of a sound of so many frames with its edits, instead of a level of [loudest]. */
    var powers: ((Read, Long) -> FloatArray)? = null

    var onRead: (Read) -> Unit = {}

    /** Before each step, with the number of those taken. */
    var onStep: (Int) -> Unit = {}

    /** When a writing is closed, with its target. */
    var onClose: (File) -> Unit = {}

    val reads = mutableListOf<Read>()
    val loudnessReads = mutableListOf<Read>()

    /** The programs asked for, with their targets. */
    val writes = mutableListOf<Write>()

    /** The parts whose plannings began. */
    val plannings = mutableListOf<MixPart>()
    var planCloses = 0
        private set

    /** Of every writing together. */
    var stepsTaken = 0
        private set
    var closes = 0
        private set

    override fun read(file: File, edits: List<Edit>): SoundShape? {
        val read = Read(file, edits.toList())
        reads.add(read)
        onRead(read)
        if (file in unreadable || !file.isFile || (edits.isNotEmpty() && !editSucceeds)) {
            return null
        }
        val format = formatOf(file)
        val length = lengthAfter(format, edits) ?: return null
        val peaks = FloatArray(((length + 63) / 64).toInt()) { loudest }
        return SoundShape(format.sampleRate, format.numFrames, length, minFramesOf(format.sampleRate), peaks)
    }

    override fun loudness(file: File, edits: List<Edit>): Loudness? {
        val read = Read(file, edits.toList())
        loudnessReads.add(read)
        if (file in unreadable || !file.isFile || (edits.isNotEmpty() && !editSucceeds)) {
            return null
        }
        val format = formatOf(file)
        val length = lengthAfter(format, edits) ?: return null
        val block = Loudness(format.sampleRate, FloatArray(0)).blockFrames
        val found = powers?.invoke(read, length)
            ?: FloatArray(((length + block - 1) / block).toInt()) { loudest * loudest }
        return Loudness(format.sampleRate, found)
    }

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? {
        writes.add(Write(program, target, durable))
        return if (canWrite && program.parts.all { it.tempo in tempos }) Writing(program, target) else null
    }

    override fun planning(part: MixPart): Planning? {
        if ((part.tempo == SAME_TEMPO && part.nodes.isEmpty()) || part.tempo !in tempos) {
            return null
        }
        plannings.add(part)
        return object : Planning {
            private var taken = 0

            override fun step(): Boolean? {
                onPlanStep(part)
                if (part.file in unreadable || !part.file.isFile) {
                    return null
                }
                taken++
                return taken >= planSteps
            }

            override fun close() {
                planCloses++
            }
        }
    }

    /** As tempo::TempoSource: from 0, 0 to the end of the edited sound, increasing, each pair 70 to 150%. */
    private fun nodesFit(part: MixPart): Boolean {
        if (part.nodes.isEmpty()) {
            return true
        }
        val pairs = part.nodes.chunked(2)
        val length = lengthAfter(formatOf(part.file), part.edits)
        return part.nodes.size % 2 == 0 && pairs.size >= 2 && pairs.first() == listOf(0L, 0L) &&
            pairs.last()[0] == length &&
            pairs.zipWithNext().all { (from, to) ->
                val sound = to[0] - from[0]
                val heard = to[1] - from[1]
                sound > 0 && heard > 0 && (heard - 1) * SLOWEST_TEMPO <= sound * SAME_TEMPO &&
                    (heard + 1) * FASTEST_TEMPO >= sound * SAME_TEMPO
            }
    }

    private fun formatOf(file: File): Format = formats[file] ?: Format(sampleRate, numFrames)

    /** 0.05 s, rounded to the nearest frame, as edit::EditSession. */
    private fun minFramesOf(sampleRate: Int): Long = (sampleRate + 10) / 20L

    /** Null: an edit is refused, as by edit::EditSession::apply. */
    private fun lengthAfter(format: Format, edits: List<Edit>): Long? {
        val minFrames = minFramesOf(format.sampleRate)
        var length = format.numFrames
        var gains = 0
        for (edit in edits) {
            val (first, end) = edit.range
            // A Volume has no shortest range.
            val shortest = if (edit.kind == EditKind.Volume) 1 else minFrames
            if (first < 0 || end > length || end - first < shortest) {
                return null
            }
            if (edit.kind == EditKind.Volume) {
                gains += edit.gains.size
                if (gains > MAX_GAINS || !gainsFit(edit)) {
                    return null
                }
            }
            if (edit.kind == EditKind.Trim && end - first == length) {
                return null
            }
            if (edit.kind == EditKind.Cut && length - (end - first) < minFrames) {
                return null
            }
            val badCopies = edit.kind == EditKind.Repeat &&
                (edit.copies !in 1..MAX_COPIES || edit.every < end - first)
            if (badCopies) {
                return null
            }
            length = when (edit.kind) {
                EditKind.Trim -> end - first
                EditKind.Cut -> length - (end - first)
                EditKind.FadeIn, EditKind.FadeOut, EditKind.Volume -> length
                EditKind.Repeat -> length + edit.copies * edit.every
            }
            if (length > LONGEST_SECONDS * format.sampleRate) {
                return null
            }
        }
        return length
    }

    /** At least one gain, in order, none over another, none of 0 dB, and the range of the edit is theirs. */
    private fun gainsFit(edit: Edit): Boolean {
        val gains = edit.gains
        return gains.isNotEmpty() &&
            gains.first().range.first == edit.range.first &&
            gains.last().range.end == edit.range.end &&
            gains.all { it.range.first < it.range.end && it.centibels != 0 && it.centibels in -3000..1800 } &&
            gains.zipWithNext().all { (before, after) -> before.range.end <= after.range.first }
    }

    private inner class Writing(private val program: Program, private val target: File) : MixWriting {
        private var taken = 0
        override var goneIndex = -1
            private set
        override val turnedDownDb: Float get() = this@FakeTrackEngine.turnedDownDb
        override val permille: Int get() = minOf(1000, taken * 1000 / maxOf(1, steps))

        override fun step(): MixStep {
            onStep(stepsTaken)
            stepsTaken++
            taken++
            // The length of each sound at the rate of the writing; null: it cannot be read.
            val lengths = program.parts.map { part ->
                val format = formatOf(part.file)
                val asExpected = part.file !in unreadable && part.file.isFile &&
                    format == Format(part.sampleRate, part.recordedFrames)
                val length = if (asExpected) lengthAfter(format, part.edits) else null
                // Both rounded to the nearest: the tempo as tempo::TempoSource, then the rate as mix::ResampledSource.
                length
                    ?.let {
                        if (part.nodes.isNotEmpty()) part.nodes.last() else (it * SAME_TEMPO + part.tempo / 2) / part.tempo
                    }
                    ?.let { (it * program.sampleRate + part.sampleRate / 2) / part.sampleRate }
            }
            val gone = lengths.indexOf(null)
            if (gone >= 0) {
                goneIndex = gone
                return MixStep.SoundGone
            }
            if (!program.parts.all { nodesFit(it) }) {
                return MixStep.NotWritten
            }
            val lastEnd = program.parts.zip(lengths.filterNotNull()).maxOf { (part, length) -> part.startFrame + length }
            val frames = minOf(program.end, lastEnd) - program.first
            if (frames <= 0 || !target.parentFile.isDirectory) {
                return MixStep.NotWritten
            }
            target.writeText("partial")
            if (!writeSucceeds) {
                return MixStep.NotWritten
            }
            if (taken < steps) {
                return MixStep.More
            }
            FakeRecorderEngine.writeWav(target, frames * 1000 / program.sampleRate)
            return MixStep.Done
        }

        override fun close() {
            closes++
            onClose(target)
        }
    }
}

package com.muffledduck.app.fakes

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.tracks.MixStep
import com.muffledduck.app.tracks.MixWriting
import com.muffledduck.app.tracks.Program
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.TrackEngine
import java.io.File

/**
 * A TrackEngine without native code: no sound is read, only the lengths of the edits are worked out. As the real one,
 * it holds nothing for a file between two calls, cannot read a file that is gone, and refuses an edit outside the
 * sound. A writing takes [steps] steps, the last one Done; the file is a fake WAV of [FakeRecorderEngine], which
 * holds its length in milliseconds, and holds "partial" until then.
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
    var loudest = 0.5f

    var onRead: (Read) -> Unit = {}

    /** Before each step, with the number of those taken. */
    var onStep: (Int) -> Unit = {}

    /** When a writing is closed, with its target. */
    var onClose: (File) -> Unit = {}

    val reads = mutableListOf<Read>()

    /** The programs asked for, with their targets. */
    val writes = mutableListOf<Write>()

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
        val length = lengthAfter(format.numFrames, edits) ?: return null
        val peaks = FloatArray(((length + 63) / 64).toInt()) { loudest }
        return SoundShape(format.sampleRate, format.numFrames, length, format.sampleRate / 20L, peaks)
    }

    override fun write(program: Program, target: File, durable: Boolean): MixWriting? {
        writes.add(Write(program, target, durable))
        return if (canWrite) Writing(program, target) else null
    }

    private fun formatOf(file: File): Format = formats[file] ?: Format(sampleRate, numFrames)

    /** Null: an edit is outside the sound that those before it leave. */
    private fun lengthAfter(original: Long, edits: List<Edit>): Long? {
        var length = original
        for (edit in edits) {
            val (first, end) = edit.range
            if (first < 0 || end <= first || end > length) {
                return null
            }
            length = when (edit.kind) {
                EditKind.Trim -> end - first
                EditKind.Cut -> length - (end - first)
                EditKind.FadeIn, EditKind.FadeOut -> length
            }
        }
        return length
    }

    private inner class Writing(private val program: Program, private val target: File) : MixWriting {
        private var taken = 0
        override var goneIndex = -1
            private set
        override val turnedDownDb: Float get() = this@FakeTrackEngine.turnedDownDb

        override fun step(): MixStep {
            onStep(stepsTaken)
            stepsTaken++
            taken++
            val gone = program.parts.indexOfFirst { it.file in unreadable || !it.file.isFile }
            if (gone >= 0) {
                goneIndex = gone
                return MixStep.SoundGone
            }
            val lastEnd = program.parts.maxOf {
                val length = lengthAfter(it.recordedFrames, it.edits) ?: 0
                it.startFrame + length * program.sampleRate / it.sampleRate
            }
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

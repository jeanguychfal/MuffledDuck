package com.muffledduck.app.fakes

import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditSession
import com.muffledduck.app.edit.FrameRange
import java.io.File

/**
 * An EditEngine without native code: only the lengths of the edits are worked out. A written file is a fake WAV of
 * [FakeRecorderEngine], which holds its length in milliseconds.
 */
class FakeEditEngine(
    var sampleRate: Int = 48_000,
    /** Of the next file opened. */
    var numFrames: Long = 480_000,
) : EditEngine {
    /** One call of write. */
    data class Write(val range: FrameRange, val file: File, val durable: Boolean)

    var canOpen = true
    var canRead = true
    var editSucceeds = true
    var writeSucceeds = true
    var loudest = 0.5f
    var onWrite: (Write) -> Unit = {}

    /** The files asked for. */
    val opened = mutableListOf<File>()
    val writes = mutableListOf<Write>()
    val applied = mutableListOf<Pair<EditKind, FrameRange>>()
    var closes = 0
        private set

    override fun open(file: File): EditSession? {
        opened.add(file)
        return if (canOpen) Session(numFrames) else null
    }

    private inner class Session(original: Long) : EditSession {
        private val lengths = mutableListOf(original)

        override val sampleRate: Int = this@FakeEditEngine.sampleRate
        override val minFrames: Long = sampleRate / 20L
        override val numFrames: Long get() = lengths.last()

        override fun peaks(): FloatArray? = if (canRead) FloatArray(((numFrames + 63) / 64).toInt()) { loudest } else null

        override fun apply(kind: EditKind, range: FrameRange): FloatArray? {
            if (!editSucceeds) {
                return null
            }
            val length = range.end - range.first
            lengths.add(
                when (kind) {
                    EditKind.Trim -> length
                    EditKind.Cut -> numFrames - length
                    EditKind.FadeIn, EditKind.FadeOut -> numFrames
                },
            )
            applied.add(kind to range)
            return peaks()
        }

        override fun undo(): FloatArray? {
            if (!editSucceeds || lengths.size == 1) {
                return null
            }
            lengths.removeAt(lengths.lastIndex)
            return peaks()
        }

        override fun write(range: FrameRange, file: File, durable: Boolean): Boolean {
            val write = Write(range, file, durable)
            writes.add(write)
            if (writeSucceeds) {
                FakeRecorderEngine.writeWav(file, (range.end - range.first) * 1000 / sampleRate)
            } else if (file.parentFile.isDirectory) {
                file.writeText("partial")
            }
            onWrite(write)
            return writeSucceeds
        }

        override fun close() {
            closes++
        }
    }
}

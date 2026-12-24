package com.muffledduck.app.fakes

import com.muffledduck.app.mix.MixEngine
import com.muffledduck.app.mix.MixPart
import com.muffledduck.app.mix.MixStep
import com.muffledduck.app.mix.MixWriting
import java.io.File

/**
 * A MixEngine without native code: no sound is read. A mix is written by [steps] steps, the last one Done; the file
 * is a fake WAV of [FakeRecorderEngine], which holds its length in milliseconds, and holds "partial" until then. As
 * the real one, it reports a sound whose file is missing.
 */
class FakeMixEngine : MixEngine {
    /** One call of open. */
    class Open(val parts: List<MixPart>, val sampleRate: Int, val target: File, val durable: Boolean)

    var canOpen = true
    var steps = 1
    var writeSucceeds = true
    var turnedDownDb = 0f

    /** Before each step, with the number of those taken. */
    var onStep: (Int) -> Unit = {}

    /** When a mix is closed, with its target. */
    var onClose: (File) -> Unit = {}

    val opens = mutableListOf<Open>()

    /** Of every mix together. */
    var stepsTaken = 0
        private set
    var closes = 0
        private set

    override fun open(parts: List<MixPart>, sampleRate: Int, target: File, durable: Boolean): MixWriting? {
        opens.add(Open(parts, sampleRate, target, durable))
        return if (canOpen) Writing(parts, sampleRate, target) else null
    }

    private inner class Writing(
        private val parts: List<MixPart>,
        private val sampleRate: Int,
        private val target: File,
    ) : MixWriting {
        private var taken = 0
        override var goneIndex = -1
            private set
        override val turnedDownDb: Float get() = this@FakeMixEngine.turnedDownDb

        override fun step(): MixStep {
            onStep(stepsTaken)
            stepsTaken++
            taken++
            val gone = parts.indexOfFirst { !it.file.isFile }
            if (gone >= 0) {
                goneIndex = gone
                return MixStep.SoundGone
            }
            if (!target.parentFile.isDirectory) {
                return MixStep.NotWritten
            }
            target.writeText("partial")
            if (!writeSucceeds) {
                return MixStep.NotWritten
            }
            if (taken < steps) {
                return MixStep.More
            }
            val frames = parts.maxOf { it.startFrame + it.numFrames * sampleRate / it.sampleRate }
            FakeRecorderEngine.writeWav(target, frames * 1000 / sampleRate)
            return MixStep.Done
        }

        override fun close() {
            closes++
            onClose(target)
        }
    }
}

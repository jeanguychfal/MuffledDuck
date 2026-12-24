package com.muffledduck.app.fakes

import com.muffledduck.app.edit.ImportEngine
import com.muffledduck.app.edit.ImportSession
import com.muffledduck.app.edit.ImportStep
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.edit.PickedSound
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

/**
 * An ImportEngine without native code. As the real one, it creates the target when it opens; after [steps] steps it
 * ends with [end], and a Done target is a fake WAV of [FakeRecorderEngine]. A target removed meanwhile stays removed,
 * as for a writer that holds the file open.
 */
class FakeImportEngine : ImportEngine {
    var isSound = true
    var steps = 4
    var end = ImportStep.Done
    var progressKnown = true
    var durationMs = 3000L
    var partlyRead: PartlyRead? = null

    /** Called by [open] before the target is created: may block, or throw. */
    var onOpen: () -> Unit = {}
    var onClose: () -> Unit = {}

    /** Before each step, with its number from 1. */
    var onStep: (Int) -> Unit = {}

    /** What each opened source held. */
    val sources = mutableListOf<String>()
    val sourceFiles = mutableListOf<File>()
    val targets = mutableListOf<File>()
    var closes = 0
        private set
    var stepped = 0
        private set

    override fun open(source: File, target: File): ImportSession? {
        sources.add(source.readText())
        sourceFiles.add(source)
        targets.add(target)
        onOpen()
        if (!isSound) {
            return null
        }
        target.writeText("partial")
        return Session(target)
    }

    private inner class Session(private val target: File) : ImportSession {
        private var done = 0
        private val total = steps

        override fun step(): ImportStep {
            done++
            stepped++
            onStep(done)
            if (done < total) {
                return ImportStep.More
            }
            if (end == ImportStep.Done && target.exists()) {
                FakeRecorderEngine.writeWav(target, durationMs)
            }
            return end
        }

        override val progress: Float? get() = if (progressKnown) done.toFloat() / total else null

        override val partlyRead: PartlyRead? get() = this@FakeImportEngine.partlyRead

        override fun close() {
            closes++
            onClose()
        }
    }
}

/** A chosen file. Not local, so it is copied, unless [file] is given. */
class FakePickedSound(
    var fileName: String? = "sax solo.mp3",
    private val content: String = "a sound",
    override val file: File? = null,
) : PickedSound {
    var onName: () -> Unit = {}

    /** Called by [open]: may block, or throw. */
    var onOpen: () -> Unit = {}
    var readFails = false

    /** Before each read that gives bytes or the end: may throw, as a cancelled read does. */
    var onRead: () -> Unit = {}
    var reads = 0
        private set
    var onCancel: () -> Unit = {}
    var opens = 0
        private set
    var cancels = 0
        private set

    override fun name(): String? {
        onName()
        return fileName
    }

    override fun open(): InputStream {
        opens++
        onOpen()
        if (readFails) {
            return object : InputStream() {
                override fun read(): Int = throw IOException("cannot read $fileName")
            }
        }
        return object : FilterInputStream(content.byteInputStream()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reads++
                onRead()
                return super.read(b, off, len)
            }
        }
    }

    override fun cancel() {
        cancels++
        onCancel()
    }
}

/** A dispatcher advanced by hand: what is asked of it waits for [runNext]. */
class HandDispatcher : CoroutineDispatcher() {
    private val waiting = LinkedBlockingQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        waiting.add(block)
    }

    /** False if nothing was waiting. */
    fun runNext(): Boolean {
        val next = waiting.poll() ?: return false
        next.run()
        return true
    }
}

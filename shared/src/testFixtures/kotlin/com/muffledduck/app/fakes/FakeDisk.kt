package com.muffledduck.app.fakes

import com.muffledduck.app.projects.Disk
import java.io.File
import java.io.IOException

/** Thrown where a test ends the app. An Error: no clean-up that catches IOException runs. */
class Stopped : Error("the app ended here")

/**
 * [real], with a list of the operations asked, and one of them, by its place in the list from 0, at which the app ends
 * or the disk fails. After the app has ended, nothing is done.
 */
class FakeDisk(private val real: Disk) : Disk {
    /** "copy a.wav new-1.wav.saving": the kind and the names, without folders. */
    val operations = mutableListOf<String>()

    var stopBefore: Int? = null

    /** A copy and a writing leave half of the file; the others are not done. */
    var stopDuring: Int? = null
    var stopAfter: Int? = null

    /** Fails once, with [failure]; a copy and a writing leave half of the file. */
    var failAt: Int? = null
    var failure: () -> IOException = { IOException("No space left on device") }

    private var stopped = false

    override fun makeFolder(folder: File) = step("makeFolder ${folder.name}") { real.makeFolder(folder) }

    override fun copy(from: File, to: File, onBytes: (Long) -> Unit) =
        step("copy ${from.name} ${to.name}", half = {
            if (from.isFile && !to.exists()) {
                writeHalf(to, from.readBytes())
            }
        }) { real.copy(from, to, onBytes) }

    override fun write(file: File, bytes: ByteArray) =
        step("write ${file.name}", half = { writeHalf(file, bytes) }) { real.write(file, bytes) }

    override fun sync(file: File) = step("sync ${file.name}") { real.sync(file) }

    override fun syncFolder(folder: File) = step("syncFolder ${folder.name}") { real.syncFolder(folder) }

    override fun replace(from: File, to: File) = step("replace ${from.name} ${to.name}") { real.replace(from, to) }

    override fun rename(from: File, to: File) = step("rename ${from.name} ${to.name}") { real.rename(from, to) }

    override fun delete(file: File) = step("delete ${file.name}") { real.delete(file) }

    private fun writeHalf(file: File, bytes: ByteArray) {
        real.write(file, bytes.copyOf(bytes.size / 2))
    }

    private fun step(operation: String, half: () -> Unit = {}, run: () -> Unit) {
        if (stopped) {
            throw Stopped()
        }
        val at = operations.size
        operations.add(operation)
        if (stopBefore == at) {
            stop()
        }
        if (stopDuring == at) {
            half()
            stop()
        }
        if (failAt == at) {
            failAt = null
            half()
            throw failure()
        }
        run()
        if (stopAfter == at) {
            stop()
        }
    }

    private fun stop(): Nothing {
        stopped = true
        throw Stopped()
    }
}

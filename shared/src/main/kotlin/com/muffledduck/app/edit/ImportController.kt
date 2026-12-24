package com.muffledduck.app.edit

import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.record.RecordingStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The copy of a chosen file stops when less than this would stay free. */
private const val MIN_FREE_BYTES = 50_000_000L
private const val BLOCK_BYTES = 64 * 1024

/** [Adding]: the last milliseconds, which cannot be stopped. */
enum class ImportPhase { Idle, Importing, Adding }

enum class ImportProblem { NotASound, TooLong, NotSaved, RecordingStarted }

data class ImportState(
    val phase: ImportPhase = ImportPhase.Idle,
    /** Null until known. */
    val name: String? = null,
    /** 0 to 1. Null: not known, or the file is still being copied. */
    val progress: Float? = null,
    val problem: ImportProblem? = null,
    val partlyRead: PartlyRead? = null,
)

/**
 * The import of one chosen sound at a time into the recordings (ADR 0010). Created by RecordController, once for the
 * app.
 *
 * Called on the main thread. The file is read and decoded on [importDispatcher], which gives each import a thread of
 * its own, so that a stuck one blocks no other. The folder of recordings is used on [engineDispatcher] (the
 * audio-control thread, the same instance as the takes, so that its order replaces locks). Outcomes are posted back
 * with [postToMain]; those of an import given up meanwhile change nothing. [scope] is a main-thread scope.
 * [copies] receives the copy of a sound that is not a local file. [blocked]: a take runs, or a sound is open.
 * [log] takes one line for each failure and success, never with a name or a path. [onImported] gets the list with
 * the new recording, and the recording to open: null if a part of it is missing.
 */
class ImportController(
    private val engine: ImportEngine,
    private val store: RecordingStore,
    private val copies: File?,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val importDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val blocked: () -> Boolean,
    private val usableBytes: (File) -> Long = File::getUsableSpace,
    private val createCopy: (File) -> OutputStream = File::outputStream,
    private val onImported: (List<Recording>, toOpen: Recording?) -> Unit,
) {
    /** One chosen sound. */
    private class Import(val number: Int, val sound: PickedSound) {
        /** Written on the main thread. */
        @Volatile var cancelled = false
        val startedAtNanos: Long = System.nanoTime()
    }

    /** How the decoding ended. */
    private class Outcome(val problem: ImportProblem? = null, val partlyRead: PartlyRead? = null)

    private val _state = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = _state.asStateFlow()

    /** The import on the screen. Main thread. */
    private var current: Import? = null
    private var number = 0

    /** Nothing if an import is running, or blocked. */
    fun start(sound: PickedSound) {
        if (_state.value.phase != ImportPhase.Idle) {
            return
        }
        if (blocked()) {
            // The file was chosen in the system's window, and a take or an opened sound came first.
            log("import: not started: a take is running or a sound is open")
            return
        }
        val mine = Import(++number, sound)
        current = mine
        _state.value = ImportState(ImportPhase.Importing)
        scope.launch(importDispatcher) { run(mine) }
    }

    /** Gives the import up at once. Nothing while adding. */
    fun cancel() {
        val mine = current ?: return
        if (_state.value.phase != ImportPhase.Importing) {
            return
        }
        mine.cancelled = true
        current = null
        _state.value = ImportState()
        try {
            mine.sound.cancel()
        } catch (e: Exception) {
            // A take that stops the import must start all the same. Only the class: the message can hold a name.
            log("import: the file cannot be cancelled: ${e.javaClass.simpleName}")
        }
        log("import: cancelled")
    }

    /** As [cancel]; if an import was stopped, the screen says why. */
    fun stopForTake() {
        if (_state.value.phase != ImportPhase.Importing) {
            return
        }
        cancel()
        _state.value = ImportState(problem = ImportProblem.RecordingStarted)
    }

    /** Removes the problem and the message about a missing part. */
    fun clearMessage() {
        _state.value = _state.value.copy(problem = null, partlyRead = null)
    }

    /** Engine thread, at the app's start: removes the copies that an earlier run left. */
    internal fun deleteCopies() {
        copies?.listFiles()?.forEach { delete(it) }
    }

    /** Import thread. */
    private suspend fun run(mine: Import) {
        val fileName = askName(mine)
        val name = RecordingNames.imported(fileName)
        if (mine.cancelled) {
            return
        }
        if (fileName != null) {
            postToMain {
                if (current === mine) {
                    _state.value = _state.value.copy(name = name)
                }
            }
        }
        val pending = withContext(engineDispatcher) { store.newImport(name) }
        val outcome = decode(mine, pending.partFile)
        postToMain { finish(mine, pending, outcome) }
    }

    /** Import thread. */
    private fun askName(mine: Import): String? =
        try {
            mine.sound.name()
        } catch (e: Exception) {
            // Only the class: the message can hold a name.
            log("import: name not known: ${e.javaClass.simpleName}")
            null
        }

    /** Import thread. The result of a cancelled import is only used to remove its partial file. */
    private fun decode(mine: Import, target: File): Outcome {
        var copy: File? = null
        try {
            var source = mine.sound.file
            if (source == null) {
                val folder = copies
                if (folder == null) {
                    log("import: no folder for the copy")
                    return Outcome(ImportProblem.NotSaved)
                }
                copy = File(folder, "import-${mine.number}")
                val problem = copy(mine, copy)
                if (problem != null) {
                    return Outcome(problem)
                }
                source = copy
            }
            if (mine.cancelled) {
                return Outcome()
            }
            return runEngine(mine, source, target)
        } finally {
            copy?.let { delete(it) }
        }
    }

    /** Import thread. */
    private fun runEngine(mine: Import, source: File, target: File): Outcome =
        try {
            val session = engine.open(source, target)
            if (session == null) {
                Outcome(ImportProblem.NotASound)
            } else {
                try {
                    steps(mine, session)
                } finally {
                    session.close()
                }
            }
        } catch (e: Exception) {
            // Only the class: the message can hold a path.
            log("import: the engine failed: ${e.javaClass.simpleName}")
            Outcome(ImportProblem.NotASound)
        }

    /** Import thread. */
    private fun steps(mine: Import, session: ImportSession): Outcome {
        var percent = -1
        while (!mine.cancelled) {
            val step = session.step()
            val progress = session.progress
            if (progress != null && (progress * 100).toInt() != percent) {
                percent = (progress * 100).toInt()
                postToMain {
                    if (current === mine) {
                        _state.value = _state.value.copy(progress = progress)
                    }
                }
            }
            val problem = when (step) {
                ImportStep.More -> continue
                ImportStep.Done -> return Outcome(partlyRead = session.partlyRead)
                ImportStep.NotASound -> ImportProblem.NotASound
                ImportStep.TooLong -> ImportProblem.TooLong
                ImportStep.NotSaved -> ImportProblem.NotSaved
            }
            return Outcome(problem)
        }
        return Outcome()
    }

    /** Import thread. Null: copied, or cancelled. */
    private fun copy(mine: Import, target: File): ImportProblem? {
        val folder = target.parentFile
        folder.mkdirs()
        val input = try {
            mine.sound.open()
        } catch (e: Exception) {
            return notReadable(mine, e)
        }
        try {
            val output = try {
                createCopy(target)
            } catch (e: IOException) {
                log("import: the copy cannot be created: ${e.javaClass.simpleName}")
                return ImportProblem.NotSaved
            }
            var problem = transfer(mine, input, output, folder)
            try {
                output.close()
            } catch (e: IOException) {
                log("import: the copy cannot be closed: ${e.javaClass.simpleName}")
                problem = problem ?: ImportProblem.NotSaved
            }
            return problem
        } finally {
            try {
                input.close()
            } catch (e: Exception) {
                // What was read is there: not a failure of the import, whatever a stream of another app throws.
                log("import: the file cannot be closed: ${e.javaClass.simpleName}")
            }
        }
    }

    /** Import thread. As [copy], between the two open streams. */
    private fun transfer(mine: Import, input: InputStream, output: OutputStream, folder: File): ImportProblem? {
        val block = ByteArray(BLOCK_BYTES)
        while (!mine.cancelled) {
            val length = try {
                input.read(block)
            } catch (e: Exception) {
                return notReadable(mine, e)
            }
            if (length < 0) {
                break
            }
            if (usableBytes(folder) - length < MIN_FREE_BYTES) {
                log("import: no room for the copy, free: ${usableBytes(folder) / 1_000_000} MB")
                return ImportProblem.NotSaved
            }
            try {
                output.write(block, 0, length)
            } catch (e: IOException) {
                log("import: the copy cannot be written: ${e.javaClass.simpleName}")
                return ImportProblem.NotSaved
            }
        }
        return null
    }

    /** Import thread. A cancel ends an open or a read with an exception: not a failure. */
    private fun notReadable(mine: Import, e: Exception): ImportProblem? {
        if (mine.cancelled) {
            return null
        }
        log("import: the file cannot be read: ${e.javaClass.simpleName}")
        return ImportProblem.NotASound
    }

    /** Main thread. */
    private fun finish(mine: Import, pending: RecordingStore.PendingTake, outcome: Outcome) {
        if (current !== mine) {
            // Given up: its partial file, if it has one, is its own.
            scope.launch(engineDispatcher) { store.discard(pending) }
            return
        }
        if (outcome.problem != null) {
            scope.launch(engineDispatcher) { store.discard(pending) }
            fail(outcome.problem)
            return
        }
        _state.value = _state.value.copy(phase = ImportPhase.Adding)
        // Queued from here, so that the recording is there before a take that starts now.
        scope.launch(engineDispatcher) { add(mine, pending, outcome.partlyRead) }
    }

    /** Engine thread. */
    private fun add(mine: Import, pending: RecordingStore.PendingTake, partlyRead: PartlyRead?) {
        val saved = store.commit(pending)
        if (saved == null) {
            store.discard(pending)
        }
        val list = store.list()
        postToMain {
            if (saved == null) {
                fail(ImportProblem.NotSaved)
                return@postToMain
            }
            val took = (System.nanoTime() - mine.startedAtNanos) / 1_000_000
            val seconds = saved.durationMs?.let { it / 1000.0 }
            val missing = if (partlyRead == null) "" else ", a part is missing"
            log("import: done in $took ms, $seconds s of sound$missing")
            current = null
            _state.value = ImportState(partlyRead = partlyRead)
            onImported(list, saved.takeIf { partlyRead == null })
        }
    }

    /** Main thread. */
    private fun fail(problem: ImportProblem) {
        log("import: failed: $problem")
        current = null
        _state.value = ImportState(problem = problem)
    }

    private fun delete(copy: File) {
        if (!copy.delete() && copy.exists()) {
            log("import: a copy cannot be deleted")
        }
    }
}

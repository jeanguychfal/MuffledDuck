package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.IntervalFrameClock
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.createRecordController
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.ui.AppPlatform
import com.muffledduck.app.ui.ToolContext
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch

/** Windows timers are late by up to 16 ms (ADR 0007, "Loop"). */
private const val LOOP_MS = 8L

private const val CLOSE_LIMIT_MS = 2000L

/**
 * The PC's MuffledDuckApplication: the engines and the controllers, created once for the whole app, outside the window.
 */
internal class PcApp(private val options: PcOptions, directories: PcDirectories) {
    private val logFile = LogFile(directories.data)
    val log: (String) -> Unit = logFile::write
    private val scope: CoroutineScope = MainScope()

    // Opening and closing audio streams can take a moment: never on the UI thread. The controllers share this one
    // thread, whose order replaces locks between them.
    private val engineThread = Executors.newSingleThreadExecutor { Thread(it, "audio-control") }
    private val settings = FileSettingsStore(File(directories.data, "settings.properties"), scope, Dispatchers.IO, log)
    private val audio: AudioController
    private val loop: PcLoop
    val context: ToolContext

    init {
        val version = System.getProperty("md.version").orEmpty()
        log("start: version $version")
        options.problems.forEach(log)
        val engine = NativeTunerEngine()
        val engineDispatcher = engineThread.asCoroutineDispatcher()
        val postToMain: (() -> Unit) -> Unit = { work -> SwingUtilities.invokeLater(work) }
        val frames = IntervalFrameClock(LOOP_MS)
        audio = AudioController(
            engine,
            NativeAudioEngine(),
            scope,
            log = log,
            engineDispatcher = engineDispatcher,
            postToMain = postToMain,
            pollClock = frames,
        )
        val record = createRecordController(
            audio,
            engine,
            folder = directories.recordings,
            calls = CallMonitor { false },
            player = NoPlayback,
            sharer = RecordingSharer { log("show in folder is not there yet") },
            scope = scope,
            engineDispatcher = engineDispatcher,
            postToMain = postToMain,
            log = log,
        )
        loop = PcLoop(audio, record, scope, frames, ::drainNativeLog)
        context = ToolContext(audio, settings, record, AppPlatform(version, pcTexts(directories.recordings)))
    }

    /** Main thread. */
    fun start() {
        scope.launch { settings.settings.collect { audio.applySettings(it) } }
        options.testToneHz?.let { audio.setInput(InputSource.TestTone(it)) }
        // Windows asks no permission.
        audio.setMicPermission(true)
        loop.start()
        if (options.record) {
            context.record.record()
        }
    }

    /** Main thread, before the process ends: closes the microphone and the speakers, writes the settings and the log. */
    fun close() {
        audio.setForeground(false)
        try {
            // Queued after the closing: done when the streams are closed.
            engineThread.submit {}.get(CLOSE_LIMIT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            log("closing: the audio did not stop within $CLOSE_LIMIT_MS ms")
        } catch (e: ExecutionException) {
            log("closing: ${e.javaClass.simpleName}")
        }
        settings.flush()
        drainNativeLog()
        log("closed")
    }

    private fun drainNativeLog() {
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lineSequence()?.filter { it.isNotEmpty() }?.forEach(log)
    }

    /** Until the PC plays files (task 002-08): every row says that it cannot be played now. */
    private object NoPlayback : FilePlayer {
        override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean = false
        override fun play(): Boolean = false
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override val positionMs: Long get() = 0
        override val durationMs: Long get() = 0
        override fun close() = Unit
    }
}

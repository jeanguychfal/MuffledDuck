package com.muffledduck.app.pc

import com.muffledduck.app.NativeAudioEngine
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.audio.IntervalFrameClock
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.edit.NativeImportEngine
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.tracks.NativeBeatEngine
import com.muffledduck.app.tracks.NativePitchEngine
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.ui.AppPlatform
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch

/** Windows timers are late by up to 16 ms (ADR 0007, "Loop"). */
private const val LOOP_MS = 8L

/**
 * "Show in folder" of a project: opens [folder] itself, off the main thread. If nothing opens: a log line.
 */
internal fun projectFolderOpener(
    openFolder: (File) -> Boolean,
    scope: CoroutineScope,
    log: (String) -> Unit,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): (File) -> Unit = { folder ->
    scope.launch(dispatcher) {
        if (!openFolder(folder)) {
            log("show in folder: nothing opened, folder there: ${folder.isDirectory}")
        }
    }
}

/**
 * The PC's MuffledDuckApplication: the engines and the controllers, created once for the whole app, outside the window.
 */
internal class PcApp(private val options: PcOptions, directories: PcDirectories, logFile: LogFile) {
    val log: (String) -> Unit = logFile::write
    private val scope: CoroutineScope = MainScope()

    // Opening and closing audio streams can take a moment: never on the UI thread. The controllers share this one
    // thread, whose order replaces locks between them.
    private val engineThread = Executors.newSingleThreadExecutor { Thread(it, "audio-control") }
    private val settings = FileSettingsStore(File(directories.data, "settings.properties"), scope, Dispatchers.IO, log)
    private val audio: AudioController
    private val loop: PcLoop
    private val closing: Closing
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
        val controllers = AppControllers(
            audio,
            engine,
            folder = directories.recordings,
            calls = CallMonitor { false },
            player = PcFilePlayer(scope, log),
            sharer = FolderSharer(
                show = { PcNative.showInFolder(it.absolutePath.toByteArray(Charsets.UTF_8)) },
                openFolder = ::openInFileManager,
                scope = scope,
                log = log,
            ),
            scope = scope,
            engineDispatcher = engineDispatcher,
            postToMain = postToMain,
            log = log,
            previewFile = File(directories.data, "preview.wav"),
            // No folder for copies: a chosen file is a local one.
            importEngine = NativeImportEngine(),
            trackEngine = NativeTrackEngine(),
            // Ordinary folders, which the user can copy (ADR 0015, "Folders and names").
            projectsFolder = File(directories.recordings, "Projects"),
            safetyFile = File(directories.data, "unsaved.muffledduck"),
            showFolder = projectFolderOpener(::openInFileManager, scope, log),
            pitchEngine = NativePitchEngine(),
            beatEngine = NativeBeatEngine(),
        )
        loop = PcLoop(audio, controllers, scope, frames, PcNative::sleptMs, ::drainNativeLog, keepAwake = PcNative::keepAwake)
        closing = Closing(
            audio,
            controllers,
            engineThread,
            finish = {
                settings.flush()
                drainNativeLog()
                log("closed")
            },
            log = log,
            // Nothing can block the end: the take and the settings are on the disk by now.
            exit = { Runtime.getRuntime().halt(0) },
        )
        context = ToolContext(audio, settings, controllers, AppPlatform(version, pcTexts(directories.recordings)))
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

    /** Main thread: saves the take in progress, then ends the process. */
    fun close() = closing.close()

    private fun drainNativeLog() {
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lineSequence()?.filter { it.isNotEmpty() }?.forEach(log)
    }
}

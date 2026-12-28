package com.muffledduck.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.compose.runtime.MonotonicFrameClock
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.audio.VsyncFrameClock
import com.muffledduck.app.edit.NativeImportEngine
import com.muffledduck.app.record.AndroidCallMonitor
import com.muffledduck.app.record.AndroidFilePlayer
import com.muffledduck.app.record.AndroidRecordingSharer
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.DataStoreSettingsStore
import com.muffledduck.app.tracks.NativeBeatEngine
import com.muffledduck.app.tracks.NativePitchEngine
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.ui.AppPlatform
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.wiring.createRecordController
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Creates the audio engine and the controllers once for the whole app, outside any screen. The microphone
 * follows the app's foreground state (ProcessLifecycleOwner), not an Activity, so rotating the phone or
 * switching tools does not interrupt it, nor a take.
 */
class MuffledDuckApplication : Application() {
    private companion object {
        const val TAG = "MuffledDuck"
    }

    private val scope: CoroutineScope = MainScope()
    lateinit var toolContext: ToolContext
        private set

    override fun onCreate() {
        super.onCreate()
        val settings = DataStoreSettingsStore(this, scope)
        val mainHandler = Handler(Looper.getMainLooper())
        val engine = NativeTunerEngine()
        // Opening and closing audio streams can take a moment: never on the UI thread. The controllers share
        // this one thread, whose order replaces locks between them.
        val engineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "audio-control") }.asCoroutineDispatcher()
        val postToMain: (() -> Unit) -> Unit = { work -> mainHandler.post(work) }
        // Poll in step with the display, on a thread of its own (not the UI thread).
        val frames = VsyncFrameClock()
        // Where the portable classes write what they do and what goes wrong.
        val log: (String) -> Unit = { Log.i(TAG, it) }
        val audio = AudioController(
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
            folder = File(filesDir, "recordings"),
            calls = AndroidCallMonitor(this),
            player = AndroidFilePlayer(this, log),
            sharer = AndroidRecordingSharer(this),
            scope = scope,
            engineDispatcher = engineDispatcher,
            postToMain = postToMain,
            log = log,
            previewFile = File(cacheDir, "preview.wav"),
            importEngine = NativeImportEngine(),
            importCopies = File(cacheDir, "import"),
            trackEngine = NativeTrackEngine(),
            // Private to the app, as the recordings; not in the cache, which Android may empty.
            projectsFolder = File(filesDir, "projects"),
            safetyFile = File(filesDir, "unsaved.muffledduck"),
            pitchEngine = NativePitchEngine(),
            beatEngine = NativeBeatEngine(),
        )
        toolContext = ToolContext(audio, settings, record, AppPlatform(version = BuildConfig.VERSION_NAME))

        scope.launch { settings.settings.collect { audio.applySettings(it) } }
        val foreground = AppForeground(audio, record, scope, frames, Dispatchers.Default)
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event -> foreground.onEvent(event) },
        )
    }
}

/**
 * What follows the app as a whole: recovers the interrupted takes when created, then opens and closes the
 * microphone and runs the recording's poll, one per frame of [frames], while the app is in the foreground.
 */
internal class AppForeground(
    private val audio: AudioController,
    private val record: RecordController,
    private val scope: CoroutineScope,
    private val frames: MonotonicFrameClock,
    private val pollDispatcher: CoroutineDispatcher,
) {
    private var pollJob: Job? = null

    init {
        record.start()
    }

    fun onEvent(event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_START -> {
                audio.setForeground(true)
                pollJob = scope.launch(pollDispatcher) {
                    while (isActive) {
                        frames.withFrameNanos { record.pollOnce(it) }
                    }
                }
            }
            Lifecycle.Event.ON_STOP -> {
                // The take first: it must be finished before the microphone closes.
                record.setForeground(false)
                audio.setForeground(false)
                pollJob?.cancel()
            }
            else -> Unit
        }
    }
}

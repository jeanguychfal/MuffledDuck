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
import com.muffledduck.app.record.AndroidCallMonitor
import com.muffledduck.app.record.AndroidFilePlayer
import com.muffledduck.app.record.AndroidRecordingSharer
import com.muffledduck.app.record.CallMonitor
import com.muffledduck.app.record.FilePlayer
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.RecorderEngine
import com.muffledduck.app.record.RecordingSharer
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.settings.DataStoreSettingsStore
import com.muffledduck.app.ui.ToolContext
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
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
        )
        toolContext = ToolContext(audio, settings, record)

        scope.launch { settings.settings.collect { audio.applySettings(it) } }
        val foreground = AppForeground(audio, record, scope, frames, Dispatchers.Default)
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event -> foreground.onEvent(event) },
        )
    }
}

/**
 * The take and the playback, on the same [engineDispatcher] as [audio]. [engine] is the one behind the tuner:
 * one stream, one owner. [folder] holds the recordings. [log] gets the errors of the take and of the files.
 */
internal fun createRecordController(
    audio: AudioController,
    engine: RecorderEngine,
    folder: File,
    calls: CallMonitor,
    player: FilePlayer,
    sharer: RecordingSharer,
    scope: CoroutineScope,
    engineDispatcher: CoroutineDispatcher,
    postToMain: (() -> Unit) -> Unit,
    log: (String) -> Unit = {},
): RecordController = RecordController(
    engine,
    RecordingStore(folder, engine::wavDurationMs, log),
    calls,
    audio,
    scope,
    engineDispatcher,
    postToMain,
    DeviceClock(),
    log = log,
    playback = PlaybackController(player, audio, scope, engineDispatcher, postToMain),
    sharer = sharer,
)

/**
 * The time in the phone's time zone of the moment. Clock.systemDefaultZone() would keep the zone of the app's
 * start, and name the takes in it after a change.
 */
private class DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
    override fun instant(): Instant = Instant.now()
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

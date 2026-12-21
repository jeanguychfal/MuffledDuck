package com.muffledduck.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.audio.VsyncFrameClock
import com.muffledduck.app.settings.DataStoreSettingsStore
import com.muffledduck.app.ui.ToolContext
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch

/**
 * Creates the audio engine once for the whole app, outside any screen. The microphone follows the
 * app's foreground state (ProcessLifecycleOwner), not an Activity, so rotating the phone or
 * switching tools does not interrupt it.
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
        val audio = AudioController(
            NativeTunerEngine(),
            NativeAudioEngine(),
            scope,
            log = { Log.i(TAG, it) },
            // Opening and closing audio streams can take a moment: never on the UI thread.
            engineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "audio-control") }.asCoroutineDispatcher(),
            postToMain = { work -> mainHandler.post(work) },
            // Poll in step with the display, on a thread of its own (not the UI thread).
            pollClock = VsyncFrameClock(),
        )
        toolContext = ToolContext(audio, settings)

        scope.launch { settings.settings.collect { audio.applySettings(it) } }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> audio.setForeground(true)
                    Lifecycle.Event.ON_STOP -> audio.setForeground(false)
                    else -> Unit
                }
            },
        )
    }
}

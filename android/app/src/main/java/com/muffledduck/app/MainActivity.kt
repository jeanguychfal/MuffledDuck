package com.muffledduck.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.ui.MuffledDuckApp
import com.muffledduck.app.ui.ToolLayout

/**
 * Hosts the Compose UI. It holds no audio: the engine lives in [MuffledDuckApplication], so this
 * Activity can be destroyed and recreated (rotation) without any gap in the sound analysis.
 *
 * Optional launch extras (used by the emulator checks in CI, harmless otherwise):
 *   tool = tuner | spectrum | piano | settings   opens that tool
 *   testToneHz = 440.0                           analyses a built-in test tone instead of the microphone
 */
class MainActivity : ComponentActivity() {
    private val app: MuffledDuckApplication
        get() = application as MuffledDuckApplication

    private var deniedOnce = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        app.toolContext.audio.setMicPermission(granted)
        if (!granted) deniedOnce = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        intent.getFloatExtra(EXTRA_TEST_TONE_HZ, 0f).takeIf { it > 0f }?.let {
            app.toolContext.audio.setInput(InputSource.TestTone(it))
        }
        app.toolContext.audio.setMicPermission(hasMicPermission())
        if (savedInstanceState == null && !hasMicPermission() && app.toolContext.audio.inputSource.value == InputSource.Microphone) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        setContent {
            MuffledDuckApp(
                context = app.toolContext,
                onRequestMicPermission = ::requestMicPermission,
                initialToolId = intent.getStringExtra(EXTRA_TOOL),
                onLayoutChanged = ::applyLayout,
                onKeepScreenOn = ::keepScreenOn,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // The permission may have been granted in the system settings meanwhile.
        app.toolContext.audio.setMicPermission(hasMicPermission())
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestMicPermission() {
        if (deniedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            // "Don't ask again": only the system settings can grant it now.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** While recording or playing: the screen does not time out. */
    private fun keepScreenOn(keepOn: Boolean) {
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** Landscape is for watching: hide the system bars (a swipe from the edge shows them). */
    private fun applyLayout(layout: ToolLayout) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (layout == ToolLayout.Landscape) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        const val EXTRA_TOOL = "tool"
        const val EXTRA_TEST_TONE_HZ = "testToneHz"
    }
}

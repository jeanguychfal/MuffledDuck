package com.muffledduck.app.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.muffledduck.app.edit.UriSound
import com.muffledduck.app.ui.edit.LocalPickSound

/**
 * The app on the phone: [AppShell] at the size of the screen's configuration, and the system's file picker of the
 * Edit tab.
 */
@Composable
fun MuffledDuckApp(
    context: ToolContext,
    onRequestMicPermission: () -> Unit,
    initialToolId: String? = null,
    onLayoutChanged: (ToolLayout) -> Unit = {},
    tools: List<Tool> = ToolRegistry.tools,
    onKeepScreenOn: (Boolean) -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    CompositionLocalProvider(LocalPickSound provides rememberSoundPicker(context)) {
        AppShell(
            context,
            widthDp = configuration.screenWidthDp,
            heightDp = configuration.screenHeightDp,
            onRequestMicPermission = onRequestMicPermission,
            initialToolId = initialToolId,
            onLayoutChanged = onLayoutChanged,
            tools = tools,
            onKeepScreenOn = onKeepScreenOn,
        )
    }
}

/**
 * Opens the picker, unless it is open. Above the layouts, so that the answer reaches the same launcher after a
 * rotation, or after Android has stopped the app behind the picker.
 */
@Composable
private fun rememberSoundPicker(context: ToolContext): () -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    // Not saved: a screen created again behind the picker cannot be tapped, and a saved value could stay set for ever.
    var open by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        open = false
        if (uri != null) {
            context.record.importer.start(UriSound(resolver, uri))
        }
    }
    return remember(launcher) {
        {
            if (!open) {
                open = true
                try {
                    // Every file: a filter could hide a valid sound whose source describes it badly.
                    launcher.launch(arrayOf("*/*"))
                } catch (e: Exception) {
                    // No app to choose files, or one that refuses to start.
                    open = false
                    Log.i("MuffledDuck", "import: no file picker: ${e.javaClass.simpleName}")
                }
            }
        }
    }
}

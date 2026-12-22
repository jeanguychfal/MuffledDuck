package com.muffledduck.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.record.RecordBanner

/**
 * The app: a toolbox of [ToolRegistry] tools. Bottom bar in portrait, navigation rail in landscape.
 * It tells the audio controller what the visible tool needs; it never starts or stops audio itself.
 * The tool that shows the input level is the Record tab.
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
    val settings by context.settings.settings.collectAsState()
    MuffledDuckTheme(settings.theme) {
        val configuration = LocalConfiguration.current
        val layout = toolLayoutFor(configuration.screenWidthDp, configuration.screenHeightDp)
        var selectedId by rememberSaveable { mutableStateOf(initialToolId?.takeIf { id -> tools.any { it.id == id } } ?: tools.first().id) }
        val tool = tools.first { it.id == selectedId }

        val onRecordTab = AudioNeed.InputLevel in tool.needs

        LaunchedEffect(tool) {
            // In this order, the microphone is not opened only to be changed or closed again at once.
            if (onRecordTab) {
                context.record.setTabVisible(true)
                context.audio.setNeeds(tool.needs)
            } else {
                context.audio.setNeeds(tool.needs)
                context.record.setTabVisible(false)
            }
        }
        LaunchedEffect(layout) { onLayoutChanged(layout) }
        KeepScreenOn(context, onKeepScreenOn)

        NavigationSuiteScaffold(
            layoutType = if (layout == ToolLayout.Landscape) NavigationSuiteType.NavigationRail else NavigationSuiteType.NavigationBar,
            modifier = Modifier.testTag(if (layout == ToolLayout.Landscape) "layout_landscape" else "layout_portrait"),
            navigationSuiteItems = {
                for (entry in tools) {
                    item(
                        selected = entry.id == selectedId,
                        onClick = { selectedId = entry.id },
                        icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                        label = { Text(stringResource(entry.title)) },
                        modifier = Modifier.testTag("nav_${entry.id}"),
                    )
                }
            },
        ) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    RecordBanner(context.record, showStrip = !onRecordTab) {
                        MicPermissionBanner(
                            context,
                            if (onRecordTab) R.string.record_mic_permission_needed else R.string.mic_permission_needed,
                            onRequestMicPermission,
                        )
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).testTag("tool_${tool.id}")) {
                        if (layout == ToolLayout.Landscape) tool.landscape(context) else tool.portrait(context)
                    }
                }
            }
        }
    }
}

/** A composable of its own, so that the time and the position of a take or playback do not redraw the shell. */
@Composable
private fun KeepScreenOn(context: ToolContext, onKeepScreenOn: (Boolean) -> Unit) {
    val record by context.record.state.collectAsState()
    val playback by context.record.playback.state.collectAsState()
    val keepOn = record.phase != TakePhase.Idle || playback.playing
    LaunchedEffect(keepOn) { onKeepScreenOn(keepOn) }
}

@Composable
private fun MicPermissionBanner(context: ToolContext, @StringRes permissionText: Int, onRequest: () -> Unit) {
    val status by context.audio.status.collectAsState()
    if (!status.needsPermission && status.error.isEmpty()) {
        return
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().testTag("mic_banner")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (status.needsPermission) stringResource(permissionText) else status.error,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (status.needsPermission) {
                Button(onClick = onRequest, modifier = Modifier.testTag("mic_allow")) { Text(stringResource(R.string.mic_allow)) }
            }
        }
    }
}

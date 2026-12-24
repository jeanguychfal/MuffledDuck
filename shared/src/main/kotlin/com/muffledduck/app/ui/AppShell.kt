package com.muffledduck.app.ui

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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.record.RecordBanner

/** A label of the bar is never made smaller than this share of its size. */
private const val MIN_LABEL_SCALE = 0.5f
private const val LABEL_SCALE_STEP = 0.95f

/**
 * The app: a toolbox of [ToolRegistry] tools. Bottom bar in portrait, navigation rail in landscape.
 * It tells the audio controller what the visible tool needs; it never starts or stops audio itself.
 * The tool that shows the input level is the Record tab. [widthDp] and [heightDp] are the window's size.
 * [onRetryMicrophone]: null where there is no "Try again" (the phone).
 */
@Composable
fun AppShell(
    context: ToolContext,
    widthDp: Int,
    heightDp: Int,
    onRequestMicPermission: () -> Unit,
    onRetryMicrophone: (() -> Unit)? = null,
    initialToolId: String? = null,
    onLayoutChanged: (ToolLayout) -> Unit = {},
    tools: List<Tool> = ToolRegistry.tools,
    onKeepScreenOn: (Boolean) -> Unit = {},
) {
    val settings by context.settings.settings.collectAsState()
    MuffledDuckTheme(settings.theme) {
        val layout = toolLayoutFor(widthDp, heightDp)
        // A name of its own: the PC saves and restores it from under another key when the layout changes (ADR 0006).
        var selectedId by rememberSaveable(key = "selected_tool") {
            mutableStateOf(initialToolId?.takeIf { id -> tools.any { it.id == id } } ?: tools.first().id)
        }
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
        // One size for all the labels of the bar: as large as lets the longest stay on its line.
        val labelScale = remember(layout, widthDp, LocalDensity.current.fontScale) {
            mutableFloatStateOf(1f)
        }

        NavigationSuiteScaffold(
            layoutType = if (layout == ToolLayout.Landscape) NavigationSuiteType.NavigationRail else NavigationSuiteType.NavigationBar,
            modifier = Modifier.testTag(if (layout == ToolLayout.Landscape) "layout_landscape" else "layout_portrait"),
            navigationSuiteItems = {
                for (entry in tools) {
                    item(
                        selected = entry.id == selectedId,
                        onClick = { println("DIAG click ${entry.id}"); selectedId = entry.id },
                        icon = { Icon(entry.icon, contentDescription = null) },
                        label = { TabLabel(phrase(entry.title), labelScale) },
                        modifier = Modifier.testTag("nav_${entry.id}").pointerInput(entry.id) {
                                    println("DIAG handler ${entry.id}")
                                    awaitPointerEventScope {
                                        while (true) {
                                            for (pass in listOf(PointerEventPass.Initial, PointerEventPass.Final)) {
                                                val e = awaitPointerEvent(pass)
                                                println("DIAG ${entry.id} $pass ${e.type} size=$size " + e.changes.joinToString { c -> "${c.type} ${c.pressed} ${c.position} t=${c.uptimeMillis} used=${c.isConsumed}" })
                                            }
                                        }
                                    }
                                },
                    )
                }
            },
        ) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    RecordBanner(context.record, context.platform.texts.couldNotStart, showStrip = !onRecordTab) {
                        MicPermissionBanner(
                            context,
                            if (onRecordTab) Phrases.recordMicPermissionNeeded else Phrases.micPermissionNeeded,
                            onRequestMicPermission,
                            onRetryMicrophone,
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

/** The name of a tab on one line, also with a large font size: [scale] shrinks until no label is cut. */
@Composable
private fun TabLabel(title: String, scale: MutableFloatState) {
    val style = LocalTextStyle.current
    val current = scale.floatValue
    Text(
        title,
        maxLines = 1,
        softWrap = false,
        style = style.copy(fontSize = style.fontSize * current, letterSpacing = style.letterSpacing * current),
        onTextLayout = {
            if (it.hasVisualOverflow && current > MIN_LABEL_SCALE) {
                scale.floatValue = minOf(scale.floatValue, maxOf(MIN_LABEL_SCALE, current * LABEL_SCALE_STEP))
            }
        },
    )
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
private fun MicPermissionBanner(
    context: ToolContext,
    permissionText: Phrase,
    onRequest: () -> Unit,
    onRetry: (() -> Unit)?,
) {
    val status by context.audio.status.collectAsState()
    if (!status.needsPermission && status.error.isEmpty()) {
        return
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().testTag("mic_banner")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (status.needsPermission) phrase(permissionText) else errorText(context.platform.texts, status.error),
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (status.needsPermission) {
                Button(onClick = onRequest, modifier = Modifier.testTag("mic_allow")) { Text(phrase(Phrases.micAllow)) }
            } else if (onRetry != null) {
                Button(onClick = onRetry, modifier = Modifier.testTag("mic_retry")) { Text(phrase(Phrases.micRetry)) }
            }
        }
    }
}

private fun errorText(texts: PlatformTexts, systemError: String): String =
    texts.microphoneError?.let { phrase(it) } ?: systemError

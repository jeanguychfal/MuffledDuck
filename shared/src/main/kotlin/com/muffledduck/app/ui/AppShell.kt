package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.edit.EditTool
import com.muffledduck.app.ui.record.RecordBanner

/** The name of a tab is never made smaller than this. */
private val MinLabelSize = 10.dp

/** The names of a rail with no room to spare: they do not grow with the text size. */
private val TightLabelSize = 12.dp
private val TightLabelLine = 16.dp
private val TightLabelSpacing = 0.5.dp
private const val LABEL_SCALE_STEP = 0.95f

/** What Material's bar keeps free on each side of a name, inside its tab. */
private val BarNameMargin = 4.dp

/** With more tabs than this, the names of the bar get that margin too: without it they would be cut at 360 dp. */
private const val MAX_TABS_WITH_NAME_MARGINS = 5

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
        // Another tool asks for a tab. Its needs go to the audio at once: what it does next runs after them.
        val openTool = remember(context, tools) {
            { id: String ->
                val target = tools.firstOrNull { it.id == id }
                if (target != null) {
                    context.audio.setNeeds(target.needs)
                    selectedId = id
                }
            }
        }

        LaunchedEffect(tool) {
            // The tracks are heard in their own tab only.
            if (tool.id != EditTool.id) {
                context.record.tracks.pause()
            }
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
        // The height of the window itself: what a configuration calls so may or may not count the system bars.
        BoxWithConstraints(propagateMinConstraints = true) {
            val density = LocalDensity.current
            val bars = NavigationRailDefaults.windowInsets
            val room = maxHeight - with(density) { (bars.getTop(this) + bars.getBottom(this)).toDp() }
            val labelLine = with(density) { MaterialTheme.typography.labelMedium.lineHeight.toDp() }
            val railItemHeight =
                if (layout == ToolLayout.Landscape) tightRailItemHeight(room.value, labelLine.value, tools.size) else null
            // One size for all the labels of the bar: as large as lets the longest stay on its line.
            val labelScale = remember(layout, widthDp, density.fontScale) {
                mutableFloatStateOf(1f)
            }

            val nameModifier =
                if (layout == ToolLayout.Portrait && tools.size > MAX_TABS_WITH_NAME_MARGINS) Modifier.overTheMargins() else Modifier

            CompositionLocalProvider(LocalOpenTool provides openTool) {
                NavigationSuiteScaffold(
                    layoutType = if (layout == ToolLayout.Landscape) NavigationSuiteType.NavigationRail else NavigationSuiteType.NavigationBar,
                    modifier = Modifier.testTag(if (layout == ToolLayout.Landscape) "layout_landscape" else "layout_portrait"),
                    navigationSuiteItems = {
                        for (entry in tools) {
                            item(
                                selected = entry.id == selectedId,
                                onClick = { selectedId = entry.id },
                                icon = { Icon(entry.icon, contentDescription = null) },
                                label = {
                                    TabLabel(phrase(entry.title), labelScale, tight = railItemHeight != null, nameModifier)
                                },
                                modifier = Modifier.testTag("nav_${entry.id}")
                                    .then(if (railItemHeight == null) Modifier else Modifier.height(railItemHeight.dp)),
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
    }
}

/**
 * The name of a tab on one line, also with a large font size: [scale] shrinks until no label is cut. In a [tight]
 * rail the name has one size, whatever the text size.
 */
@Composable
private fun TabLabel(title: String, scale: MutableFloatState, tight: Boolean, modifier: Modifier) {
    val density = LocalDensity.current
    val material = LocalTextStyle.current
    val style = if (tight) {
        with(density) {
            material.copy(
                fontSize = TightLabelSize.toSp(),
                lineHeight = TightLabelLine.toSp(),
                letterSpacing = TightLabelSpacing.toSp(),
            )
        }
    } else {
        material
    }
    val smallest = with(density) { minOf(1f, MinLabelSize.toSp().value / style.fontSize.value) }
    val current = scale.floatValue
    Text(
        title,
        modifier,
        maxLines = 1,
        softWrap = false,
        style = style.copy(fontSize = style.fontSize * current, letterSpacing = style.letterSpacing * current),
        onTextLayout = {
            if (it.hasVisualOverflow && current > smallest) {
                scale.floatValue = minOf(scale.floatValue, maxOf(smallest, current * LABEL_SCALE_STEP))
            }
        },
    )
}

/** Lets a name of the bar use the whole width of its tab; 8 dp stay between two tabs. */
private fun Modifier.overTheMargins(): Modifier = layout { measurable, constraints ->
    val extra = if (constraints.hasBoundedWidth) 2 * BarNameMargin.roundToPx() else 0
    val name = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra))
    val width = constraints.constrainWidth(name.width)
    layout(width, name.height) { name.place((width - name.width) / 2, 0) }
}

/** A composable of its own, so that the time and the position of a take or playback do not redraw the shell. */
@Composable
private fun KeepScreenOn(context: ToolContext, onKeepScreenOn: (Boolean) -> Unit) {
    val record by context.record.state.collectAsState()
    val playback by context.record.playback.state.collectAsState()
    val importing by context.record.importer.state.collectAsState()
    val tracks by context.record.tracks.state.collectAsState()
    // A phone that locks itself could stop a long import, slow a long search for notes, or pause the tracks before they
    // are heard: they are "playing" while the preview is written, before the playback is. A long save of a project is
    // waited for too.
    val keepOn = record.phase != TakePhase.Idle || playback.playing || tracks.playing || tracks.saving ||
        tracks.finding != null ||
        importing.phase != ImportPhase.Idle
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

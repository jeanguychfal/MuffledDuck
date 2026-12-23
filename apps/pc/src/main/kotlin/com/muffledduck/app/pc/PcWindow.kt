package com.muffledduck.app.pc

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.muffledduck.app.ui.AppShell
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.toolLayoutFor
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Insets

private const val OPENING_WIDTH = 1000
private const val OPENING_HEIGHT = 640
private const val MIN_WIDTH = 360
private const val MIN_HEIGHT = 480

/** 1000 × 640, or smaller to fit a screen whose usable part is [screenWidth] × [screenHeight]. */
internal fun openingSize(screenWidth: Int, screenHeight: Int): DpSize =
    DpSize(minOf(OPENING_WIDTH, screenWidth).dp, minOf(OPENING_HEIGHT, screenHeight).dp)

/** The smallest window: what it holds, inside the frame of [insets], is never under 360 × 480. */
internal fun minimumWindowSize(insets: Insets): Dimension =
    Dimension(MIN_WIDTH + insets.left + insets.right, MIN_HEIGHT + insets.top + insets.bottom)

/** The window of the app. Closing it saves the take, then ends the process. */
@Composable
internal fun ApplicationScope.PcWindow(app: PcApp, options: PcOptions) {
    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val state = rememberWindowState(
        position = WindowPosition(Alignment.Center),
        size = openingSize(screen.width, screen.height),
    )
    // The window stays until the take is saved; then the process ends (Closing).
    val close = { app.close() }
    Window(onCloseRequest = close, state = state, title = "MuffledDuck") {
        LaunchedEffect(Unit) { window.minimumSize = minimumWindowSize(window.insets) }
        PcContent(app.context, options.tool, onRetryMicrophone = app.context.audio::retryInput)
        options.report?.let { Report(window, app.context.audio, it, options.seconds, app.log, close) }
    }
}

/** The shared screens, laid out for the size they are given. */
@Composable
internal fun PcContent(context: ToolContext, initialToolId: String?, onRetryMicrophone: () -> Unit) {
    BoxWithConstraints {
        val width = maxWidth.value.toInt()
        val height = maxHeight.value.toInt()
        KeepStateAcrossLayouts(toolLayoutFor(width, height)) {
            AppShell(
                context,
                widthDp = width,
                heightDp = height,
                // Never shown: the permission is always granted.
                onRequestMicPermission = {},
                onRetryMicrophone = onRetryMicrophone,
                initialToolId = initialToolId,
            )
        }
    }
}

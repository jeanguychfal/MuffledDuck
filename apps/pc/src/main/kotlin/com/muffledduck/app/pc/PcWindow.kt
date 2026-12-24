package com.muffledduck.app.pc

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.muffledduck.app.ui.AppShell
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.edit.LocalPickSound
import com.muffledduck.app.ui.toolLayoutFor
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Insets
import java.io.File
import javax.imageio.ImageIO

private const val OPENING_WIDTH = 1000
private const val OPENING_HEIGHT = 640
private const val MIN_WIDTH = 360
private const val MIN_HEIGHT = 480
private val ICON_SIZES = listOf(16, 24, 32, 48, 256)

/** 1000 × 640, or smaller to fit a screen whose usable part is [screenWidth] × [screenHeight]. */
internal fun openingSize(screenWidth: Int, screenHeight: Int): DpSize =
    DpSize(minOf(OPENING_WIDTH, screenWidth).dp, minOf(OPENING_HEIGHT, screenHeight).dp)

/** The smallest window: what it holds, inside the frame of [insets], is never under 360 × 480. */
internal fun minimumWindowSize(insets: Insets): Dimension =
    Dimension(MIN_WIDTH + insets.left + insets.right, MIN_HEIGHT + insets.top + insets.bottom)

/** The icon of the window and the taskbar: the images of icon.ico, which is the icon of the program's file. */
internal fun windowIcons(): List<Image> =
    ICON_SIZES.map { ImageIO.read(PcApp::class.java.getResource("/icon/$it.png")) }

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
        LaunchedEffect(Unit) {
            window.minimumSize = minimumWindowSize(window.insets)
            window.iconImages = windowIcons()
        }
        PcContent(
            app.context,
            options.tool,
            onRetryMicrophone = app.context.audio::retryInput,
            chooseSound = { chooseSoundFile(window) },
            log = app.log,
        )
        options.report?.let { Report(window, app.context.audio, it, options.seconds, app.log, close) }
    }
}

/**
 * The shared screens, laid out for the size they are given. [chooseSound] asks for the file of an import; null: none.
 */
@Composable
internal fun PcContent(
    context: ToolContext,
    initialToolId: String?,
    onRetryMicrophone: () -> Unit,
    chooseSound: () -> File? = { null },
    log: (String) -> Unit = {},
) {
    // Above the layouts: it is the same one after a resize.
    val pickSound = remember(context) { soundPicker(chooseSound, context.record.importer::start, log) }
    BoxWithConstraints {
        val width = maxWidth.value.toInt()
        val height = maxHeight.value.toInt()
        CompositionLocalProvider(LocalPickSound provides pickSound) {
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
}

package com.muffledduck.app.pc

import androidx.compose.ui.window.application
import javax.swing.SwingUtilities

fun main(args: Array<String>) {
    val options = PcOptions.parse(args)
    val app = PcApp(options, pcDirectories(options.data))
    // The controllers live on Swing's thread.
    SwingUtilities.invokeAndWait { app.start() }
    application {
        PcWindow(app, options)
    }
}

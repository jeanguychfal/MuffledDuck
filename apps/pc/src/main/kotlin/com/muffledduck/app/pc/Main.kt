package com.muffledduck.app.pc

import androidx.compose.ui.window.application
import com.muffledduck.app.loadNativeLibrary
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/** Held for as long as the process runs. */
private var instance: SingleInstance? = null

fun main(args: Array<String>) {
    val options = PcOptions.parse(args)
    val data = pcDataFolder(options.data)
    // Before the log is rotated: a second copy changes nothing.
    instance = SingleInstance.acquire(data)
    val lock = instance
    if (lock == null) {
        JOptionPane.showMessageDialog(null, "MuffledDuck is already open.", "MuffledDuck", JOptionPane.INFORMATION_MESSAGE)
        exitProcess(0)
    }
    val logFile = LogFile(data)
    Thread.setDefaultUncaughtExceptionHandler { _, failure -> logFile.write(describeFailure("not caught", failure)) }
    if (!lock.locked) {
        logFile.write("the lock against a second copy cannot be taken")
    }
    val app = try {
        loadNativeLibrary()
        PcApp(options, pcDirectories(options.data), logFile)
    } catch (failure: Throwable) {
        // An Error too: a library that cannot be loaded is one.
        logFile.write(describeFailure("cannot start", failure))
        exitProcess(1)
    }
    // The controllers live on Swing's thread.
    SwingUtilities.invokeAndWait { app.start() }
    application {
        PcWindow(app, options)
    }
}

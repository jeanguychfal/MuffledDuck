package com.muffledduck.app.pc

import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingSharer
import java.awt.Desktop
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * "Show in folder": [show] opens the file manager with the file selected. Opens the folder instead if the file is gone,
 * or if that fails. If nothing opens: a log line. Works off the main thread.
 */
internal class FolderSharer(
    private val show: (File) -> Boolean,
    private val openFolder: (File) -> Boolean,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : RecordingSharer {
    override fun share(recording: Recording) {
        scope.launch(dispatcher) {
            val file = recording.file
            if (file.isFile && show(file)) {
                return@launch
            }
            val folder = file.absoluteFile.parentFile
            if (!openFolder(folder)) {
                log("show in folder: nothing opened, file there: ${file.isFile}, folder there: ${folder.isDirectory}")
            }
        }
    }
}

/** Opens [folder] in the system's file manager. False if the system cannot. Blocks. */
internal fun openInFileManager(folder: File): Boolean =
    try {
        if (folder.isDirectory && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(folder)
            true
        } else {
            false
        }
    } catch (_: IOException) {
        false
    } catch (_: UnsupportedOperationException) {
        false
    } catch (_: SecurityException) {
        false
    }

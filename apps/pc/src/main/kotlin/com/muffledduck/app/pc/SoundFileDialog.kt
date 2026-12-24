package com.muffledduck.app.pc

import com.muffledduck.app.edit.PickedSound
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.InputStream
import javax.swing.SwingUtilities

/** What the file dialog shows; typing * as the name shows every file. */
internal const val SOUND_PATTERN = "*.wav;*.mp3;*.flac"

private val SOUND_ENDINGS = setOf("wav", "mp3", "flac")

/** As [SOUND_PATTERN], for the systems that ask file by file and ignore it. */
internal fun isListedSound(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in SOUND_ENDINGS

/** A file chosen on the PC: a local one, which is read in place. */
internal class FileSound(override val file: File) : PickedSound {
    override fun name(): String = file.name

    override fun open(): InputStream = file.inputStream()

    override fun cancel() = Unit
}

/** The system's file window: modal, while Swing goes on running the app's tasks. Null: closed without a choice. */
internal fun chooseSoundFile(owner: Frame): File? {
    val dialog = FileDialog(owner, phrase(Phrases.importSound), FileDialog.LOAD)
    dialog.file = SOUND_PATTERN
    dialog.setFilenameFilter { _, name -> isListedSound(name) }
    dialog.isVisible = true
    val files = dialog.files
    dialog.dispose()
    return chosenFile(files)
}

/** What the file window gave back. Linux's own window, accepted without a choice, gives back the pattern it showed. */
internal fun chosenFile(files: Array<File>): File? = files.firstOrNull()?.takeIf { it.name != SOUND_PATTERN }

/**
 * What the button calls: asks [choose] for a file and gives it to [start]. A click that was on its way while the
 * window was opening is ignored. [post] leaves the click's own handling first.
 */
internal fun soundPicker(
    choose: () -> File?,
    start: (PickedSound) -> Unit,
    log: (String) -> Unit,
    post: (() -> Unit) -> Unit = { SwingUtilities.invokeLater(it) },
): () -> Unit {
    var open = false
    return {
        if (!open) {
            open = true
            post {
                try {
                    choose()?.let { start(FileSound(it)) }
                } catch (e: Exception) {
                    // Only the class: the message can hold a path.
                    log("import: no file window: ${e.javaClass.simpleName}")
                } finally {
                    open = false
                }
            }
        }
    }
}

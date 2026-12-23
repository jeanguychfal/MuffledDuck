package com.muffledduck.app.pc

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

/**
 * muffledduck.log in [folder], and muffledduck.previous.log for the run before. Any thread. Never throws: a line that
 * cannot be written is lost, there is nowhere else to say so.
 */
class LogFile(folder: File) {
    private val file = File(folder, "muffledduck.log")

    init {
        try {
            folder.mkdirs()
            if (file.exists()) {
                Files.move(
                    file.toPath(),
                    File(folder, "muffledduck.previous.log").toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (_: Exception) {
            // The new lines are then added to the old ones.
        }
    }

    @Synchronized
    fun write(line: String) {
        try {
            file.appendText("${LocalDateTime.now().format(TIME)} $line\n")
        } catch (_: Exception) {
            // Nowhere left to say it.
        }
    }
}

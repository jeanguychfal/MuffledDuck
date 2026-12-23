package com.muffledduck.app.record

import java.io.File

/** One file of the recordings folder. [name] is the file name without ".wav". */
data class Recording(
    val name: String,
    val file: File,
    val sizeBytes: Long,
    /** Null = cannot be read. */
    val durationMs: Long?,
)

/** Android: AndroidRecordingSharer. Main thread. */
fun interface RecordingSharer {
    fun share(recording: Recording)
}

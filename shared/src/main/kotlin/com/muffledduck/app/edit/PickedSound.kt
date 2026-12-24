package com.muffledduck.app.edit

import java.io.File
import java.io.InputStream

/** What the user chose. Phone: UriSound. PC: FileSound. */
interface PickedSound {
    /** Not null: read in place, and never changed. */
    val file: File?

    /** With its ending. IO thread, may block. Null: not known. */
    fun name(): String?

    /** IO thread, may block. Throws IOException. Only if [file] is null. */
    fun open(): InputStream

    /** Any thread: ends [open] and a read in progress, as far as the system can. */
    fun cancel()
}

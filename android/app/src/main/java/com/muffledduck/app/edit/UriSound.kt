package com.muffledduck.app.edit

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.concurrent.thread

/** What a dying process may take between closing the two ends of a pipe that it holds. */
private const val END_SETTLE_MS = 100L

/**
 * What the phone's file picker gave: a file of any app, perhaps with no size and no path, perhaps a slow stream from
 * the internet. Read once, through [open], and never written.
 *
 * The other app is asked through an unstable client: with a stable one, Android ends our process when the other app's
 * dies. Whatever it throws arrives as an exception, so that the import ends with a message.
 */
internal class UriSound(private val resolver: ContentResolver, private val uri: Uri) : PickedSound {
    override val file: File? = null

    private val signal = CancellationSignal()

    /** Guarded by this. */
    private var cancelled = false

    /** Guarded by this. The stream that [cancel] closes. */
    private var stream: InputStream? = null

    override fun name(): String? = guarded {
        client().use { client ->
            client.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null, signal)?.use { row ->
                val column = row.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && row.moveToFirst()) row.getString(column) else null
            }
        }
    }

    override fun open(): InputStream = guarded {
        val client = client()
        var opened: InputStream? = null
        try {
            val descriptor = client.openAssetFile(uri, "r", signal) ?: throw IOException("no file")
            val input = try {
                descriptor.createInputStream()
            } catch (e: Throwable) {
                runCatching { descriptor.close() }
                throw e
            }
            val source = Source(client, descriptor, input)
            synchronized(this) {
                if (cancelled) {
                    source.close()
                    throw IOException("cancelled")
                }
                stream = source
            }
            opened = source
            source
        } finally {
            if (opened == null) {
                client.close()
            }
        }
    }

    /** Returns at once: what can block is done on a thread of its own. */
    override fun cancel() {
        val open = synchronized(this) {
            cancelled = true
            stream.also { stream = null }
        }
        thread(isDaemon = true, name = "import-cancel") {
            // Nothing is left to tell: the import has been given up.
            runCatching { signal.cancel() }
            // Ends a read that waits for bytes.
            runCatching { open?.close() }
        }
    }

    private fun client(): ContentProviderClient =
        resolver.acquireUnstableContentProviderClient(uri) ?: throw IOException("no provider")

    /** The stream of [descriptor], which says at its end if the other app gave up on the way. */
    private class Source(
        private val client: ContentProviderClient,
        private val descriptor: AssetFileDescriptor,
        private val input: InputStream,
    ) : InputStream() {
        override fun read(): Int = guarded { toEnd { input.read() } }

        override fun read(b: ByteArray, off: Int, len: Int): Int = guarded { toEnd { input.read(b, off, len) } }

        override fun close() = guarded {
            try {
                input.close()
            } finally {
                client.close()
            }
        }

        /**
         * A pipe that can tell throws if it was closed with an error, or if its writer's process died. Such a process
         * can close the end that gives the bytes before the one that says so: hence the wait.
         *
         * A writer that detached its descriptor can tell nothing more: that pipe has ended as any other. [read] is
         * covered too, as the platform's stream of a pipe asks the same question at its end.
         */
        private inline fun toEnd(read: () -> Int): Int =
            try {
                read().also { if (it < 0) checkEnd() }
            } catch (e: ParcelFileDescriptor.FileDescriptorDetachedException) {
                -1
            }

        private fun checkEnd() {
            val pipe = descriptor.parcelFileDescriptor
            if (pipe.canDetectErrors()) {
                SystemClock.sleep(END_SETTLE_MS)
                pipe.checkError()
            }
        }
    }
}

/** An [Error] of the other app's code arrives as an [IOException], like its other failures. */
private inline fun <T> guarded(work: () -> T): T =
    try {
        work()
    } catch (e: Error) {
        throw IOException(e.javaClass.simpleName)
    }

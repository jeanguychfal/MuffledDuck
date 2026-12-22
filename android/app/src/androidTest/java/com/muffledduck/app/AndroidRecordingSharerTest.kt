package com.muffledduck.app

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.muffledduck.app.record.AndroidRecordingSharer
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What is shared, through the app's real FileProvider. The share sheet itself is not opened. */
@RunWith(AndroidJUnit4::class)
class AndroidRecordingSharerTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val made = mutableListOf<File>()
    private var started: Intent? = null
    private val sharer = AndroidRecordingSharer(
        object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                started = intent
            }
        },
    )

    /** It is there on a phone once a take was made. A path through it ("recordings/..") needs it. */
    @Before
    fun setUp() {
        File(context.filesDir, "recordings").mkdirs()
    }

    @After
    fun tearDown() {
        made.forEach { it.delete() }
    }

    private fun recording(file: File): Recording {
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        made.add(file)
        return Recording(file.name.removeSuffix(".wav"), file, file.length(), 1)
    }

    /** No recording of the user can have that name ("?" is refused), so none is overwritten or deleted. */
    @Suppress("DEPRECATION") // the typed getters need Android 13
    @Test
    fun aRecordingIsSharedAsAWavThatCanBeReadUnderItsName() {
        sharer.share(recording(File(context.filesDir, "recordings/share test #1?.wav")))

        val chooser = started!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertNotEquals(0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("audio/wav", send.type)
        assertNotEquals(0, send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.recordings", uri.authority)
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
            it.moveToFirst()
            assertEquals("share test #1?.wav", it.getString(0))
        }
    }

    @Test
    fun aFileOutsideTheRecordingsFolderIsRefused() {
        val outside = listOf(
            File(context.filesDir, "outside.wav"),
            File(context.filesDir, "recordings/../outside too.wav"),
            File(context.cacheDir, "outside.wav"),
        )
        for (file in outside) {
            val recording = recording(file)
            assertThrows(IllegalArgumentException::class.java) { sharer.share(recording) }
        }
        assertNull(started)
    }
}

package com.muffledduck.app.edit

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import com.muffledduck.app.ui.TestApp
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val AUTHORITY = "com.muffledduck.app.sounds"

/** Another app's files. It tells no size, as cloud apps may not. */
class SoundProvider : ContentProvider() {
    var displayName: String? = "sax solo.mp3"
    lateinit var file: File
    var queryFailure: Throwable? = null
    var openFailure: Throwable? = null
    var givesNoFile = false

    /** The file is given, but no stream can be made of it. */
    var givesNoStream = false
    var given: ParcelFileDescriptor? = null

    /** Opening waits until it is cancelled. */
    var openWaits = false
    val opening = CountDownLatch(1)
    var projection: List<String> = emptyList()

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        queryFailure?.let { throw it }
        this.projection = projection.orEmpty().toList()
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
            displayName?.let { addRow(arrayOf(it)) }
        }
    }

    override fun openAssetFile(uri: Uri, mode: String, signal: CancellationSignal?): AssetFileDescriptor? {
        openFailure?.let { throw it }
        if (openWaits) {
            val cancelled = CountDownLatch(1)
            signal!!.setOnCancelListener { cancelled.countDown() }
            opening.countDown()
            check(cancelled.await(5, TimeUnit.SECONDS)) { "never cancelled" }
            throw OperationCanceledException()
        }
        if (givesNoFile) {
            return null
        }
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        given = descriptor
        if (givesNoStream) {
            return object : AssetFileDescriptor(descriptor, 0, UNKNOWN_LENGTH) {
                override fun createInputStream(): FileInputStream = throw IOException("no stream")
            }
        }
        return AssetFileDescriptor(descriptor, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UriSoundTest {
    private val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
    private val uri = Uri.parse("content://$AUTHORITY/document/1")
    private lateinit var provider: SoundProvider

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(SoundProvider::class.java).create(AUTHORITY).get()
        provider.file = File.createTempFile("sound", ".mp3").apply { writeText("a sound") }
    }

    private fun sound() = UriSound(resolver, uri)

    // AC14, AC24

    @Test
    fun theNameAndTheBytesComeFromTheOtherAppWhichIsAskedForNoSize() {
        val sound = sound()

        assertNull(sound.file)
        assertEquals("sax solo.mp3", sound.name())
        assertEquals(listOf(OpenableColumns.DISPLAY_NAME), provider.projection)
        assertArrayEquals("a sound".toByteArray(), sound.open().use { it.readBytes() })

        provider.displayName = null
        assertNull(sound().name())
    }

    @Test
    fun theImportCopiesItAndNamesTheRecordingAfterIt() {
        val app = TestApp()
        app.controllers.start()

        app.controllers.importer.start(sound())

        assertEquals(ImportState(), app.controllers.importer.state.value)
        assertEquals("sax solo", app.record.recordings.value!!.single().name)
        assertEquals(listOf("a sound"), app.importing.sources)
        assertTrue(app.importCopies.list().orEmpty().isEmpty())
    }

    // AC18

    @Test
    fun anErrorOfAnyClassEndsInTheMessageAndAnotherImportWorks() {
        val app = TestApp()
        app.controllers.start()
        val failures = listOf<() -> Unit>(
            { provider.openFailure = SecurityException("no right to sax solo") },
            { provider.openFailure = FileNotFoundException("sax solo is gone") },
            { provider.openFailure = IllegalStateException("sax solo") },
            { provider.openFailure = AssertionError("sax solo") },
            { provider.givesNoFile = true },
        )
        for (fail in failures) {
            provider.openFailure = null
            provider.givesNoFile = false
            fail()

            app.controllers.importer.start(sound())

            assertEquals(ImportState(problem = ImportProblem.NotASound), app.controllers.importer.state.value)
            assertTrue(app.record.recordings.value!!.isEmpty())
        }
        provider.givesNoFile = false
        // A name that cannot be asked for is no reason to refuse the sound.
        provider.queryFailure = AssertionError("sax solo")

        app.controllers.importer.start(sound())

        assertEquals("Imported sound", app.record.recordings.value!!.single().name)
    }

    @Test
    fun anErrorOfTheOtherAppArrivesAsAnIOExceptionWithItsClassOnly() {
        provider.openFailure = AssertionError("sax solo")
        assertEquals("AssertionError", assertThrows(IOException::class.java) { sound().open() }.message)

        provider.queryFailure = StackOverflowError("sax solo")
        assertEquals("StackOverflowError", assertThrows(IOException::class.java) { sound().name() }.message)
    }

    @Test
    fun aFileThatGivesNoStreamIsClosed() {
        provider.givesNoStream = true

        assertThrows(IOException::class.java) { sound().open() }

        assertFalse("still open", provider.given!!.fileDescriptor.valid())
    }

    // AC19

    @Test
    fun cancelEndsAnOpeningThatWaitsForTheOtherApp() {
        provider.openWaits = true
        val sound = sound()
        var thrown: Throwable? = null
        val reader = thread { thrown = runCatching { sound.open() }.exceptionOrNull() }
        assertTrue(provider.opening.await(5, TimeUnit.SECONDS))

        sound.cancel()

        reader.join(3000)
        assertTrue("still opening", !reader.isAlive)
        assertTrue("$thrown", thrown is OperationCanceledException)
    }

    @Test
    fun cancelClosesTheStreamBeingRead() {
        // Long enough not to end while the other thread closes it.
        provider.file.writeBytes(ByteArray(1_000_000))
        val sound = sound()
        val input = sound.open()
        assertEquals(0, input.read())

        sound.cancel()

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var closed = false
        while (!closed && System.nanoTime() < deadline) {
            closed = runCatching { input.read() }.exceptionOrNull() is IOException
            Thread.sleep(1)
        }
        assertTrue("still open", closed)
    }

    @Test
    fun nothingIsOpenedAfterACancel() {
        val sound = sound()
        sound.cancel()
        Thread.sleep(100)

        assertThrows(Exception::class.java) { sound.open() }
    }
}

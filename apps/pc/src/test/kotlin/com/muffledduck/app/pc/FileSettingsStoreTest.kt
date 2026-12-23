package com.muffledduck.app.pc

import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class FileSettingsStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope()
    private val writer = StandardTestDispatcher(scope.testScheduler)
    private val lines = mutableListOf<String>()
    private val file by lazy { File(temporary.root, "data of Zoé/settings.properties") }
    private val changed = Settings(
        instrument = Instrument.TenorSax, a4Hz = 442.5f, showWritten = false, theme = ThemeMode.Dark,
        smoothingFrames = 33, readingsPerSecond = 120,
    )

    private fun store() = FileSettingsStore(file, scope, writer) { lines.add(it) }

    @Test
    fun settingsSurviveARestart() {
        store().update { changed }
        scope.runCurrent()
        assertEquals(changed, store().settings.value)
        assertEquals(listOf("settings.properties"), file.parentFile.list()!!.toList())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun anUpdateShowsAtOnceAndIsWrittenOnTheWriter() {
        val store = store()
        store.update { it.copy(a4Hz = 500f) }
        assertEquals("clamped", Settings.MAX_A4_HZ, store.settings.value.a4Hz)
        assertFalse(file.exists())
        scope.runCurrent()
        assertTrue(file.exists())
    }

    @Test
    fun flushWritesWhatTheWriterHasNotYet() {
        val store = store()
        store.update { changed }
        store.flush()
        assertEquals(changed, store().settings.value)
    }

    @Test
    fun withoutAFileTheDefaultsAreUsedQuietlyAndNothingIsWritten() {
        val store = store()
        assertEquals(Settings(), store.settings.value)
        store.flush()
        assertFalse(file.exists())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun aDamagedFileGivesTheDefaultsAndALineWithoutItsPath() {
        file.parentFile.mkdirs()
        for (damage in listOf("\u0000\u0001 not settings", "a4_hz=\\uZZZZ", "a4_hz=forty", "theme=Purple\na4_hz=441", "")) {
            lines.clear()
            file.writeText(damage)
            assertEquals(damage, Settings(), store().settings.value)
            assertEquals(damage, 1, lines.size)
            assertFalse(lines.single(), "Zoé" in lines.single())
        }
        // And it can be written again.
        store().apply { update { changed } }.flush()
        assertEquals(changed, store().settings.value)
    }

    @Test
    fun aMissingValueHasItsDefaultAndOneOutOfRangeIsClamped() {
        file.parentFile.mkdirs()
        file.writeText("smoothing_frames=999\n")
        assertEquals(Settings(smoothingFrames = Settings.MAX_SMOOTHING_FRAMES), store().settings.value)
    }

    @Test
    fun aFolderThatCannotBeWrittenLogsALineWithoutItsPath() {
        temporary.newFile("data of Zoé")
        val store = store()
        store.update { changed }
        scope.runCurrent()
        assertEquals(changed, store.settings.value)
        assertTrue(lines.single(), lines.single().startsWith("settings cannot be written: "))
        assertFalse(lines.single(), "Zoé" in lines.single())
    }
}

package com.muffledduck.app.pc

import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.SettingsStore
import com.muffledduck.app.settings.ThemeMode
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The names of the phone's DataStore.
private const val INSTRUMENT = "instrument"
private const val A4_HZ = "a4_hz"
private const val SHOW_WRITTEN = "show_written"
private const val THEME = "theme"
private const val SMOOTHING_FRAMES = "smoothing_frames"
private const val READINGS_PER_SECOND = "readings_per_second"

/**
 * The settings in a java.util.Properties file. Updates show at once and are written on [writer], to a temporary file
 * that then replaces the old one. A file that cannot be read gives the defaults and a log line, without its path.
 */
class FileSettingsStore(
    private val file: File,
    private val scope: CoroutineScope,
    private val writer: CoroutineDispatcher,
    private val log: (String) -> Unit,
) : SettingsStore {
    private val state: MutableStateFlow<Settings>
    override val settings: StateFlow<Settings>

    private val fileLock = Any()

    /** What the file holds, or what stands for it until the first change. Guarded by [fileLock]. */
    private var written: Settings

    init {
        written = read()
        state = MutableStateFlow(written)
        settings = state.asStateFlow()
    }

    override fun update(transform: (Settings) -> Settings) {
        state.update { current -> transform(current).clamped() }
        scope.launch(writer) { flush() }
    }

    /** Writes what is not in the file yet, on the calling thread. */
    fun flush() {
        synchronized(fileLock) {
            // Read under the lock: the last write has the latest values.
            val latest = state.value
            if (latest != written && write(latest)) {
                written = latest
            }
        }
    }

    private fun read(): Settings {
        if (!file.exists()) {
            return Settings()
        }
        return try {
            val properties = Properties()
            file.reader().use { properties.load(it) }
            parse(properties)
        } catch (e: IOException) {
            unreadable(e)
        } catch (e: IllegalArgumentException) {
            unreadable(e)
        }
    }

    private fun unreadable(e: Exception): Settings {
        // The class only: a message may hold the path.
        log("settings cannot be read, defaults are used: ${e.javaClass.simpleName}")
        return Settings()
    }

    /** Throws IllegalArgumentException for a file that is not one of ours. A missing value has its default. */
    private fun parse(properties: Properties): Settings {
        val known = listOf(INSTRUMENT, A4_HZ, SHOW_WRITTEN, THEME, SMOOTHING_FRAMES, READINGS_PER_SECOND)
        require(known.any { properties.containsKey(it) })
        fun <T : Any> value(key: String, default: T, read: (String) -> T?): T =
            properties.getProperty(key)?.let { requireNotNull(read(it)) } ?: default

        val defaults = Settings()
        return Settings(
            instrument = value(INSTRUMENT, defaults.instrument) { name -> Instrument.entries.firstOrNull { it.key == name } },
            a4Hz = value(A4_HZ, defaults.a4Hz) { it.toFloatOrNull() },
            showWritten = value(SHOW_WRITTEN, defaults.showWritten) { it.toBooleanStrictOrNull() },
            theme = value(THEME, defaults.theme) { name -> ThemeMode.entries.firstOrNull { it.name == name } },
            smoothingFrames = value(SMOOTHING_FRAMES, defaults.smoothingFrames) { it.toIntOrNull() },
            readingsPerSecond = value(READINGS_PER_SECOND, defaults.readingsPerSecond) { it.toIntOrNull() },
        ).clamped()
    }

    private fun write(settings: Settings): Boolean {
        val properties = Properties()
        properties.setProperty(INSTRUMENT, settings.instrument.key)
        properties.setProperty(A4_HZ, settings.a4Hz.toString())
        properties.setProperty(SHOW_WRITTEN, settings.showWritten.toString())
        properties.setProperty(THEME, settings.theme.name)
        properties.setProperty(SMOOTHING_FRAMES, settings.smoothingFrames.toString())
        properties.setProperty(READINGS_PER_SECOND, settings.readingsPerSecond.toString())
        return try {
            file.absoluteFile.parentFile.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.outputStream().use {
                properties.store(it, null)
                it.fd.sync()
            }
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            true
        } catch (e: IOException) {
            log("settings cannot be written: ${e.javaClass.simpleName}")
            false
        }
    }
}

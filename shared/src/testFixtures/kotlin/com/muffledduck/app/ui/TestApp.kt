package com.muffledduck.app.ui

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeEditEngine
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakeMixEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.settings.InMemorySettingsStore
import com.muffledduck.app.settings.Settings
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** The real controller and UI, with fake engines: what the app looks like with a fixed reading. */
class TestApp(settings: Settings = Settings()) {
    val tuner = FakeTunerEngine()
    val tone = FakeToneEngine()
    val audio = AudioController(tuner, tone, CoroutineScope(Dispatchers.Unconfined), autoPoll = false)
    val store = InMemorySettingsStore(settings)
    val recorder = FakeRecorderEngine()
    val calls = FakeCallMonitor()
    val player = FakeFilePlayer()
    val folder: File = Files.createTempDirectory("recordings").toFile()
    val editing = FakeEditEngine()
    val preview = File(Files.createTempDirectory("preview").toFile(), "preview.wav")
    val mixing = FakeMixEngine()
    val tracking = FakeTrackEngine()
    val importing = FakeImportEngine()
    val importCopies: File = Files.createTempDirectory("import").toFile()
    val record = createRecordController(
        audio, recorder, folder, calls, player, FakeRecordingSharer(), CoroutineScope(Dispatchers.Unconfined),
        engineDispatcher = Dispatchers.Unconfined, postToMain = { it() },
        editEngine = editing, previewFile = preview,
        importEngine = importing, importCopies = importCopies, importDispatcher = Dispatchers.Unconfined,
        mixEngine = mixing, trackEngine = tracking,
    )
    val context = ToolContext(audio, store, record)

    init {
        audio.setForeground(true)
        audio.setMicPermission(true)
    }

    /** Feeds a reading (and a spectrum) through the controller, as the poll loop would. */
    fun feed(reading: TunerReading, history: List<Float> = List(120) { i -> reading.cents + 4f * kotlin.math.sin(i / 9f) }) {
        for (cents in history) {
            tuner.nextReading = reading.copy(cents = cents)
            audio.pollOnce()
        }
        tuner.nextReading = reading
        if (reading.hasPitch) tuner.nextSpectrum = FakeTunerEngine.harmonicSpectrum(reading.frequencyHz)
        audio.pollOnce()
    }

    companion object {
        val SaxReading = TunerReading(
            hasPitch = true, frequencyHz = 234.1f, midi = 58, writtenMidi = 72, cents = 7.6f,
            confidence = 0.97f, levelDb = -18f, instrument = Instrument.TenorSax,
        )
        val GuitarReading = TunerReading(
            hasPitch = true, frequencyHz = 110.2f, midi = 45, writtenMidi = 45, cents = 3.1f,
            confidence = 0.98f, levelDb = -15f, guitarString = 5, guitarStringCents = 3.1f,
        )
    }
}

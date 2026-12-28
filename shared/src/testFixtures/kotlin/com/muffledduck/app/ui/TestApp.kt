package com.muffledduck.app.ui

import com.muffledduck.app.TestRig
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.settings.InMemorySettingsStore
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.wiring.AppControllers
import java.io.File

/**
 * The real controller and UI, with fake engines: what the app looks like with a fixed reading. [withProjects]: there is
 * a folder of projects and a safety copy, read at [AppControllers.start]. [showFolder] is null on the phone.
 */
class TestApp(settings: Settings = Settings(), withProjects: Boolean = false, showFolder: ((File) -> Unit)? = null) {
    /** For a test that needs a controller of its own: [TestRig.create]. */
    val rig = TestRig()
    val tuner = rig.tuner
    val tone = rig.tone
    val audio = rig.audio
    val store = InMemorySettingsStore(settings)
    val recorder = rig.recorder
    val calls = rig.calls
    val player = rig.player
    val folder = rig.folder
    val preview = rig.preview
    val tracking = rig.tracking
    val pitch = rig.pitch
    val importing = rig.importing
    val importCopies = rig.importCopies
    val projects = rig.projects
    val safety = rig.safety
    val controllers = rig.create(withProjects = withProjects, showFolder = showFolder)
    val record = controllers.record
    val context = ToolContext(audio, store, controllers)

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

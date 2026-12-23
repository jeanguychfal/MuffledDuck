package com.muffledduck.app.ui

import java.util.Locale

/** A text of the app. [pattern] is a java.util.Formatter pattern. */
class Phrase(val pattern: String)

/** Formatted for the user's language. Without [args] the pattern is returned as it is: it may be a path with a %. */
fun phrase(phrase: Phrase, vararg args: Any): String =
    if (args.isEmpty()) phrase.pattern else String.format(Locale.getDefault(), phrase.pattern, *args)

/** The texts of the screens, the same on the phone and on the PC. [PlatformTexts] holds those that may differ. */
object Phrases {
    val toolTuner = Phrase("Tuner")
    val toolSpectrum = Phrase("Spectrum")
    val toolRecord = Phrase("Record")
    val toolPiano = Phrase("Piano")
    val toolSettings = Phrase("Settings")

    val playANote = Phrase("Play a note")
    val centsAndHz = Phrase("%1\$+.1f cents · %2\$.2f Hz")
    val guitarStringHint = Phrase("String %1\$d (%2\$s) %3\$+.0f cents")
    val writtenHint = Phrase("Written pitch · concert %1\$s")
    val concertHint = Phrase("Concert pitch · written %1\$s")
    val pitchHistory = Phrase("Pitch over time (cents)")
    val overlayReading = Phrase("%1\$s %2\$+.0f¢ %3\$.1f Hz")

    val showWritten = Phrase("Written pitch (as on the sheet music)")
    val a4Value = Phrase("A4 = %1\$.1f Hz")

    val pianoIntro = Phrase("Reference tones, C4 to B4 (A4 = 440 Hz).")
    val noteLabel = Phrase("%1\$s: %2\$.2f Hz")
    val pianoDescription = Phrase("Piano keyboard, C4 to B4")

    val sectionInstrument = Phrase("Instrument and reference")
    val sectionTheme = Phrase("Theme")
    val sectionTunerResponse = Phrase("Tuner response")
    val smoothingValue = Phrase("Smoothing: %1\$d readings (%2\$d ms)")
    val smoothingHelp = Phrase(
        "How many readings the needle and the pitch line take the median of. More is steadier but follows slow " +
            "changes later; a new note still shows at once. Default 20.",
    )
    val readingsValue = Phrase("Readings: %1\$d per second")
    val readingsHelp = Phrase(
        "How often the pitch is measured. More gives a reading sooner after the sound and a smoother line, and " +
            "uses more battery. Above about 100 the phone's audio blocks may be the limit. Smoothing counts " +
            "readings, so its time changes with this. Default 50.",
    )
    val settingDefault = Phrase("Default")
    val sectionInput = Phrase("Input")
    val sectionAbout = Phrase("About")
    val inputMicrophone = Phrase("Microphone")
    val inputTestTone = Phrase("Test tone")
    val testToneValue = Phrase("Test tone: %1\$.1f Hz")
    val testToneHelp = Phrase(
        "A built-in sax-like tone instead of the microphone, to try the tuner and the spectrum without an instrument.",
    )
    val versionLabel = Phrase("Version %1\$s")
    val statusLine = Phrase("Input: %1\$.0f Hz · dropped samples %2\$d · input starts %3\$d")
    val statusIdle = Phrase("Input: stopped (it runs while the Tuner or Spectrum is on screen)")
    val settingsHelp = Phrase("Settings are saved and shared by every tool.")

    val micPermissionNeeded = Phrase("The tuner needs the microphone.")
    val micAllow = Phrase("Allow")

    /** Only where the app cannot ask for the microphone: the PC. */
    val micRetry = Phrase("Try again")
    val recordMicPermissionNeeded = Phrase("Recording needs the microphone.")
    val recordStrip = Phrase("Recording %1\$s")
    val recordStop = Phrase("Stop")
    val recordStoppedEarly = Phrase("Recording stopped early. Saved as %1\$s.")
    val recordCouldNotStart = Phrase(
        "Recording could not start. Check that no call is using the microphone and that the phone has free space.",
    )
    val noticeOk = Phrase("OK")
    val recordStart = Phrase("Record")
    val recordStarting = Phrase("Starting…")
    val recordStateRecording = Phrase("Recording")
    val recordLevelDb = Phrase("%1\$d dB")
    val recordLevelOff = Phrase("– dB")
    val recordTooLoud = Phrase("Too loud: move the phone away")
    val recordingsTitle = Phrase("Recordings")
    val recordingsEmpty = Phrase("No recordings yet.")
    val recordingsBlocked = Phrase("Stop recording to play or manage recordings.")
    val recordingsUninstall = Phrase("Uninstalling the app deletes recordings. Share to keep one.")
    val recordingDetails = Phrase("%1\$s · %2\$s")
    val recordingSize = Phrase("%1\$.1f MB")
    val playRecording = Phrase("Play %1\$s")
    val pauseRecording = Phrase("Pause %1\$s")
    val playbackPosition = Phrase("Position")
    val playbackFailed = Phrase("Cannot be played now.")
    val recordingMenu = Phrase("More actions for %1\$s")
    val recordingRename = Phrase("Rename")
    val recordingShare = Phrase("Share")
    val recordingDelete = Phrase("Delete")
    val renameSave = Phrase("Save")
    val dialogCancel = Phrase("Cancel")
    val deleteQuestion = Phrase("Delete %1\$s? This cannot be undone.")
    val nameForbidden = Phrase("A name cannot contain / \\ : * ? \" < > | or start or end with a dot.")
    val nameUsed = Phrase("Another recording has this name.")
    val startFailed = Phrase("Could not open the audio output")
}

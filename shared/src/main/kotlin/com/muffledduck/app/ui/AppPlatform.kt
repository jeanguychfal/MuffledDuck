package com.muffledduck.app.ui

/** What differs per platform. The defaults are the phone's texts. */
class PlatformTexts(
    val share: Phrase = Phrases.recordingShare,
    /** Under the list of recordings. The PC's holds the folder's path. */
    val recordingsKept: Phrase = Phrases.recordingsUninstall,
    val tooLoud: Phrase = Phrases.recordTooLoud,
    val couldNotStart: Phrase = Phrases.recordCouldNotStart,
    val readingsHelp: Phrase = Phrases.readingsHelp,
    /** Shown for every microphone error. Null: the system's message. */
    val microphoneError: Phrase? = null,
)

/** The app's version and the texts of the platform it runs on. */
class AppPlatform(val version: String = "", val texts: PlatformTexts = PlatformTexts())

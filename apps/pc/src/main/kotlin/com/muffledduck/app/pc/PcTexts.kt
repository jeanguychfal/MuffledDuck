package com.muffledduck.app.pc

import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.PlatformTexts
import java.io.File

/** The texts that differ on the PC (design 002, "Texts that differ on the PC"). */
internal object PcPhrases {
    val showInFolder = Phrase("Show in folder")
    val tooLoud = Phrase("Too loud: move away from the microphone")
    val couldNotStart = Phrase("Recording could not start. Check the microphone and the free space on the disk.")
    val microphoneError = Phrase(
        "The microphone cannot be used. Check that one is plugged in, and that Windows lets desktop apps use it: " +
            "Settings > Privacy & security > Microphone.",
    )
    val readingsHelp = Phrase(
        "How often the pitch is measured. More gives a reading sooner after the sound and a smoother line, and " +
            "uses more of the processor. Above about 100 the computer's audio blocks may be the limit. Smoothing " +
            "counts readings, so its time changes with this. Default 50.",
    )

    /** Not a pattern to format: the path may hold a %. */
    fun recordingsKept(folder: File): Phrase = Phrase("Recordings are in ${folder.path}. Removing the app keeps them.")
}

internal fun pcTexts(recordings: File): PlatformTexts = PlatformTexts(
    share = PcPhrases.showInFolder,
    recordingsKept = PcPhrases.recordingsKept(recordings),
    tooLoud = PcPhrases.tooLoud,
    couldNotStart = PcPhrases.couldNotStart,
    readingsHelp = PcPhrases.readingsHelp,
    microphoneError = PcPhrases.microphoneError,
)

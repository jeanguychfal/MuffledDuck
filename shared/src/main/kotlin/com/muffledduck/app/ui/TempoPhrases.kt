package com.muffledduck.app.ui

/** The texts of the marks of the Tempo tool (design 010). The others of the tool are in [Phrases]. */
object TempoPhrases {
    val markBeat = Phrase("Mark a beat")
    val removeMark = Phrase("Remove mark")

    /** The second line. Times are minutes and seconds. */
    val noBeatIn = Phrase("No clear beat in %1\$s. Mark two beats.")
    val markOneMore = Phrase("Mark one more beat.")
    val markNext = Phrase("Now mark a beat near %1\$s.")

    /** After the sentence of the BPM. */
    val nextNear = Phrase("%1\$s. Next near %2\$s.")
    val unevenBpm = Phrase("%1\$.0f to %2\$.0f BPM")
    val unevenBpmBeside = Phrase("%1\$.0f to %2\$.0f BPM, %3\$s %4\$.1f")
    val notSure = Phrase("Not sure of the beats near %1\$s. Mark one there.")

    /** Where a narrow line has no room for the name. */
    val markTwo = Phrase("Mark two beats.")
}

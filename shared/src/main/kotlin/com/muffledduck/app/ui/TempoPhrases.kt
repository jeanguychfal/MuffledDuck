package com.muffledduck.app.ui

/** The texts of the marks of the Tempo tool (design 010). The others of the tool are in [Phrases]. */
object TempoPhrases {
    val markBeat = Phrase("Mark a beat")
    val removeMark = Phrase("Remove mark")

    /** What a screen reader is told of the marks of the current track, and what it can do with them. */
    val oneMark = Phrase("1 mark")
    val marks = Phrase("%1\$d marks")
    val nextMark = Phrase("Next mark")
    val markBefore = Phrase("Mark before")
    val markEarlier = Phrase("Move the mark earlier")
    val markLater = Phrase("Move the mark later")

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

    /** What **Match** says: the current track, with one mark and no found beat, was only moved. */
    val onBeat = Phrase("On the beat. Mark one more to set the tempo.")

    /** What **Match** says where there is no beat to match to. */
    val noBeatInReference = Phrase("No clear beat in %1\$s. Mark two beats in it.")
    val noBeatAnywhere = Phrase("No clear beat found. Mark two beats in each track.")

    /** A match to under 90% or over 110%: of the current track, then of another one. */
    val largeChange = Phrase("Large change: %1\$.1f%%. Check the marks, or Undo.")
    val largeChangeIn = Phrase("Large change: %1\$s %2\$.0f%%. Check it, or Undo.")
}

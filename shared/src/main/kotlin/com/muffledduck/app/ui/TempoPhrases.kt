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

    /** Sections: in ⋮, after the name above the large view, and after the name in the lane. */
    val splitHere = Phrase("Split here")
    val joinSection = Phrase("Join with section %1\$d")
    val sectionOf = Phrase("section %1\$d/%2\$d")
    val sectionAfterName = Phrase(", %1\$s")
    val sectionsInLane = Phrase("%1\$d sections")
    val toolsTempoSections = Phrase("Tempo \u00b7 %1\$d sections")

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

    /** **Even out** and **As played**, in ⋮. */
    val evenOut = Phrase("Even out")
    val evenNeedsMarks = Phrase("Even out \u00B7 needs 3 marks")
    val asPlayed = Phrase("As played")

    /** After a **Match** that left a section out, as another one is heard twice. */
    val notAllMatched = Phrase("Not all sections matched.")
    val saveThenMatch = Phrase("Not all matched. Save this sound, then Match all.")

    /** **Count double** and **Count half**, in ⋮, and each with the BPM that it would give. */
    val countDouble = Phrase("Count double")
    val countHalf = Phrase("Count half")
    val countGives = Phrase("%1\$s \u00B7 %2\$s BPM")

    /** After the name in a lane: how the track is next to the leader. A screen reader is told [spokenTogether]. */
    val laneLeads = Phrase("leads")
    val laneApart = Phrase("apart")
    val laneTogether = Phrase("\u2713 together")
    val spokenTogether = Phrase("together")
    val laneMarkTwo = Phrase("mark two beats")
    val laneMarkNear = Phrase("mark near %1\$s")
    val laneRepeats = Phrase("a part repeats")

    /** The second line, of all the tracks. */
    val matchOntoOne = Phrase("Match all: 1 track goes onto %1\$s.")
    val matchOnto = Phrase("Match all: %1\$d tracks go onto %2\$s.")
    val allTogether = Phrase("All together with %1\$s.")
    val someTogether = Phrase("%1\$d of %2\$d together with %3\$s.")

    /** Under the BPM, after the tempo: the most that the sound is stretched. */
    val stretchedBy = Phrase("%1\$s \u00B1 %2\$d%%")

    /** The second line: after a **Match**, after marks of an evened track change, and after **Even out**. */
    val unevenMarks = Phrase("Up to %1\$.2f s apart. Try \u22EE Even out.")
    val splitNear = Phrase("Up to %1\$.2f s apart. Split near %2\$s.")
    val evenedLarge = Phrase("Large change near %1\$s: %2\$d%%. Check that mark, or Undo.")
    val evenOutOfRange = Phrase("Marks too close or too far near %1\$s. Move one.")
    val evenedOutOfRange = Phrase("Marks too close or too far near %1\$s. Move one, then Even out again.")

    /** What **Even out** says of another track than the current one: its name, then the sentence. */
    val aboutTrack = Phrase("%1\$s: %2\$s")
}

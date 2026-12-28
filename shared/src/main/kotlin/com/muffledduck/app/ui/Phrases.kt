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
    val toolEdit = Phrase("Edit")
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

    // The edits of a track. "Cannot be played now." is above.
    val recordingEdit = Phrase("Edit")
    val editorOpening = Phrase("Opening…")
    val editorSelected = Phrase("Selected %1\$s to %2\$s")
    val editTrim = Phrase("Trim")
    val editCut = Phrase("Cut")
    val editFadeIn = Phrase("Fade in")
    val editFadeOut = Phrase("Fade out")
    val editUndo = Phrase("Undo")
    val editorNotSaved = Phrase("Could not be saved. Check the free space.")
    val zoomOut = Phrase("Zoom out")
    val zoomIn = Phrase("Zoom in")
    val waveformLabel = Phrase("Waveform, %1\$s long")
    val waveformPosition = Phrase("Position %1\$s")
    val waveformPositionSelected = Phrase("Position %1\$s. Selected %2\$s to %3\$s")
    val overviewLabel = Phrase("Visible part, from %1\$s to %2\$s")
    val selectionStartHere = Phrase("Start the selection here")
    val selectionEndHere = Phrase("End the selection here")
    val selectionRemove = Phrase("Remove the selection")

    // The first screen of the Edit tab and the import. "Edit", "Cancel" and "No recordings yet." are above.
    val importSound = Phrase("Import a sound")
    val importHint = Phrase("WAV, MP3 or FLAC, up to 31 minutes. A mono copy is added to your recordings.")
    val editListTitle = Phrase("Recordings: tap one to edit")
    val editListKept = Phrase("Play, rename or delete them in the Record tab.")
    val editRow = Phrase("Edit %1\$s")
    val editRowWithLength = Phrase("Edit %1\$s, %2\$s")
    val importingNamed = Phrase("Importing %1\$s…")
    val importingUnnamed = Phrase("Importing…")
    val importBarNamed = Phrase("Importing %1\$s")
    val importBarUnnamed = Phrase("Importing")
    val importBarPercent = Phrase("%1\$s, %2\$d percent")
    val importNotASound = Phrase("This file cannot be imported. Choose a WAV, MP3 or FLAC sound.")
    val importTooLong = Phrase("This sound is too long. The limit is 31 minutes.")
    val importStopped = Phrase("The import stopped because a recording started.")
    val importPartlyRead = Phrase("Only a part of this file could be read: %1\$s of %2\$s. It is in your recordings.")
    val stopToEdit = Phrase("Stop recording to edit.")
    val openInEditTab = Phrase("Open in the Edit tab")

    // The lanes and the level. "Position", "Play %1\$s" and the level in dB are above.

    /** The name of the sound that is played when there are several tracks. */
    val mixTitle = Phrase("Mix")
    val mixMute = Phrase("Mute")
    val mixMuted = Phrase("muted")

    /** After the name in a lane. */
    val mixMutedAfterName = Phrase(" · %1\$s")
    val mixStart = Phrase("Start")
    val mixLevel = Phrase("Level")

    /** Spoken only: name, start and length; "muted" follows. */
    val mixLane = Phrase("%1\$s, starts at %2\$s, %3\$s long")
    val mixEarlier = Phrase("Start earlier")
    val mixLater = Phrase("Start later")
    val mixLevelOf = Phrase("Level of %1\$s, %2\$d dB")

    // The tracks, in the Edit tab. "Export" below makes a recording: "Save" waits for the projects (006).
    val tracksBrowse = Phrase("Browse…")
    val tracksAdd = Phrase("Add a track")
    val tracksPickerTitle = Phrase("Add tracks")
    val tracksAddPicked = Phrase("Add %1\$d")
    val tracksCannotOpen = Phrase("%1\$s cannot be opened.")
    val tracksHintOne = Phrase("Drag on the waveform to trim, cut or fade.")
    val tracksHintSeveral = Phrase("Waveform: drag to select. Track: drag to move.")
    val tracksUnselect = Phrase("Unselect")
    val tracksOnly = Phrase("This track only")
    val tracksStartHere = Phrase("Start here")
    val tracksTypeTime = Phrase("Type a time such as 1:02.35.")
    val tracksExport = Phrase("Export")
    val tracksExportName = Phrase("Name")
    val tracksExportEverything = Phrase("Everything")
    val tracksExporting = Phrase("Exporting…")
    val tracksExportNote = Phrase(
        "Makes one audio file, in your recordings. Tracks and edits are not saved: closing the app loses them.",
    )
    val tracksExportedAs = Phrase("Exported as %1\$s. It is in the Record tab.")
    val tracksTurnedDown = Phrase("Too loud: turned down by %1\$d dB.")
    val tracksSoundGone = Phrase("%1\$s can no longer be read. Remove it.")
    val tracksLeaveQuestion = Phrase("Close the tracks? What was not exported is lost.")
    val tracksOpenQuestion = Phrase("Tracks are open. Add %1\$s to them, or close them? What was not exported is lost.")
    val tracksQuestionAdd = Phrase("Add")
    val tracksQuestionCloseThem = Phrase("Close them")
    val tracksQuestionClose = Phrase("Close")

    // Spoken only.
    val tracksClose = Phrase("Close the tracks")
    val tracksStartAt = Phrase("Start %1\$s at %2\$s")
    val tracksStartOf = Phrase("Start of %1\$s, %2\$s, change")
    val tracksPickerRow = Phrase("Select %1\$s, %2\$s long")
    val tracksRemove = Phrase("Remove %1\$s")

    // Projects.
    val nameReserved = Phrase("Windows reserves this name. Choose another.")
    val projectNameUsed = Phrase("Another project has this name.")
    val projectsTitle = Phrase("Projects")
    val projectsShowAll = Phrase("Show all %1\$d")
    val projectTrack = Phrase("1 track")
    val projectTracks = Phrase("%1\$d tracks")
    val projectsUninstall = Phrase("Uninstalling the app deletes projects and recordings.")
    val projectsFolder = Phrase("Projects are in %1\$s.")
    val projectRemoveUnused = Phrase("Remove unused sounds")
    val projectShowInFolder = Phrase("Show in folder")
    val projectRemoveOneQuestion =
        Phrase("Remove 1 sound that no track uses? %1\$s. This frees %2\$s and cannot be undone.")
    val projectRemoveQuestion =
        Phrase("Remove %1\$d sounds that no track uses? %2\$s. This frees %3\$s and cannot be undone.")
    val projectRemove = Phrase("Remove")
    val projectDeleteOneQuestion =
        Phrase("Delete %1\$s and its sound? %2\$s. This frees %3\$s. Your recordings stay. This cannot be undone.")
    val projectDeleteQuestion = Phrase(
        "Delete %1\$s and its %2\$d sounds? %3\$s. This frees %4\$s. Your recordings stay. This cannot be undone.",
    )
    val projectDeleteOtherFiles = Phrase("Other files in its folder stay.")
    val projectDeleteAllQuestion =
        Phrase("Delete %1\$s and everything in it? This frees %2\$s. Your recordings stay. This cannot be undone.")
    val projectDeleteInWindows = Phrase("Delete its folder in Windows.")
    val projectNotChanged = Phrase("The project could not be changed. Another program may be using its files.")
    val projectNeeded = Phrase("Continue or discard its unsaved work first.")
    /** In the menu of a recording that waiting work needs, in place of [openInEditTab]. */
    val recordingNeeded = Phrase("Unsaved work needs it.")
    val projectNewer = Phrase("%1\$s was saved by a newer version of the app. Update the app to open it.")
    val projectDamaged = Phrase(
        "%1\$s is damaged. Open all the sound files of its folder, without their places and edits? %1\$s does not " +
            "change. Save makes a new project.",
    )
    val projectOpenSounds = Phrase("Open its sounds")

    // The work that was not saved.
    val unsavedWorkOneTrack = Phrase("Not saved: %1\$s, 1 track")
    val unsavedWork = Phrase("Not saved: %1\$s, %2\$d tracks")
    val unsavedContinue = Phrase("Continue")
    val unsavedDiscard = Phrase("Discard")
    val unsavedDiscardQuestion = Phrase("Discard the unsaved work? This cannot be undone.")
    val unsavedWaitsQuestion = Phrase("Unsaved work is waiting. Continue it, or discard it and open %1\$s?")

    // Saving. "Save" is renameSave, "Name" tracksExportName and "Recordings" recordingsTitle.
    val saveWorking = Phrase("Saving…")
    val saveWorkingPercent = Phrase("Saving… %1\$d %%")
    val saveDone = Phrase("Saved in %1\$s.")
    val saveRaised = Phrase("Level raised by %1\$d dB, to sound the same.")
    val saveNotSaved = Phrase("%1\$s · changes not saved")
    val saveAsTitle = Phrase("Save as a project")
    val saveAsNoteOne = Phrase(
        "Keeps your tracks and edits, with a copy of 1 sound: %1\$s. For an audio file to share, use Export.",
    )
    val saveAsNote = Phrase(
        "Keeps your tracks and edits, with a copy of %1\$d sounds: %2\$s. For an audio file to share, use Export.",
    )
    val saveAs = Phrase("Save as…")
    val saveExport = Phrase("Export…")

    /** In place of tracksExportNote where there are projects. */
    val saveExportNote = Phrase("Makes one audio file, in your recordings.")
    val saveLeaveQuestion = Phrase("Save the changes to %1\$s?")
    val saveFirstQuestion = Phrase("Save the tracks as a project?")

    /** In place of tracksOpenQuestion where there are projects. */
    val saveOpenQuestion = Phrase("Tracks are open. Add %1\$s to them, or close them?")
    val saveDont = Phrase("Don't save")

    // Save this sound.
    val soundSave = Phrase("Save this sound…")
    val soundSaveTitle = Phrase("Save %1\$s with its edits")
    val soundSaveCopy = Phrase("Save a copy")
    val soundReplace = Phrase("Replace it in this project")
    val soundShared = Phrase("Another track uses this sound.")
    val soundSaveNote = Phrase("Your recordings do not change. This also saves the project.")
    val soundSaveFirst = Phrase("Save the project first.")
    val soundTooLoud = Phrase("This sound is too loud to be saved with its edits. Use Export.")

    // The picker.
    val pickerInProject = Phrase("In this project")
    val pickerInDamaged = Phrase("In %1\$s")

    // Spoken only.
    val projectOpen = Phrase("Open project %1\$s, %2\$d tracks")
    val projectOpenOne = Phrase("Open project %1\$s, 1 track")
    val tracksMore = Phrase("More actions for the tracks")

    /** A sound of a project may have the name that was typed: nameUsed would say a recording has it. */
    val soundNameUsed = Phrase("Another sound has this name.")

    // *Save this sound* of a track with an autotune that is not in the written sound (006 with 007).
    val soundFixesRemovedOff = Phrase("Removes the notes you corrected in Autotune, which is off.")
    val soundFixesRemoved = Phrase("Removes the notes you corrected in Autotune.")


    // Autotune of a track. "Cancel", "OK", "A4 = …" and "Concert pitch · written …" are above.
    val autotune = Phrase("Autotune")

    /** After the name in a lane, and at the end of its spoken label. */
    val autotuneInLane = Phrase("autotune")
    val autotuneKey = Phrase("Key")
    val autotuneAllNotes = Phrase("All 12 notes")
    val autotuneMajor = Phrase("Major")
    val autotuneMinor = Phrase("Minor")

    /** A key by name, with its note: "C major". */
    val autotuneMajorKey = Phrase("%1\$s major")
    val autotuneMinorKey = Phrase("%1\$s minor")
    val autotuneStrength = Phrase("Strength %1\$d%%")
    val autotuneNoChange = Phrase("No change")
    val autotuneLight = Phrase("Light")
    val autotuneNatural = Phrase("Natural")
    val autotuneTight = Phrase("Tight")
    val autotuneRobotic = Phrase("Robotic")
    val autotuneDone = Phrase("Done")
    val autotuneFinding = Phrase("Finding the notes… %1\$d%%")
    val autotuneOffHint = Phrase("Switched off: the original is heard.")
    val autotuneNoClearNote = Phrase("No clear note found: one note at a time only.")
    val autotuneFewClearNotes = Phrase("Few clear notes: chords cannot be tuned.")

    // Spoken only.
    val autotuneOf = Phrase("Autotune of %1\$s")
    val autotuneKeyChange = Phrase("Key, %1\$s, change")
    val autotuneStrengthSpoken = Phrase("Strength %1\$d%%, %2\$s")

    // The notes of an autotune. "Unselect" is above.
    val autotuneNotesHint = Phrase("Tap a note. ▶ to hear, switch off to compare.")

    /** The note chosen, the note played and how far from it in cents: "D4, played C♯4 +38 cents". */
    val autotuneNotePlayed = Phrase("%1\$s, played %2\$s %3\$+d cents")
    val autotuneNotes = Phrase("%1\$d notes")
    val autotuneAutomatic = Phrase("Automatic")
    val autotuneOriginal = Phrase("Original")

    // Spoken only.
    val autotuneLower = Phrase("One semitone lower")
    val autotuneHigher = Phrase("One semitone higher")
    val autotuneChooseHere = Phrase("Choose the note here")

    /** The large view with the notes, as "Waveform, %1\$s long". */
    val autotuneNotesLabel = Phrase("Notes, %1\$s long")

    // The tools of a track (008). "Done" and "Unselect" are above.
    val tools = Phrase("Tools")
    val toolsAutotuneOn = Phrase("Autotune \u00b7 on")
    val toolsRepeat = Phrase("Repeat")
    val repeatCopies = Phrase("Copies")
    val repeatEvery = Phrase("One every")
    val repeatOneMore = Phrase("1 copy, %1\$s more")
    val repeatMore = Phrase("%1\$d copies, %2\$s more")
    val repeatNoRoom = Phrase("No room: a track ends at 31 minutes at the latest.")

    // Spoken only.
    val toolsOf = Phrase("Tools for %1\$s")
    val repeatCopiesSpoken = Phrase("Copies, %1\$d")
    val repeatCopyLess = Phrase("One copy less")
    val repeatCopyMore = Phrase("One copy more")
    val repeatEveryChange = Phrase("One every %1\$s, change")
    val repeatEveryShorter = Phrase("One every, shorter")
    val repeatEveryLonger = Phrase("One every, longer")

    // The Volume tool (008, part 2). "Done" and "Unselect" are above.
    val toolsVolume = Phrase("Volume")
    val volumeFinding = Phrase("Finding the sounds\u2026")
    val volumeSounds = Phrase("%1\$d sounds. Tap one, or even out all.")
    val volumeEvenOutAll = Phrase("Even out all")
    val volumeEvenOut = Phrase("Even out")
    val volumePauses = Phrase("Pauses are not changed.")
    val volumeSofter = Phrase("%1\$d dB softer than the shared volume")
    val volumeLouder = Phrase("%1\$d dB louder than the shared volume")
    val volumeAtShared = Phrase("At the shared volume")
    val volumeOneSound = Phrase("One sound, without a pause. Select a part to change it.")
    val volumeNoSound = Phrase("No sound found: select a part to change it.")
    val volumeOneNotAll = Phrase("1 sound could not be brought all the way.")
    val volumeNotAll = Phrase("%1\$d sounds could not be brought all the way.")
    val volumeRaised = Phrase("+%1\$d dB")

    // Spoken only.
    val volumeOfPart = Phrase("Volume of the selected part, %1\$s")
    val volumeSofterButton = Phrase("Softer")
    val volumeLouderButton = Phrase("Louder")
    val volumeEvenOutPart = Phrase("Even out the selected part")
    val volumeNextSound = Phrase("Choose the next sound")
    val volumeSoundBefore = Phrase("Choose the sound before")

    // The Tempo tool (008). The percentages are those of Tempos.text.
    val toolsTempo = Phrase("Tempo")
    val toolsTempoAt = Phrase("Tempo \u00b7 %1\$s%%")
    val tempoInLane = Phrase("tempo %1\$s%%")
    val tempoValue = Phrase("%1\$s%%")
    val tempoSlower = Phrase("Slower")
    val tempoFaster = Phrase("Faster")
    val tempoDragHint = Phrase("Drag a beat under the same beat of another track.")
    val tempoLong = Phrase("%1\$s long instead of %2\$s")
    val tempoType = Phrase("Type a percentage from 70 to 150.")
    val tempoPreparing = Phrase("Preparing the sound\u2026 %1\$d%%")

    // Spoken only.
    val tempoChange = Phrase("Tempo of %1\$s, %2\$s%%, change")
    val tempoOf = Phrase("Tempo of %1\$s, %2\$s%%")

    // Automatic tempo (008, part 4). "No room: …" is repeatNoRoom.
    val match = Phrase("Match")
    val matchReference = Phrase("to %1\$s")
    val matchFinding = Phrase("Finding the beats\u2026 %1\$d%%")
    val matchBpm = Phrase("%1\$.1f BPM")
    val matchBpmAs = Phrase("%1\$.1f BPM, as %2\$s")
    val matchBpmBeside = Phrase("%1\$.1f BPM, %2\$s %3\$.1f")
    val matchOnAverage = Phrase("Matched on average: beats up to %1\$.2f s apart.")
    val beatNoneInLane = Phrase("no clear beat")
    val matchNoBeatIn = Phrase("No clear beat in %1\$s. Set the tempo by hand.")
    val matchNoBeatInReference = Phrase("No clear beat in %1\$s. Match to another track.")
    val matchNoBeat = Phrase("No clear beat found. Set the tempo by hand.")
    val matchDone = Phrase("%1\$s matched.")
    val matchDoneCount = Phrase("%1\$d tracks matched.")
    val matchByHand = Phrase("%1\$s was set by hand.")

    val matchByHandSeveral = Phrase("%1\$s were set by hand.")
    val matchAndMore = Phrase("%1\$s and %2\$d more")

    // Where a narrow line has no room for names.
    val matchDoneOne = Phrase("1 track matched.")
    val matchByHandOne = Phrase("1 was set by hand.")
    val matchByHandCount = Phrase("%1\$d were set by hand.")
    val matchNoBeatInOne = Phrase("No clear beat in 1 track.")
    val matchNoBeatInCount = Phrase("No clear beat in %1\$d tracks.")
    val matchSetByHand = Phrase("Set the tempo by hand.")

    /** In a line that says more than this. */
    val matchNoBeatAmong = Phrase("No clear beat in %1\$s.")

    // Spoken only.
    val matchTracks = Phrase("Match the tracks to %1\$s")
    val matchReferenceChange = Phrase("Match to %1\$s, change")
}

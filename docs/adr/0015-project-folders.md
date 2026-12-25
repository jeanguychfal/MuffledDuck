# 0015: A project is a folder with a text file, saved by one atomic replacement

- **Status:** Accepted
- **Date:** 2026-12-24
- **Feature:** 006-projects
- **Design doc:** [006-projects](../design/006-projects.md)
- **Adds to** [0012](0012-tracks-as-data.md), and replaces nothing in it but the "nothing to lose" and "leave" rows

The [objections to the design](#objections-to-the-design), with their answers, and the [task list](#tasks) are at the end.

## Context

- A track is plain data (0012): saving it is writing a few numbers. What is hard is the files around it: copies, a crash at any moment, Undo after a save.
- Decided by the PO: a project has its own copy of its sounds; a **Save** button and a safety copy. Choices A to D of the design are not answered: this ADR
  builds the recommended ones, and says [what each alternative changes](#if-the-po-chooses-otherwise).
- A project folder can come from elsewhere: its file is **untrusted input**.
- On the PC the folder is the user's: **the app never deletes a file that it did not make.** No exception.

**Measured in the container** (x86-64, 4 cores, a fast virtual disk, clang `-O2`, Java 21, sounds at 48 kHz, 24-bit, files not in the memory cache unless said).
**No phone was measured.** The phone column is an assumption: processor 10 times slower (as 0012), copy at 100 to 200 MB/s. UL Benchmarks gives
[399](https://benchmarks.ul.com/hardware/phone/Samsung+Galaxy+A17+4G+review) to [423 MB/s](https://benchmarks.ul.com/hardware/phone/Samsung+Galaxy+A17+review)
of sequential writing for a Galaxy A17; a copy also reads.

| | 2 minutes | 30 minutes | Phone, assumed |
|---|---|---|---|
| First save: copy 8 sounds, synced (138 MB; 2.1 GB) | 0.17 to 0.20 s | 2.7 to 2.8 s | 0.7 to 1.4 s; 10 to 21 s |
| Replace: write one sound with 5 edits, synced | 0.05 to 0.08 s | 1.1 to 1.2 s | 0.8 s; 12 s |
| Open 8 tracks with 5 edits each | 0.20 s (0.10 cached) | 1.7 to 2.2 s (cached) | 2 s; 17 to 22 s |
| List 200 projects of 4 sounds | 50 to 80 ms (5 cached) | the same | under 1 s |
| Replace a small file: synced before the rename; not synced | 0.7 ms; 0.2 ms | | |
| The same, the worst one while 2 GB are copied | 113 ms; 12 ms | | |

**A progress bar is not needed for the usual case** (8 sounds of 2 minutes: under 3 s on the assumption). For long sounds, a percentage: [Saving](#saving).

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Format | **Lines of `key=value` in UTF-8, read by about 150 lines of our own Kotlin.** No nesting and nothing to escape: a value is the rest of its line. `end` shows that the file is whole | **kotlinx.serialization** (JSON; [Apache 2.0](https://github.com/Kotlin/kotlinx.serialization), Android and PC): a library and a compiler plugin in both builds, and every limit below still to write. **org.json**: in Android, not on the PC. **`java.util.Properties`**, which the PC's settings use: no sections, no order, and a truncated number goes unnoticed. **Binary:** cannot be repaired by hand |
| Commit | **New sounds under new names, then one atomic replacement of the project file** | Change files in place: in between after a crash. Build a whole new folder each time: copies every sound at each save |
| Whose file is it? | **A list of what the app made, with size and time**, in the project file and in a journal | Delete every file that the project does not list: would delete the user's |
| Copies | **Bytes, through `FileChannel.transferTo`** | Hard links: instant and free, but a program that changes the recording in place would change the project |
| Undo after a save | **Every step is pointed at the copies**, by a map from old file to new | Keep the recordings locked: against AC5. Clear the history: against the design |
| Safety copy | **A thread of its own**, the same text format | On `audio-control`: waits for an export of 30 minutes |
| Code | **Kotlin, in `shared/`. No new native code**: `MixWriter` already writes an edited sound | A C++ library: one more JNI layer to move small files |

## Decision

```
RecordController ─┬─ tracks: TracksController ─── ProjectWork (pure: what is saved, what Undo needs)
                  │        │ on audio-control                 │ on safety-copy
                  │        ▼                                  ▼
                  ├─ ProjectStore ── ProjectText          SafetyCopy ── ProjectText
                  │        └──────────── Disk ────────────────┘
                  └─ projects: ProjectsController (the list, its menus, the waiting work)
```

New package `com.muffledduck.app.projects` in `shared/`. It knows `record`, `edit` and the plain `tracks.Edit`; `tracks` and the screens know it.

### Folders and names

```
PC      Music\MuffledDuck\                     recordings, as today
        Music\MuffledDuck\Projects\Jam\        project.muffledduck, guitar_E2.wav, sax solo (2).wav
        %LOCALAPPDATA%\MuffledDuck\unsaved.muffledduck
Phone   filesDir/projects/Jam/                 the same content
        filesDir/unsaved.muffledduck           not in cacheDir, which Android may empty
```

- **The name of a project is the name of its folder.** The project file has the same name in each, so renaming is one rename.
- **Allowed name:** the rules of `RecordingNames`, and none of Windows' reserved ones, on the phone too: `CON`, `PRN`, `AUX`, `NUL`, `COM0` to `COM9`, `LPT0` to `LPT9`, `COM¹` to `COM³`, `LPT¹` to `LPT³`, `CONIN$`, `CONOUT$`, any case, also before a dot (`con.txt`). Taken: any entry of the folder, ignoring case, but an empty folder, which is used.
- **The file of a sound** is made from its shown name: forbidden characters become `-`, a reserved name gets `_` at its end, 60 characters at most, then the first free of "name (2)"... among **all** files of the folder, ignoring case. The shown name is free among the project's sounds in the same way, and has `-` for a control character.
- **A folder is a project if it has `project.muffledduck`.** The list reads that small file and the sizes, no sound. Order: `saved`, from the file, as a copy to another disk may lose the file's date.

### The project file

```
MuffledDuck project
version=1
work=9f3c2a7b51d04e68
revision=41
saved=1798135445000
[sound]
name=guitar_E2
file=guitar_E2.wav
bytes=6048044
modified=1798050000000
[sound]
name=sax solo
file=sax solo (2).wav
bytes=4630544
modified=1798056000000
[track]
sound=1
rate=48000
frames=2016000
scale=1333
start=0
level=-3
muted=no
[track]
sound=2
rate=44100
frames=1543500
scale=2500
start=70560000
level=0
muted=yes
edit=trim 4410 1500000
edit=cut 88200 132300
edit=fadein 0 22050
[leftover]
file=sax solo.wav
bytes=5027444
modified=1798056645000
end
```

| Key | Meaning |
|---|---|
| `work`, `revision` | Which window saved it, and how many changes it had: see [the safety copy](#the-safety-copy) |
| `saved`, `modified` | Milliseconds since 1970 |
| `sound` | 1 = the first `[sound]` of the file |
| `bytes`, `modified` of a `[sound]` | The size and time of its file when the app made it, as for a leftover. Both or neither: neither if the app never made the file (a source missing at the save). Not in the safety copy |
| `rate`, `frames` | Of the sound's file, unedited. With the edits they give the length without reading it (AC24) |
| `scale` | What the waveform is drawn times, in thousandths. Only for drawing |
| `start` | Ticks (0012). `edit`: kind, first and end, in frames of the sound that the edits before it leave |
| `[leftover]` | A file that the project made and no longer uses: [deleted later](#undo-and-leftovers) |

- **Only whole numbers**, so ticks and frames are exact and no language changes a comma. `\n` or `\r\n`, with or without a byte order mark.
- **Version:** any new key raises it, and the app writes the lowest version that holds the content. A higher one is *newer*: refused, and the app changes nothing in its folder but a rename or a delete that the user asks for. Unknown keys and sections of a known version are ignored and counted (`ReadText.Read.ignored`), the reader of the file writes a log line, and they go at the next save.
- **Damaged:** anything else that is wrong. All is checked before anything is used:

| What | Limit |
|---|---|
| File | 4 MB, checked before reading; valid UTF-8; first line, `version` and `end` there |
| Keys | Each needed one exactly once in its section (`edit`: any number; `bytes` and `modified` of a `[sound]`: both once, or neither) |
| Numbers | ASCII digits, 18 at most, `-` only for `level` |
| Tracks; sounds; leftovers; edits of a track | 1 to 8; 1 to 1000; 0 to 1000; 0 to 1000. A save that would pass one fails as `NotSaved`, with a log line |
| `rate`; `frames`; `start`; `level`; `scale` | 8000 to 192000; 1 to 31 minutes; 0 to `TimeLine.LONGEST`; -30 to 12; 1 to 20000 |
| An edit | `0 <= first < end <= length left`, and a cut leaves something |
| Shown name | 1 to 255 characters, no control character |
| File name | Of a file that the project makes (its sounds and leftovers): 5 to 255 characters, ends in `.wav`; no `/ \ :`, control character, reserved name, or dot at the start. A sound of the safety copy (`in=recordings`, `in=project X`) keeps the name it has there, so that whatever a folder lists can be saved: ends in `.wav`, 255 characters at most; no `/ \ :` or character under U+0020. In both, no two of one folder equal, ignoring case |

- **A name can thus not leave the folder.** The file must also be an ordinary one, not a link (`NOFOLLOW_LINKS`): otherwise its track is flat, as for a missing file. A name that differs only by case is found on the phone too.
- **1000 edits on one track** are read on a stack of 512 KB (x86-64). 1000 fades over 2 minutes take 14 s here: a hostile file can be slow to open, not crash. The reading stops between two tracks when the window is left. The app stops at 1000 too: the edit buttons are then disabled; *Save this sound* starts again from 0.

### Saving

All on `audio-control`. `Disk` does each operation, so a test can stop at each one. Temporary names (`.saving`) are the app's, and are cleaned only in a folder that has its journal or its project file.

| Step | What | Killed just after it: at the next start |
|---|---|---|
| 0 | Existing project: its project file must be there and readable, and for a save from a window have the `saved` that the window knows, or it fails before anything is written. Free space for all copies and 1 MB, or it fails at once | As before |
| 1 | Folder if new, and then the folder of projects is synced; then `save.muffledduck` (the journal), empty | As before. Journal deleted, and a new folder with it. Killed between the two: an empty folder, not listed, used by the next project of that name |
| 2 | Each new sound is written as `new-1.wav.saving`..., and synced | As before. These files are deleted |
| 3 | The journal is replaced: final name, size and time of each. Synced | The same |
| 4 | Each is renamed to its final name, never over a file. The folder is synced | As before. A file of the journal that the project file does not list is deleted **if its size and time are those of the journal** |
| 5 | `project.muffledduck.saving` is written and synced | The same; this file is deleted |
| 6 | **It replaces `project.muffledduck`, in one operation.** The folder is synced | **As after.** The files are listed: kept |
| 7 | The journal is deleted | As after |

- **Which project it is** is told by `saved`, the time of the last save: a folder can be replaced by hand by another project of the same name, whose sounds a save would make leftovers. `SaveOutcome.Saved` returns the time written; `ProjectWork` keeps that of the project as opened or last saved; `SaveRequest` carries it for a save into the window's project, not for **Save as…**. With another one in the file the answer is `NotSaved` and nothing is touched; **Save as…** works, as for a project deleted outside the app. `rename`, **Remove unused sounds** and `tidy` keep `saved`.
- A failure in 1 to 6 runs the same clean-up at once: one code for both, `undoSave`. **In a folder whose project file is damaged or newer, nothing is touched**, the journal included.
- **The replacement:** `Files.move(ATOMIC_MOVE)`, from API 26, our lowest. On the PC it is `MoveFileEx` with "replace existing" ([JDK 21 source](https://github.com/openjdk/jdk/blob/jdk-21%2B35/src/java.base/windows/classes/sun/nio/fs/WindowsFileCopy.java)), as for the settings today.
  Windows refuses it while another program (antivirus, OneDrive) holds the file: 5 tries, 100 ms apart.
- **Sync:** `FileChannel.force(true)`; for a folder, the same on a channel opened for reading. Windows cannot do that: skipped there. Order after a power cut on Windows is then left to NTFS: an assumption.
- **Copy:** pieces of 8 MB, into a file that must not exist. The size must be the source's.
- **A save keeps what was recorded of a sound** that it keeps, whatever the file is now: it never adopts the new size or time. A new file is recorded as the journal has it.
- **Keep** is only for a file of the project's folder that the project file lists, as a sound or a leftover, or that is not there. Another is the user's: the save fails as `NotSaved`.
- **Save as…** of a sound whose file in a project is a link counts it as missing: the link is not followed.
- **A source that is missing** (a recording deleted outside the app; the sounds of a deleted project, with **Save as…**) does not stop the save: its `[sound]` names a file that is not there, the track stays flat, and both "Saved in" and "*name* can no longer be read" are shown (`savedAs` and `problem` together).
  **A source that is there but fails while being read** stops the save with the same message: it may be a passing trouble, and nothing must be lost in silence.
- **Record during a save** waits behind it on `audio-control`, as behind an export. A long save keeps the screen on.
- **Percentage:** `savingPercent`, of the bytes to write, only above 300 MB. It moves with each piece copied, and by a whole sound for one that is worked out.

### Undo and leftovers

- **What Undo brings back** is a `Step`; it now also holds the project's sounds as they were. After a save, `ProjectWork.afterSave` gives the map that changes the files of the tracks, of all steps and of the sounds; the copies that this save made of sounds that were not the project's are added to the sounds of every step (after **Save as…**, a step from before a Replace does not get the replacement).
- **Nothing is read again:** ids and edits do not change, so the peaks stay. `TrackPlayer.moved` changes the names in the prepared preview, whose bytes are still right. The cache of shapes is known by file *and* edits: after a Replace, the shape stays; its Undo reads the former sound again.
- **`used`** follows by itself: recordings of the tracks are free. A recording whose track was **removed before the save** stays locked while Undo can bring it back: [objection 1](#objections-to-the-design).
- **A sound's file that differs** from what was recorded is still opened and played: the user may have changed it in another program.
- **A sound that becomes a leftover takes its recorded values with it**, never those of the file now: a file that the user changed, or put there, is then not deleted by `tidy`. A sound without a record, at whose name there is a file, is listed as a leftover with `bytes=0` and `modified=0`, so that Undo and **Save** can keep it; no file matches that record.
- **Replace** never touches the former file: the new sound has a file of its own, takes its place in the list and its shown name, and the former one becomes a leftover. In general, leftovers are *the files that the project made and that are not among the sounds to save*. So Undo then **Save** lists the former sound again, and the replaced one becomes the leftover.
- **When leftovers are deleted** (`tidy`): when the window closes, and at the start of the app. Only with the size and time of the list; then the project file is replaced without them. At closing it first waits until the safety copy is deleted, and gives up if it is not. A file that differs is the user's now: it stays, and leaves the list. **Not while a safety copy that names this project waits**: it may need them.
- **Deleting, one rule for all:**
  - A sound that the app never made (no `bytes` and `modified`) is never deleted, by **Delete**, **Remove unused sounds** or `tidy`: only its entry goes.
  - An entry that differs from the listed name by case is deleted only if it has the recorded size and time. A save keeps the listed name, unless the file of the other case matches.
  - A named sound of ours that the user changed is deleted, under its exact name, when **Delete** or **Remove unused sounds** is asked: its question names it.
  - What is **resumed at a start** deletes only files that match their record: the yes was for what was there when asked. The rest stays, and the folder with it.
- **Remove unused sounds** makes them leftovers, with their recorded values, in one replacement, deletes the files as above, then calls `tidy`.
- **Delete** renames the project file to `project.muffledduck.deleting`, syncs the project's folder, deletes the sounds that it lists, as above, and the leftovers that still have the size and time of the list, then this file, then the folder if it is empty. The next start finishes one that was interrupted. The question names the sounds: `ProjectEntry.sounds`.
- **A folder with a journal that the app did not write:** nothing is cleaned there, by a save, the start, `tidy` or **Remove unused sounds**. **Delete** leaves that journal and the temporary files, and deletes the project's own files as above.
- **A project folder that is a link:** nothing is deleted through it at the start or by `tidy`. Replaced sounds thus keep their space there, and an interrupted delete is not finished.
- **After a rename or a delete of a project**, as after making its folder, the folder of projects is synced.
- **Delete of a damaged or newer project:** nobody knows whose the files are. On the PC it is refused (`canDelete` is false). On the phone, whose folder is private (`privateFolder`), everything in the folder goes, after the same rename; a link is deleted, never followed.

### Autotune (007, task 006-11)

A `[track]` whose sound has an autotune has these lines after its edits. The file, project or safety copy, is then
`version=2`; without any, it stays `version=1`, byte for byte, and a version of the app without autotune reads it.

```
autotune=on
key=11 minor
strength=85
a4=441500
fix=500 62
fix=90000 original
```

| Key | Meaning | Limit |
|---|---|---|
| `autotune` | The switch: `on` or `off`. Without it the track never had one, and the other lines are damage | once at most |
| `key` | Tonic 0 = C to 11, and `major` or `minor`. Absent: all 12 notes | once at most |
| `strength` | 0 to 100 | once |
| `a4` | Thousandths of Hz | 430000 to 450000, once |
| `fix` | A frame of the recording and a MIDI note, or `original`; in the order of the data, where the last wins | frame 0 to `frames`; note 0 to 127; 16000 lines (`MAX_FIXES`) |

- The limit of fixes keeps 8 tracks within the 4 MB of the file. The app refuses a correction that would pass it.
  Lines: the limit of a file of version 2 is higher by what the fixes need.
- *What changes not saved compares* has the autotune too: all of it, switched off included.
- **After a save** the notes found follow the copies of their sounds: nothing is searched again.
- **Open and Continue:** the notes of every track with an autotune, on or off, are searched before the window is ready,
  one recording after the other, with one percentage. The window can be left meanwhile; a take stops the search, which
  starts again after it. A sound that did not open is not searched and keeps its autotune. If a search fails, the sound
  is said as gone, and nothing with that track, switched on, is played or exported: it would be without its correction.
- **Save this sound** writes the corrected sound; the track then has no autotune. It is enabled by edits, or by an
  autotune that changes the sound; never while an autotune is on whose notes are not found.

### The safety copy

- **Same format**, first line `MuffledDuck unsaved work`; `project=Jam` if there is one; each `[sound]` has `in=recordings` or `in=project Jam`. It has the listed sounds too, used or not. It holds no audio and no path. Its `saved` is that of the project as the window has it; 0 if it has none.
- **Thread:** `safety-copy`, one thread, for this file only. It never waits for `audio-control`. The main thread gives it the data, already immutable.
- **When:** 1 s after the first change not written yet, with the latest state; at once when the app goes to the background and when the PC window closes. So at most 1 s and the writing, for the 2 s of AC12. A nudge held for 10 s makes 10 writings.
- **How:** written, renamed over the former one, *then* synced. What is renamed survives the end of the app at once, also while 2 GB are being copied. After a power cut it can be truncated: no `end`, so it is ignored.
- **Android** may end the app without a word: nothing depends on being told. "To the background" (`ON_STOP`, which comes with a delay) only shortens the wait.
- **PC:** `Closing` waits for this thread, in its 4.5 s. A save that does not end in time is cut, and undone at the next start; the safety copy was written before it began, as nothing can change during a save.
- **When it goes:** when nothing is left to lose. A crash between a save and that would offer saved work again. So the project file has the `work` and `revision` of the window: **if a project has the same `work` and the same `revision` or a higher one, the safety copy is out of date**, and is deleted at the start. This also covers a first save, whose project it does not know.
- **At the start**, on `audio-control`, in this order: recover the takes, read the safety copy, recover the projects, list both, and only then show the lists. So nothing it needs can be touched before it is known. Until it is answered, `used` has its recordings, and `locked` its projects.
- **Continue** gives the window the same data, `work` and `revision` as before (the next safety copy can be one revision above, if its project is gone). It attaches to its project only if the project file has the copy's `saved`. If its project is gone, damaged, newer or another one by now, the work opens without a project, its sounds read where they are, or flat. Where another project has the folder, a sound file of the same name is read from it if it has the track's rate and length: nothing in the copy tells whose it is. A damaged safety copy is deleted, with a log line.
- **A safety copy of a newer version, or one that could not be read,** is not offered, and the next change replaces it. Until a writing of this run has replaced it, "nothing to lose" neither deletes nor empties it.
- **A writing that fails** is tried again at the next change, `flush` or `awaitWritten`.

### Save this sound

- The current track alone, at 0 dB, from frame 0, at its own rate, through `writeProgram(durable = true)`: the code of **Export… > This track only**. It is step 2 of the save, instead of a copy.
- **Same sound:** at 0 dB and the same rate, the samples are those of the export of the original, bit for bit (measured: no difference). Rounded to 24 bits once more, with a level or another rate, the export differs by up to **3 steps of 24 bits** (measured from -3 to +12 dB, 48 to 192 kHz): [objection 2](#objections-to-the-design).
- **Fails:** the sound is gone: `SoundGone`. No space: `NotSaved`. **Turned down**, which only a 32-bit float file above the maximum can cause: refused (`TooLoud`), as the sound would change. In each case the window and the project stay as they were, without a step.
- The step is pushed only once the project is saved. The track then has the new sound, no edits, the same id, start, level and mute.

### A project that is not whole

| Case | What `open` gives |
|---|---|
| Sound missing, a link, not a WAV, or of another rate or length than in the file | The track with its data, flat peaks, and its name in `cannotOpen`. **▶** and **Export** meet it as today (`SoundGone`). Saving keeps its lines. The next opening reads it again |
| Damaged | `Question.Damaged`, then [its sounds](#the-sounds-of-a-damaged-project) |
| Newer; or no longer there | `ProjectNewer(name)`; `cannotOpen` |

### The sounds of a damaged project

*Open its sounds* gives **work without a project**, whose sounds are read where they are. The damaged folder is only read. It would otherwise make the user's own `.wav` files sounds of the project, which the app may delete later.

- **Sounds:** the ordinary `.wav` files of the folder that can be read, by name, 1000 at most. The first 8 are tracks at 0:00; all are in `projectSounds`, so in the picker, under "In *Jam*". Those that cannot be read are in `cannotOpen`.
- **Save** is a first save: a new project, with copies of **all** of them, used or not. So nothing is left behind when the user deletes the damaged one. It is why it needs the space once more. What a former Replace left comes too: *Remove unused sounds* of the new project takes it away, as these copies are the app's.
- **Proposed name:** the rule for work without a project whose sounds are all in one project's folder: that project's name, so "Jam (2)" here, and "Jam" if the project is gone. It is worked out from the sounds, also after **Continue**.
- **Safety copy:** nothing new. No `project=`, and `in=project Jam` for each sound: a file name in a folder, which needs no project file. While it waits, *Jam* is locked as any project that it names; on the phone this is what keeps the files.
- **Nothing to lose** as long as nothing was changed: an empty history, unless the work comes from **Continue**. For one recording this is the rule of today.
- `touched` never has *Jam*: `tidy` and `recover` do nothing in it. **Save** and *Save this sound* cannot write in it either: the window has no project.
- **Simpler than adopting them:** no project with an unknown last save, and no replacement of a damaged file.

### Changes not saved, and waiting

- **`unsaved` compares what Save would write:** for each track, its file, edits, start, level and mute, in order; not ids, scale, sizes or names. So Undo back to the saved state is equal, exactly.
- During `saving`, as during `exporting`, `ready` is false: nothing changes, and what is saved is what is shown. `canEdit()` is false too: no import starts and no recording opens. An import that runs in the picker keeps **Save** disabled, as **Add** today. An export and a save never run together.
- *Work waits* and *Damaged* are asked with no window open: `EditTool` draws the questions of the state in both cases. The names typed and the choice of *Save this sound* are in `rememberSaveable`, forgotten by `ForgetDialogs`, as those of 005.
- **[Save]** in a question carries what comes `then` (close, or open something). A failure, a cancelled name or a take drops it: the window stays.

## API

Everything is Kotlin, in `shared/`. Failures are values: only `Disk` throws, and `ProjectStore` and `SafetyCopy` catch it.

```kotlin
// projects/ProjectDocument.kt. Plain data
sealed interface Place { data object Own : Place; data object Recordings : Place; data class Project(val name: String) : Place }   // Own: in a project file only
data class SoundRef(val name: String, val file: String, val place: Place = Place.Own, val made: OwnedFile? = null)   // made: null if never made, and in a safety copy
data class SavedTrack(val sound: Int, val sampleRate: Int, val recordedFrames: Long, val scale: Int, val edits: List<Edit>,        // sound: index from 0
                      val start: Long, val levelDb: Int, val muted: Boolean, val autotune: Autotune? = null)
data class OwnedFile(val file: String, val bytes: Long, val modifiedMs: Long)
data class ProjectDocument(val work: String, val revision: Long, val savedAtMs: Long, val sounds: List<SoundRef>, val tracks: List<SavedTrack>,
                           val leftovers: List<OwnedFile> = emptyList(), val project: String? = null)                                // project: safety copy only

// projects/ProjectText.kt. Pure, any thread
enum class TextKind { Project, Unsaved }
sealed interface ReadText { class Read(val document: ProjectDocument, val ignored: Int = 0) : ReadText; data object Newer : ReadText; class Damaged(val why: String) : ReadText }
object ProjectText {                                       // why: for the log, never a name
    const val MAX_BYTES = 4_000_000
    fun write(document: ProjectDocument, kind: TextKind): ByteArray
    fun read(bytes: ByteArray, kind: TextKind): ReadText
    fun writeJournal(files: List<OwnedFile>): ByteArray; fun readJournal(bytes: ByteArray): List<OwnedFile>?
}

// projects/FileNames.kt. Pure
object FileNames {
    fun problem(projectName: String, others: Collection<String>): NameProblem?      // RecordingNames.problem, and NameProblem.Reserved (new)
    fun forSound(shownName: String, taken: Collection<String>): String              // with ".wav"
    fun isPlain(file: String): Boolean
}

// projects/Disk.kt. Blocking. Each throws IOException, and is one step for the crash tests. SystemDisk; FakeDisk in testFixtures
interface Disk {
    fun makeFolder(folder: File)
    fun copy(from: File, to: File, onBytes: (Long) -> Unit)   // `to` must not exist. SourceUnreadable : IOException if `from` is at fault
    fun write(file: File, bytes: ByteArray)                   // not synced
    fun sync(file: File); fun syncFolder(folder: File)        // syncFolder: nothing on Windows
    fun replace(from: File, to: File)                         // atomic; tries again on Windows
    fun rename(from: File, to: File)                          // refuses an existing `to`
    fun delete(file: File)                                    // a file, or an empty folder
}

// projects/ProjectStore.kt. audio-control thread only
data class ProjectEntry(val name: String, val folder: File, val sizeBytes: Long, val savedAtMs: Long,
                        val tracks: Int?, val sounds: List<String>, val unused: List<Recording>,      // tracks null: damaged or newer; sounds: shown names
                        val canDelete: Boolean)
class ProjectSound(val recording: Recording, val make: Make)                                 // recording: what the track has now
sealed interface Make { data object Keep : Make; data object Copy : Make; class Write(val bytes: Long, val to: (File) -> Made) : Make }
enum class Made { Done, SoundGone, NotWritten, TooLoud }
class SaveRequest(val name: String, val isNew: Boolean, val sounds: List<ProjectSound>,      // isNew: refused if the name was taken meanwhile
                  val savedAtMs: Long? = null,                                               // the window's, into its project: else NotSaved
                  val document: (List<SoundRef>) -> ProjectDocument)                         // sounds in the same order, with their final names
sealed interface SaveOutcome {
    class Saved(val sounds: List<Recording>, val missing: List<String>,
                val savedAtMs: Long) : SaveOutcome                                           // as SaveRequest.sounds, now in the project
    class SoundGone(val name: String) : SaveOutcome; data object TooLoud : SaveOutcome; data object NotSaved : SaveOutcome
}
sealed interface OpenedProject {
    class Read(val document: ProjectDocument, val sounds: List<Recording>) : OpenedProject   // sounds as the document's; durationMs null: unreadable
    class Damaged(val sounds: List<Recording>, val unreadable: List<String>) : OpenedProject; data object Newer : OpenedProject; data object Gone : OpenedProject
}
class ProjectStore(folder: File, recordings: File, privateFolder: Boolean, durationMs: (File) -> Long?, disk: Disk, now: () -> Long, log: (String) -> Unit) {
    fun recover(waiting: ProjectDocument?)                    // once, before anything else
    fun list(): List<ProjectEntry>                            // last saved first
    fun open(name: String): OpenedProject
    fun save(request: SaveRequest, onPercent: (Int) -> Unit): SaveOutcome
    fun tidy(name: String); fun rename(name: String, to: String): Boolean; fun delete(name: String): Boolean; fun removeUnused(name: String): Boolean
    fun files(document: ProjectDocument): List<File>          // of a safety copy
    fun isOutdated(waiting: ProjectDocument): Boolean
}

// projects/SafetyCopy.kt. Main thread, but readAtStart. One for the app
class SafetyCopy(file: File, disk: Disk, scope: CoroutineScope, thread: ExecutorService, log: (String) -> Unit) {
    fun readAtStart(): ProjectDocument?                       // audio-control thread, before the first `changed`
    fun changed(document: ProjectDocument?)                   // null: nothing to lose, deleted at once
    fun flush()                                               // writes now, does not wait
    fun awaitWritten(limitMs: Long): Boolean                  // not on the main thread: the PC's closing
}

// projects/ProjectsController.kt. Main thread. The first screen
data class Waiting(val name: String, val tracks: Int, val document: ProjectDocument)
data class ProjectsState(val projects: List<ProjectEntry>? = null, val waiting: Waiting? = null, val problem: ProjectsProblem? = null,      // NotChanged
                         val changing: Boolean = false)                                      // an action runs: the menus are disabled
class ProjectsController(store: ProjectStore?, scope, engineDispatcher, postToMain, log, canChange: () -> Boolean,
                         val showFolder: ((File) -> Unit)?) {                                // null: the phone
    val state: StateFlow<ProjectsState>
    fun rename(entry: ProjectEntry, to: String); fun delete(entry: ProjectEntry); fun removeUnused(entry: ProjectEntry)
    fun isLocked(entry: ProjectEntry): Boolean                // named by the waiting work
    fun takenNames(): List<String>                            // of the projects, and those the waiting work names; `rename` refuses the latter
    internal fun started(projects: List<ProjectEntry>, waiting: Waiting?); internal fun changed(projects: List<ProjectEntry>); internal fun answered()
}
```

Changes in `tracks`:

```kotlin
// Track.kt: `editedFrames`, moved from TrackPlayer.kt. Null: an edit is out of the sound
internal fun lengthAfter(recordedFrames: Long, edits: List<Edit>): Long?
// TrackEngine.kt: MixPart has `val name: String = file.name.removeSuffix(".wav")`, last: the shown name, for SoundGone
// TrackHistory.kt: Step has `var tracks` and `var sounds: List<Recording>`, without a default, before any field added later with one; new:
fun moved(files: Map<File, Recording>, added: List<Recording>)
// TrackPlayer.kt
fun moved(files: Map<File, Recording>)                        // nothing plays; the preview stays valid

// ProjectWork.kt. Main thread, no file. The project of the window; one for each window
internal class ProjectWork(projects: File?) {               // the store's folder; null: no projects
    val name: String?; val sounds: List<Recording>; val touched: Set<String>     // sounds: also without a project, if it was damaged; touched: the projects to tidy at closing
    fun opened(name: String?, sounds: List<Recording>, saved: ProjectDocument? = null)    // name null: a damaged project's sounds. Refused after `resumed`
    fun resumed(waiting: ProjectDocument, all: List<Recording>)     // Continue, after `opened` if the project can be read. all: as waiting.sounds
    fun restore(sounds: List<Recording>)                     // Undo: those of the step
    fun isUnsaved(tracks: List<Track>): Boolean
    fun proposedName(tracks: List<Track>, taken: Collection<String>): String
    fun unsavedDocument(tracks: List<Track>): ProjectDocument    // one more revision if it differs from the last one given, or from the last save
    fun request(name: String?, isNew: Boolean, tracks: List<Track>, written: ProjectSound? = null,
                of: Int? = null, replace: Boolean = false): SaveRequest      // of: the track of `written`; both or neither. replace: refused if another track uses the sound
    class Moved(val tracks: List<Track>, val files: Map<File, Recording>)        // files: the copies, by their sources
    fun afterSave(request: SaveRequest, outcome: SaveOutcome.Saved, history: TrackHistory, step: Step? = null): Moved
        // request: the last one made. step: of *Save this sound* only, with the tracks and sounds as before; pushed, then history.moved
}

// TracksState.kt, added
sealed interface Target { data object Close : Target; data class Sound(val recording: Recording) : Target; data class Project(val name: String) : Target }
// Question: Leave(project: String?, then: Target), OpenAnother (as today), WorkWaits(name: String, then: Target), Damaged(name: String)
// Answer: Add, Close, Cancel, and Save, DontSave, Continue, Discard, OpenSounds
// TracksProblem: and TooLoud, ProjectNewer(name)
data class Naming(val proposed: String, val soundCount: Int, val bytes: Long, val then: Target?,     // the dialog of the first save and of Save as…
                  val taken: List<String> = emptyList())   // read when the dialog is asked: every entry of the projects' folder but an empty one, and the names that waiting work needs
// TracksState: project: String?, projectSounds: List<Recording>, soundsFrom: String? (a damaged project's name, for the picker), unsaved, saving: Boolean, savingPercent: Int?, savedAs: String?, naming: Naming?
//   hasProjects: Boolean (false without a folder: nothing is saved, and closing asks as before)
//   canSave, canSaveAs, canSaveSound: Boolean; soundShared: Boolean (Replace is not allowed)

// TracksController.kt, added
fun openProject(name: String); fun continueWork(); fun discardWork()
fun save()                                                    // without a project: opens `naming`
fun saveAs(); fun saveNamed(name: String); fun cancelNaming()
fun saveSound(replace: Boolean, copyName: String); fun proposedCopyName(): String
```

`createRecordController` gets `projectsFolder: File? = null`, `safetyFile: File? = null`, `safetyThread`, `showFolder` (null on the phone, whose projects' folder is then private), and last `disk: Disk = SystemDisk()` (for the tests of a failing disk); without a folder there are no projects. `RecordController` has `val projects`, and `awaitSafetyCopy(limitMs)`.

What the window does with files and needs none of its state is `tracks/ProjectFiles.kt`, on audio-control: reading a project and its sounds, the save, the names taken on disk, tidying. It also holds back `SafetyCopy.changed` until the copy of the start is read, and while its work waits.

What the window holds of its project, and everything that follows from it, is `tracks/ProjectSession.kt`, on the main thread: nothing to lose and the safety copy, opening, save, Save as, the name, what follows a save. `TracksController` creates it and is its `Window`: `state`, `number`, `disposable`, `pause`, `cleared`, `closeAndGoOn`, `saved`, `show`. Its public functions call it.
**Log**, one line each, no names: saved with ms, sounds, bytes, tracks; not saved, with the step and the free space; recovered or tidied, with counts; damaged, with `why`; a safety copy not written.

## Tests

| Where | What |
|---|---|
| `PT/projects/ProjectTextTest` | The example above, written and read, `==`; every limit of the table at its edge and one past it; each needed key missing, twice, empty; cut after each byte: never *Read*; 10 000 random changes of bytes: an answer, no exception; `../x.wav`, `C:x.wav`, `a\b.wav`, `NUL.wav` |
| `ProjectStoreTest`, real files | AC4, AC8, AC22, AC23, AC26, names, missing and damaged sounds, a folder copied elsewhere (AC27). **The user's files:** a `.wav`, a text and a folder put in a project are there, unchanged, after a save, a failed save, `tidy`, `recover`, Remove unused and Delete. **Damaged and newer folders:** every byte, name and time the same after `recover`, a listing, *Open its sounds* and a first save from them; Delete refused on the PC; on the phone it empties the folder, does not follow a link, and goes on after a stop |
| `ProjectCrashTest`, `FakeDisk` | **AC15:** first save, later save with new sounds, Replace, Save as, Undo then save, `tidy`, Delete, Remove unused: stopped before and after **every** operation, then `recover`: the project opens as before or as after, never otherwise, and no `.saving`, journal or unlisted file of ours is left. The same with `recover` itself stopped. The order of syncs and renames, from the list of operations. **AC16:** each operation fails once ("no space"), then a new try works |
| `SafetyCopyTest`, virtual time | AC12: 1 s after the first of many changes, with the latest; `flush`; `changed(null)` during a writing leaves no file; **with `audio-control` blocked** |
| `ProjectWorkTest`, `TracksControllerTest` | AC5 to AC7, AC10, AC11, AC13, AC14, AC18 to AC21, AC24, AC25, AC28. After a save: no call of `read` or `write` for **▶** if the preview was ready. Undo to the first step across two saves and a Replace. **Damaged:** 10 sounds give 8 tracks and 10 in the picker; closing at once asks nothing; a change, the end of the app, **Continue** and **Save** give a new project "Jam (2)" with 10 copies, and *Jam* locked meanwhile |
| `NativeProjectsTest`, real library | **AC3:** export before and after, byte for byte. **AC17:** at 0 dB and one rate `==`; else 4 steps of 24 bits at most, same length. A float file above the maximum is refused. 8 tracks of 2 minutes saved and opened, each in under 3 s |
| `PcProjectsTest`, Windows CI | A replacement and a rename while another handle is open; closing during a save, then a new start |
| `AD/ProjectsTest`, emulator | Atomic replacement and folder sync on Android; the process killed after a change, then **Continue**. **The log of the first save of 8 sounds of 2 minutes is the measure to read on the phone** |
| `PT/ui`, `AT/ui` | Dialogs, menus, rotation, labels; the screenshots of AC1, AC9, AC29 |

Not covered by a test: a power cut.

## If the PO chooses otherwise

| Choice | What changes |
|---|---|
| **A.** Takes go into the open project | The take is written in the project's folder: `.part` recovery there, a save of the project file at the end of each take, the list of the Record tab by project. 2 to 3 tasks. The format does not change |
| **B.** Replace changes other tracks with this sound | See below. No new task, no change of the format |
| **C.** Share a project now | A zip with `java.util.zip`, no library; reading one is a second untrusted input (names, sizes, number of files). 2 tasks. The format is ready: names are relative |
| **D.** Export stays the main button | The bar only |

**Choice B, three ways.** The usual loop is one repeat edited and the others without edits.

| | What it takes | What is heard |
|---|---|---|
| Not allowed (recommended) | Built | No other track changes |
| Tracks with **the same edits** follow | About 20 lines in 06 | The same as before. But it misses the usual loop |
| Tracks **without edits** follow too | About 40 lines in 06 and its tests; in 09 a sentence that counts them, for example "Also changes 3 other tracks." (estimates). One Undo takes all back | **The other tracks change:** they get the cut, the fades and the new length. Their start moves by what was trimmed before, as for the edited one, so what is kept stays in time; after a trim, repeats that touched have gaps |

A track with other edits cannot follow in any of them: it keeps the former sound, which then stays in the project. If the PO wants B, the third is the one that serves a loop, and it must say in the dialog how many tracks change.

## Objections to the design

| # | Objection | Answer of the designer, and what is built |
|---|---|---|
| 1 | AC5: a recording whose track was removed before a save is not free, as **Undo** can bring it back and the project has no copy | Accepted: locked until the window closes |
| 2 | AC17: up to 3 steps of 24 bits with a level or a conversion, as the rounding is amplified | Accepted: 4 at most (-126 dB) |
| 3 | *Save this sound* refuses a 32-bit float file above the maximum | Accepted, with the text proposed |
| 4 | Delete leaves the files that the user added, and then the folder | Accepted. Of a damaged project it took every `.wav`: refused, rightly. Now disabled on the PC, the whole folder on the phone; the question names the sounds |
| 5 | A long save shows only "Saving…" | Accepted: "Saving… 40 %" above 300 MB |
| 6 | Names reserved by Windows need a text | Accepted: "Windows reserves this name. Choose another." |
| 7 | A damaged or newer project shows only its size | Accepted |
| 8 | Save with a missing sound works and says so | Accepted |
| 9 | *Open its sounds* made the user's files sounds of the project | New, from the PM: [work without a project](#the-sounds-of-a-damaged-project). In the design doc |

## Consequences

- No new dependency, no new native code. `tracks` and the first screen grow; `TracksController` (800 lines) keeps to the window, and the rest is in `ProjectWork`, `ProjectStore` and `ProjectsController`.
- Each later feature that adds something to a track adds a key and raises the version. An older app then refuses the project, by design.
- **Disk:** as the design's limits. Saving the sounds of a damaged project copies them all. A Replace of a long sound needs its size once more until the window closes.
- **Unknown, to check by hand on the phone:** every time of the last column, and the behavior of its storage at a power cut. On Windows: the 5 tries against a real antivirus or OneDrive.

## Tasks

Short names as in [0012](0012-tracks-as-data.md#tasks). Each task also has its tests, named above, and its dev log.

```
01 format ─┬─► 02 store ──┬─► 05 window: save, open ─► 06 window: the rest ─┬─► 08 first screen ─┬─► 10 both apps
           ├─► 03 safety ─┤                            ▲                    └─► 09 window's screen ┘
           └─► 04 tracks ─┘──► 07 list ────────────────┘
```

| # | Task | Files | Needs |
|---|---|---|---|
| 01 | Format, names, disk | New `S/projects/{ProjectDocument,ProjectText,FileNames,Disk}.kt`, `F/fakes/FakeDisk.kt`, and the types `SaveRequest` to `SaveOutcome` in `SaveRequest.kt`; `S/record/RecordingNames.kt` and `S/ui/record/RecordingDialogs.kt`, `S/ui/tracks/TrackDialogs.kt` (`Reserved`), `S/ui/Phrases.kt` (its text) | |
| 02 | Store: save, recovery, list, menus' work | New `S/projects/ProjectStore.kt` | 01 |
| 03 | Safety copy | New `S/projects/SafetyCopy.kt` | 01 |
| 04 | Tracks that can move | `S/tracks/{Track,TrackHistory,TrackEngine,Program,TrackPlayer}.kt`, new `S/tracks/ProjectWork.kt` | 01 |
| 05 | Window: save, Save as, open, leave, *unsaved* | `S/tracks/{TracksController,TracksState}.kt`, `S/record/RecordController.kt`, `S/RecordWiring.kt`, `S/ui/Phrases.kt` (all texts of 006), `S/ui/tracks/{TrackDialogs,TracksScreen}.kt` (only what the new cases need to compile), `F/fakes/FakeTracks.kt`, `F/ui/TestApp.kt` | 02, 03, 04 |
| 06 | Window: Save this sound, the sounds of a damaged project, waiting work; the list wired in | `S/tracks/{TracksController,TracksState}.kt`, `S/record/RecordController.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt` | 05, 07 |
| 07 | The list's controller | New `S/projects/ProjectsController.kt` | 02, 03 |
| 08 | First screen | `S/ui/edit/{EditHome,EditTool}.kt`, new `S/ui/edit/{ProjectRows,ProjectDialogs}.kt`, `S/ui/record/{RecordingDialogs,RecordingList}.kt`, `PT/ui/EditTabTest.kt` | 06 |
| 09 | The window's bar, second line, dialogs, picker | `S/ui/tracks/{TracksScreen,TrackDialogs,TrackPicker}.kt`, new `S/ui/tracks/SaveDialogs.kt`, `PT/ui/{TracksScreen,TrackPicker}Test.kt` | 06 |
| 10 | Both apps, whole-app tests, screenshots | `A/MuffledDuckApplication.kt`, `P/pc/{PcApp,PcLoop,Closing,PcTexts}.kt`, `S/ui/{AppShell,AppPlatform}.kt`, `PT/pc/*`, `AD/*`, `AT/ui/*`, `screenshots.sha256` | 08, 09 |

- **In parallel:** 02, 03 and 04; then 05 beside 07; then 08 beside 09. They share no file. 06 and 10 alone. With one developer: 01 to 10, with 07 before 06.
- 09 changes the bar and the dialogs of `ui/tracks`, not `TrackPanel.kt`: the small fix of the edit tools can be merged at any time before 05, or between two tasks.
- Until 10, the apps give no folder: they work as today, with **Save** disabled from 09 on. The feature branch is not released before.
- `docs/ARCHITECTURE.md` is updated by the architect once this ADR is accepted.

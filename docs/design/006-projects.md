# 006-projects: Save the work, by project

- **Status:** Approved by the PO on 2026-12-24, with the four recommended choices
- **ADRs:** [0015: project folders](../adr/0015-project-folders.md), accepted. [Answers to its objections](#answers-to-the-objections-of-adr-0015) are at the end
- **Changes in** [005](005-mix.md): the bar, the second line, the questions on closing, the first screen of the Edit tab and the picker. Everything else in 005 stays

To approve: [four choices need your opinion](#four-choices-that-need-you). The [others](#other-choices-made-for-the-po) follow the simplest good answer.

## Goal

A musician lines up a guitar, a sax and drums, closes the app, and continues the next day where they stopped. Their sounds are kept by project. In a project, a cleaned sound can be saved back.

| Word | Meaning |
|---|---|
| **Recordings** | The list of today: takes, imports and exports. A project never changes them |
| **Project** | A folder with a small project file (which sounds, with start, level, mute and edits) and **its own copy** of each sound |
| **Save** | Writes the project. **Export** still builds an audio file, in the recordings |
| **Safety copy** | A small hidden file that follows work not saved yet, offered back after a crash or a closing |

## Main path

1. **Edit** tab: tap "guitar_E2". The window opens, as today. **There is no project yet, and none is needed to trim and export.**
2. Add "sax solo" and "drums", place them, cut the noise of the sax.
3. **Save**. The name "guitar_E2" is proposed; type "Jam", **Save**. The line says "Saved in Jam."
4. Close the app. The next day, in the **Edit** tab, tap "Jam": the same tracks, places, levels, mutes and edits.
5. Choose the sax, **⋮ > Save this sound…**, **Replace it in this project**. The cut is now part of the project's sound. The recording "sax solo" still has its noise.

## Screens

### The Edit tab with nothing open, 360 × 640

```
 Usual                               After a crash or a closing
┌──────────────────────────────┐    ┌──────────────────────────────┐
│          (Browse…)           │    │          (Browse…)           │
│ WAV, MP3 or FLAC, up to      │    │ WAV, MP3 or FLAC, up to      │
│ 31 minutes. A mono copy...   │    │ 31 minutes. A mono copy...   │
│──────────────────────────────│    │──────────────────────────────│
│ Projects                     │    │┌────────────────────────────┐│
│ Jam                        ⋮ │    ││ Not saved: Jam, 3 tracks   ││
│ 3 tracks · 25 MB             │    ││ (Discard)       [Continue] ││
│ Blues in E                 ⋮ │    │└────────────────────────────┘│
│ 2 tracks · 34 MB             │    │ Projects                     │
│ Lesson 4                   ⋮ │    │ Jam                        ⋮ │
│ 1 track · 6 MB               │    │ 3 tracks · 25 MB             │
│ (Show all 12)                │    │ ...                          │
│ Recordings: tap one to edit  │    │ Recordings: tap one to edit  │
│ sax solo                     │    │ sax solo                     │
│ 0:38 · 5.5 MB                │    │ 0:38 · 5.5 MB                │
│ ...                          │    │ ...                          │
│──────────────────────────────│    │──────────────────────────────│
│ Tun. Spec. Rec. Edit Pia. ⚙  │    │ Tun. Spec. Rec. Edit Pia. ⚙  │
└──────────────────────────────┘    └──────────────────────────────┘
```

One list that scrolls: the three projects saved last, **Show all *n*** if there are more, then the recordings. So a recording stays one tap away. Without any project, the tab looks as it does today.

### Landscape, 640 × 360, and a wide window on the PC

```
┌────┬─────────────────────────┬───────────────────────────────────┐
│Tun.│                         │ Projects                          │
│Spe.│        (Browse…)        │ Jam           3 tracks · 25 MB  ⋮ │
│Rec.│ WAV, MP3 or FLAC, up to │ Blues in E    2 tracks · 34 MB  ⋮ │
│Edit│ 31 minutes. A mono copy │ Lesson 4      1 track · 6 MB    ⋮ │
│Pia.│ is added to your        │ (Show all 12)                     │
│Set.│ recordings.             │ Recordings: tap one to edit       │
│    │                         │ sax solo                     0:38 │
└────┴─────────────────────────┴───────────────────────────────────┘
```

"Not saved" comes first in the right column. A narrow PC window uses the portrait layout.

### The window

Only the bar and the second line change. The tracks, the large view and the panel of 005 keep their place and size.
Nothing here depends on whether the four edit tools show only with a selection, or always, greyed without one.

```
 360 dp                              ⋮ of the window          ⋮ of a project, in the list
┌──────────────────────────────┐    ┌─────────────────────┐  ┌───────────────────────┐
│← [Add a track] [Undo][Save] ⋮│    │ Export…             │  │ Rename                │
│ Jam · changes not saved      │    │ Save this sound…    │  │ Remove unused sounds  │
│ guitar_E2       |            │    │ Save as…            │  │ Show in folder (PC)   │
│ ...                          │    └─────────────────────┘  │ Delete                │
└──────────────────────────────┘                             └───────────────────────┘
 Landscape and PC
┌────┬───────────────────────────────────────────┬─────────────────┐
│Tun.│ ←  ▶ 0:12.34 / 0:50.35      [Add a track]  [Undo] [Save]  ⋮ │
│Spe.│ Jam · changes not saved                   │ sax solo        │
└────┴───────────────────────────────────────────┴─────────────────┘
```

- **Save** is the main button. In a project it is enabled only when something changed. Before the first save it is always enabled.
- The second line keeps its order (a take, an error, saved or exported, too loud, the selection). The hint comes last, and is replaced by the name in a project: "Jam", or "Jam · changes not saved".
- With large text the bar takes two lines, as today.

### Dialogs

```
 First Save, and Save as…            Save this sound…                 Add a track, in a project
┌─────────────────────────────┐    ┌──────────────────────────────┐  ┌──────────────────────────────┐
│ Save as a project           │    │ Save sax solo with its edits │  │ Add tracks          (Browse…)│
│ Name [guitar_E2___________] │    │ (•) Save a copy              │  │ In this project              │
│ Keeps your tracks and edits,│    │     Name [sax solo edited__] │  │ [ ] sax solo            0:35 │
│ with a copy of 3 sounds:    │    │ ( ) Replace it in this       │  │ [✓] sax solo edited     0:31 │
│ 25 MB. For an audio file to │    │     project                  │  │ Recordings                   │
│ share, use Export.          │    │ Your recordings do not       │  │ [ ] guitar_E2           0:42 │
│                             │    │ change. This also saves the  │  │ [ ] voice               0:12 │
│         (Cancel)  (Save)    │    │ project. (Cancel)  (Save)    │  │          (Cancel)  (Add 1)   │
└─────────────────────────────┘    └──────────────────────────────┘  └──────────────────────────────┘
```

The picker is that of 005 with two headings. Before the first save it has no headings, as today. Opened from a damaged project: *In Jam* and *Recordings*.

## Behavior

### When a project begins

- **At the first Save, never before.** Opening a recording, trimming it and exporting it creates no project and asks nothing new.
- **Proposed name:** the first track's name, with "(2)", "(3)" if a project has it. The rules and messages are those of *Rename*, with "Another project has this name." For the sounds of a damaged or deleted project, that project's name: *Jam (2)*, or *Jam* if it is free.
  Names that Windows reserves (CON, NUL, COM1...) are refused on the phone too, so that a project can go to a PC: "Windows reserves this name. Choose another."
- **Tap a project:** "Opening…", then the window with everything in view, the first track current, the cursor at 0:00 and nothing to undo.

### Save

- **What is kept:** the tracks and their order, start, level, mute, edits. **Not kept:** Undo from one opening to the next, zoom, cursor, **This track only**.
- **Copies:** Save copies into the project the sounds it does not have yet, identical to the original. One recording used by three tracks added before that save is copied once.
- **After a save, the recordings of the tracks shown are free:** renaming or deleting them changes nothing in the project. Until then they are locked, with "Open in the Edit tab", as today. So is, until the window closes, the recording
  of a track removed before the save: **Undo** can bring it back, and the project has no copy of it.
- While it works, the button reads **Saving…** and the rest is disabled, as for an export. If more than 300 MB are to be written, the second line says how far it is: "Saving… 40 %". Later saves usually write only a few kilobytes.
- **Undo still works after a save.** Going back makes "changes not saved" appear; coming back to exactly what was saved makes it go.
- **Save as…** makes a new project, with its own copies, and the window continues in it. The first project stays as it was last saved. It is disabled before the first save.
- **✕** on the last track closes the window, as **←** does. The project keeps its last save: a project always has a track.

### Closing and opening something else

*Nothing to lose* means: a project without changes, or, before the first save, one track with nothing to undo or exported since its last change (the rule of 005); or the sounds of a damaged project just opened, with nothing changed.

| Action | Nothing to lose | Otherwise |
|---|---|---|
| **←**, the phone's back, **✕** on the last track | Closes at once | "Save the changes to *Jam*?" or, without a project, "Save the tracks as a project?" **[Save] [Don't save] [Cancel]** |
| **⋮ > Edit** in the Record tab | Without a project: replaced, as today. A project: the question of 005, in the next cell | "Tracks are open. Add *name* to them, or close them?" **[Add] [Close them] [Cancel]**. **Close them** then asks the question above, if something would be lost |
| Closing the app, or the PC window | Asks nothing | Asks nothing: the safety copy has it |

**Save** in a question without a project asks for the name, then closes. If the save fails or the name is cancelled, the window stays open and nothing is lost.

### The safety copy

| Question | Answer |
|---|---|
| What it covers | What Save would keep, of the open window, saved project or not. Not Undo |
| When it is written | Within 2 seconds of each change. Nothing is shown |
| How it is offered | "Not saved: *Jam*, 3 tracks" at the top of the Edit tab at the next start. Without a project, it has the first track's name. No message elsewhere |
| **Continue** | Opens the work as it was, in its project, with "changes not saved" |
| **Discard** | "Discard the unsaved work? This cannot be undone." **[Cancel] [Discard]**. The last save of the project stays |
| When it goes | After a save that succeeded, **Don't save**, **Discard**, or when nothing is left to lose |

- **There is one at most.** While one waits, opening anything else asks: "Unsaved work is waiting. Continue it, or discard it and open *name*?" **[Continue] [Discard] [Cancel]**. After an import, **Cancel** leaves the sound in the recordings.
- It holds no audio. So the recordings it needs cannot be renamed or deleted in the app until it is answered, and its project cannot be renamed, cleaned or deleted: the menu says "Continue or discard its unsaved work first."
- **Honest limits:** the last 2 seconds before a crash may be missing. If the disk is so full that even this small file cannot be written, nothing says so; the log has a line, and the next change tries again.
  A safety copy that is damaged, by a power cut for example, is not offered.

### Save this sound

It builds the edits (trim, cut, fades) of the current track into a sound of the project. **What is heard does not change.**

| | Replace it in this project | Save a copy |
|---|---|---|
| In the project | The sound now has the edits | A new sound, "sax solo edited"; the former one stays |
| The current track | Uses the sound, with no edits left to keep apart | Uses the copy |
| Its start, level and mute | Do not change, and are not in the sound | The same |
| Another track with the same sound | **Not allowed:** the choice is disabled, with "Another track uses this sound." | Does not change |
| The recording it came from | Never changes | Never changes |

- The choice is made each time. **Save a copy** is chosen first, because it loses nothing.
- It also saves the project, with all its other changes: one word, "Save", always means that it is on the disk.
- **Undo** takes it back like any step, until the window is closed; the undone state then has to be saved again. **After closing, what was cut is gone from the project after a Replace.** The recording still has it, if it was not deleted.
- **A sound louder than the maximum of a file** is refused: "This sound is too loud to be saved with its edits. Use Export." Nothing changes. Only a 32-bit float file copied by hand into the PC's folder can be so; **Export** turns it down.
- The item is disabled with nothing to write (no edit, and no autotune that changes the sound), while an autotune that is on waits for its notes, and before the first save, with "Save the project first."
- **With autotune (007):** the written sound is the one heard, so a correction that changes it is in it, and the track has no autotune afterwards. An autotune that is not in it (switched off, or on without effect) stays with the track **switched off**, with its key, strength and reference, but without the notes corrected by hand: the edits move their places. The dialog then says one more line, "Removes the notes you corrected in Autotune, which is off." or, when it is on, "Removes the notes you corrected in Autotune." **Undo** brings everything back. With only the default settings left, the track has no autotune.
- **From a project to the recordings:** **Export… > This track only**, which exists. **The other way:** **Add a track**, then **Save**. No other button is needed.

### Sounds that no track uses

Removing a track does not delete its sound: it stays in the project, in the picker, and in the size shown. **⋮ > Remove unused sounds**, in the list of projects, says what it does:
"Remove 2 sounds that no track uses? sax solo, drums. This frees 11 MB and cannot be undone." **[Cancel] [Remove]**. It is disabled if there are none.
Being in the list, where the project is closed, it can never break Undo or an unsaved change.

### Rename, delete, share

- **Rename:** the dialog of the recordings.
- **Delete** names what it deletes: "Delete *Jam* and its 3 sounds? guitar_E2, sax solo, drums. This frees 25 MB. Your recordings stay. This cannot be undone." On the PC it adds "Other files in its folder stay."
  **Only the project's own files are deleted:** the sounds named, what an earlier Replace left, and the project file. A file that the user put in the folder stays, and the folder with it; the project leaves the list.
- **Delete, when the project is damaged or newer:** the app cannot tell which files are its own. On the PC, **Delete** is then disabled, with "Delete its folder in Windows.", and **Show in folder** opens it. On the phone nobody else can put a file there, so it works:
  "Delete *Jam* and everything in it? This frees 25 MB. Your recordings stay. This cannot be undone."
- **On the PC, projects are ordinary folders**, in `Projects` inside the recordings folder (`Music\MuffledDuck\Projects\Jam`): its sounds as WAV files, and one project file. **Show in folder** opens it. A project folder
  copied there, from a backup or another PC, is in the list at the next start. After a Replace, a file may be called "sax solo (2).wav"; the app shows "sax solo".
- **On the phone, projects are private to the app**, like recordings. **They cannot be backed up in this version:** uninstalling deletes them, and only exports can be shared. Under the list, once there is a project: "Uninstalling the app deletes projects and recordings."
  On the PC: "Projects are in *path*."

### The Record tab

It does not change. **Takes always go to the recordings**, also while a project is open; **Add a track** brings one in, where the newest is first. The list shows recordings only, not the sounds of projects. Once a project is saved, its recordings can be deleted to shorten the list.

### When something goes wrong

**A save replaces the former one only when it is complete.** Whatever happens before that, the project opens as last saved.

| Case | What happens |
|---|---|
| No space, or the disk refuses | "Could not be saved. Check the free space." The window, the last save and the safety copy stay. Partial copies are removed |
| Android ends the app, or a crash, during a save | The last save is intact, and the safety copy is offered. Partial copies are removed at the next start, without a notice |
| The PC window is closed during a save | The save ends first, within the existing 5 seconds. Otherwise as above |
| Saving with a sound whose file is missing | The rest is saved: "Saved in *Jam*. *name* can no longer be read. Remove it." The track stays, flat, with its place, level and edits |
| A sound is there, but fails while it is copied | Nothing is saved: "*name* can no longer be read. Remove it." It may be a passing trouble: try again, or remove the track |
| A sound of the project is missing or damaged | The project opens. "*name* cannot be opened." The track is there, flat, with its place, level and edits; saving keeps them. **▶** and **Export** say "*name* can no longer be read. Remove it.", as today. If the file comes back, so does the sound |
| The project file is damaged | In the list it shows only its size, and *Remove unused sounds* is disabled. A tap: "*Jam* is damaged. Open all the sound files of its folder, without their places and edits? *Jam* does not change. **Save** makes a new project." **[Cancel] [Open its sounds]**: the first 8 are tracks at 0:00, the others are in the picker. **Save** copies all of them, used or not, into a new project; the damaged folder is never changed |
| The project was saved by a newer version | "*Jam* was saved by a newer version of the app. Update the app to open it." In the list, as a damaged one. Only *Rename*, and *Delete* on the phone, act on it |
| Rename, Delete or Remove unused sounds fails | "The project could not be changed. Another program may be using its files." under the list; the list then shows what is there |
| The project was deleted outside the app (PC) | "*Jam* cannot be opened." If it was open, **Save** says "Could not be saved. Check the free space."; **Save as…** works, and says which sounds are missing. If it had unsaved work, **Continue** opens that without a project, its sounds flat. The same if its project is now damaged or newer, with the sounds that can still be read |
| **Record** during a save | The save ends first; the button reads **Starting…**, as for an export |
| A take is running | Projects, **Save**, **Continue** and the menus are disabled: "Stop recording to edit." The safety copy stays |
| An import from the first screen | Projects are dimmed like the recordings, until it ends |
| An export | Save waits, disabled. An export saves nothing in the project, and does not remove "changes not saved" |

### Existing users

Nothing to convert, move or lose. The recordings stay where they are, and the list of projects starts empty.

## New texts

Projects · Show all *n* · *n* tracks · Not saved: *name*, *n* tracks · Continue · Discard · Saving… · Saved in *name*. · *name* · changes not saved · Save as a project · Save as… · Export… · Save this sound… · Save *name* with its edits · Save a copy · Replace it in this project ·
Another track uses this sound. · Save the project first. · In this project · In *name* · Recordings · Remove unused sounds · Don't save · Another project has this name. · Windows reserves this name. Choose another. · Saving… *n* % · This sound is too loud to be saved with its edits. Use Export. · Delete its folder in Windows. · The project could not be changed. Another program may be using its files. · the texts, questions and messages quoted above · Another sound has this name. Spoken only: "Open project *name*, *n* tracks", "More actions for the tracks". With autotune: "Removes the notes you corrected in Autotune, which is off." · "Removes the notes you corrected in Autotune."

Changed: the note of Export is now "Makes one audio file, in your recordings." The two questions lose "What was not exported is lost."

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | No *Projects* heading; the tab of today | Open, browse |
| Unsaved work waiting | "Not saved: ..." first in the list | Continue, discard |
| Opening | "Opening…" | Wait, change tab |
| Not saved | "Jam · changes not saved", **Save** enabled | Everything |
| Saving | **Saving…** | Wait, change tab |
| Error | The reason, in red, where the user is | Everything; try again |
| Permission refused | None is needed | |
| Interrupted (call, app in background) | Paused, everything kept; a save goes on | Everything on return, or **Continue** if Android ended the app |

## Limits to know

Times on a phone are **assumed, not measured**, from those of ADR 0015: a processor 10 times slower than the test computer, and copies at 100 to 200 MB a second.

- **Disk space:** a project doubles the space of its sounds while the recordings exist: 17 MB for each sound of 2 minutes at 48 kHz, so up to 140 MB for 8. A sound brought in by **Browse…** is first a recording, then also a copy. A Replace keeps the former sound until the window is closed.
- **Repeating a sound:** in a saved project, choose it under *In this project*. Ticking the recording again makes a second copy, "(2)".
- **Time:** the first save of 8 sounds of 2 minutes takes about 1 second, and opening them 2 seconds. With 8 sounds of 30 minutes, each takes 10 to 22 seconds, and **Record** waits for a save.
- **1000 edits** on one track at most: then the edit buttons are disabled. *Save this sound* starts again from 0.

## Acceptance criteria

**Test** = automated · **Phone CI** = Android jobs · **Phone**, **PC** = by hand, by the PO. The criteria of [005](005-mix.md#acceptance-criteria) still hold, but AC15 and AC29, replaced here by AC10, AC11 and AC5.

- **AC1** (Phone CI)**:** Without a project or unsaved work, the first screen of the Edit tab and the whole Record tab are identical to today's screenshots.
- **AC2** (Test)**:** One tap on a recording opens it; trimming, exporting and closing it creates no project and asks nothing.
- **AC3** (Test)**:** After **Save**, closing and opening, tracks, order, starts, levels, mutes and edits are equal, and an export gives the same file, byte for byte, as before closing.
- **AC4** (Test)**:** The project's copies are identical to the recordings, byte for byte. A recording used by three tracks before the first save is copied once. No use of a project changes a recording.
- **AC5** (Test)**:** After a save, the recordings of the tracks shown can be renamed and deleted; the project still plays, and **Undo** still goes back to the first step. Before it, and until the window closes for a track removed before the save, their menu says "Open in the Edit tab".
- **AC6** (Test)**:** The proposed name is the first track's, free among the projects. A forbidden, used or reserved name cannot be saved, and says why, on the phone and the PC.
- **AC7** (Test)**:** In a project, **Save** is enabled exactly when the tracks differ from the last save, also after **Undo**.
- **AC8** (Test)**:** **Save as…** leaves the first project as last saved, and the two share no file.
- **AC9** (Phone CI)**:** At 360 dp and normal text size, the bar with **⋮** is on one line, nothing is cut off, and the large view has the height that 005 AC6 asks.
- **AC10** (Test)**:** Closing and **⋮ > Edit** follow the [table](#closing-and-opening-something-else). Work is lost only after **Don't save** or **Discard**. A failed save or a cancelled name leaves the window open.
- **AC11** (Test)**:** The questions, the name being typed and the choice of *Save this sound* survive a rotation. A take closes the questions and loses nothing.
- **AC12** (Test)**:** If the app is ended 2 seconds after any change, the next start offers the work, and **Continue** gives equal tracks, in the same project, marked as not saved.
- **AC13** (Test)**:** Nothing is offered after a save, **Don't save**, **Discard**, or closing the app with nothing to lose.
- **AC14** (Test)**:** While unsaved work waits, opening a recording, a project or an import asks. **Cancel** keeps everything. The recordings it needs, and its project, cannot be renamed or deleted in the app.
- **AC15** (Test)**:** The app is ended at each step of a save, first or later, with new sounds and after a Replace: the project always opens as before or as after, never in between, and no partial file is left after the next start.
- **AC16** (Test)**:** With the disk full, **Save**, **Save as…** and **Save this sound…** show the message; the last save opens, the window is unchanged, and a new try works once there is space.
- **AC17** (Test)**:** After one Replace or copy, the export of everything has the same length and starts. Its samples are identical if that track is at 0 dB and at the rate of the mix, but for 1 step of 24 bits where another track is heard at the same time as a fade or a cut's joint (measured in 006-06). Otherwise they differ by at most 4 steps of 24 bits (-126 dB, not audible). The track has no edits left. Its start, level and mute are the same.
- **AC18** (Test)**:** Replace changes only the project's sound. It is disabled if another track uses that sound. **Save a copy** leaves the former sound in the project, and other tracks unchanged.
- **AC19** (Test)**:** **Undo** after a Replace or a copy brings back the edits and the former sound, also after more changes. After closing, a replaced sound no longer takes space.
- **AC20** (Test)**:** *Save this sound* is disabled with nothing to write (no edit, no autotune that changes the sound) and before the first save, and says why in the second case. A sound above the maximum is refused with its message, and nothing changes.
- **AC21** (Test)**:** The picker shows the project's sounds, used or not, above the recordings, and adds from both at once. Without a project it is that of 005.
- **AC22** (Test)**:** *Remove unused sounds* names them, says the space freed, and removes only those. The project then opens the same.
- **AC23** (Test)**:** Rename and Delete work on a project. Delete names the sounds, removes them and no recording, and removes the folder if nothing else is in it. A sound, a text and a folder that the user put there are unchanged after any use of the app. Damaged or newer: *Delete* is disabled on the PC, and removes everything on the phone. A file that the user put where a sound was missing also stays, and a delete that was interrupted never takes a file that was not there when the question was asked.
- **AC24** (Test)**:** With a sound missing or damaged, the project opens with that track flat. **Save** then works and names the sound; after it, and with the file back, the track is complete again.
- **AC25** (Test)**:** A damaged project file offers its sounds. One from a newer version is refused with its message. Neither file is changed by that. **Save** then makes a new project with copies of all the sounds, and the damaged folder stays the same, byte for byte. In the list, both show only their size.
- **AC26** (Test)**:** The list shows the three projects saved last, **Show all** the others, with tracks and size. The size is that of the project's own files, unused sounds included, and not of files that the user added.
- **AC27** (Test, PC)**:** A project folder copied to another recordings folder opens there. **Show in folder** opens the project's folder.
- **AC28** (Test)**:** During a take nothing here can be changed. **Record** during a save gives the complete save and the take. A save of more than 300 MB shows its percentage.
- **AC29** (Phone CI)**:** New screenshots at 360 × 640 and 640 × 360: projects, unsaved work, the bar with changes, the menus, each dialog, the picker with two headings, large text.
- **AC30** (Test)**:** Every control has its spoken label. The screens are written once, in the shared sources. Every handled error writes a log line, never with a name or a path.
- **AC31** (Phone, PC)**:** Save a project of 4 tracks, swipe the app away or close the window, and open it again. Change something, end the app from the system, and **Continue**.

## Four choices that need you

| # | Question | Recommended, and drawn here | Alternative |
|---|---|---|---|
| A | Where do new takes go? | **Always to the recordings**, one list outside projects. You bring them in with **Add a track**, and may then delete them from the list | Into the open project. The Record tab must then show where each take goes, and that list becomes grouped by project: two or three tasks more |
| B | You edit a sound that several tracks use, a loop for example, and want to replace it | **Not allowed: save a copy.** No other track changes without you seeing it. To change every repeat, edit each | The tracks without edits of their own follow: the usual loop, one repeat edited and the others not. They then play differently (the cut, the fades, a new length), so the dialog says how many change. Little extra work |
| C | Backup or sharing of a whole project from the phone | **Later**, as its own small feature. Until then, a lost phone or an uninstall loses the projects | Now: "Share" makes one zip file, and **Browse…** opens it. About two tasks more |
| D | **Save** is the main button, **Export** goes to **⋮** | **Yes.** To trim one recording and get a file is then one tap longer than today | **Export** stays the button as long as there is no project, and **Save** is in **⋮**: easy to miss, for what protects your work |

## Other choices made for the PO

| # | Choice | Alternative | Consequence |
|---|---|---|---|
| 1 | A project begins at the first **Save** | Create it first | Trimming one recording stays one tap |
| 2 | Named after its first track | "Project 1", or the date | Recognizable without typing |
| 3 | Copies are made by **Save** | When a track is added | Nothing to clean up if you do not save; the first save is longer |
| 4 | One safety copy, offered in the Edit tab | Several, or a message at the start of the app | One more question when you open something else instead |
| 5 | Closing the app asks nothing | "Save?" on the PC | The same on both; the work is offered back |
| 6 | *Save this sound* also saves the project | A separate step to confirm with **Save** | Other changes are saved with it; **Undo** still works |
| 7 | *Save a copy* is chosen first | *Replace* first | One more tap to replace, and no loss by accident |
| 8 | Level, start and mute are not built into the sound | Build the level in | What you hear stays the same, and the level can still be changed |
| 9 | Unused sounds stay until you remove them | Delete them at each save | Nothing disappears by itself; it takes space, which is shown |
| 10 | Projects and recordings in one list, three projects first | Two tabs or a switch | Recordings stay one tap away |
| 11 | On the PC, projects are visible folders | Hidden in the app's data | You can copy them as a backup; changing files by hand can break one |
| 12 | A damaged project offers its sounds | Only a message | On the phone the sounds would be out of reach. They open as new work, without a project |

## Not in this version

- Backup, sharing or moving a project from the phone (choice C). Takes recorded into a project (choice A). Folders for the recordings themselves.
- *Duplicate* in the list: open the project, then **Save as…**. Renaming a sound inside a project. Moving a sound from one project to another: export it.
- Undo after closing, Redo, former versions of a project, notes, saving by itself without **Save**.
- Opening a project from anywhere on the PC's disk: it must be in the `Projects` folder.

## Answers to the objections of ADR 0015

| # | Objection | Answer |
|---|---|---|
| 1 | A recording whose track was removed before the save stays locked | Accepted: [Save](#save), AC5 |
| 2 | Up to 3 steps of 24 bits after *Save this sound* | Accepted, with 4 as the limit: AC17 |
| 3 | A float file above the maximum | Accepted, with the text proposed: [Save this sound](#save-this-sound), AC20 |
| 4 | Delete leaves the user's files; in a damaged project it takes every `.wav` | First half accepted. **Second half refused:** the app never deletes a file that it cannot prove is its own. [Counter-proposal](#rename-delete-share): disabled on the PC, everything on the phone; the question names the sounds. AC23 |
| 5 | "Saving… 40 %" above 300 MB | Accepted, on the second line: AC28 |
| 6 | A text for names reserved by Windows | Accepted, reworded to say what to do: AC6 |
| 7 | A damaged or newer project shows only its size | Accepted: AC25 |
| 8 | Save with a missing sound works and says so | Accepted: AC24 |
| 9 | Opening the sounds of a damaged project must not take over its files (from the PM) | Accepted: they open as new work, and **Save** makes a new project. AC25 |

The tasks are those of the ADR.

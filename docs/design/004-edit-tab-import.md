# 004-edit-tab-import: An Edit tab, with import

- **Status:** Approved by the PO on 2026-12-24, with their changes. Same pull request as 003
- **ADRs:** [0010: the tab and the import](../adr/0010-edit-tab-import.md)
- **Partly replaced by [005](005-mix.md), second round:** several sounds can be open, as tracks. Replaced here: *The tab*, *Edit in the Record tab* when tracks are open, the name *Import a sound* (now **Browse…**, also in the
  picker of **Add a track**), and what opens after an import. Still right: the six tabs, the takes, and the import with its formats, limits and messages. [Which criteria still hold](005-mix.md#acceptance-criteria)

## Goal

Editing has its own place. There, the user opens one of their recordings, or brings in a sound made elsewhere: a song, a voice
memo, a take from another recorder.

**The original is never changed**, as in [003](003-waveform-editing.md): neither the recording nor the imported file. The editor itself
stays as 003 describes it. This document only says what is around it.

## Main path

1. Open the **Edit** tab. It shows **Import a sound** and the recordings, newest first.
2. Tap a recording. The editor opens, in this tab. From the **Record** tab, **⋮ > Edit** does the same in one go.
3. Or tap **Import a sound** and choose a file in the system's file picker. A few seconds later, the editor opens with it.
4. Edit, then **Save**. The tab's first screen is back, with "guitar_E2 edited" at the top. It is in the **Record** tab too.

## Screens

Sixth tab, after Record, with a pencil: Tuner · Spectrum · Record · **Edit** · Piano · Settings.

### Portrait

```
 Nothing open                        Importing
┌──────────────────────────────┐    ┌──────────────────────────────┐
│      ( Import a sound )      │    │ Importing sax solo…          │
│ WAV, MP3 or FLAC,            │    │ [██████████░░░░░░░░░░░░░░░]  │
│ up to 31 minutes. A mono copy│    │          ( Cancel )          │
│ is added to your recordings. │    │                              │
│──────────────────────────────│    │──────────────────────────────│
│ Recordings: tap one to edit  │    │ Recordings: tap one to edit  │
│ 2026-12-22 14.30.05          │    │ 2026-12-22 14.30.05  (dimmed)│
│ 0:42 · 6.0 MB                │    │ 0:42 · 6.0 MB                │
│ guitar_E2                    │    │ guitar_E2            (dimmed)│
│ 0:03 · 0.4 MB                │    │ 0:03 · 0.4 MB                │
│                              │    │                              │
│ Play, rename or delete them  │    │ Play, rename or delete them  │
│ in the Record tab.           │    │ in the Record tab.           │
│──────────────────────────────│    │──────────────────────────────│
│ Tun. Spec. Rec. Edit Pia. ⚙  │    │ Tun. Spec. Rec. Edit Pia. ⚙  │
└──────────────────────────────┘    └──────────────────────────────┘
   (the names of the tabs are only short here)
```

Only the list scrolls. In portrait the import area takes at most half of the height of the tab and scrolls inside when it
needs more (very large text); the list keeps the rest.

With a sound open, the tab shows the editor of [003](003-waveform-editing.md#screens), unchanged.

### Landscape, and a wide window on the PC

```
┌────┬───────────────────────────┬────────────────────────────────┐
│Tun.│                           │ Recordings: tap one to edit    │
│Spe.│     ( Import a sound )    │ 2026-12-22 14.30.05       0:42 │
│Rec.│  WAV, MP3 or FLAC, up to  │ guitar_E2                 0:03 │
│Edit│  31 minutes. A mono...    │ sax solo                  3:10 │
│Pia.│                           │ Play, rename or delete them    │
│Set.│                           │ in the Record tab.             │
└────┴───────────────────────────┴────────────────────────────────┘
```

A narrow window on the PC uses the portrait layout.

### Six tabs

| Where | Do six fit? |
|---|---|
| Portrait, 411 dp wide | Yes, with the names at their full size |
| Portrait, 360 dp wide | Yes. All the names become about 5% smaller, by the existing rule: one size for all, never cut |
| Portrait, text at 200% | Yes, if the names may shrink a little below half of their size, today's limit. The new limit is 10 dp, close to their size with normal text |
| Landscape, 360 dp high | **Not as the rail is today:** it needs 364 dp, and the phone's status bar takes about 24 more. The six tabs stand closer together, 48 to 56 dp each, all visible, without scrolling. There, and only there, their names stay at 12 dp and do not grow with the text size |

The rail was tried with a stand-in version of the UI library; the new screenshots must confirm both. **A seventh tab will not
fit.** When the next tool (mix, unmix or autotune) comes, a hamburger menu that selects a group of features is possible. It is not designed here.

### Existing screens that change

| Screen | Change |
|---|---|
| All tabs | The bar or the rail has a sixth tab. In low landscape windows, the tabs of the rail are closer together |
| **⋮** menu in the Record tab | **Edit** stays first. It now [switches to the Edit tab](#edit-in-the-record-tab). It is disabled during an import or a save. For the recording open in the editor, *Rename* and *Delete* are disabled, under the line "Open in the Edit tab" |
| Record tab | Never shows the editor any more |

Of the 64 phone screenshots on the branch, all change by the bar or the rail, except the three that do not show it: `settings_about_help`,
`settings_about_status` and `settings_about_status_running`. Next to the bar or the rail, nothing changes in any of them, `record_menu_portrait` and
`record_menu_landscape` included.

## Behavior

### The tab

- One sound is open at a time. The tab shows either its first screen or the editor.
- **←**, the phone's back and **Discard** lead to the first screen, by the rules of [003](003-waveform-editing.md#leaving). So does **Save**. One exception: **Discard** after
  [**⋮ > Edit**](#edit-in-the-record-tab) opens the requested recording.
- No sound replaces unsaved edits without a question.
- The first screen does not play. To hear a recording before editing it, open it and tap **▶**.
- The microphone is off in this tab, and its banner does not show. A notice, such as "Recording stopped early", does.
- Changing tab keeps everything, as in 003. Rotating and resizing too, an import in progress included.

### Edit in the Record tab

**⋮ > Edit** switches to the Edit tab and opens that recording there.

| What the Edit tab holds | What happens |
|---|---|
| Nothing, or a sound without edits to save | The recording opens |
| This recording already | Only the tab changes. Edits, selection and zoom are as they were |
| Another sound with unsaved edits, or an edit being worked out | The Edit tab shows the open sound and the existing question, "Discard the changes to *name*?", with the name of the open sound. **Discard** opens the requested recording. **Cancel** stays on the open sound, and the request is forgotten |
| An import or a save in progress | **Edit** is disabled in the menu |

During a take, **⋮** is disabled, as before.

### Takes while a sound is open

The editor can now stay open while the user is in the Record tab. These rules keep the edits and the takes safe:

| Case | What happens |
|---|---|
| A take starts while a sound is open | Allowed. The edits stay. Until the take is saved, the editor can be looked at but its controls are disabled, and its second line says "Stop recording to edit." |
| A take is running, nothing open | The first screen is dimmed: "Stop recording to edit." |
| **Record** is tapped during an import | The import stops, the take starts. The first screen then says "The import stopped because a recording started." The file can be imported again. If the import was just ending, in its last milliseconds, it is kept, complete, and no message shows |
| **Record** is tapped during a save, an edit or an undo | That ends first, under a second for 2 minutes. The button reads **Starting…** meanwhile |
| A recording that is open in the editor | It plays, can be shared (PC: shown in its folder), and its **Edit** works. It cannot be renamed or deleted |

During a take, the strip with **Stop** shows above the Edit tab, as above every other. The phone's back does nothing while the editor waits for
the take: leaving the app would end it.

### Import

- **Import a sound** opens the system's file picker. On the phone it shows every file, because a filter could hide a valid sound whose
  source describes it badly; on the PC, those ending in .wav, .mp3 and .flac. The file can come from anywhere the
  picker reaches: the phone's or the PC's storage, a USB key, a cloud app such as Google Drive. No permission is asked. Closing the picker without a choice changes nothing.
- **What is kept: a copy, among the recordings**, as a 24-bit mono WAV. It is in the lists of both tabs, with its own length and size, and can be
  renamed, shared and deleted like a take. The file it comes from is not needed any more.
- **The editor opens at once** with the copy. If the user went to another tab meanwhile, they stay there, and find it open in the Edit tab. One exception: [a part is missing](#a-part-is-missing).
- **←** without edits keeps the copy. An unwanted one is deleted in the Record tab.
- **Name:** the file's name without its ending. Characters that a name cannot have become "-", dots at both ends are removed, and it is cut to 60
  characters. If taken, " (2)", " (3)"... is added. Without a usable name: "Imported sound".

**Formats, the same on the phone and the PC:** WAV (16-bit, 24-bit or 32-bit float), MP3 and FLAC. More can be added later without changing the
screens, except the names in two texts.

- **Stereo becomes mono**, like the whole app: the average of the channels, so it can never be too loud.
  **Honest limits:** what is only on one side becomes half as strong. A sound that is opposite on the two sides, as in some wide effects, gets
  weaker or disappears.
- The sample rate stays that of the file, from 8 to 192 kHz. A mono 16-bit or 24-bit WAV keeps its samples exactly.
- An MP3 has lost some sound when it was made. The import cannot bring it back. Peaks that decode
  above the maximum are cut at the maximum.
- **Size:** 8.6 MB per minute at 48 kHz, so a 5 MB song takes about 35 MB. On the phone, the import also needs
  room for a temporary copy of the file, and stops if less than 50 MB would stay free while it makes that copy.

### Progress, cancel, errors

- "Importing *name*…" with a bar, or "Importing…" until the name is known. While the phone copies the file, or if the length is not known, the bar
  moves without showing how much is left.
- The screen stays on during an import.
- **Time:** aim, under 10 seconds for a 4-minute song. An MP3 took 0.4 seconds on a computer; nothing was measured on a phone. A file from the internet, such as Google Drive, is downloaded first.
- **Cancel** gives the first screen back at once. Nothing is added.
- Another tab, a call: the import goes on.
- Home or the power button: it goes on. Android may pause it until the user returns, or stop the app. PC window closed: it is given up, without a question.
  In both cases, nothing half-imported is ever in the list, and no notice shows at the next start.

Errors show in red under **Import a sound**, until the next import or the opening of a recording. Nothing is added to the list.

| Problem | Text |
|---|---|
| Unknown format, protected, damaged with less than 90% of its length readable, without sound, shorter than 0.05 seconds, or no longer readable | This file cannot be imported. Choose a WAV, MP3 or FLAC sound. |
| Longer than 31 minutes | This sound is too long. The limit is 31 minutes. |
| Phone or disk full | Could not be saved. Check the free space. |

A sound that is too long is refused, not cut: the user would not notice what is missing.

### A part is missing

A damaged file, or a download that was interrupted, may give less sound than it states. **The user is always told, when the app can know it.**

| Sound that could be read | What happens |
|---|---|
| All of it, or at most 0.5 seconds less than stated | A normal import. Such small differences are ordinary in MP3 |
| At least 90%, but more than 0.5 seconds are missing | The copy is kept, first in the list, but **the editor does not open**. In the place of the errors: "Only a part of this file could be read: 3:54.20 of 4:00.00. It is in your recordings." A tap on it opens it |
| Less than 90% | Refused: "This file cannot be imported. ..." |

This holds for the three formats, a WAV cut short included. The first row that fits counts: a sound under 5 seconds may miss 0.5 seconds
without a message. A WAV that states a length of 0 is refused.

**Honest limits:** some files do not state their length, such as some MP3s, or a WAV whose recorder crashed. If such a file is cut short, the app cannot
know it and says nothing. Neither does it see a damaged place that keeps the length right: it is heard as a click, noise or silence.

A stereo WAV that the user puts in the PC's folder themselves still says "This recording cannot be edited." Importing it makes a mono copy that can.

### Spoken labels

| Element | Label |
|---|---|
| A row of the first screen | Edit *name*, then its length |
| Progress bar | Importing *name*, 40 percent. Without the percentage when it is not known |
| **←** in the editor | Back to the recordings (existing) |

## New texts

Import a sound · WAV, MP3 or FLAC, up to 31 minutes. A mono copy is added to your recordings. · Recordings: tap one to edit · Play, rename
or delete them in the Record tab. · Importing *name*… · Importing… · Only a part of this file could be read: *a* of *b*. It is in your recordings. · Stop recording to edit. · The import stopped because a recording started. · Open in the Edit
tab · Imported sound (a name) · the first two errors above. *Edit*, *Cancel*, "No recordings yet." and "Could not be saved. Check the free
space." exist.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | **Import a sound**, "No recordings yet." | Import |
| Nothing open | **Import a sound**, the list | Import, open |
| Importing | Name, bar, **Cancel**. List dimmed | Cancel, change tab, record (stops the import) |
| Import failed | The reason, in red | Import again, open |
| Part of the file missing | What could be read, in red. The copy in the list | Open it, import again |
| A sound is open | The editor, with [its states](003-waveform-editing.md#states) | As in 003 |
| Another recording is requested, with unsaved edits | "Discard the changes to *name*?" over the open sound | Discard, Cancel |
| A take is running | "Stop recording to edit." and the strip with **Stop** | Stop, change tab |
| Permission refused | Nothing: no permission is needed | Everything |
| Interrupted (call, app in background) | The import goes on, at the latest on return, or is gone without a trace if Android stopped the app | Import again |

## Acceptance criteria

How each is checked: **Test** = automated · **Phone CI** = Android jobs · **Phone** and **PC** = by hand, by the PO. The criteria of
[003](003-waveform-editing.md#acceptance-criteria) still hold, except its AC1 and AC2 (replaced by AC1, AC6, AC7, AC11 and AC30 to AC32 here). In its AC5, AC8 and
AC27, "the list" is now the first screen of the Edit tab.

**Tabs**

- **AC1** (Phone CI)**:** Of the 64 phone screenshots, the three `settings_about_*` are identical. In all others, what is next to the bar or the rail is
  identical to the pixel to the branch before this feature, `record_menu_portrait` and `record_menu_landscape` included,
  except `editor_large_text_small_landscape`, 4.5 dp wider because the names of the tight rail do not grow.
- **AC2** (Phone CI)**:** At 360 × 640, the six names are on one line and not cut, at normal size, 150% and 200%. Their type size is at least 10 dp.
- **AC3** (Phone CI)**:** At 640 × 360 with a status bar of 24 dp, at normal size and 150%, the six tabs are entirely visible without scrolling, with their
  names, and each is at least 48 dp high. A window of 640 × 336 without a bar gives the same room and may replace it in the test.
- **AC4** (Test)**:** On the PC, the six tabs and the controls of the first screen are displayed at 1000 × 640 and 360 × 480.
- **AC5** (Test)**:** On the Edit tab the microphone is off and its banner does not show, with and without a sound open.

**Opening**

- **AC6** (Test)**:** The first screen lists the same recordings as the Record tab, in the same order. A tap opens the editor. **←**, the phone's back,
  **Discard** and **Save** return to the first screen. After **Save**, the new recording is first in both lists.
- **AC7** (Test)**:** The Record tab never shows the editor, and its **⋮** menu has **Edit** first. **Edit** switches to the Edit tab and opens that
  recording if nothing is open, or if the open sound has no edits to save.
- **AC30** (Test)**:** **Edit** on the recording that is already open only changes the tab: edits, undo steps, selection, cursor and zoom are the same, and no question shows.
- **AC31** (Test)**:** **Edit** with unsaved edits in another sound, or an edit being worked out, shows the question in the Edit tab, with the name of the open sound. **Discard** opens the requested
  recording. **Cancel** changes nothing in the open sound; a later **←** and **Discard** then lead to the first screen. The question and the request survive a rotation.
- **AC32** (Test)**:** During an import or a save, **Edit** is disabled in the menu. During a take, **⋮** is.
- **AC8** (Test)**:** The recording open in the editor cannot be renamed or deleted in the Record tab, and its menu says "Open in the Edit tab". Its **Edit** and
  *Share* still work. Once it is closed, it can be renamed and deleted again.
- **AC9** (Test)**:** Playing in the Record tab with a sound open in the editor changes neither its edits, its undo steps nor its selection. Back in the
  Edit tab, playback is paused, and **▶** plays the edited sound.

**Takes**

- **AC10** (Test)**:** With unsaved edits, a take can be started, stopped and saved. The edits, undo steps, selection and zoom are then as before.
- **AC11** (Test)**:** From the tap on **Record** until the take is saved, nothing can be opened, imported, edited, played or saved in the Edit tab, and it says "Stop
  recording to edit." The phone's back does not close the app or the editor there.
- **AC12** (Test)**:** **Record** during an import starts the take, adds nothing of the import, leaves no partial file, and the message shows. Exception:
  during the final rename, the complete copy is kept, without the message, and the take starts too.
- **AC13** (Test)**:** **Record** during a save gives both: the saved recording and the take.

**Import**

- **AC14** (Test)**:** WAV, MP3 and FLAC are each imported from a small test file, on the phone and on the PC. The result is a 24-bit mono WAV with the file's sample
  rate, and its length is right within 0.1 seconds. A 440 Hz tone is still at 440 Hz, within 1 cent.
- **AC15** (Test)**:** A mono 16-bit or 24-bit WAV gives identical samples. A stereo one gives the average of the two channels, within one step of 24-bit.
- **AC16** (Test)**:** After a complete import the editor is open on the copy, and the copy is first in both lists. The source file is identical, byte for byte.
- **AC17** (Test)**:** Names follow the rules above: forbidden characters, dots, 60 characters, no name, name taken ignoring case.
- **AC18** (Test)**:** Each problem of the table shows its text, adds nothing to the list and leaves no partial file. The text stays until the next import or the opening of a recording. Another
  import then works.
- **AC19** (Test)**:** **Cancel** shows the first screen again within 1 second, even if the app that gives the file does not answer. Nothing is added, and no
  partial file is left among the recordings. A temporary copy outside them is gone at the latest at the next start. Another import can start at once.
- **AC20** (Test)**:** An import goes on when the tab changes, the phone rotates or the PC window is resized. The user stays in their tab.
- **AC21** (Test)**:** If the app is killed or the PC window closed during an import, the next start shows neither the partial file nor a notice, and the partial
  file is gone.
- **AC22** (Test)**:** Importing a 30-minute file needs no memory in proportion to its length.
- **AC23** (Phone, PC)**:** A 4-minute stereo MP3 stored on the device is imported within 10 seconds.
- **AC24** (Phone, PC)**:** The picker opens, shows WAV, MP3 and FLAC files, and closing it changes nothing. A file is imported from the device's storage, from
  a USB key, and on the phone from Google Drive.
- **AC25** (Test)**:** Every handled error writes a log line, never with the name or the path of a file.
- **AC28** (Test)**:** In each format, a file that gives less than 90% of its stated length is refused. With at least 90% but more than 0.5 seconds missing, the
  copy is first in both lists, the editor stays closed, and the message shows both lengths. With at most 0.5 seconds missing, the editor opens without a message.
- **AC29** (Test)**:** The screen does not time out during an import.

**Display**

- **AC26** (Phone CI)**:** New screenshots show the first screen at 360 × 640 and 640 × 360: with recordings, empty, importing, failed, partly read, during a take, and
  with large text. One shows the menu of the recording that is open, one the menu during an import. Nothing is cut off, and the list keeps at least one full row.
- **AC27** (Test)**:** Every control has its spoken label. The screens are written once, in the shared sources; only the file
  picker has a version per platform.

## Choices

The PO approved them on 2026-12-24. Numbers 2, 3, 9 and 11 are their own decisions.

| # | Choice | Instead of |
|---|---|---|
| 1 | "Sound register" is understood as the recordings made in the app | A recorder inside the Edit tab |
| 2 | Six tabs, Edit after Record. Later, perhaps a hamburger menu for a group of features | A new navigation now |
| 3 | "⋮ > Edit" stays in the Record tab and opens the recording in the Edit tab | Removing it |
| 4 | An import is a copy among the recordings, there at once | A sound that exists only once it is saved |
| 5 | The editor opens after an import, without a question | A preview, or a name to choose |
| 6 | Stereo becomes mono by averaging | Choosing left or right |
| 7 | More than 31 minutes is refused | Keeping the first 31 minutes |
| 8 | A take stops an import, and the editor waits during a take | Both at the same time |
| 9 | WAV, MP3 and FLAC, on the phone and the PC | M4A and OGG, now in the backlog |
| 10 | A file with a small part missing is kept, with a message, and the editor stays closed | Refusing it, or opening it as if it were complete |
| 11 | One file at a time, chosen in the system's picker | "Share to MuffledDuck", drag and drop, several files |

## Technical limits

- The phone's picker also shows files that are not sounds. Choosing one shows the error text.
- An app that keeps its sounds to itself does not appear in the picker. There, first save or share the sound to the phone's files, then import it.
- The time of an import on the phone was not measured.
- After **Cancel**, if a cloud app does not answer, a temporary copy may stay on the phone until it does, or until the next start of the app.
- Some other formats may work too, such as AIFF. They are not promised, so the texts do not name them.
- In a window less than 316 dp high in landscape, such as a split screen, the last tab is cut. With five tabs, that was below 308.

## Not in this version

- In the [backlog](../PRODUCT.md#backlog): "Share to MuffledDuck" from other phone apps, and the formats M4A and OGG.
- "Open with" on the phone, drag and drop on the PC, several files at once.
- Stereo editing, the sound of a video, AIFF, WMA, links to the internet, export to MP3 or another format.
- A mark that tells an imported sound from a take, folders, search.
- Playing, renaming or deleting in the first screen of the Edit tab.

## Open questions for the PO

None.

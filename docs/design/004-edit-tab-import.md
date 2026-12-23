# 004-edit-tab-import: An Edit tab, with import

- **Status:** Draft, to be checked against the ADR. PO review with 003, in the same pull request
- **ADRs:** to be written

## Goal

Editing has its own place. There, the user opens one of their recordings, or brings in a sound made elsewhere: a song, a voice
memo, a take from another recorder.

**The original is never changed**, as in [003](003-waveform-editing.md): neither the recording nor the imported file. The editor itself
stays as 003 describes it. This document only says what is around it.

## Main path

1. Open the **Edit** tab. It shows **Import a sound** and the recordings, newest first.
2. Tap a recording. The editor opens, in this tab.
3. Or tap **Import a sound** and choose a file in the system's file picker. A few seconds later, the editor opens with it.
4. Edit, then **Save**. The tab's first screen is back, with "guitar_E2 edited" at the top. It is in the **Record** tab too.

## Screens

Sixth tab, after Record, with a pencil: Tuner · Spectrum · Record · **Edit** · Piano · Settings.

### Portrait

```
 Nothing open                        Importing
┌──────────────────────────────┐    ┌──────────────────────────────┐
│      ( Import a sound )      │    │ Importing sax solo…          │
│ WAV, MP3, M4A, FLAC or OGG,  │    │ [██████████░░░░░░░░░░░░░░░]  │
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

Only the list scrolls. With a sound open, the tab shows the editor of [003](003-waveform-editing.md#screens), unchanged.

### Landscape, and a wide window on the PC

```
┌────┬───────────────────────────┬────────────────────────────────┐
│Tun.│                           │ Recordings: tap one to edit    │
│Spe.│     ( Import a sound )    │ 2026-12-22 14.30.05       0:42 │
│Rec.│  WAV, MP3, M4A, FLAC or   │ guitar_E2                 0:03 │
│Edit│  OGG, up to 31 minutes... │ sax solo                  3:10 │
│Pia.│                           │ Play, rename or delete them    │
│Set.│                           │ in the Record tab.             │
└────┴───────────────────────────┴────────────────────────────────┘
```

A narrow window on the PC uses the portrait layout. On the PC the text says "WAV, MP3 or FLAC".

### Six tabs

| Where | Do six fit? |
|---|---|
| Portrait, 411 dp wide | Yes, with the names at their full size |
| Portrait, 360 dp wide | Yes. All the names become about 5% smaller, by the existing rule: one size for all, never cut |
| Portrait, text at 200% | Only if the names may shrink a little below half of their size, today's limit. They are then still about as large as with normal text |
| Landscape, 360 dp high | **Not as the rail is today:** it needs 364 dp, and the phone's status bar takes about 24 more. The six tabs must stand closer together, all visible, without scrolling |

These are calculations, to be confirmed by the new screenshots. A "More" entry was rejected: it hides a tool behind a second tap. **A seventh
tab will not fit.** The next tool (mix, unmix or autotune) must bring another navigation.

### Existing screens that change

| Screen | Change |
|---|---|
| All tabs | The bar or the rail has a sixth tab. In low landscape windows, the tabs of the rail are closer together |
| **⋮** menu in the Record tab | **Edit**, added by 003, is removed. For the recording open in the editor, *Rename* and *Delete* are disabled, under the line "Open in the Edit tab" |
| Record tab | Never shows the editor any more |

Of the 64 phone screenshots on the branch, all change by the bar or the rail, except the three that do not show it: `settings_about_help`,
`settings_about_status` and `settings_about_status_running`. Next to the bar or the rail, only `record_menu_portrait` and
`record_menu_landscape` change: they are again as before 003.

## Behavior

### The tab

- One sound is open at a time. The tab shows either its first screen or the editor.
- **←**, the phone's back and **Discard** lead to the first screen, by the rules of [003](003-waveform-editing.md#leaving). So does **Save**.
- To open another sound, first leave the one that is open: no sound can replace unsaved edits by accident.
- **No "⋮ > Edit" in the Record tab.** The tab needs two taps too (**Edit**, then the recording, first in the list after a take).
- The first screen does not play. To hear a recording before editing it, open it and tap **▶**.
- The microphone is off in this tab, and its banner does not show. A notice, such as "Recording stopped early", does.
- Changing tab keeps everything, as in 003. Rotating and resizing too, an import in progress included.

### With the Record tab

The editor can now stay open while the user is in the Record tab. These rules keep the edits and the takes safe:

| Case | What happens |
|---|---|
| A take starts while a sound is open | Allowed. The edits stay. Until the take is saved, the editor can be looked at but its controls are disabled, and its second line says "Stop recording to edit." |
| A take is running, nothing open | The first screen is dimmed: "Stop recording to edit." |
| **Record** is tapped during an import | The import stops, the take starts. The first screen then says "The import stopped because a recording started." The file can be imported again |
| **Record** is tapped during a save | The save ends first, under a second for 2 minutes. The button reads **Starting…** meanwhile |
| A recording that is open in the editor | It plays and can be shared (PC: shown in its folder) from the Record tab, but not renamed or deleted |

During a take, the strip with **Stop** shows above the Edit tab, as above every other. The phone's back does nothing while the editor waits for
the take: leaving the app would end it.

### Import

- **Import a sound** opens the system's file picker, limited to sound files. On the phone it also offers the places that other apps add to it, such
  as Google Drive. No permission is asked. Closing the picker without a choice changes nothing.
- **What is kept: a copy, among the recordings**, as a 24-bit mono WAV. It is in the lists of both tabs, with its own length and size, and can be
  renamed, shared and deleted like a take. The file it comes from is not needed any more.
- **The editor opens at once** with the copy. If the user went to another tab meanwhile, they stay there, and find it open in the Edit tab.
- **←** without edits keeps the copy. An unwanted one is deleted in the Record tab.
- **Name:** the file's name without its ending. Characters that a name cannot have become "-", dots at both ends are removed, and it is cut to 60
  characters. If taken, " (2)", " (3)"... is added. Without a usable name: "Imported sound".

| Format | Phone | PC |
|---|---|---|
| WAV, 16-bit, 24-bit or 32-bit float | Yes | Yes |
| MP3 | Yes | Yes |
| FLAC | Yes | Yes |
| M4A (AAC) | Yes | No: see [question 1](#open-questions-for-the-po) |
| OGG (Vorbis, Opus) | Yes | No |

- **Stereo becomes mono**, like the whole app: the average of the channels, so it can never be too loud.
  **Honest limits:** what is only on one side becomes half as strong. A sound that is opposite on the two sides, as in some wide effects, gets
  weaker or disappears.
- The sample rate stays that of the file, from 8 to 192 kHz. A mono 16-bit or 24-bit WAV keeps its samples exactly.
- MP3, M4A and OGG have lost some sound when they were made. The import cannot bring it back. Peaks that decode
  above the maximum are cut at the maximum.
- **Size:** 8.6 MB per minute at 48 kHz, so a 5 MB song takes about 35 MB.

### Progress, cancel, errors

- "Importing *name*…" with a bar. If the length is not known in advance, the bar moves without showing how much is left.
- **Time:** aim, under 10 seconds for a 4-minute song. Not measured yet. A file from the internet, such as Google Drive, is downloaded first.
- **Cancel** stops it within a second. Nothing is added.
- Another tab, a call: the import goes on.
- Home or the power button: it goes on, but Android may stop the app. PC window closed: it is given up, without a question.
  In both cases, nothing half-imported is ever in the list, and no notice shows at the next start.

Errors show in red under **Import a sound**, until the next tap in the tab or the next import. Nothing is added to the list.

| Problem | Text |
|---|---|
| Other format, damaged, protected, without sound, shorter than 0.05 seconds, or no longer readable | This file cannot be imported. Choose a WAV, MP3, M4A, FLAC or OGG sound. (PC: a WAV, MP3 or FLAC sound.) |
| Longer than 31 minutes | This sound is too long. The limit is 31 minutes. |
| Phone or disk full | Could not be saved. Check the free space. |

A sound that is too long is refused, not cut: the user would not notice what is missing.

A stereo WAV that the user puts in the PC's folder themselves still says "This recording cannot be edited." Importing it makes a mono copy that can.

### Spoken labels

| Element | Label |
|---|---|
| A row of the first screen | Edit *name*, then its length |
| Progress bar | Importing *name*, 40 percent |
| **←** in the editor | Back to the recordings (existing) |

## New texts

Import a sound · WAV, MP3, M4A, FLAC or OGG, up to 31 minutes. A mono copy is added to your recordings. · Recordings: tap one to edit · Play, rename
or delete them in the Record tab. · Importing *name*… · Stop recording to edit. · The import stopped because a recording started. · Open in the Edit
tab · Imported sound (a name) · the first two errors above. *Edit*, *Cancel*, "No recordings yet." and "Could not be saved. Check the free
space." exist.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | **Import a sound**, "No recordings yet." | Import |
| Nothing open | **Import a sound**, the list | Import, open |
| Importing | Name, bar, **Cancel**. List dimmed | Cancel, change tab, record (stops the import) |
| Import failed | The reason, in red | Import again, open |
| A sound is open | The editor, with [its states](003-waveform-editing.md#states) | As in 003 |
| A take is running | "Stop recording to edit." and the strip with **Stop** | Stop, change tab |
| Permission refused | Nothing: no permission is needed | Everything |
| Interrupted (call, app in background) | The import goes on, or is gone without a trace if Android stopped the app | Import again |

## Acceptance criteria

How each is checked: **Test** = automated · **Phone CI** = Android jobs · **Phone** and **PC** = by hand, by the PO. The criteria of
[003](003-waveform-editing.md#acceptance-criteria) still hold, except its AC1 and AC2 (replaced by AC1, AC6, AC7 and AC11 here). In its AC5, AC8 and
AC27, "the list" is now the first screen of the Edit tab.

**Tabs**

- **AC1** (Phone CI)**:** Of the 64 phone screenshots, the three `settings_about_*` are identical. In all others, what is next to the bar or the rail is
  identical to the pixel, except in `record_menu_portrait` and `record_menu_landscape`, where it is again as before 003.
- **AC2** (Phone CI)**:** At 360 × 640, the six names are on one line and not cut, at normal size, 150% and 200%. Their type size is at least 10 dp.
- **AC3** (Phone CI)**:** At 640 × 360 with a status bar of 24 dp, at normal size and 150%, the six tabs are entirely visible without scrolling, with their
  names, and each is at least 48 dp high.
- **AC4** (Test)**:** On the PC, the six tabs and the controls of the first screen are displayed at 1000 × 640 and 360 × 480.
- **AC5** (Test)**:** On the Edit tab the microphone is off and its banner does not show, with and without a sound open.

**Opening**

- **AC6** (Test)**:** The first screen lists the same recordings as the Record tab, in the same order. A tap opens the editor. **←**, the phone's back,
  **Discard** and **Save** return to the first screen. After **Save**, the new recording is first in both lists.
- **AC7** (Test)**:** The Record tab never shows the editor, and its **⋮** menu has no **Edit**.
- **AC8** (Test)**:** The recording open in the editor cannot be renamed or deleted in the Record tab, and its menu says "Open in the Edit tab". Once it is
  closed, it can.
- **AC9** (Test)**:** Playing in the Record tab with a sound open in the editor changes neither its edits, its undo steps nor its selection. Back in the
  Edit tab, playback is paused, and **▶** plays the edited sound.

**Takes**

- **AC10** (Test)**:** With unsaved edits, a take can be started, stopped and saved. The edits, undo steps, selection and zoom are then as before.
- **AC11** (Test)**:** From the tap on **Record** until the take is saved, nothing can be opened, imported, edited, played or saved in the Edit tab, and it says "Stop
  recording to edit." The phone's back does not close the app or the editor there.
- **AC12** (Test)**:** **Record** during an import starts the take, adds nothing of the import, leaves no partial file, and the message shows.
- **AC13** (Test)**:** **Record** during a save gives both: the saved recording and the take.

**Import**

- **AC14** (Test, Phone CI)**:** Each format marked "Yes" is imported from a small test file made for it. The result is a 24-bit mono WAV with the file's sample
  rate, and its length is right within 0.1 seconds. A 440 Hz tone is still at 440 Hz, within 1 cent.
- **AC15** (Test)**:** A mono 16-bit or 24-bit WAV gives identical samples. A stereo one gives the average of the two channels, within one step of 24-bit.
- **AC16** (Test)**:** After an import the editor is open on the copy, and the copy is first in both lists. The source file is identical, byte for byte.
- **AC17** (Test)**:** Names follow the rules above: forbidden characters, dots, 60 characters, no name, name taken ignoring case.
- **AC18** (Test)**:** Each problem of the table shows its text, adds nothing to the list and leaves no partial file. Another import then works.
- **AC19** (Test)**:** **Cancel** ends the import within 1 second, adds nothing and leaves no partial file.
- **AC20** (Test)**:** An import goes on when the tab changes, the phone rotates or the PC window is resized. The user stays in their tab.
- **AC21** (Test)**:** If the app is killed or the PC window closed during an import, the next start shows neither the partial file nor a notice, and the partial
  file is gone.
- **AC22** (Test)**:** Importing a 30-minute file needs no memory in proportion to its length.
- **AC23** (Phone, PC)**:** A 4-minute stereo MP3 stored on the device is imported within 10 seconds.
- **AC24** (Phone, PC)**:** The picker opens, shows sound files, and closing it changes nothing. On the phone, a file from Google Drive is imported.
- **AC25** (Test)**:** Every handled error writes a log line, never with the name or the path of a file.

**Display**

- **AC26** (Phone CI)**:** New screenshots show the first screen at 360 × 640 and 640 × 360: with recordings, empty, importing, failed, during a take, and
  with large text. One shows the menu of the recording that is open. Nothing is cut off, and the list keeps at least one full row.
- **AC27** (Test)**:** Every control has its spoken label. The screens are written once, in the shared sources; only the file picker, and the decoding
  if needed, have a version per platform.

## Choices made for the PO

Each is the simplest one found. All can be changed.

| # | Choice | Instead of |
|---|---|---|
| 1 | "Sound register" is understood as the recordings made in the app | A recorder inside the Edit tab |
| 2 | Six tabs, Edit after Record | A "More" entry, or Settings behind a ⚙ on each screen |
| 3 | "⋮ > Edit" is removed from the Record tab | A shortcut, with a question each time another sound is open with edits |
| 4 | An import is a copy among the recordings, there at once | A sound that exists only once it is saved |
| 5 | The editor opens after an import, without a question | A preview, or a name to choose |
| 6 | Stereo becomes mono by averaging | Choosing left or right |
| 7 | More than 31 minutes is refused | Keeping the first 31 minutes |
| 8 | A take stops an import, and the editor waits during a take | Both at the same time |
| 9 | On the PC, WAV, MP3 and FLAC only | M4A through Windows, OGG through one more library |
| 10 | One file at a time, chosen in the system's picker | "Share to MuffledDuck", drag and drop, several files |

## Technical limits

- On the phone, MP3, M4A, FLAC and OGG depend on what Android can decode. Rare variants may be refused, and not the same ones on every phone.
- The picker trusts what other apps say about their files: some sounds may be missing from it, and some files that it shows may be refused.
- An app that keeps its sounds to itself does not appear in the picker. There, first save or share the sound to the phone's files, then import it.
- The time of an import was not measured, neither on the phone nor on the PC.

## Not in this version

- "Share to MuffledDuck" and "Open with" on the phone, drag and drop on the PC, several files at once.
- Stereo editing, the sound of a video, AIFF, WMA, links to the internet, export to MP3 or another format.
- A mark that tells an imported sound from a take, folders, search.
- Playing, renaming or deleting in the first screen of the Edit tab.

## Open questions for the PO

None blocks the work: without an answer, the recommendation is built.

1. **M4A on the PC?** iPhone voice memos and the Windows recorder use it. Windows can decode it without a new library, but it takes code for Windows
   only. **Recommendation:** not now. The phone imports M4A.
2. **"Share to MuffledDuck" on the phone?** Some apps, such as messaging apps, only offer Share. **Recommendation:** not now, but first in line after this
   version. It must decide what happens when a sound is open or a take is running.
3. **Is "sound register" the app's recordings?** **Recommendation:** yes. If it meant recording from the Edit tab, the design changes.

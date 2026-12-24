# 003-waveform-editing: Waveform and simple editing

- **Status:** Ready for development, PO review at the end
- **ADRs:** [0008: the edits](../adr/0008-edit-library.md), [0009: the editor in the app](../adr/0009-editor-in-the-app.md)
- **Partly replaced by [004](004-edit-tab-import.md):** the PO wants editing in a tab of its own, with import. The editor stays as described here,
  but it opens in the **Edit** tab, and "the list" it returns to is that tab's first screen. Parts marked *(004)* are no longer right.
- **Partly replaced by [005](005-mix.md), second round:** the editor is now one window with several tracks. Replaced here: the screens, *The editor's place*, *Listening*, *Undo* (now for the
  whole window), *Save* (now **Export**) and *Leaving*. *Trim* no longer moves the sound to 0:00. Still right: the waveform, touch and mouse, the selection, and what each edit computes. [Which criteria still hold](005-mix.md#acceptance-criteria)

## Goal

After a take, a musician wants to remove the noise before and after the music, take out a mistake, and soften the start or the
end, without another app. They see the sound, so they find the place quickly, and hear the result before they save it.

**The original recording is never changed.** Saving always makes a new one.

The sketches and rules are the same on the phone and on the PC, unless said otherwise.

## Main path

1. *(004: or tap the recording in the **Edit** tab, where the editor now opens.)* In the **Record** tab, open **⋮** on a recording and choose **Edit**. The editor takes the place of the tab's content, with the
   whole waveform.
2. Drag across the music to select it. Move the two grips to adjust, zoom in to be precise.
3. Tap **▶** to hear the selection, then **Trim**. The noise before and after is gone.
4. Drag from a little before the end up to the end, then **Fade out**.
5. **▶** to listen. **Undo** if it is not right.
6. **Save**. The list comes back, with "guitar_E2 edited" at the top. "guitar_E2" is still there.

## Screens

### Portrait

```
 Just opened                         With a selection, zoomed in
┌──────────────────────────────┐    ┌──────────────────────────────┐
│ ←  guitar_E2          (Save) │    │ ←  guitar_E2          [Save] │
│ 0:00.00 / 0:42.10            │    │ 0:12.34 / 0:42.10            │
│ Drag on the waveform to      │    │ Selected 0:12.34 to 0:15.10  │
│ select a part.               │    │                              │
│ 0:00.00              0:42.10 │    │ 0:11.00              0:17.00 │
│ │        ▂                   │    │      ┃▒▒▒▒▒▒▒▒▒▒▒┃           │
│ │  ▂▅▇▅▃▂█▅▃▂▁  ▂▇▅▃▂▁       │    │ ▂▃▅▂▁┃▒█▆▅▃▂▇▅▃▒▒┃▂▁▁▂▅▃▂    │
│ │──████████████─███████──────│    │ █████┃███████████┃███████    │
│ │  ▀▀▀▀▀▀▀▀▀▀▀  ▀▀▀▀▀▀       │    │ ▀▀▀▀▀┃▒▀▀▀▀▀▀▀▀▒▒┃▀▀▀▀▀▀     │
│ │        ▀                   │    │     ◖┃▒▒▒▒▒▒▒▒▒▒▒┃◗          │
│ (−) [▂▅▇▃▂█▅▃▂▁▂▇▅▃▂▁▁▁] [+] │    │ [−] [▂▅▇▃|█▅|▂▁▂▇▅▃▂▁▁▁] [+] │
│      ▶               (Undo)  │    │      ▶               [Undo]  │
│ (Trim) (Cut) (F. in) (F.out) │    │ [Trim] [Cut] [Fade in][F.out]│
│──────────────────────────────│    │──────────────────────────────│
│ Tuner Spectr. Record Piano ⚙ │    │ Tuner Spectr. Record Piano ⚙ │
└──────────────────────────────┘    └──────────────────────────────┘
   (round brackets: disabled; "F. in" and "F.out" are only short here, the buttons say Fade in and Fade out)
```

The waveform takes all the height left by the other rows. With a large font, the four editing buttons take two lines.

### Landscape

```
┌────┬─────────────────────────────────────────────────────────────┐
│Tun.│ ←  guitar_E2                                         [Save] │
│Spe.│ 0:12.34 / 0:42.10  ·  Selected 0:12.34 to 0:15.10           │
│Rec.│ ▂▃▅▂▁▂▃▅▂▁▂▃┃▒█▆▅▃▂▇▅▃▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒┃▂▁▁▂▅▃▂▂▃▅▂▁▂▃▅▂▁  │
│Pia.│ ████████████┃███████████████████████████┃█████████████████  │
│Set.│ ▀▀▀▀▀▀▀▀▀▀▀◖┃▒▀▀▀▀▀▀▀▀▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒▒┃◗▀▀▀▀▀▀▀▀▀▀▀▀▀▀▀  │
│    │ [−] [▂▅▇▃▂|█▅▃▂▁▂▇|▅▃▂▁▁▁▂▅▇▃▂█▅▃▂▁▂▇▅▃▂▁▁▁▁▁▁▁▁▁▁▁▁▁] [+]   │
│    │  ▶   [Trim] [Cut] [Fade in] [Fade out]               [Undo] │
└────┴─────────────────────────────────────────────────────────────┘
```

### PC

The landscape sketch in a wide window, the portrait one in a narrow window, by the rule of
[002](002-pc-shared-screens.md#screens). Only the waveform grows with the window.

### Existing screens that change

*(004: **Edit** now opens the recording in the Edit tab. See [the new list](004-edit-tab-import.md#existing-screens-that-change).)*

| Screen | Change |
|---|---|
| **⋮** menu of a recording | **Edit** added, first: *Edit, Rename, Share* (PC: *Show in folder*)*, Delete* |

Nothing else. Of the 45 phone screenshots, only `record_menu_portrait` and `record_menu_landscape` change.

## Behavior

### The editor's place

*(004: it is in the Edit tab, and a take can start while it is open. See [the tab](004-edit-tab-import.md#the-tab) and
[the takes](004-edit-tab-import.md#takes-while-a-sound-is-open).)*

- It is part of the Record tab, not a sixth tab: it needs a recording, which is chosen there. One recording at a time.
- Another tab can be opened meanwhile. Back on **Record**, the editor is as it was: edits, selection, cursor and zoom.
- **←**, or the phone's back button or gesture, returns to the list.
- **A take cannot start while the editor is open:** the **Record** button is on the list's screen. During a take, **⋮** is disabled, so
  the editor cannot be opened either.
- The microphone is off while the editor is on screen, so its banner does not show there. A notice, such as "Recording stopped
  early", shows above the editor as on any tab.

### Waveform

- One shape, mirrored around the middle line. Each column shows the loudest point of its piece of time, so a short click
  is visible at any zoom.
- The height is relative: the loudest point of the recording fills it, so that a quiet take can be seen. It is magnified 20 times
  at most (26 dB), and silence is a flat line. The scale is set on opening and does not change with the edits.
- So the height does not tell how loud a take is compared with another one.
- The waveform always shows the edited sound, never the original with marks on it.
- There is a margin of 24 dp on both sides, so that the start and the end can be reached without the phone's back gesture.

### Touch and mouse

| Goal | Finger | Mouse |
|---|---|---|
| Move the cursor | Tap | Click |
| Select | Drag with one finger | Drag |
| Adjust the selection | Drag a grip | Drag a grip |
| Zoom | Pinch, or **−** **+** | Wheel, around the pointer, or **−** **+** |
| Scroll | Drag with two fingers, or tap or drag on the small waveform | Click or drag on the small waveform |

- **Small waveform**, below the large one: always the whole recording, with a frame around the visible part. A tap centers the view there, a
  drag moves it.
- **Zoom** goes from the whole recording down to 1 second across the screen. A recording shorter than that cannot be zoomed. **−** and
  **+** change it 2 times, around the cursor if it is visible, otherwise around the middle.
- The times at the top corners are those of the visible part. All times here are written `minutes:seconds.hundredths`.
- A selection longer than the view: zoom out, select, then zoom in on each end. The view does not scroll by itself during a drag.

### Selection

- The two grips hang outside the selection, one at each end, so that they stay apart when it is short. Each can be caught within 24 dp around it;
  between two, the nearest. A grip does not jump to the finger, and stops at the other one. A tap on a grip does nothing.
- A drag that ends within 8 dp of the start or the end of the recording goes to the start or the end exactly.
- **Shortest selection: 0.05 seconds.** A shorter drag is made that long.
- A tap outside the selection removes it. A tap inside only moves the cursor.
- Without a selection, the four editing buttons are disabled and the line says "Drag on the waveform to select a part."

### Listening

- **Without a selection:** **▶** plays from the cursor to the end, then the cursor goes back to the start of the recording.
- **With a selection:** **▶** plays the selection only, from the cursor if it is inside, otherwise from the selection's start. At its end, the
  cursor goes back to its start. A new selection puts the cursor at its start.
- When **▶** starts, the view moves to the cursor if it is outside.
- **▶** becomes **❚❚** while playing. The cursor follows the sound, about 30 times a second; when it leaves the view, the view moves on by
  one screen.
- A tap while playing goes on from there. A tap outside the selection also removes it, so the sound then goes on to the recording's end,
  after a short silence (under 1 second for 2 minutes).
  Selecting, moving a grip, an edit and undo pause it.
- The result of the edits is heard exactly as it will be saved.
- The screen stays on while playing. Everything that pauses playback in the list pauses it here too
  ([phone](001-record-audio.md#playback), [PC](002-pc-shared-screens.md#speakers)). It never restarts by itself.
- If it does not work (a call, no speakers, phone or disk full), the second line says "Cannot be played now." until the next tap on **▶** or the
  next selection. Editing and saving still work.

### The four edits

All act on the selection, at once, without a dialog.

| Button | What it does | After it |
|---|---|---|
| **Trim** | Keeps the selection, removes the rest | No selection, cursor at the start, whole recording visible |
| **Cut** | Removes the selection and joins what is around it | No selection, cursor 1 second before the joint, so **▶** lets the user hear it |
| **Fade in** | From silence at the selection's start to the full level at its end | Selection kept, cursor at its start |
| **Fade out** | From the full level at the selection's start to silence at its end | Same |

- **No click.** At a joint, the two sides are blended over 0.01 second (5 ms on each side of the joint, linear). A new start or a new end
  made by *Trim* or *Cut* gets a fade of 5 ms. The length is exactly what is left, and nothing else changes.
- **Honest limit:** this removes the click, not the musical jump. Cutting in the middle of a held note is heard as a sudden change of
  pitch or loudness. It is best to cut in a silence or just before a new note.
- **What stays visible:** *Trim* shows the whole recording. After the others and *Undo*, the zoom is kept, and the view moves only if the cursor would be
  outside.
- While an edit or an undo is worked out, the buttons are disabled and the waveform ignores touches: too short to notice for a couple of minutes.
- **Shape of the fades:** the gain is x², with x going from 0 to 1 at a steady pace: a quarter of the level (-12 dB) halfway. It sounds
  more even than a straight line.
- **A fade changes only the selection.** To fade the start or the end of the recording, select up to it. In the middle, the sound before a
  *Fade in* and after a *Fade out* stays at full level; the 5 ms of the selection next to it join the two levels, without a click. The
  quietest point is then not exact silence, but at most 1% of the level (-40 dB), less for longer selections.
- A second fade on the same place adds to the first.
- **Trim** is disabled when everything is selected. **Cut** is disabled when less than 0.05 seconds would remain.

### Undo

- **Undo** takes back the last edit, one at a time, up to the recording as it was opened. There is no fixed number of steps.
- It also gives back the selection that the edit used, with the cursor at its start. To do the edit again, tap its button: there is no Redo.
- It is disabled when there is nothing to undo. Selecting, zooming and moving the cursor are not steps.

### Save

- **Save** is disabled until there is an edit, and again when all are undone.
- It makes a new recording: **"*name* edited"**, or "*name* edited (2)", (3)... if taken. Editing "guitar_E2 edited" gives
  "guitar_E2 edited (2)", not "edited edited". A name too long for 60 characters loses the end of its *name* part.
- The button reads **Saving…**; everything else is disabled. Then the list is back, with the new recording at the top. Its name can be
  changed there, and the original deleted if it is not wanted.
- The file is a 24-bit mono WAV with the original's sample rate. Sound that no edit changed is identical, bit for bit, to that of a
  24-bit original.
- If it fails (phone or disk full), a line in red replaces the second line: "Could not be saved. Check the
  free space." The edits are kept, no partial file is in the list, and **Save** can be tapped again.

### Leaving

| Event | What happens |
|---|---|
| **←** or back, nothing to save | The list, at once |
| **←** or back, with edits, or while an edit is worked out | "Discard the changes to *name*?" [Cancel] [Discard] |
| **←** or back while saving | Nothing: the list comes back by itself |
| Another tab | Playback pauses, the editor stays open. No question |
| Rotation, window resized | Nothing is lost: edits, undo, selection, cursor, an open question. The view keeps its start and its zoom; playback goes on |
| Home, power button (phone) | Playback pauses, the edits stay. A save goes on |
| Phone rings, call answered | Playback pauses, the edits stay. During the call, editing and saving work, **▶** does not |
| App killed by Android, force stop, crash | The edits are lost, without a notice. The app starts as usual; the original is intact. A half-written save is deleted, not shown |
| PC window closed | It closes without a question, as [during a take](002-pc-shared-screens.md#the-window-and-the-take). Unsaved edits are lost. A save in progress is finished first, within the same 5 seconds |

### What can be opened

- Mono recordings up to 31 minutes: every take made by the app.
- Anything else shows "This recording cannot be edited." with only **←**: file missing or damaged, without sound, longer, or not mono. The last two
  only happen with files copied into the PC's folder.
- "Opening…" shows until the waveform is there: at most 1 second for a take of 2 minutes. A take of 30 minutes may need several.
- While a recording is open in the editor on the PC, Windows refuses to delete or rename its file from outside the app.
- **Limit for long takes:** at 30 minutes, an edit, an undo and **▶** after an edit or on a selection may take several seconds on the phone, with nothing but the disabled buttons
  or **❚❚** to show it. **▶** then also needs up to 260 MB of free space (17 MB for 2 minutes), otherwise it says "Cannot be played now."
- A recording under 0.05 seconds opens and plays, but nothing can be selected.

### Spoken labels

| Element | Label |
|---|---|
| **←** | Back to the recordings |
| **▶ / ❚❚** | Play *name* / Pause *name* (existing) |
| **− / +** | Zoom out / Zoom in |
| Waveform | "Waveform, 0:42.10 long", with its state: "Position 0:12.34. Selected 0:12.34 to 0:15.10" |
| Small waveform | Visible part, from 0:11.00 to 0:17.00 |

Dragging is not possible with a screen reader. The waveform is therefore also a slider that moves the cursor, with three actions in the screen
reader's menu: "Start the selection here", "End the selection here" and "Remove the selection". "Start" without a selection selects up to the recording's
end, "End" from its start. An action that would give less than 0.05 seconds moves the other end to keep that length.

The selection is shown by its borders and grips and is written in text, not only by its color.

## New texts

Edit · Opening… · This recording cannot be edited. · Drag on the waveform to select a part. · Selected *a* to *b* · Trim · Cut · Fade in ·
Fade out · Undo · Saving… · Could not be saved. Check the free space. · Discard the changes to *name*? · Discard · edited (in the
file name), and the spoken labels above. *Save*, *Cancel* and "Cannot be played now." exist.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty *(004)* | No recording, so no **⋮** and no editor | Record |
| Opening | Name and "Opening…" | ← |
| Cannot be edited | "This recording cannot be edited." | ← |
| No selection | Waveform, cursor, hint | Listen, select, zoom, undo, save |
| Selection | Two borders, grips, its times | The four edits too |
| Playing | Moving cursor, **❚❚** | Everything; an edit pauses it |
| Cannot be played | "Cannot be played now." | Everything; try **▶** again |
| Saving | **Saving…** | Wait, change tab |
| Save failed | "Could not be saved. Check the free space." | Save again, undo, leave |
| Permission refused | Nothing: the editor needs no permission | Everything |
| Interrupted (call, app in background) | Paused, edits kept | Everything on return |

## Acceptance criteria

How each is checked: **Test** = automated · **Phone CI** = Android jobs · **Phone** and **PC** = by hand, by the PO.

**Opening and leaving**

- **AC1** (Phone CI) *(replaced by AC1 of 004)* **:** Of the 45 existing phone screenshots, only `record_menu_portrait` and `record_menu_landscape` change, and only by **Edit** at the top
  of the menu.
- **AC2** (Test) *(replaced by AC6, AC7, AC11 and AC30 to AC32 of 004)* **:** **Edit** opens the editor in the Record tab, with the name and the whole waveform. It is disabled during a take, like the rest of the
  menu.
- **AC3** (Test, Phone)**:** A take of 2 minutes shows its waveform within 1 second on the PO's phone. A 30-minute take opens, can be edited and saved, and
  does not crash the app.
- **AC4** (Test)**:** A file that is missing, damaged, empty, not mono or over 31 minutes shows "This recording cannot be edited.", and **←** returns to the
  list.
- **AC5** (Test)**:** **←** and the phone's back return to the list: at once without edits, or after all were undone; with edits, only after **Discard**.
  **Cancel** changes nothing.
- **AC6** (Test)**:** Changing tab and coming back keeps edits, undo steps, selection, cursor and zoom, and asks nothing.
- **AC7** (Phone CI, Test)**:** So do rotating the phone and resizing the PC window. An open question stays open.
- **AC8** (Test)**:** While the editor is on screen the microphone is off, and its banner does not show. On the Tuner tab, and back in the list, the
  microphone works again.

**Seeing and selecting**

- **AC9** (Test)**:** A single loud sample in a silent recording is visible at every zoom. A silent recording is a flat line.
- **AC10** (Test)**:** The loudest point of the recording fills the height, unless that needs more than 20 times. The scale stays the same after an edit.
- **AC11** (Test)**:** A drag selects, a grip adjusts, a tap moves the cursor, and a tap outside removes the selection. The texts show the right times.
- **AC12** (Test)**:** A drag that ends within 8 dp of an end of the recording selects up to that end exactly. No selection is shorter than 0.05
  seconds.
- **AC13** (Test, Phone)**:** Pinch, two fingers, **−**, **+** and the small waveform zoom and scroll, between the whole recording and 1 second. The selection
  does not move in time.
- **AC14** (Test, PC)**:** On the PC, the wheel zooms around the pointer: the sound under it stays under it, except at the ends of the recording.
- **AC15** (Phone, PC)**:** For a 2-minute take, drawing follows the finger or the mouse without visible jerks.

**Editing**

- **AC16** (Test)**:** *Trim* leaves exactly the selection's number of samples. All but the first and last 5 ms are identical to the original. An
  end that was already the recording's end gets no fade.
- **AC17** (Test)**:** *Cut* leaves exactly the total minus the selection. Everything is identical except 5 ms on each side of the joint. If the cut
  touches the start or the end, only the 5 ms at the new start or end change.
- **AC18** (Test)**:** On a steady 440 Hz tone, a cut at any place at least 1 ms away from both ends of the recording makes no step between two samples larger than twice the largest step of the tone itself.
- **AC19** (Test)**:** In a fade, the gain is 0.25 (within 0.01) halfway and 1 at the loud end. At the start or the end of the recording, it is exactly 0 at the
  silent end. In the middle of a recording, the 5 ms next to the untouched sound join the two levels without a step, and the quietest gain is at most 0.0101 (-40 dB).
  Nothing outside the selection changes.
- **AC20** (Test)**:** The buttons are enabled and disabled as described: no selection, everything selected, nothing to undo, nothing to save.
- **AC21** (Test)**:** After ten edits, ten *Undo* give back the original, sample for sample, each with the selection its edit used.
- **AC22** (Phone, PC)**:** On a 2-minute take, each edit and each undo shows its result within 1 second.

**Listening**

- **AC23** (Test)**:** **▶** plays from the cursor to the end, or only the selection, and the cursor ends where described. Nothing after the selection's
  end is heard. The cursor's position is updated at least 25 times a second.
- **AC24** (Test)**:** After edits, what is played is what *Save* writes. On a 2-minute take, the sound starts within 1 second of the tap.
- **AC25** (Test, Phone)**:** Playback pauses on a tab change, on leaving the app, on a call, when another app plays, and when headphones are unplugged on the
  phone. It never restarts by itself, and the edits are intact.
- **AC26** (Test)**:** When playing is not possible, the editor says "Cannot be played now.", and editing and saving still work.

**Saving**

- **AC27** (Test)**:** *Save* adds a recording named as described, first in the list, and returns to the list. The original file is identical, byte for byte.
- **AC28** (Test)**:** No name is used twice, ignoring case, and none is over 60 characters.
- **AC29** (Test)**:** The new file is a 24-bit mono WAV with the original's sample rate, and plays in the list. Samples no edit changed are identical to those of
  a 24-bit original.
- **AC30** (Test)**:** If saving fails, the message shows, the edits are kept, nothing is added to the list, and *Save* can be tapped again.
- **AC31** (Test)**:** If the app is killed while saving, the next start shows neither the partial file nor a notice, and the partial file is gone.
- **AC32** (Test)**:** Leaving the app or closing the PC window while a 2-minute take is saved leaves a complete recording.
- **AC33** (Test)**:** Every handled error writes a log line, never with a recording's name or path.

**Display**

- **AC34** (Phone CI)**:** New screenshots show the editor in portrait and landscape, at 360 × 640 and 640 × 360, with and without a selection, with a long
  name, large text, and in the light theme. The reviewer sees nothing cut off, and the waveform is at least 120 dp high at the normal text size.
- **AC35** (Test)**:** On the PC, all controls are displayed at 1000 × 640 and 360 × 480.
- **AC36** (Test)**:** Every control has the spoken label of the table, and a selection can be made with the screen reader's actions only.
- **AC37** (Test)**:** The editor is written once, in the shared sources. Only the phone's back button may need code of its own.

## Choices made for the PO

Each is the simplest one found. All can be changed.

| # | Choice | Instead of |
|---|---|---|
| 1 | **Overruled by the PO: the editor is in a tab of its own, see [004](004-edit-tab-import.md).** The editor opens from **⋮ > Edit**, inside the Record tab | A sixth tab, or a tap on the row |
| 2 | *Save* always makes a new recording, "*name* edited", without asking | Replacing the original, or asking for a name |
| 3 | One finger selects; two fingers, or the small waveform, scroll | One finger scrolls, and a long press selects |
| 4 | The fades cover the selection | A length to choose in a dialog |
| 5 | One shape of fade (x²), and automatic 5 ms blends against clicks | A choice of curves |
| 6 | *Undo* without *Redo*: the selection comes back, so the edit is one tap away | A Redo button |
| 7 | The edits are lost if the app is killed | Saving a draft |
| 8 | Closing the PC window asks nothing, even with unsaved edits, as during a take | "Discard the changes?" |
| 9 | The waveform's height is relative to its loudest point | A scale in dB |
| 10 | Saving closes the editor | Staying in it |
| 11 | Only mono files, up to 31 minutes | Stereo files copied into the PC's folder |
| 12 | No keyboard shortcuts on the PC, as in 002 | Space to play, Ctrl+Z |

## Technical limits

- The 1-second limits (AC3, AC22, AC24) were measured on a computer, with room for a phone 10 times slower. The PO's phone was not measured.
- On the phone, the cursor is as precise as the position given by Android's player.
- Saving a 30-minute take may be stopped by Android if the user leaves the app meanwhile: the edits are then lost, the original is intact.

## Not in this version

- Redo, copy and paste, moving a part, inserting silence.
- Volume change, normalizing, effects, noise reduction.
- Several tracks, mixing, stereo files, importing files from outside the app *(004 imports, and makes stereo mono)*.
- Replacing the original, drafts, another output format.
- Markers, snapping to silences, looping, exact times typed by hand, keyboard shortcuts.

## Open questions for the PO

None that blocks the work. The [choices](#choices-made-for-the-po) await the review.

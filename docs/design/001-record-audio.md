# 001-record-audio: Record audio

- **Status:** Approved (Product Owner, 2026-12-22)
- **ADRs:** [0004: writing the take](../adr/0004-take-recorder.md), [0005: recording in the app](../adr/0005-recording-in-the-app.md) (both accepted)

## Goal

A musician wants to record a few minutes of what they play with the phone, listen to it, and keep it as a WAV file. The takes
will later feed the editing, mixing, unmixing and autotune tools, and some will become
[test recordings](../../tests/golden/README.md). So two things matter most: **an interruption never loses a take**, and
**the sound is stored as the microphone gave it**, with no effect and no compression.

## Main path

1. Open the **Record** tab. The level meter already moves, so the user can place the phone.
2. Tap **Record**. The button becomes **Stop** and the elapsed time runs.
3. Play. The screen stays on.
4. Tap **Stop**. The take appears at the top of the list, named with its date and time.
5. Tap **▶** to listen. Use **⋮** to rename, share or delete.

## Screens

Fifth tab, between Spectrum and Piano: Tuner · Spectrum · **Record** · Piano · Settings.
There is no ⚙ sheet: this tab has no settings.

### Portrait

```
 Ready                               Recording
┌──────────────────────────────┐    ┌──────────────────────────────┐
│             0:00             │    │           ● 0:42             │
│ [██████████░░░░░░░░░░] -18 dB│    │ [█████████████████░░]  -4 dB │
│                              │    │ Too loud: move the phone away│
│         ( ● Record )         │    │          ( ■ Stop )          │
│──────────────────────────────│    │──────────────────────────────│
│ Recordings                   │    │ Recordings                   │
│ 2026-12-22 14.30.05    ▶   ⋮ │    │ Stop recording to play or    │
│ 0:42 · 6.0 MB                │    │ manage recordings.           │
│ guitar_E2              ❚❚  ⋮ │    │ 2026-12-22 14.30.05  (dimmed)│
│ 0:03 · 0.4 MB                │    │ guitar_E2            (dimmed)│
│ 0:01 ──●──────────────  0:03 │    │                              │
│ Uninstalling the app deletes │    │                              │
│ recordings. Share to keep one│    │                              │
│──────────────────────────────│    │──────────────────────────────│
│ Tuner Spectr. Record Piano ⚙ │    │ Tuner Spectr. Record Piano ⚙ │
└──────────────────────────────┘    └──────────────────────────────┘
```

(The left sketch shows `guitar_E2` playing. The meter is really empty at that moment: see [Playback](#playback).)
The top part stays in place; only the list scrolls.

### Landscape

```
┌────┬───────────────────────┬─────────────────────────────────────┐
│Tun.│        ● 0:42         │ Recordings                          │
│Spe.│ [████████████░░] -9 dB│ 2026-12-22 14.30.05   0:42   ▶   ⋮  │
│Rec.│                       │ guitar_E2             0:03   ▶   ⋮  │
│Pia.│      ( ■ Stop )       │ sax solo              3:10   ▶   ⋮  │
│Set.│                       │ Uninstalling the app deletes ...    │
└────┴───────────────────────┴─────────────────────────────────────┘
```

### Another tab while recording

A strip above the tool, in the place of the existing microphone banner:

```
┌──────────────────────────────┐
│ ● Recording 0:42     [ Stop ]│
│──────────────────────────────│
│             E2               │   (the Tuner, working as usual)
```

### PC (future target, not built here)

The landscape layout in a resizable window, stacked like portrait when narrow. *Share* would become *Save a
copy*. Nothing else on this screen should be specific to the phone.

## Behavior

### Recording

- The Record tab always listens to the microphone. If Settings > Input is on *Test tone*, opening the tab sets
  it back to *Microphone*. While recording, the Input choice is disabled in Settings.
- A take belongs to the app, not to the screen: rotating or changing tab does not touch it.
- Tuner and Spectrum keep working while recording. Everything the microphone hears is in the take, including
  the Piano tab's tones and another app's music from the speaker.
- Between the tap on **Record** and the first sound received, the button reads **Starting…** and is disabled. This is
  usually too short to notice, and about a second just after playback.
- A forgotten recording stops by itself after **30 minutes** (about 260 MB).

What ends a take besides **Stop**. The take is always saved:

| Event | What happens |
|---|---|
| Home, another app covers MuffledDuck, power button | Stops, without a notice: the take is in the list when the user comes back. Up to 1 second after leaving may be in it |
| Phone rings | Continues, and the ringtone may be in the take. If the phone shows the call full screen instead of a pop-up, that covers the app and ends the take |
| Call answered, phone or internet | Stops, with the notice |
| The phone switches to another microphone (e.g. a headset plugged in), or loses it | Stops, with the notice |
| The sound can no longer be written (e.g. phone full) | Stops, with the notice |
| 30 minutes | Stops, with the notice |
| App killed, crash, battery empty | Recovered at the next start without its last seconds (5 at most), with the notice |

There are only two notices. Each shows on any tab, in the place of the strip, until **OK**:

| When | Text |
|---|---|
| A take ended without the user | Recording stopped early. Saved as *name*. |
| **Record** did not work: call in progress, no sound within 2 seconds, or less than 50 MB free | Recording could not start. Check that no call is using the microphone and that the phone has free space. |

### Level meter

- Peak level from -60 to 0 dB, with the number beside it. Same colors as the Tuner: green up to -12 dB,
  amber up to -3 dB, red above.
- When the sound reaches the maximum, it shows **Too loud: move the phone away**. While recording, the message stays
  until the next take starts, so a musician sees it after playing. Otherwise it goes away after 3 seconds.
- Limit: a phone microphone can distort before its signal reaches the maximum, and the meter cannot see that.
- There is no gain control.

### Playback

- One recording at a time. The playing row shows pause, a position slider, and the current and total time.
  At the end it goes back to the start, paused.
- The screen stays on while playing.
- The microphone is off while playing, so the meter is empty. Tapping **Record** stops playback first; no
  sound of it is in the new take.
- Playback pauses, and never restarts by itself, when: the user changes tab or leaves the app, a call arrives,
  another app starts playing, or headphones are unplugged.
- No playback while recording: the speaker would be recorded.
- If playback does not work (damaged file, call in progress), the row says "Cannot be played now."

### Names

- Default: date and time of the start, `2026-12-22 14.30.05`. If taken, ` (2)`, ` (3)`... is added.
- The name shown is the file name, without `.wav`. A shared file therefore has the right name.
- **Rename** opens a dialog with the current name selected. The field stops at 60 characters. Spaces at both ends, and a
  typed `.wav`, are removed. `#` is allowed (`guitar_F#2`).
- **Save** is disabled when the name is empty, and in these two cases, with the reason under the field:

| Problem | Message |
|---|---|
| Contains `/ \ : * ? " < > \|`, or starts or ends with a dot | A name cannot contain / \ : * ? " < > \| or start or end with a dot. |
| Used by another recording, ignoring case | Another recording has this name. |

### Delete and share

- **Delete** asks: "Delete *name*? This cannot be undone." [Cancel] [Delete]. There is no recycle bin.
- **Share** opens the phone's share sheet with the WAV file. The recording stays in the app. Some apps convert the file to
  another format.
- Rename and Delete stop the playback of that recording.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | "No recordings yet." and the uninstall warning. The meter moves | Record |
| Ready | Meter, **Record**, the list, newest take first | Everything |
| Starting | **Starting…**, disabled. List dimmed | Wait, change tab |
| Recording | Red dot, time, meter, **Stop**. List dimmed, with "Stop recording to play or manage recordings." | Stop, change tab, rotate |
| Playing | Pause and slider in the row. Meter empty | Pause, move, record, manage |
| Microphone error | The existing red banner with the error. **Record** disabled | Play and manage |
| Permission refused | The existing banner, with "Recording needs the microphone." and **Allow**. **Record** disabled | Allow, play and manage |
| Interrupted | The take in the list, and the notice if the user did not leave the app | OK, then everything |

## Acceptance criteria

Missing numbers were removed when the Product Owner set takes at a few minutes.

**Recording**

- **AC1:** With the permission granted, the meter moves on the Record tab before any recording.
- **AC2:** **Record** starts a take and the time counts up. Until sound arrives the button reads **Starting…**, disabled. Any sound
  made after it shows **Stop** is in the file.
- **AC3:** **Stop** saves the take. It is first in the list within 1 second, and
  its length matches the elapsed time shown, within 1 second.
- **AC4:** The sound is written to the file while recording, not kept in memory until **Stop**.
- **AC5:** The file is a mono WAV that `muffledduck-cli pitch` reads, with no gain, effect or noise reduction added by
  the app.
- **AC6:** Rotating while recording leaves no gap or repeated sound in the file, and the time keeps counting.
- **AC7:** Changing tab while recording leaves no gap either. Every other tab shows the strip with the time, and its
  **Stop** saves the take. Tuner and Spectrum still give readings.
- **AC8:** The Record tab uses the microphone even if *Test tone* was selected before. Input cannot be changed while
  recording.
- **AC9:** The screen does not time out while recording.

**Interruptions**

- **AC10:** Pressing Home, opening another app or pressing the power button stops and saves the take. Back in the app,
  it is first in the list.
- **AC11:** A call that rings in a pop-up and is not answered does not stop the take.
- **AC12:** Answering a call stops and saves the take. The file does not end with more than 1 second of silence caused by the
  call.
- **AC13:** If the phone switches to another microphone or loses it, the sound up to then is saved.
- **AC14:** After the app is killed during a take, the next start lists that take under its normal name, playable,
  missing at most its last 5 seconds.
- **AC15:** At 30 minutes the take stops and is saved.
- **AC17:** If the sound can no longer be written, the take stops and what was written is playable. The app never
  skips sound to keep a take going.
- **AC45:** In AC12 to AC15 and AC17, the notice "Recording stopped early. Saved as *name*." is shown, unless the user left
  the app first (even if the end of the take could not be saved) or the saved file cannot be read.
- **AC41:** During a call, with less than 50 MB free, or if no sound arrives within 2 seconds, **Record** adds nothing to the
  list, shows "Recording could not start. Check that no call is using the microphone and that the phone has free
  space.", and can be tapped again.

**Meter**

- **AC20:** The meter shows the peak level from -60 to 0 dB, within 1 dB for a steady tone.
- **AC21:** A sound that reaches the maximum shows "Too loud: move the phone away". In a take, it stays until the next
  one starts.

**Permission**

- **AC22:** Without the permission, the banner says "Recording needs the microphone.", **Record** is disabled, and existing
  recordings can still be played, renamed, shared and deleted.

**Playback**

- **AC23:** Play, pause and the position slider work. At the end, playback is paused at the start.
- **AC24:** Starting a second recording's playback stops the first.
- **AC25:** Playback is not possible while recording. Tapping **Record** while playing stops playback, and none of it is
  heard in the take.
- **AC26:** Playback pauses on a tab change, on leaving the app, on a call, when another app plays, and when headphones are
  unplugged. It never restarts by itself.
- **AC27:** Rotating does not interrupt playback. The screen does not time out while playing.
- **AC42:** If playback does not work, the row says "Cannot be played now." The recording can still be shared and deleted.

**Managing recordings**

- **AC29:** The default name is the start date and time. Two takes never overwrite each other.
- **AC30:** An empty name disables **Save**. So do the two cases of the table, with their message. A valid name renames
  the file and survives a restart of the app.
- **AC31:** Rotating with the rename or delete dialog open keeps the dialog and the typed text.
- **AC32:** **Delete** removes the file only after confirmation. **Cancel** changes nothing.
- **AC33:** **Share** gives another app a WAV file with the name shown. The recording stays in the list.
- **AC34:** Play, rename, share and delete are disabled while recording.
- **AC35:** With no recording, the list says "No recordings yet." The uninstall warning is always shown under the
  list.
- **AC36:** A file that cannot be read, including an interrupted take that cannot be repaired, is listed without a length, can be
  deleted, and does not affect the others.

**Display**

- **AC37:** Portrait and landscape follow the sketches, and nothing is cut off on a 360 × 640 dp screen in either
  direction.
- **AC38:** Every button has a spoken label, and the recording and too-loud states are written in text, not only
  shown by color.
- **AC39:** The Record screen uses Android-only code only for resources (texts and icons), like the current screens.
  Sharing, keeping the screen on and the permission are behind interfaces.

## Technical limits

From the [ADR](../adr/0005-recording-in-the-app.md#answers-to-t1-to-t9):

- Files are 24-bit, 48 kHz, mono: 8.6 MB per minute. That Android 8 plays them is an assumption.
- The app adds no processing, but the phone maker may (AC5).
- If Android loses sound before giving it to the app, the app cannot see it: such a gap is not reported.
- On some phones, plugging in headphones without a microphone may also end the take. To test by hand.

## Not in this version

- Waveform display, trimming, effects, multitrack.
- Recording with the screen off or behind another app.
- The PC version.
- Gain control, choice of microphone or format, stereo, hearing yourself while recording.
- Pausing a take, countdown, metronome.
- Search, sorting, folders, selecting several recordings, undoing a delete, importing files.

## Decided by the PO

- 2026-12-22: leaving the app or pressing the power button ends the take and saves it.
- 2026-12-22: a ringing phone does not end the take, so the ringtone may be in it.
- 2026-12-22: takes last a couple of minutes at most. Nothing here is designed for hours of recording.

## Open questions for the PO

None.

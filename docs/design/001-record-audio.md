# 001-record-audio: Record audio

- **Status:** Draft
- **ADRs:** [0004: writing the take](../adr/0004-take-recorder.md), [0005: recording in the app](../adr/0005-recording-in-the-app.md) (both proposed)

## Goal

A musician wants to record what they play with the phone, listen to it, and keep it as a WAV file. The takes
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

(The left sketch shows `guitar_E2` playing. The meter is really off at that moment: see [Playback](#playback).)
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
- Longest take: **4 hours, pending the Product Owner** ([open question](#open-questions-for-the-po)). It then stops and is saved.
- Between the tap on **Record** and the first sound received, the button reads **Starting…** and is disabled, with no red dot
  and the time at 0:00. This is usually too short to notice. After playback, or if the microphone is slow, it can last about a
  second. After 2 seconds without sound, the start fails with a notice.
- After **Stop**, the button is disabled until the take is in the list.

A start that does not work shows a notice, and no recording is added to the list:

| Case | Notice |
|---|---|
| A call is in progress, or another app has the microphone | Cannot record during a call, or while another app is using the microphone. |
| No sound arrives, or the file cannot be created | Recording could not start. Try again. |

What ends a take besides **Stop**. In every case what was recorded is saved, and a notice says why:

| Event | What happens | Notice |
|---|---|---|
| Home, another app covers MuffledDuck, power button | Stops. Up to 1 second after leaving may be in the take | Recording stopped because you left the app. |
| Screen timeout | Cannot happen: the screen stays on while recording | |
| Phone rings | Continues. The ringtone may be heard in the take. If the phone shows the call full screen instead of a pop-up, that covers the app and ends the take | |
| Call answered, or another app takes the microphone | Stops, rather than recording silence | Recording stopped because another app is using the microphone. |
| Microphone lost or changed (e.g. a headset plugged in). On some phones, headphones without a microphone may do it too | Stops | Recording stopped because the microphone was changed or lost. |
| Less than 50 MB free | Stops | Recording stopped because the phone is almost full. |
| Write failure | Stops, keeps what was written | Recording stopped because the file could not be written. |
| Time limit reached | Stops | Recording stopped at the 4-hour limit. (pending, see above) |
| App killed, crash, battery empty | The take is recovered at the next start, without its last seconds (5 at most) | The last recording was interrupted. 12:31 recovered. |

Each of these notices ends with "Saved as *name*.", or "Nothing was saved." only if there was no sound to save. If the sound
is on the phone but the file could not be completed, it ends with "It will be recovered the next time the app starts."
Every notice shows on whichever tab is open, in the place of the strip, until the user taps **OK**. If Android closes the app
in the background before the user comes back, the notice is lost; the take is in the list.

If the phone was too slow to write some of the sound, a notice says so: "At least 0.2 s of sound is missing from *name*."
Limit: the app cannot see sound that Android itself lost before handing it over, so no notice does not prove that a take
is complete.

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
- If playback cannot start, the row says why: "Cannot play during a call." or "This phone cannot play this recording. You can
  still share it."

### Names

- Default: date and time of the start, `2026-12-22 14.30.05`. If taken, ` (2)`, ` (3)`... is added.
- The name shown is the file name, without `.wav`. A shared file therefore has the right name.
- **Rename** opens a dialog with the current name selected. **Save** is disabled, with the reason under the
  field, when the name is:

| Problem | Message |
|---|---|
| Empty or only spaces | Enter a name. |
| Contains `/ \ : * ? " < > \|`, or starts or ends with a dot | These cannot be used: / \ : * ? " < > \| or a dot at the start or end. |
| Longer than 60 characters | Use 60 characters or fewer. |
| Used by another recording, ignoring case | Another recording has this name. |

Spaces at both ends, and a typed `.wav`, are removed. `#` is allowed (`guitar_F#2`).

### Delete and share

- **Delete** asks: "Delete *name*? This cannot be undone." [Cancel] [Delete]. There is no recycle bin.
- **Share** opens the phone's share sheet with the WAV file. The other app makes its own copy, and the recording stays
  in the app. The other app may refuse a large file or convert it to another format. If the recording is deleted
  or renamed before that copy is finished, the share can fail.
- If a rename or a delete fails, a notice says so: "*name* could not be renamed." or "*name* could not be deleted."
- Rename and Delete stop the playback of that recording.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | "No recordings yet." and the uninstall warning. The meter moves | Record |
| Loading | At startup, while the list is read: an empty list without "No recordings yet." **Record** disabled | Wait, usually unnoticed |
| Ready | Meter, **Record**, the list, newest take first | Everything |
| Starting | **Starting…**, disabled. List dimmed | Wait, change tab |
| Recording | Red dot, time, meter, **Stop**. List dimmed, with "Stop recording to play or manage recordings." | Stop, change tab, rotate |
| Playing | Pause and slider in the row. Meter empty | Pause, move, record, manage |
| Little space (under 30 minutes) | "About 12 min of space left." under the button | Everything |
| No space (under 100 MB) | "Not enough space to record. Delete recordings or free some space." **Record** disabled | Play and manage |
| Microphone error | The existing red banner with the error. **Record** disabled | Play and manage |
| Permission refused | The existing banner, with "Recording needs the microphone." and **Allow**. **Record** disabled | Allow, play and manage |
| Interrupted | The notice described above | OK, then everything |
| Unreadable file | "Cannot be read" instead of the length. No **▶** | Rename, share, delete |

## Acceptance criteria

**Recording**

- **AC1:** With the permission granted, the meter moves on the Record tab before any recording.
- **AC2:** **Record** starts a take and the time counts up. Until sound arrives the button reads **Starting…**, disabled. Any sound
  made after it shows **Stop** is in the file.
- **AC3:** **Stop** saves the take. It is first in the list within 1 second, even after 1 hour of recording, and
  its length matches the elapsed time shown, within 1 second.
- **AC4:** Memory used by the app does not grow with the length of the take.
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
  the notice gives the reason and the name, unless Android closed the app meanwhile.
- **AC11:** A call that rings in a pop-up and is not answered does not stop the take.
- **AC12:** Answering a call stops and saves the take, with its notice. The file does not end with more than 1
  second of silence caused by the call.
- **AC13:** If the microphone is lost or changes, the take is saved, with its notice.
- **AC14:** After the app is killed during a take, the next start lists that take under its normal name, playable,
  missing at most its last 5 seconds, with its notice.
- **AC15:** At the time limit (4 hours, pending the PO) the take stops and is saved, with its notice.

**Storage**

- **AC16:** Under 100 MB free, **Record** is disabled with its message, and the list still works.
- **AC17:** When less than 50 MB is free while recording, or when a write fails, the take stops, what was written is
  playable, and the notice gives the reason.
- **AC18:** Under 30 minutes of space, the remaining time is shown, before and during a take.
- **AC19:** If the app could not write some of the sound, a notice gives the amount, rounded up to 0.1 s. Sound lost by Android
  before it reaches the app is not covered.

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
- **AC28:** A 1-hour recording starts playing within 1 second.

**Managing recordings**

- **AC29:** The default name is the start date and time. Two takes never overwrite each other.
- **AC30:** Each invalid or duplicate name of the table disables **Save** and shows its message. A valid name renames
  the file and survives a restart of the app.
- **AC31:** Rotating with the rename or delete dialog open keeps the dialog and the typed text.
- **AC32:** **Delete** removes the file only after confirmation. **Cancel** changes nothing.
- **AC33:** **Share** gives another app a WAV file with the name shown. The recording stays in the list.
- **AC34:** Play, rename, share and delete are disabled while recording.
- **AC35:** With no recording, the list says "No recordings yet." The uninstall warning is always shown under the
  list.
- **AC36:** An unreadable file is listed as "Cannot be read", can be deleted, and does not affect the others.

**Display**

- **AC37:** Portrait and landscape follow the sketches, and nothing is cut off on a 360 × 640 dp screen in either
  direction.
- **AC38:** Every button has a spoken label, and the recording and too-loud states are written in text, not only
  shown by color.
- **AC39:** The Record screen uses Android-only code only for resources (texts and icons), like the current screens.
  Sharing, keeping the screen on and the permission are behind interfaces.

**Failures** (added in review round 1; numbers above are unchanged)

- **AC40:** **Record** during a call, or while Android silences the microphone for another app, starts nothing, adds nothing to the
  list, and shows "Cannot record during a call, or while another app is using the microphone."
- **AC41:** If no sound arrives within 2 seconds, or the file cannot be created, the button returns to **Record** with "Recording
  could not start. Try again." and nothing is added to the list.
- **AC42:** If playback cannot start, the row shows one of the two messages of [Playback](#playback).
- **AC43:** An interrupted take that cannot be repaired is listed as "Cannot be read", so it can be deleted. "Nothing was
  saved." is never shown when sound is still on the phone.
- **AC44:** A rename or a delete that fails shows its notice, and the list still shows the real state of the file.

## Technical answers

Full answers in [ADR 0005](../adr/0005-recording-in-the-app.md#answers-to-t1-to-t9).

| | Question | Answer |
|---|---|---|
| T1 | One microphone stream for the file, meter, tuner and spectrum | Yes, on every tab (AC7) |
| T2 | Detecting a call or another app on the microphone | Yes, within 1 second (AC12) |
| T3 | Recovery after a kill or an empty battery | About 0.1 s and 2 s lost. The promise stays 5 s (AC14) |
| T4 | Sample format | 24-bit, 48 kHz, mono: 8.64 MB per minute. Playing it on Android 8 is an assumption (AC42) |
| T5 | Neutral microphone setting | Keep the tuner's. The phone maker may still process the sound (AC5) |
| T6 | Finishing the file when the app is left | Yes, normally. Otherwise the take is recovered (AC10) |
| T7 | Ending a take when the microphone changes | Yes. Headphones without a microphone: test by hand (AC13) |
| T8 | Time to reopen the microphone after playback | Assumed 0.1 to 0.5 s, not measured on the phone (AC2, AC25) |
| T9 | Testing the rare cases | Adjustable limits and fakes, plus a list of checks by hand |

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

## Open questions for the PO

1. **Longest take: 4 or 6 hours?** Pending. The first draft said 6 hours, a 3.1 GB file. The architect proposes 4 hours, 2.07 GB, because some
   programs are believed to fail on WAV files above 2.1 GB. The designer agrees: a take that cannot be opened elsewhere is
   of little use, and 4 hours is long for one take. If the PO chooses 6, only the limit and its notice change.

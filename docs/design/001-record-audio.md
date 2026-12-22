# 001-record-audio: Record audio

- **Status:** Draft
- **ADRs:** none yet. The architect starts from this document; see [Technical answers needed](#technical-answers-needed)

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
- Longest take: **6 hours**, then it stops and is saved. This keeps the file under the 4 GB limit of WAV.

What ends a take besides **Stop**. In every case what was recorded is saved, and a notice says why:

| Event | What happens | Notice |
|---|---|---|
| Home, another app covers MuffledDuck, power button | Stops | Recording stopped because you left the app. |
| Screen timeout | Cannot happen: the screen stays on while recording | |
| Phone rings | Continues. The ringtone may be heard in the take | |
| Call answered, or another app takes the microphone | Stops, rather than recording silence | Recording stopped because another app is using the microphone. |
| Microphone lost or changed (e.g. a headset plugged in) | Stops | Recording stopped because the microphone changed. |
| Less than 50 MB free | Stops | Recording stopped because the phone is almost full. |
| Write failure | Stops, keeps what was written | Recording stopped because the file could not be written. |
| 6 hours reached | Stops | Recording stopped at the 6-hour limit. |
| App killed, crash, battery empty | The take is recovered at the next start, without its last seconds (5 at most) | The last recording was interrupted. 12:31 recovered. |

Each notice ends with "Saved as *name*.", or "Nothing was saved." if there was no sound to save. It shows on
whichever tab is open, in the place of the strip, until the user taps **OK**.

If the phone was too slow and some sound is missing from a take, a notice says so: "0.2 s of sound was lost."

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
- **Share** opens the phone's share sheet with a copy of the WAV file. The recording stays in the app. The app that
  receives it may refuse a large file or convert it to another format.
- Rename and Delete stop the playback of that recording.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Empty | "No recordings yet." and the uninstall warning. The meter moves | Record |
| Ready | Meter, **Record**, the list, newest take first | Everything |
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
- **AC2:** **Record** starts a take and the time counts up. Any sound made after the button shows **Stop** is in the file.
- **AC3:** **Stop** saves the take. It is first in the list within 1 second, even after 1 hour of recording, and
  its length matches the elapsed time within 0.2 s.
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
  the notice gives the reason and the name.
- **AC11:** A call that rings and is not answered does not stop the take.
- **AC12:** Answering a call stops and saves the take, with its notice. The file does not end with more than 1
  second of silence caused by the call.
- **AC13:** If the microphone is lost or changes, the take is saved, with its notice.
- **AC14:** After the app is killed during a take, the next start lists that take under its normal name, playable,
  missing at most its last 5 seconds, with its notice.
- **AC15:** At 6 hours the take stops and is saved, with its notice.

**Storage**

- **AC16:** Under 100 MB free, **Record** is disabled with its message, and the list still works.
- **AC17:** When less than 50 MB is free while recording, or when a write fails, the take stops, what was written is
  playable, and the notice gives the reason.
- **AC18:** Under 30 minutes of space, the remaining time is shown, before and during a take.
- **AC19:** If sound was lost during a take, a notice gives the amount.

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

## Technical answers needed

The architect answers these in the ADR. A "no" changes the criteria in brackets.

- **T1:** Can one microphone stream feed the file, the meter, the tuner and the spectrum, without restarting when the tab
  changes? If not, Tuner and Spectrum pause while recording. The take must still continue. (AC7)
- **T2:** Can the app detect that a call or another app has taken the microphone, on every supported Android version
  (8 and later)? Newer versions may deliver silence without an error. (AC12)
- **T3:** How is a file kept readable at all times, and is 5 seconds the right maximum loss, also when the
  battery dies? (AC14)
- **T4:** Which sample format? The user needs 48 kHz mono, files that common apps open, and enough quality for later
  editing. The sizes here assume 24-bit: 8.6 MB per minute. `io::writeWav` only writes 32-bit float, from memory.
  (AC4, AC5)
- **T5:** The microphone uses the *VoiceRecognition* preset, chosen for the tuner. Is it also the most neutral for
  recording music? The phone maker may still process the sound, so AC5 only covers what the app does.
- **T6:** Can stopping when the app leaves the screen always finish the file before Android freezes the app? (AC10)
- **T7:** Today the stream reopens by itself when the microphone changes. Can a take end cleanly instead? Does plugging
  in headphones without a microphone also trigger it? (AC13)
- **T8:** How long does the microphone take to reopen after playback? The button waits for it. (AC2, AC25)
- **T9:** How are the call, kill, full-storage and 6-hour cases tested without a real phone? The limits should be
  adjustable in tests.

## Not in this version

- Waveform display, trimming, effects, multitrack.
- Recording with the screen off or behind another app.
- The PC version.
- Gain control, choice of microphone or format, stereo, hearing yourself while recording.
- Pausing a take, countdown, metronome.
- Search, sorting, folders, selecting several recordings, undoing a delete, importing files.

## Open questions for the PO

None blocks the ADR. The design uses the proposed answer until the PO says otherwise.

1. An accidental press of Home or the power button ends the take (saved, but cut in two). This follows from excluding
   recording with the screen off. Proposed: accept it for this version.
2. A ringing phone does not end the take, so the ringtone may be in it. Proposed: keep it, because a refused call should
   not cost a good take. The user can turn on Do Not Disturb.

# Product

MuffledDuck is an all-purpose audio app: phone (Android) first, usable on the PC too. It is made of tabs,
one per tool.

## Features

Order chosen by the Product Owner: record, one Compose UI on the PC, waveform view and editing, mix, unmix, autotune.
Unmix has the most unknowns: its design may start earlier, alongside another feature.

| Feature | Status | What exists |
|---|---|---|
| Pitch detection for several instruments | Available | Guitar and tenor sax, phone and PC |
| [001-record-audio](#001-record-audio) | Developed: to check on the phone, then merge into `main` | Record tab: takes saved as 24-bit WAV while recording, level meter, list to play, rename, share and delete |
| Autotune | Not started | Pitch detection. Pitch shifting is missing |
| Unmix a file into tracks | Not started | [Brainstorm](brainstorm/plan-v2-separation.md) |
| Mix several files together | Not started | WAV read and write, gain |
| Waveform view and simple editing: trim, cut, fades | Not started | Nothing |

### 001-record-audio

Record the microphone to WAV files on the phone, and manage the recordings.

- A Record tab: start/stop, elapsed time, input level meter.
- The WAV file is written while recording, so long takes do not have to fit in memory.
- A list of recordings: play, rename, delete, share.
- Not included: waveform display, effects, multitrack, recording with the screen off, the PC version.

**Checks by hand on the phone, before the merge into `main`** (the emulator cannot do them):

- A call refused, then a call answered, during a take. **Record** during a call.
- A headset with a microphone, then headphones without one, plugged in during a take. Headphones unplugged while playing.
- Another app starts playing while a recording plays, and a navigation prompt speaks over it: both pause it.
- Power button, and force stop, during a take.
- **Record** while playing, on the phone's speaker and on a Bluetooth speaker: nothing of it is in the take.
- Share to two apps.
- Open the app and tap another tab at once, about ten times: every tap changes the tab.
- Rename with the keyboard open: upright, **Cancel** and **Save** are visible; sideways, the keyboard's ✓ key brings them back.
- If an Android 8 phone or emulator is at hand: play a recording.

## Product Owner decisions

Newest first. The PM adds a line for each decision.

| Date | Decision | Details |
|---|---|---|
| 2026-12-22 | Every handled error writes a line to the log, so that it can be investigated | [task 001-12](tasks/001-record-audio/12-silent-leave-and-error-log.md) |
| 2026-12-22 | 001: leaving the app never shows a notice on return, even when the end of the take could not be saved | [task 001-12](tasks/001-record-audio/12-silent-leave-and-error-log.md) |
| 2026-12-22 | 001: design and ADRs 0004 and 0005 approved; development of the 9 tasks starts | [ADR 0004](adr/0004-take-recorder.md), [ADR 0005](adr/0005-recording-in-the-app.md) |
| 2026-12-22 | 001: takes last a couple of minutes at most. Do not design for hours of recording | [design](design/001-record-audio.md) |
| 2026-12-22 | 001: leaving the app or pressing the power button ends the take and saves it. A ringing phone does not end it, so the ringtone may be heard | [design](design/001-record-audio.md) |
| 2026-12-22 | 001: the usage tool is missing in cloud sessions, so the whole feature runs without usage checks, at most 1 developer at a time | [001](#001-record-audio) |
| 2026-12-22 | 001: recordings are kept in the app's private storage; uninstalling deletes them, Share copies one out | [001](#001-record-audio) |
| 2026-12-22 | Record audio is the first feature, on the phone first. Its screen avoids Android-only code where possible; the move to one Compose UI on the PC comes right after | [001](#001-record-audio) |
| 2026-12-22 | No new task at 80% of the 5-hour limit: restart after the reset. At 80% of the weekly limit, ask the PO | [team/](team/README.md#usage-limits) |
| 2026-12-22 | Small tasks, in parallel when possible, merged into a feature branch. One pull request into `main` per feature | [team/](team/README.md) |
| 2026-12-22 | Unmix quality, and whether to use machine learning, will be explored in that feature's own design | |
| 2026-12-22 | Python only for PC tools and experiments | [ADR 0003](adr/0003-python-scope.md) |
| 2026-12-22 | One UI in Compose for the phone and the PC | [ADR 0002](adr/0002-shared-ui-compose.md) |

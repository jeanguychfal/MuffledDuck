# 002-pc-shared-screens: Same screens on the PC

- **Status:** Checked against the ADRs, ready for development. Not yet approved: the PO reviews it with the finished feature
- **ADRs:** [0002: one Compose UI](../adr/0002-shared-ui-compose.md), [0006: build and shared UI](../adr/0006-pc-app-build-and-shared-ui.md),
  [0007: sound and Windows](../adr/0007-pc-audio-and-adapters.md)

## Goal

Use MuffledDuck on a Windows PC with the screens already known from the phone, and record there with the computer's
microphone. Each future screen is then written once. Nothing changes on the phone.

This document only says what differs on the PC. Everything else is as on the phone: for the Record tab, see
[001-record-audio](001-record-audio.md).

## Main path

1. On the GitHub release page, download `MuffledDuck-<version>-windows.zip`, next to the phone's APK.
2. Extract it, open the `MuffledDuck` folder and start `MuffledDuck.exe` ([details](#download-and-start)).
3. The window opens on the **Tuner**, which already listens to the computer's microphone.
4. Open **Record**, click **Record**, play, click **Stop**. The take is first in the list.
5. Click **▶** to listen. **⋮** has *Rename*, *Show in folder* and *Delete*.
6. Close the window. If a take is running, it is saved.

## Screens

The five tabs, their order, icons, colors and controls are the phone's. The window picks one of the phone's two layouts, with
the phone's rule:

| Window (content area) | Layout |
|---|---|
| At least 840 wide, and at least 1.2 times wider than tall | Landscape: rail on the left, ⚙ sheet in Tuner and Spectrum |
| Anything else | Portrait: bar at the bottom, settings in the page |

Sizes are in dp: pixels at a Windows scale of 100%. The window opens at 1000 × 640, or smaller to fit the screen, in the middle of
it. It cannot be made smaller than 360 × 480. It can be maximized.

### PC, wide window (as it opens)

```
┌─ MuffledDuck ────────────────────────────────────────── _ □ X ┐
│Tun.│        ● 0:42         │ Recordings                       │
│Spe.│ [████████████░░] -9 dB│ Stop recording to play or manage │
│Rec.│                       │ 2026-12-24 10.05.12  0:42  ▶  ⋮  │
│Pia.│      ( ■ Stop )       │ guitar_E2            0:03  ▶  ⋮  │
│Set.│                       │ Recordings are in C:\Users\...   │
└────┴───────────────────────┴──────────────────────────────────┘
```

### PC, narrow window

```
┌─ MuffledDuck ────── _ □ X ┐    Menu of a row
│           0:00            │   ┌────────────────┐
│ [██████████░░░░░] -18 dB  │   │ Rename         │
│        ( ● Record )       │   │ Show in folder │
│───────────────────────────│   │ Delete         │
│ Recordings                │   └────────────────┘
│ guitar_E2          ▶   ⋮  │
│ 0:03 · 0.4 MB             │    No microphone, in the place of the phone's banner
│ Recordings are in C:\...  │   ┌──────────────────────────────────────────────┐
│───────────────────────────│   │ The microphone cannot be used. ... [Try again]│
│ Tuner Spec. Record Pia. ⚙ │   └──────────────────────────────────────────────┘
└───────────────────────────┘
```

### Phone, portrait and landscape

Unchanged, to the pixel.

## Texts that differ on the PC

All other texts are the phone's. The letters are drawn with the computer's font, so their shape differs a little.

| Phone | PC |
|---|---|
| Share | Show in folder |
| Uninstalling the app deletes recordings. Share to keep one. | Recordings are in *folder path*. Removing the app keeps them. |
| Too loud: move the phone away | Too loud: move away from the microphone |
| Recording could not start. Check that no call is using the microphone and that the phone has free space. | Recording could not start. Check the microphone and the free space on the disk. |
| Microphone error, as given by the system | The microphone cannot be used. Check that one is plugged in, and that Windows lets desktop apps use it: Settings > Privacy & security > Microphone. |
| Settings, *Readings*: "...uses more battery. Above about 100 the phone's audio blocks may be the limit." | "...uses more of the processor. Above about 100 the computer's audio blocks may be the limit." |

## Behavior

### The window and the take

The phone stops everything when the user leaves the app. On a PC, working in another window is ordinary, so only closing counts.

| Event | On the PC |
|---|---|
| Another window in front, minimized, screen locked | Nothing stops: the microphone, a take and playback go on. Windows shows its microphone icon while the app listens |
| Window resized during a take | The take is not touched. An open dialog and its typed text stay |
| Window closed during a take | The take is saved, then the window closes, without a question. Usually under a second, 5 seconds at most |
| Closed, but the take cannot be saved | The window still closes, without a message. What reached the disk is recovered at the next start, with "Recording stopped early. Saved as *name*." Nothing can be recovered from a disk that kept nothing |
| Closed while **Starting…** shows, or while playing | It closes. There is no take to save |
| Windows shuts down, the app is killed, power cut | Recovered at the next start without its last seconds (5 at most), with the notice |
| No activity on the PC during a take or playback | The screen does not turn off and the PC does not go to sleep by itself |
| The user puts the PC to sleep, or closes the lid | The take ends. What came before is saved, with the notice. A fraction of a second recorded after waking may be at the end |

The 30-minute limit and the need for 50 MB free are the phone's.

### Microphone

- The app uses the default microphone of Windows. To use another, change it in the Windows sound settings.
- There is no permission question, and no **Allow** button.
- When the microphone cannot be opened, or is unplugged and no other is there, the tab that needs it shows the banner with **Try again**.
  One message covers every cause: none plugged in, refused by Windows, used exclusively by another program.
- If the microphone is unplugged during a take, or Windows switches to another one, the take stops and is saved, with the notice:
  as on the phone, a take never mixes two microphones. With no other microphone, it stops after 2 seconds without sound.
- A call on the PC (Teams, Discord) does not stop a take. The take has the user's voice, and the other person only if the speakers
  are audible to the microphone.
- **Limits:** Windows or the microphone's driver may reduce noise or adjust the level before the app gets the sound. The
  app adds nothing, but cannot undo it. If Windows refuses the microphone by giving silence instead of an error, the meter
  stays empty and there is no banner.

### Speakers

- Playback and the Piano use the default output of Windows. Other programs keep playing at the same time, and do not pause
  playback.
- Unplugging headphones never blocks the row: playback goes on through the new default output of Windows, or pauses. **▶** works
  again in both cases. Unlike on the phone, the sound may come out of the speakers.
- **Limit:** a file longer than 1 hour says "Cannot be played now." Takes stop at 30 minutes, so this only concerns files copied into the
  folder.
- With no output at all, the row says "Cannot be played now." The piano keys light up but stay silent, without a message, as on
  the phone. Once an output is plugged in, **▶** works again; the Piano does after changing tab and back.

### Mouse

| On the phone | On the PC |
|---|---|
| Tap | Left click. The right button does nothing, except in the rename field, where it shows cut, copy and paste |
| Swipe to scroll | Wheel or touchpad. There is no scroll bar, as on the phone |
| ⚙ sheet | Opens the same way; a click outside closes it |
| Piano: hold and slide, several fingers | Hold the button to sound a key, slide to change. One key at a time. Releasing the button stops the sound, even outside the window or the keyboard |
| Slider | Drag, or click on it |

Names are typed on the keyboard. No shortcut is designed or promised.

### Recordings on the disk

- Folder `MuffledDuck` in the user's **Music** folder, created by the first take. The path is always written under the list.
- Removing the app or starting a newer version touches neither the recordings nor the settings.
- **Show in folder** opens the file manager with the file selected. If the file is gone, it opens the folder. If nothing can be
  opened, nothing happens on screen and the log says why: the path under the list remains.
- The user can change the folder from Windows. The app reads it again at start and after each take, rename or delete. Until then
  a missing file stays listed, and says "Cannot be played now." A `.wav` copied there is listed too,
  and plays at its right pitch whatever its sample rate.
- **Limit:** a rename or a delete that Windows refuses (file open in an audio editor, name reserved by Windows such as `CON`)
  leaves the row as it was, without a message.
- **Limit:** if the Windows *Controlled folder access* protection is on, it may block the Music folder. **Record** then says that
  recording could not start.

### Settings

Same settings, saved for the Windows user, separate from the phone's. Unreadable settings go back to the defaults. The *System* theme
follows Windows, at the latest at the next start. The version is in Settings > About.

### Two copies

Starting the app while it is open shows a small message, "MuffledDuck is already open.", with **OK**, and changes nothing in the
first window. Two copies could otherwise take each other's current take for an interrupted one. The older PC app
(`muffledduck-desktop.exe`) may be open at the same time.

### Errors

As on the phone, every handled error writes a line, here in a log file in the app's own data folder, never with the name or the path of a
recording. It keeps the current run and the previous one.

## Download and start

Windows 10 or 11, 64-bit, Intel or AMD. The app is a folder in a zip: no installer, no administrator rights, no Java and no Visual
C++ package to install. To update, extract the new zip and delete the old folder.

This text goes with each release:

> **Windows:** download `MuffledDuck-<version>-windows.zip`.
>
> 1. Right-click the zip, **Properties**, tick **Unblock** if it is there, **OK**.
> 2. Right-click the zip, **Extract All**. Do not start the app from inside the zip.
> 3. In the `MuffledDuck` folder, double-click `MuffledDuck.exe`.
>
> If Windows says "Windows protected your PC", click **More info**, then **Run anyway**. It says so because the app is not signed.

- The browser may also warn about a file that is rarely downloaded: choose to keep it.
- **Limit:** some Windows 11 PCs have *Smart App Control*, which blocks unsigned apps it does not know, and has
  [no exception for one app](https://support.microsoft.com/en-us/topic/what-is-smart-app-control-285ea03d-fa88-4d56-882e-6698afdb7003). A
  PC managed by a company may do the same. Only a paid signing certificate, or turning the protection off, solves it.
- Before the merge, the same folder is an artifact of the pull request's CI run.

## States on the PC

| State | What the user sees | What they can do |
|---|---|---|
| Empty | "No recordings yet." and the folder's path | Record |
| Working | As on the phone. In another window or minimized, it goes on | Everything |
| Microphone missing or refused | Banner with **Try again**. **Record** disabled. No reading in Tuner and Spectrum | Try again, play and manage recordings, use the Piano, or *Test tone* in Settings |
| No speakers | "Cannot be played now." in the row; silent piano | Everything else |
| Take interrupted (microphone lost, disk full, sleep, 30 minutes) | The take in the list, with the notice | OK, then everything |
| Second copy | "MuffledDuck is already open." | OK |

## Acceptance criteria

How each is checked: **Test** = automated, on Linux or the JVM · **CI** = on the `windows-2022` runner, which has no microphone or speakers ·
**Phone CI** = Android jobs · **PC** and **Phone** = by hand, by the PO.

**The phone does not change**

- **AC1** (Phone CI)**:** Every existing phone screenshot, in both orientations and at 360 × 640 and 640 × 360, is identical to the one
  made before this feature. Before anything moves, screenshots are added for the ⚙ sheet, the help texts, the recording strip, the
  notices and the microphone banner, which have none.
- **AC2** (Phone CI)**:** The existing JVM and emulator tests pass without a weaker check. The app asks for no new permission and
  still supports Android 8.0.
- **AC3** (Phone CI, Phone)**:** After updating over the installed version, all recordings are listed and play, and the settings are kept.
  Automated: same app id, a settings file written by the old version is read, and a test fixes the recordings folder's name.
- **AC4** (Phone CI, Phone)**:** The Piano still accepts several fingers and sliding, stops when the last finger lifts, keeps its
  spoken description, and looks the same.

**Screens on the PC**

- **AC5** (Test)**:** The five tabs are built from the same source files on both platforms. One exception: the drawing and the input of the piano
  keyboard have one version each. Its notes, key positions, held-key rules, colors and label sizes are shared.
- **AC6** (Test, CI)**:** Tuner, Spectrum, Record, Piano and Settings each open. At 1000 × 640, 360 × 480 and 1920 × 1000, a test finds their main
  controls displayed, after scrolling where the page scrolls, and the reviewer sees nothing cut off in the screenshots.
- **AC7** (Test)**:** The layout follows the table of [Screens](#screens), and changes while the window is resized without changing the tab or
  closing a dialog.
- **AC8** (Test)**:** The PC shows the texts of [the table](#texts-that-differ-on-the-pc), and never "phone" as a word of its own ("microphone" is fine).
- **AC9** (CI)**:** With *Test tone* at 440 Hz, the Tuner shows A4 within 1 cent, and the Spectrum draws.
- **AC10** (PC)**:** With the microphone, the Tuner and the Spectrum follow an instrument as on the phone.
- **AC11** (CI)**:** Over 10 seconds of live spectrum at 1000 × 640, 95% of the gaps between two frames are under 33 ms. A failure is repeated once. The
  result is in the ADR before the shared code is moved. The runner has no graphics card: this proves that the processor alone is fast enough, and AC12
  covers the PO's graphics driver.
- **AC12** (PC)**:** The spectrum moves without visible jerks for 10 seconds, also with the window maximized.
- **AC13** (Test, PC)**:** On the Piano, holding the mouse button sounds a key, sliding changes it, and releasing stops it, also outside the window.
- **AC14** (Test)**:** Settings survive a restart. A damaged settings file gives the defaults, not a crash.

**Recording**

- **AC15** (Test)**:** A take made with a built-in tone as input is a mono WAV of the right length and pitch, with no gap, and is first in the
  list within 1 second of **Stop**.
- **AC16** (PC)**:** A take from the microphone sounds right when played by the app and by another program.
- **AC17** (Test, PC)**:** Resizing, minimizing, or working in another window during a take leaves no gap, and the time and the 30-minute limit
  still run while minimized.
- **AC18** (Test, CI)**:** Closing the window during a take saves it: after a restart it is in the list, playable, complete to within 1 second, and no
  notice shows.
- **AC19** (Test)**:** If the take cannot be saved on closing, or saving hangs, the app still ends within about 5 seconds. What reached the disk is in the
  list at the next start.
- **AC20** (Test)**:** After the app is killed during a take, the next start lists it, missing at most its last 5 seconds, with the notice.
- **AC21** (Test, PC)**:** Unplugging the microphone, or Windows switching to another one, during a take saves the sound up to then, with the notice.
  Automated: the reaction. By hand: the event itself.
- **AC22** (Test, PC)**:** Putting the PC to sleep during a take saves the sound up to then, with the notice, and at most 1 second recorded after waking.
  Correcting the computer's clock does not end a take. Without activity, a take keeps the PC awake and
  its screen on.
- **AC23** (Test, PC)**:** Playback, pause, slider, rename and delete work as on the phone, and playback goes on in another window. **Record** while
  playing stops playback, and none of it is in the take.
- **AC24** (PC)**:** **Show in folder** opens File Explorer with the right file selected, also when its name has spaces, accents or `#`.
- **AC25** (Test)**:** If the file is gone, **Show in folder** asks for the folder. If nothing can be opened, the app goes on and writes a log line.
- **AC26** (Test, CI)**:** Takes go to `MuffledDuck` in the user's Music folder, also when that folder was moved or has accents in its path. That path is
  shown under the list.
- **AC38** (Test)**:** A 44.1 kHz file copied into the folder plays at its right pitch and length. A file the app cannot play says "Cannot be played
  now."

**Missing devices**

- **AC27** (Test, CI)**:** Without a microphone, the app starts and shows the banner with **Try again** on Tuner, Spectrum and Record. **Record** is
  disabled, and recordings can still be managed.
- **AC28** (Test, PC)**:** After a microphone is plugged in, or allowed in Windows, **Try again** makes it work without a restart.
- **AC29** (Test, CI)**:** Without speakers, playing says "Cannot be played now.", and neither it nor the Piano crashes or blocks the app.
- **AC30** (Test, PC)**:** Unplugging headphones while playing never blocks the row, and **▶** works again. Automated: the reaction. By hand: the event
  itself.

**Download and start**

- **AC31** (CI)**:** The packaged app starts on the Windows runner with a `PATH` reduced to Windows and no `JAVA_HOME`, opens its window and closes normally.
  Our native library does not list the Visual C++ package among the files it needs.
- **AC32** (PC)**:** Following the release text and nothing else, the app starts on the PO's PC. The window shows within about 5 seconds.
- **AC33** (CI)**:** The zip is at most 120 MB, and 300 MB extracted. Its size is measured before the shared code is moved.
- **AC34** (CI)**:** Each release has the APK and the Windows zip, with the text above. The pull request's run has the Windows app as an artifact.
- **AC35** (Test, CI)**:** A second copy shows "MuffledDuck is already open." and does not touch a take in progress in the first.
- **AC36** (Test)**:** Every handled error, including a save given up on closing, writes a log line, never with a recording's name or path.
- **AC37** (CI)**:** The PC app builds and passes its tests on Linux. The Dear ImGui app still builds and works as before.

If AC11 or AC33 fails, the work stops there and the PO decides.

## Choices made for the PO

Each is the simplest one found. All can be changed.

| # | Choice | Instead of |
|---|---|---|
| 1 | Only closing the window ends a take. Minimized or behind another window, the app keeps listening, even without a take | Closing the microphone when minimized |
| 2 | Closing during a take asks nothing, and never stays open because of an error | "Stop recording?" or a warning that saving failed |
| 3 | Recordings in the Music folder, visible, kept when the app is removed. If OneDrive copies that folder, it copies them too | A private folder, as on the phone |
| 4 | A zip to extract, no installer, no Start menu entry | An installer |
| 5 | Unsigned app, with the Windows warning | Buying a signing certificate |
| 6 | A second copy shows a message | Bringing the first window to the front |
| 7 | Calls, and other programs that play, do not stop a take or playback | The phone's rules |
| 8 | Unplugged headphones may send the sound to the speakers | Always pausing, as on the phone |
| 9 | One message for every microphone problem, with **Try again** | One message per cause, or a link to the Windows settings |
| 10 | No message when Windows refuses a rename, a delete or *Show in folder* | A new error message, on the phone too |
| 11 | The window's size and position are not remembered | Saving them |
| 12 | The list is not updated live when files change in Windows | Watching the folder |
| 13 | At most 120 MB to download | No limit |
| 14 | The drawing of the piano keyboard is written twice, about 60 lines, an exception to "shared, not copied". It leaves the phone's keyboard as it is, look and touch | One keyboard for both, with a risk for the phone |

## Technical limits

- An unplugged microphone or headphones, sleep, and the look on a real graphics card are only checked by hand: CI has none of them.
- The app cannot tell a microphone silenced by Windows from a quiet room.
- Playback loads the whole file: about 25 MB of memory for a take of 2 minutes, 350 MB for one of 30.

Answers to the questions of the first draft: [ADR 0007](../adr/0007-pc-audio-and-adapters.md#answers-to-t1-to-t6).

## Not in this version

- New tabs or tools, waveform display and editing.
- Keyboard shortcuts, choice of microphone or output, choice of the recordings folder.
- Syncing recordings or settings with the phone, automatic updates.
- macOS, a packaged Linux version, Windows on ARM.
- An installer, a signed app, a tray icon, scroll bars, several piano keys at once.
- Removing the Dear ImGui app: a separate decision.

## Open questions for the PO

None that blocks the work. The [choices](#choices-made-for-the-po) await the review.

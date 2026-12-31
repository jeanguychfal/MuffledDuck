# Product

MuffledDuck is an all-purpose audio app: phone (Android) first, usable on the PC too. It is made of tabs,
one per tool.

## Features

Order chosen by the Product Owner: record, one Compose UI on the PC, waveform view and editing, mix, unmix, autotune.
Unmix has the most unknowns: its design may start earlier, alongside another feature.

| Feature | Status | What exists |
|---|---|---|
| Pitch detection for several instruments | Available | Guitar and tenor sax, phone and PC |
| [001-record-audio](#001-record-audio) | Merged into `main` on 2026-12-23 | Record tab: takes saved as 24-bit WAV while recording, level meter, list to play, rename, share and delete |
| [002-pc-shared-screens](#002-pc-shared-screens) | Merged into `main` on 2026-12-23 | The phone's five tabs on Windows, in a zip that brings its own Java |
| [003-waveform-editing](#003-waveform-editing) | Merged into `main` on 2026-12-24 | The editor, phone and PC: waveform, zoom, trim, cut, fades, undo, saved as a new recording |
| [004-edit-tab-import](#004-edit-tab-import) | Merged into `main` on 2026-12-24 | Edit tab, phone and PC: opens a recording, or imports a WAV, MP3 or FLAC as a mono copy |
| [005-mix](#005-mix) | Merged into `main` on 2026-12-24 | One window in the Edit tab, phone and PC, to edit and mix up to 8 tracks; **Export** builds the audio file |
| [006-projects](#006-projects) | Merged into `main` on 2026-12-25 | Save the work as a small project file, organize sounds by project, save an edited sound back |
| [007-autotune](#007-autotune) | Merged into `main` on 2026-12-25 | Pitch detection |
| [008-sound-tools](#008-sound-tools) | Merged into `main` on 2026-12-27 | Repeat, Volume, Tempo and Match in the tracks window, phone and PC |
| [009-cleanup](#009-cleanup) | Lines 1 to 3 merged into `main` on 2026-12-27; line 4 done, in three pull requests | Nothing changes for the user: less repeated code, faster tasks |
| [010-tempo-marks](#010-tempo-marks) | Design approved by the PO on 2026-12-28; [ADR](adr/0022-marks-and-a-varying-tempo.md) approved; slices 1 and 2 in progress | Nothing yet |
| [011-match-lines](#011-match-lines) | [Design](design/011-match-lines.md) approved by the PO on 2026-12-31; [ADR](adr/0024-match-lines.md) accepted; `hear` ready for the PO, then `see` | Nothing yet |
| Unmix a file into tracks | Not started | [Brainstorm](brainstorm/plan-v2-separation.md) |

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

### 002-pc-shared-screens

The PC app with the same screens as the phone, from one shared Compose UI (ADR 0002).

1. Tuner, Spectrum, Record, Piano and Settings on the PC, with the phone's look and behavior. The UI code is shared, not
   copied. Signal processing stays in C++.
2. The app uses the computer's microphone and speakers.
3. The Record tab works fully: record to WAV, play, rename, delete. "Share" becomes "Show in folder".
4. The window can be resized. Closing it during a take saves the take.
5. A Windows version to download from GitHub, that starts without installing anything else, such as Java.

Constraints:

- The phone app looks and behaves exactly as before, and its recordings survive the update.
- The two unknowns of ADR 0002, package size and smoothness of the live spectrum, are checked before the rest is built.
- The Dear ImGui app stays; removing it is a separate decision.
- Small design. Takes last a couple of minutes at most.

Not included: new tabs or tools, waveform display and editing, keyboard shortcuts, a choice between several microphones,
syncing recordings, automatic updates, macOS, a packaged Linux version (Linux builds and passes its tests in CI).

**Checks by hand:** [the PC and the phone](TESTING_ON_PC.md#checks-by-hand-on-the-pc). The PO may also
overrule any of the [14 choices](design/002-pc-shared-screens.md#choices-made-for-the-po) made for them.

### 003-waveform-editing

See a recording as a waveform, and do simple edits on it: trim, cut, fade in and fade out. On the phone and the PC, from the
same shared screens.

- Open a recording (since 004, in the Edit tab), see its waveform, zoom, scroll, select a part, and play from any point.
- Trim to the selection, cut the selection, fade in, fade out, undo.
- Save without ever losing the original by accident.
- Not included: several tracks, effects, mixing, importing files from outside the app.

**Checks by hand:** [the PC](TESTING_ON_PC.md#tracks-checks-by-hand-on-the-pc) and
[the phone](TESTING_ON_PC.md#tracks-checks-by-hand-on-the-phone). The PO may overrule any of the
[13 choices](design/003-waveform-editing.md#choices-made-for-the-po) made for them.

### 004-edit-tab-import

Editing gets its own tab. There, the user opens one of their recordings, or imports a sound from outside the app.
Built on the branch and pull request of 003.

- The same formats on the phone and the PC, common ones only: WAV, MP3 and FLAC. The import is built so that others can be added.
- **⋮ > Edit** in the Record tab goes to the Edit tab and opens the recording there.

**Checks by hand:** [the PC](TESTING_ON_PC.md#import-checks-by-hand-on-the-pc) and
[the phone](TESTING_ON_PC.md#import-checks-by-hand-on-the-phone). The PO may overrule any of the
[choices](design/004-edit-tab-import.md#choices) made for them.

### 005-mix

One window to edit and mix sounds: up to 8 tracks, each a recording or an imported sound. On the phone and the PC, from the same shared screens.

- The tracks are in a list, the current one in a large view below. Trim, cut and fade it, place it in time, set its level, mute it, and hear it alone or with
  the others.
- Recordings are never changed. Edits stay in the window, and one **Undo** covers everything.
- **Export** builds one audio file, of the whole mix or of one track. Nothing else writes a recording.
- Not included: effects, stereo and panning, recording a track while the others play, automation, and saving the work: that is [006](#006-projects).

**Checks by hand:** [the PC](TESTING_ON_PC.md#tracks-checks-by-hand-on-the-pc) and
[the phone](TESTING_ON_PC.md#tracks-checks-by-hand-on-the-phone). The PO may overrule any of the
[13 choices](design/005-mix.md#choices-made-for-the-po) made for them.

#### Second round, from the PO's review of 2026-12-24

On the same pull request. Built on 2026-12-24. The last column is the PM's reading of the request, for the PO to correct.

| Order | Task | What changes |
|---|---|---|
| 1 | One window | "Mix" and "Edit" become one: the tracks in a list that scrolls, and a larger view to edit the current track. A single sound is a window with one track |
| 2 | Edits stay in the track | Trim, cut and fades of a track are heard in the mix at once, and write no new file. Base sounds are never changed |
| 3 | Place a track faster | **−** and **+** are no longer the main way: zoom and scroll the time line, drag, type the start time, or bring the track to the play position |
| 4 | Choose sounds with a picker | **Add a track** opens a picker with the recordings, and a way to the phone's or the PC's own files. The list is no longer a screen of its own |
| 5 | Export | Building the final audio file is called **Export**, so that **Save** is free for the project (006) |

Before 006, tracks and edits were lost when the app was closed, unless they were exported.

### 006-projects

Organize sounds by project, and save the work without building an audio file. From the PO's review of 005.

| Order | Part | What it is |
|---|---|---|
| 1 | Project file | A small file that lists the sounds of a mix, with their start, level, mute and edits. **Save** writes it, and it can be opened again. It holds no audio. **Export** stays apart |
| 2 | Project folders | Sounds are organized by project (a folder), each with its own copy of its sounds. Recordings are never changed |
| 3 | Save a sound back | In a project, an edited sound can be saved back. The user chooses each time: replace it, or save a copy |

Decided by the PO: each project has its own copy of its sounds, and saving is a button with a safety copy behind it. See the [design](design/006-projects.md).

Built at the same time as 007-autotune, each on its own branch from `main`. 007 was merged first; 006 has integrated it: a project
also keeps the autotune of each track ([006-11](devlog/006-11.md)).

**Known limits:** an edit still being worked out when the PC app is closed is lost. After autotune could not find the notes of a sound, another
track of the same sound is refused too, until autotune is switched off. An uninstall of the phone app deletes the projects.

### 007-autotune

Correct the pitch of a track, as an editing tool of the tracks window. On the phone and the PC, from the same shared screens.

1. **Automatic:** the user chooses a key and scale, or all 12 notes, and how strong the effect is. Every note is pulled to the nearest allowed one.
2. **Note by note:** the app shows the detected notes, and the user corrects single ones.

- For a singing voice, the tenor sax and the guitar, one note at a time. The voice has no detection profile yet.
- As for the other edits: heard at once in the mix, covered by **Undo**, and recordings are never changed.
- Not included: chords, correction live while recording, harmonies.

[Design](design/007-autotune.md), with the [choices made for the PO](design/007-autotune.md#choices-made-for-the-po). Tasks 01 to 09 are the automatic part, usable alone; 10 to 14 are note by note.

**Checks by hand** (AC22 and AC33): [the PC and the phone](TESTING_ON_PC.md).

**Built at the same time as 006**, in another session with its own Production Manager. Agreed between the two on 2026-12-24:

- Each on its own branch from `main`, 1 developer each. New fields come last and are passed by name; no code is moved outside a task.
- The second to reach `main` integrates the other, in one task with a full run of CI. Expected: 006, as its task 11. If 006 is first, it is the last task of 007.
- The integration covers: autotune in the project file, in the safety copy and in "changes not saved"; `pitchMaps` that follow the files after a save; the search for notes when a project is opened, but for a sound that is missing;
  *Save this sound* with the correction, and then without autotune; its Undo; limits on corrections read from a file.
- 006 is told of any change to `Autotune` or `NoteFix`: its file format holds them.

### 008-sound-tools

More tools to play with a sound in the tracks window. On the phone and the PC, from the same shared screens. From the PO's request of 2026-12-25:
editing is not good enough today.

| Order | Part | The request, as read by the PM |
|---|---|---|
| 1 | Copy a sound | Take one sound, or a selected part of it, and repeat it several times without adding and placing it by hand each time |
| 2 | Even out the volumes | A track holds loud and quiet sounds. From the waveform, bring them to the same volume: one by one, or all at once |
| 3 | Change the tempo of a track | Two tracks do not always have the same tempo: slow one down a bit, or make it faster, so that they match |
| 4 | Automatic tempo | The app finds the tempo of the tracks and adjusts them when the user asks, in one tap. Added by the PO on 2026-12-25, after the first design. When the app sets it wrong, the user can adjust it by hand |

**Where the tools are used** (PO, 2026-12-25): on the same graph that shows the envelope of the sound, the large waveform view. Not on a separate screen or
graph. "Adjust the wave" in the first request meant this; it is not a tool of its own.

As for the other edits: heard at once in the mix, covered by **Undo**, and recordings are never changed.

[Design](design/008-sound-tools.md), with the choices made for the PO. Each part is usable without the next ones.

**The PO listens before the screens of parts 3 and 4 are built:** free recordings from the internet, at other tempos, and with a tick on each beat found.
They and the files made from them never go into this public repository.

### 009-cleanup

Decided on 2026-12-27, before the next feature. The apps behave the same. One pull request into `main` for each line, in this order:

1. **Shared test setup.** 30 test files each build the whole app controller themselves. One setup in `shared/src/testFixtures/`.
2. **One search class.** `NoteSearch`, `BeatSearch` and `SpliceSearch` repeat the same cancel, progress and error handling;
   so do `PitchFinder` and `RisesFinder` in `bridge/`, and their JNI.
3. **Audio maths once.** `makeLowPass` and `dotProduct` are in `tune` and `tempo`, `besselI0` and `sinc` in `mix` and `tune`.
4. **Kotlin loops.** In `shared/`, `record`, `tracks`, `projects`, `edit` and `audio` depend on each other in circles. Three pull
   requests, in [ADR 0021](adr/0021-kotlin-packages-without-loops.md#parts-and-tasks).

### 010-tempo-marks

From the PO's review of Tempo and Match (2026-12-28):

- The tempo lines show on every track as soon as **Tempo** opens. Today they wait for the first **Match**.
- Automatic matching works fine and stays.
- Matching by hand with a percentage does not work. The user marks the beats they know, and **Match** does the rest.

Decided by the PO on 2026-12-28, after a mock-up:

- No separate tempo between each two marks. A track can be separated in several sections, each with its own tempo.
- The percentage slider and the drag that stretches go. The percentage stays as information.
- A mark is added with a button.
- Once a track has a tempo, it can be slowed down or sped up in beats per minute (BPM), also a track on its own.
- Once a section has marks, its tempo can be made equal. This is **Even out**: the playing itself becomes steady, not only the marks.
- The design is right. Small pull requests, each with its own value, instead of the whole feature.

[Design](design/010-tempo-marks.md), and [ADR 0022](adr/0022-marks-and-a-varying-tempo.md), in ten small pull requests.

The PO approved the plan and its order on 2026-12-28, and asked for the work to go on without further questions. So a slice may start from the branch of the one before while its pull request waits for the PO. Later the same day the PO said: "Continue on every PR, I'll check once they'll all be ready". So slices 7, 9 and 10 go on too, before the PO's verdict on the sound of **Even out**; each pull request waits for the PO, and nothing is merged into `main` before.

### 011-match-lines

From the PO's try of 010 (2026-12-30): "I was expecting the match to match each line of each tempo lines of each track, but when I match it doesn't do that."

- Today **Match** gives a track one speed for each section. With real playing, some lines fall beside those of the reference.
- Wanted: **Match** puts every line of the track onto a line of the reference, by stretching or squeezing the sound a little between the beats.
- Still one BPM for each section to see and to edit, as decided for 010.

## Backlog

Ideas accepted by the PO for later, not designed yet.

| Idea | From | Note |
|---|---|---|
| "Share to MuffledDuck" from other phone apps | 004 | To settle: what happens when a sound is open or a take is running |
| Import more formats: M4A, OGG | 004 | Not useful for now. Android can decode both; the PC needs code or a library for each |
| **Export** starts on **This track only** when that switch is on | 005, review | Today it always starts on **Everything**, as designed |
| Back up or share a whole project from the phone, as one file | 006, choice C | Until then an uninstall or a lost phone loses the projects. About 2 tasks |
| Pause during the silence before a mix or an edit is heard | 005, review | Headphones unplugged, or another app that starts to play, in that short time do not stop it: it then plays on the speaker, or takes the sound back. Same in the editor since 003. The players of both apps must listen from the tap on **▶** |
| Names that Windows reserves (`CON`, `AUX`, `NUL`...) for a recording | 004, review | An import or a rename with such a name may fail on some versions of Windows. Rare |

## Product Owner decisions

Newest first. The PM adds a line for each decision.

| Date | Decision | Details |
|---|---|---|
| 2026-12-31 | 011: design approved. "All" includes the tracks whose BPM was set by hand: this replaces the choice of 2026-12-25 that **Match** leaves them alone. The team works until 95% of the weekly usage limit; the 5-hour limit still applies | [Design](design/011-match-lines.md) |
| 2026-12-31 | 011: **Match** puts every line of a track onto a line of the reference. The design is written now, past 80% of the weekly usage limit; this yes is for the design, not for the code | [011](#011-match-lines) |
| 2026-12-28 | 009, line 4: ADR 0021 approved, with its three pull requests. The team goes through all three without a review by the PO between them, each pull request on top of the one before; the PO tries and merges them after. The Production Manager launches the reviewer, as a developer has no tool for it | [ADR 0021](adr/0021-kotlin-packages-without-loops.md), [009](#009-cleanup) |
| 2026-12-27 | Smaller steps, after pull requests of 20,000 to 36,000 lines: one pull request into `main` per usable part, under 2,000 lines of app code, tried and accepted by the PO on the phone; dev logs of about 15 lines, no ADR or design doc for small changes; each rule tested once, at the lowest level, with a few whole-app tests per feature; a cleanup before the next feature | [team/](team/README.md#parts), [test budget](ENGINEERING.md#test-budget), [009](#009-cleanup) |
| 2026-12-27 | 008 accepted, and merged at the request of the PO: published as v0.1.858. The PO said nothing of the checks by hand (AC13, AC25, AC36, AC52), nor of the wait for eight tracks at a tempo, on which task 008-22 depends | [008](#008-sound-tools) |
| 2026-12-25 | 008: the team goes on through all parts without a review by the Product Owner between them. At the end, the Production Manager opens the pull request into `main` and asks for the review once all its tests pass. The Product Owner still merges | [ADR 0016](adr/0016-sound-tools.md#tasks) |
| 2026-12-25 | 008, listening tests accepted: the sound at other tempos (008-14) "seems fine", the match "is really fine". The Tempo and Match screens may be built | [ADR 0018](adr/0018-tempo-by-splices.md), [ADR 0019](adr/0019-automatic-tempo.md) |
| 2026-12-25 | 008, listening test: the ticks on the beats and the matched files "seem fine". The matched pairs were a recording and its own slowed copy, not two performances. The sound at other tempos (008-14) is not judged yet | [ADR 0019](adr/0019-automatic-tempo.md) |
| 2026-12-25 | 008: the 80% usage limits are ignored for this work, the 5-hour one and the weekly one. Still at most 2 developers at a time | [008](#008-sound-tools) |
| 2026-12-25 | 008: the PO has no takes to give. The listening test uses recordings found on the internet, free to use. The PO still listens and decides | [008](#008-sound-tools) |
| 2026-12-25 | 008 approved, all four parts, with the recommended choices: copies on the same track, pushing what follows; the pitch stays the same; "equalize" means the same volume to the ear; **Autotune** moves into a **Tools** menu; **Match** adjusts all the other tracks but those set by hand | [Design](design/008-sound-tools.md), [ADR 0016](adr/0016-sound-tools.md) to [0019](adr/0019-automatic-tempo.md) |
| 2026-12-25 | 008: automatic tempo is part of the feature: when the user asks, in one tap. The user can always adjust by hand a tempo that the app set wrong | [008](#008-sound-tools) |
| 2026-12-24 | 006 approved, with the recommended choices: takes go to the recordings; a sound that several tracks use is saved as a copy, not replaced; backup or sharing of a project later; **Save** is the main button. The edit tools stay hidden until a part is selected | [Design](design/006-projects.md#four-choices-that-need-you) |
| 2026-12-24 | 006: a project keeps its own copy of each sound, so "replace" changes only that copy and base sounds stay intact. A **Save** button, plus a safety copy: work not saved is offered back after a crash or a closing. The weekly usage limit is ignored for this feature; design and approval come first | [006](#006-projects) |
| 2026-12-24 | 007: autotune is built now, before projects (006) and unmix. It is a tool of the Edit tab, automatic first, then note by note, for singing voice, tenor sax and guitar melodies | [007](#007-autotune) |
| 2026-12-24 | 007: built without the PO's approval of the design. The PM settles open points with the simplest choice and lists them on the pull request into `main`, which the PO reviews and merges | [007](#007-autotune) |
| 2026-12-24 | 007: the weekly usage limit is ignored for this work, at 85% when it started; the 5-hour limit still applies | [007](#007-autotune) |
| 2026-12-24 | 005, second round: the split into five tasks goes ahead without the PO's approval of the design. The PO is away and reviews the final result on the same pull request. The weekly usage limit is ignored for this work; the 5-hour limit still applies | [second round](#second-round-from-the-pos-review-of-2026-12-24) |
| 2026-12-24 | 005, after the first version: the mix and the editor become one window; sounds are chosen with a picker; a start time must be faster to set. Saving a mix (a small file that refers to its sounds) is not the same as building the final audio file | [second round](#second-round-from-the-pos-review-of-2026-12-24) |
| 2026-12-24 | Sounds are organized by folder or project. Base sounds are never changed. In a project, a sound is edited and saved back, and the user chooses to replace it or to save a copy. This will replace "every save makes a new recording" of 003 | [006](#006-projects) |
| 2026-12-24 | 005: development starts without the PO's approval of the design (night time). The pull request into `main` is opened when the work is complete; the PO reviews it once its checks pass. The PM settles open points with the simplest choice and lists them there | [005](#005-mix) |
| 2026-12-24 | 004: development starts, with these changes. Import takes a file wherever it comes from, on the phone and the PC, in common formats only; the import must be able to support more later; no M4A for now. "Share to MuffledDuck" goes to the backlog. **⋮ > Edit** stays in the Record tab: it switches to the Edit tab and opens the recording | [004](#004-edit-tab-import) |
| 2026-12-24 | Navigation: when a new tool no longer fits in the bar, a hamburger menu that selects a group of features may be used | [design of 004](design/004-edit-tab-import.md) |
| 2026-12-23 | 004: editing is a tab of its own, where recordings are opened and sounds from other sources are imported. This replaces choice 1 of 003 (editor inside the Record tab). Same branch and pull request as 003 | [004](#004-edit-tab-import) |
| 2026-12-23 | 003: no approval is asked during the work, neither for the design nor for the pull request into `main`. The PO reviews everything once that pull request is open; the PM settles open points with the simplest choice and lists them there | [003](#003-waveform-editing) |
| 2026-12-23 | 002: the PO is away for the night and reviews everything at the end. Development starts without their approval of the design; the PM settles open points with the simplest choice and lists them at delivery | [002](#002-pc-shared-screens) |
| 2026-12-23 | 002: at most 1 developer at a time. The PM may push the feature branch and its task branches, never `main` | [002](#002-pc-shared-screens) |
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
